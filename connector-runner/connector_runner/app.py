"""Container entry point: health endpoint plus one background polling worker."""

from __future__ import annotations

import logging
import threading
from contextlib import asynccontextmanager

from fastapi import FastAPI

from .worker import Worker, load_settings

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = load_settings()
    stop_event = threading.Event()
    worker = Worker(settings, stop_event=stop_event)
    thread = threading.Thread(target=worker.run_forever, name="connector-runner", daemon=True)
    thread.start()
    app.state.worker = worker
    app.state.stop_event = stop_event
    try:
        yield
    finally:
        stop_event.set()
        try:
            worker.client.close()
        except Exception:
            pass
        thread.join(timeout=5)


app = FastAPI(title="Orithos connector runner", lifespan=lifespan)


@app.get("/healthz")
def healthz() -> dict:
    return {"status": "ok"}
