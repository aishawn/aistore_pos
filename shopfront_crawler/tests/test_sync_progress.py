from datetime import datetime

import pytest
from sqlalchemy import create_engine
from sqlalchemy.orm import Session
from sqlalchemy.pool import StaticPool

from app import main
from app.db import Base
from app.models import SyncJob


@pytest.fixture
def db_session():
    engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
    Base.metadata.create_all(engine)
    with Session(engine) as session:
        yield session
    engine.dispose()


def _job(db_session: Session, *, status: str = "running") -> SyncJob:
    job = SyncJob(store_key="skr", job_type="history", status=status, payload={})
    db_session.add(job)
    db_session.commit()
    return job


def test_progress_keeps_stage_clock_and_known_total(db_session):
    job = _job(db_session)

    main.record_sync_progress(db_session, job.id, "inventory", 3, 10)
    first = job.payload["progress"]
    assert first["stage"] == "inventory"
    assert first["processed"] == 3
    assert first["total"] == 10
    assert job.phase == "inventory:fetched:3"
    assert datetime.fromisoformat(first["stage_started_at"]).tzinfo is not None

    main.record_sync_progress(db_session, job.id, "inventory", 5)
    second = job.payload["progress"]
    assert second["processed"] == 5
    assert second["total"] == 10
    assert second["stage_started_at"] == first["stage_started_at"]

    main.record_sync_progress(db_session, job.id, "catalog", 2)
    third = job.payload["progress"]
    assert third["stage"] == "catalog"
    assert "total" not in third
    assert third["stage_started_at"] != first["stage_started_at"]


def test_progress_does_not_mutate_cancelled_or_missing_jobs(db_session):
    cancelled = _job(db_session, status="cancelled")
    main.record_sync_progress(db_session, cancelled.id, "inventory", 8, 10)
    assert cancelled.payload == {}
    assert cancelled.phase is None

    main.record_sync_progress(db_session, 999999, "inventory", 1, 10)
