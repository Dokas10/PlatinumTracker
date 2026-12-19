"""Deletion monitoring and recovery using an isolated database and simulated time."""

import asyncio
import hashlib
import logging
import sqlite3
from threading import Event

import pytest

from app.auth_errors import AccountStateError
from app.persistence.database import Database
from app.persistence.deletion_repository import LEASE_MS, DeletionError
from app.services import deletion
from tests.test_account_deletion import rows, sign_in
from tests.test_auth_api import MutableClock, create_app


@pytest.fixture
def pending(tmp_path):
    db = Database(tmp_path / "recovery.sqlite3")
    db.migrate()
    clock = MutableClock()
    service = deletion.DeletionService(db, clock)
    app = create_app(db, clock)
    token = sign_in(app)["Authorization"].split()[1]
    lease = service.repository.begin(hashlib.sha256(token.encode()).digest())
    return db, service, clock, lease


def messages(caplog):
    return [record.getMessage() for record in caplog.records]


def test_alert_boundaries_and_monitored_inconsistency(pending, caplog):
    db, service, clock, lease = pending
    with db.connect() as conn:
        conn.execute("UPDATE users SET status='active', deletion_requested_at_ms=NULL")
        conn.execute("UPDATE pending_account_deletions SET failure_count=3")
    before = rows(db, "pending_account_deletions")
    service.recover()
    assert "event=account_state_inconsistent" in messages(caplog)
    assert "event=deletion_alert severity=warning condition=cleanup_failures" in messages(caplog)
    clock.advance(LEASE_MS + 60_000)
    caplog.clear()
    service.recover()
    assert not any("unclaimed" in m or "lease_overdue" in m for m in messages(caplog))
    assert "event=deletion_alert severity=page condition=heartbeat" in messages(caplog)
    clock.advance(1)
    service.recover()
    assert "event=deletion_alert severity=warning condition=unclaimed" in messages(caplog)
    assert "event=deletion_alert severity=warning condition=lease_overdue" in messages(caplog)
    clock.advance(540_000)
    service.recover()
    assert "event=deletion_alert severity=warning condition=pending_age" in messages(caplog)
    assert "event=deletion_alert severity=page condition=unclaimed" in messages(caplog)
    assert rows(db, "pending_account_deletions") == before
    with db.connect() as conn:
        conn.execute("UPDATE pending_account_deletions SET failure_count=5")
    clock.advance(2_700_000)
    service.recover()
    assert "event=deletion_alert severity=page condition=pending_age" in messages(caplog)
    assert "event=deletion_alert severity=page condition=cleanup_failures" in messages(caplog)
    assert rows(db, "deletion_worker_health")[0]["last_error_code"] == "recovery_failed"
    assert all(secret not in caplog.text for secret in (lease.user_id, lease.owner, lease.operation_id))


def test_poll_visible_without_root_info(pending, capsys):
    _, service, _, _ = pending
    root = logging.getLogger().level
    service.recover()
    assert "event=deletion_poll pending=1" in capsys.readouterr().err
    assert logging.getLogger().level == root


def test_first_scan_is_watched(pending, monkeypatch, caplog):
    db, _, clock, _ = pending
    app = create_app(db, clock)
    started, release = Event(), Event()

    def blocked(self):
        started.set()
        assert release.wait(5)

    monkeypatch.setattr(deletion.DeletionService, "recover", blocked)
    monkeypatch.setattr(deletion, "POLL_SECONDS", 0.01)
    monkeypatch.setattr(deletion, "HEARTBEAT_SECONDS", 0.02)

    async def check():
        entered = asyncio.Event()

        async def run():
            async with app.router.lifespan_context(app):
                entered.set()

        task = asyncio.create_task(run())
        try:
            async with asyncio.timeout(3):
                while not started.is_set() or not any(
                    "condition=heartbeat" in m for m in messages(caplog)
                ):
                    await asyncio.sleep(0.01)
            assert not entered.is_set()
        finally:
            release.set()
            await asyncio.wait_for(task, 3)
        assert entered.is_set()
        assert not any(
            t.get_coro().__qualname__.endswith("DeletionService.watchdog")
            for t in asyncio.all_tasks()
        )

    asyncio.run(check())


