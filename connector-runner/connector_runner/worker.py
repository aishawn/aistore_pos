"""Polling worker: claims one run at a time, scrapes read-only, posts batches."""

from __future__ import annotations

import logging
import os
import threading
import time
from dataclasses import dataclass

from .adapters import GenericPortalAdapter
from .client import PosClient
from .errors import ConnectorError, PosClientError
from .safety import UrlPolicy

log = logging.getLogger(__name__)

ACTION_CODES = {
    "ACTION_REQUIRED",
    "AUTH_FAILED",
    "SELECTOR_CHANGED",
    "INVALID_CONFIG",
    "CREDENTIAL_MISSING",
}


@dataclass(frozen=True)
class RunnerSettings:
    pos_base_url: str
    runner_token: str
    poll_seconds: float = 5.0
    request_timeout: float = 60.0
    heartbeat_seconds: float = 30.0
    source_timeout_seconds: float = 30.0
    batch_size: int = 200


def load_settings(environ=None) -> RunnerSettings:
    env = os.environ if environ is None else environ
    base_url = (env.get("POS_BASE_URL") or "").strip()
    token = (env.get("CONNECTOR_RUNNER_TOKEN")
             or env.get("SHOPFRONT_INTEGRATION_TOKEN") or "").strip()
    if not base_url:
        raise RuntimeError("POS_BASE_URL is required")
    if not token:
        raise RuntimeError("CONNECTOR_RUNNER_TOKEN (or SHOPFRONT_INTEGRATION_TOKEN) is required")

    def number(name: str, default: float, minimum: float) -> float:
        raw = env.get(name)
        if raw is None or str(raw).strip() == "":
            return default
        try:
            value = float(raw)
        except ValueError as error:
            raise RuntimeError(f"{name} must be a number") from error
        return max(minimum, value)

    batch = int(number("CONNECTOR_RUNNER_BATCH_SIZE", 200, 1))
    return RunnerSettings(
        pos_base_url=base_url,
        runner_token=token,
        poll_seconds=number("CONNECTOR_RUNNER_POLL_SECONDS", 5.0, 1.0),
        request_timeout=number("CONNECTOR_RUNNER_REQUEST_TIMEOUT_SECONDS", 60.0, 5.0),
        heartbeat_seconds=min(number("CONNECTOR_RUNNER_HEARTBEAT_SECONDS", 30.0, 5.0), 120.0),
        source_timeout_seconds=number("CONNECTOR_RUNNER_SOURCE_TIMEOUT_SECONDS", 30.0, 5.0),
        batch_size=max(1, min(batch, 500)),
    )


class _Heartbeat(threading.Thread):
    def __init__(self, client: PosClient, run_id: int, vendor_id: int, callback_token: str,
                 interval: float):
        super().__init__(daemon=True, name=f"connector-heartbeat-{run_id}")
        self._client = client
        self._run_id = run_id
        self._vendor_id = vendor_id
        self._callback_token = callback_token
        self._interval = interval
        self._stop = threading.Event()

    def run(self) -> None:
        while not self._stop.wait(self._interval):
            try:
                self._client.heartbeat(self._run_id, self._vendor_id, self._callback_token)
            except Exception as error:
                log.warning("Connector heartbeat failed runId=%s errorType=%s",
                            self._run_id, type(error).__name__)

    def stop(self) -> None:
        self._stop.set()


