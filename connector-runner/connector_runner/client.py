"""HTTP client for the Orithos POS connector API."""

from __future__ import annotations

import httpx

from .errors import PosClientError


class PosClient:
    def __init__(self, base_url: str, runner_token: str, timeout: float = 60.0):
        self.base_url = base_url.rstrip("/")
        self._client = httpx.Client(
            timeout=httpx.Timeout(timeout),
            headers={"X-Connector-Runner-Token": runner_token or ""},
        )

    def close(self) -> None:
        self._client.close()

    def claim(self):
        return self._request("POST", "/api/integrations/connectors/runner/claim", {})

    def heartbeat(self, run_id: int, vendor_id: int, callback_token: str):
        return self._post_run(run_id, vendor_id, callback_token, "heartbeat", {})

    def records(self, run_id: int, vendor_id: int, callback_token: str, dataset: str, records: list):
        return self._post_run(
            run_id,
            vendor_id,
            callback_token,
            "records",
            {"dataset": dataset, "records": records},
        )

    def finish(self, run_id: int, vendor_id: int, callback_token: str, payload: dict):
        return self._post_run(run_id, vendor_id, callback_token, "finish", payload)

    def _post_run(self, run_id: int, vendor_id: int, callback_token: str, action: str, body: dict):
        return self._request(
            "POST",
            f"/api/integrations/connectors/runner/runs/{run_id}/{action}",
            body,
            vendor_id=vendor_id,
            callback_token=callback_token,
        )

    def _request(self, method: str, path: str, body: dict, vendor_id=None, callback_token=None):
        headers = {}
        if vendor_id is not None:
            headers["X-Connector-Vendor-Id"] = str(vendor_id)
        if callback_token:
            headers["X-Connector-Callback-Token"] = callback_token
        try:
            response = self._client.request(method, self.base_url + path, json=body, headers=headers)
        except httpx.TimeoutException as error:
            raise PosClientError("The Orithos API timed out.", retryable=True) from error
        except httpx.HTTPError as error:
            raise PosClientError("The Orithos API could not be reached.", retryable=True) from error
        if response.status_code >= 500:
            raise PosClientError(
                f"The Orithos API returned HTTP {response.status_code}.", retryable=True
            )
        try:
            envelope = response.json()
        except Exception as error:
            raise PosClientError(
                f"The Orithos API returned HTTP {response.status_code}."
            ) from error
        if not isinstance(envelope, dict) or envelope.get("code") != 0:
            message = envelope.get("message") if isinstance(envelope, dict) else None
            code = envelope.get("code") if isinstance(envelope, dict) else None
            raise PosClientError(
                f"Orithos rejected the request ({code}): {message or 'unknown error'}."
            )
        return envelope.get("data")