def test_missing_operation_is_detected_even_without_due_work(pending, caplog):
    db, service, _, _ = pending
    with db.connect() as conn:
        conn.execute("DELETE FROM pending_account_deletions")
    service.recover()
    assert "event=account_state_inconsistent" in messages(caplog)
    assert rows(db, "users")[0]["status"] == "deleting"
    assert not rows(db, "pending_account_deletions")


@pytest.mark.parametrize("failure", ["ack", "emit", "disabled", "filtered", "handler_filter", "short", "flush"])
def test_repeat_page_survives_crash_and_retry(pending, monkeypatch, caplog, failure):
    db, service, clock, lease = pending
    for _ in range(2):
        clock.advance(LEASE_MS)
        lease = service.repository.claim(lease.operation_id)
    assert lease.alert_pending
    # Crash after recording the second expiration, before emitting the alert.
    restarted = deletion.DeletionService(Database(db.path), clock)
    clock.advance(LEASE_MS)
    marker = "sensitive endpoint and SQL details"

    def broken(*args, **kwargs):
        raise RuntimeError(marker)

    with monkeypatch.context() as m:
        if failure in ("filtered", "handler_filter"):
            target = deletion.logger if failure == "filtered" else deletion.local_output
            m.setattr(target, "filters", [lambda record: False])
        elif failure in ("short", "flush"):
            class Sink:
                def write(self, line):
                    return len(line) - int(failure == "short")

                def flush(self):
                    raise OSError(marker)

            m.setattr(deletion.sys, "stderr", Sink())
        elif failure == "disabled":
            m.setattr(deletion.logger, "disabled", True)
        elif failure == "ack":
            m.setattr(restarted.repository, "acknowledge_alert", lambda _: False)
        else:
            m.setattr(deletion, "_alert", broken)
        restarted.recover()
    row, = rows(db, "pending_account_deletions")
    assert row["state"] == "retry_wait" and row["alert_pending"] == 1
    assert row["lease_expiration_count"] == 3
    assert row["last_failure_code"] == "cleanup_failed"
    assert marker not in caplog.text
    assert all(r.exc_info is None and r.stack_info is None for r in caplog.records)
    clock.now_ms = row["next_attempt_at_ms"]
    caplog.clear()
    restarted.recover()
    assert messages(caplog).count("event=deletion_alert severity=page condition=repeated_expiry") == 1
    assert not rows(db, "pending_account_deletions") and not rows(db, "users")


def test_failed_retry_metadata_recovers_after_lease_expiry(pending, caplog):
    db, service, clock, lease = pending
    with db.connect() as conn:
        for action, table in (("DELETE", "users"), ("UPDATE", "pending_account_deletions")):
            conn.execute(f"""CREATE TRIGGER reject_{action} BEFORE {action} ON {table}
                          BEGIN SELECT RAISE(ABORT, 'sensitive marker'); END""")
    with pytest.raises(DeletionError, match="deletion_incomplete"):
        service._complete(lease)
    assert "event=deletion_retry_update_failed" in messages(caplog)
    assert "sensitive marker" not in caplog.text
    assert rows(db, "pending_account_deletions")[0]["state"] == "leased"
    with db.connect() as conn:
        conn.execute("DROP TRIGGER reject_DELETE")
        conn.execute("DROP TRIGGER reject_UPDATE")
    clock.advance(LEASE_MS)
    service.recover()
    assert not rows(db, "users")