class Worker:
    def __init__(self, settings: RunnerSettings, client: PosClient | None = None,
                 stop_event: threading.Event | None = None):
        self.settings = settings
        self.client = client or PosClient(
            settings.pos_base_url, settings.runner_token, settings.request_timeout
        )
        self._stop = stop_event or threading.Event()

    def run_forever(self) -> None:
        while not self._stop.is_set():
            try:
                job = self.client.claim()
            except Exception as error:
                if self._stop.is_set():
                    return
                log.warning("Connector claim failed errorType=%s", type(error).__name__)
                self._stop.wait(self.settings.poll_seconds)
                continue
            if not job:
                self._stop.wait(self.settings.poll_seconds)
                continue
            try:
                self.execute(job)
            except Exception as error:
                run = job.get("run") if isinstance(job, dict) else None
                run_id = run.get("id") if isinstance(run, dict) else None
                log.error("Connector run crashed runId=%s errorType=%s", run_id, type(error).__name__)

    def execute(self, job: dict) -> None:
        run = job.get("run") if isinstance(job.get("run"), dict) else {}
        source = job.get("source") if isinstance(job.get("source"), dict) else {}
        run_id = run.get("id")
        vendor_id = job.get("vendorId")
        callback_token = job.get("callbackToken")
        if not isinstance(run_id, int) or not isinstance(vendor_id, int) \
                or not isinstance(callback_token, str) or not callback_token:
            log.warning("Connector claim returned an invalid job")
            return
        heartbeat = _Heartbeat(
            self.client, run_id, vendor_id, callback_token, self.settings.heartbeat_seconds
        )
        heartbeat.start()
        adapter = None
        try:
            adapter = self._build_adapter(source, job.get("credentials"))
            adapter.login()
            if run.get("trigger") == "TEST":
                summary = {"test": True}
            else:
                summary = {}
                datasets = source.get("datasets")
                if not isinstance(datasets, list) or not datasets:
                    raise ConnectorError("INVALID_CONFIG", "No datasets are selected for this source.")
                for raw_dataset in datasets:
                    dataset = str(raw_dataset).strip().lower()
                    count = 0
                    batch: list[dict] = []
                    for record in adapter.fetch_dataset(dataset):
                        batch.append(record)
                        count += 1
                        if len(batch) >= self.settings.batch_size:
                            self.client.records(run_id, vendor_id, callback_token, dataset, batch)
                            batch = []
                    if batch:
                        self.client.records(run_id, vendor_id, callback_token, dataset, batch)
                    complete = bool(
                        getattr(adapter, "dataset_complete", {}).get(dataset, False)
                    )
                    summary[dataset] = {"records": count, "complete": complete}
            self._finish(run_id, vendor_id, callback_token,
                         {"status": "SUCCEEDED", "summary": summary})
        except ConnectorError as error:
            status = "ACTION_REQUIRED" if error.code in ACTION_CODES else "FAILED"
            self._finish(run_id, vendor_id, callback_token, {
                "status": status,
                "errorCode": error.code,
                "errorMessage": error.message,
                "retryable": bool(error.retryable),
            })
        except PosClientError as error:
            if error.retryable:
                self._finish(run_id, vendor_id, callback_token, {
                    "status": "FAILED",
                    "errorCode": "POS_UNAVAILABLE",
                    "errorMessage": str(error),
                    "retryable": True,
                })
            else:
                self._finish(run_id, vendor_id, callback_token, {
                    "status": "ACTION_REQUIRED",
                    "errorCode": "INVALID_RECORD",
                    "errorMessage": str(error)[:480],
                    "retryable": False,
                })
        except Exception as error:
            log.error("Connector run exception runId=%s errorType=%s", run_id, type(error).__name__)
            self._finish(run_id, vendor_id, callback_token, {
                "status": "FAILED",
                "errorCode": "INTERNAL",
                "errorMessage": "Unexpected error while syncing the source.",
                "retryable": False,
            })
        finally:
            heartbeat.stop()
            if adapter is not None:
                adapter.close()

    def _build_adapter(self, source: dict, credentials) -> GenericPortalAdapter:
        if source.get("adapterKey") != "generic-portal":
            raise ConnectorError("INVALID_CONFIG", "This runner does not support the selected adapter.")
        try:
            version = int(source.get("adapterVersion") or 0)
        except (TypeError, ValueError):
            version = 0
        if version != 1:
            raise ConnectorError("INVALID_CONFIG", "This runner does not support the adapter version.")
        config = source.get("config")
        if not isinstance(config, dict):
            raise ConnectorError("INVALID_CONFIG", "The source settings are invalid.")
        return GenericPortalAdapter(
            config=config,
            credentials=credentials if isinstance(credentials, dict) else {},
            strategy=str(source.get("strategy") or ""),
            base_url=str(source.get("baseUrl") or ""),
            url_policy=UrlPolicy(),
            timeout=self.settings.source_timeout_seconds,
        )

    def _finish(self, run_id: int, vendor_id: int, callback_token: str, payload: dict) -> None:
        for attempt in range(3):
            try:
                self.client.finish(run_id, vendor_id, callback_token, payload)
                return
            except Exception as error:
                if attempt == 2:
                    log.warning("Connector finish failed runId=%s errorType=%s",
                                run_id, type(error).__name__)
                    return
                time.sleep(1.5 * (attempt + 1))