@pytest.mark.parametrize("mode", ["renewed", "lost", "error"])
def test_slow_operation_cannot_finalize_after_failed_renewal(pending, monkeypatch, mode, caplog):
    db, service, clock, lease = pending
    repo = service.repository
    renewed = Event()
    finalize, renew = repo.finalize, repo.renew
    assert deletion.RENEW_SECONDS == 60
    monkeypatch.setattr(deletion, "RENEW_SECONDS", 0.01)

    def simulate(owned):
        try:
            if mode == "error":
                raise sqlite3.OperationalError("sensitive marker")
            if mode == "lost":
                return False
            return renew(owned)
        finally:
            renewed.set()

    def delayed(owned, *, lost):
        assert renewed.wait(3)
        if mode != "renewed":
            # Observe the failure signal before the fenced transaction.
            assert lost.__self__.wait(3)
        finalize(owned, lost=lost)

    clock.advance(LEASE_MS - 1)
    monkeypatch.setattr(repo, "renew", simulate)
    monkeypatch.setattr(repo, "finalize", delayed)
    if mode == "renewed":
        service._complete(lease)
        assert not rows(db, "users")
    else:
        with pytest.raises(DeletionError, match="deletion_incomplete"):
            service._complete(lease)
        assert rows(db, "users")[0]["status"] == "deleting"
        assert rows(db, "pending_account_deletions")[0]["state"] == "leased"
        assert "sensitive marker" not in caplog.text


def test_periodic_recovery_and_heartbeat_after_poll_failure(pending, caplog, monkeypatch):
    db, service, clock, _ = pending
    assert deletion.POLL_SECONDS == 30 and deletion.HEARTBEAT_SECONDS == 120
    clock.advance(LEASE_MS)
    monkeypatch.setattr(deletion, "POLL_SECONDS", 0.01)
    poll = service.monitor.poll

    def broken():
        raise sqlite3.OperationalError("sensitive marker")

    async def exercise():
        stop = asyncio.Event()
        monkeypatch.setattr(service.monitor, "poll", broken)
        await service.startup()
        service.last_poll -= 121
        watcher = asyncio.create_task(service.watchdog(stop))
        try:
            while not any("condition=heartbeat" in m for m in messages(caplog)):
                await asyncio.sleep(0.005)
            monkeypatch.setattr(service.monitor, "poll", poll)
            worker = asyncio.create_task(service.run(stop))
            while rows(db, "users"):
                await asyncio.sleep(0.005)
        finally:
            stop.set()
            await watcher
        await worker

    with caplog.at_level(logging.INFO):
        asyncio.run(asyncio.wait_for(exercise(), 5))
    assert "event=deletion_poll_failed" in messages(caplog)
    assert any("event=deletion_poll pending=1" in m for m in messages(caplog))
    assert "sensitive marker" not in caplog.text
    assert rows(db, "deletion_worker_health")[0]["last_successful_recovery_at_ms"] == clock()


@pytest.mark.parametrize("stage", ["lost_claim", "inconsistent", "cleanup", "retry"])
def test_competing_recovery_status_is_sanitized(pending, caplog, monkeypatch, stage):
    db, service, clock, _ = pending
    clock.advance(LEASE_MS)

    def inconsistent(*args, **kwargs):
        raise AccountStateError("sensitive marker")

    if stage == "lost_claim":
        monkeypatch.setattr(service.repository, "claim", lambda _: None)
    elif stage == "inconsistent":
        monkeypatch.setattr(service.repository, "claim", inconsistent)
    elif stage == "cleanup":
        monkeypatch.setattr(service.repository, "finalize", inconsistent)
    else:
        def failed(*args, **kwargs):
            raise DeletionError("deletion_incomplete")
        monkeypatch.setattr(service.repository, "finalize", failed)
        monkeypatch.setattr(service.repository, "fail", inconsistent)
    service.recover()
    assert rows(db, "users")[0]["status"] == "deleting"
    if stage != "lost_claim":
        assert "event=account_state_inconsistent" in messages(caplog)
    assert "sensitive marker" not in caplog.text
