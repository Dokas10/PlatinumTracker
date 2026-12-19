"""Deletion transaction and crash-recovery tests on isolated SQLite files."""

import sqlite3
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from dataclasses import replace
from threading import Barrier

import pytest

from app.auth_errors import AccountStateError, InvalidSessionError
from app.persistence.database import Database
from app.persistence.deletion_repository import LEASE_MS, DeletionError, DeletionRepository


@pytest.fixture
def env(tmp_path):
    db = Database(tmp_path / "deletion.sqlite3")
    db.migrate()
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO users (user_id, identity_source, mock_subject, status, created_at_ms) "
            "VALUES ('u', 'mock', 'fixture-user-001', 'active', 0)"
        )
        conn.executemany(
            "INSERT INTO app_sessions VALUES (?, 'u', 0, ?, ?)",
            [(b'a', 100, None), (b'b', 100, None), (b'old', 1, None), (b'revoked', 100, 1)],
        )
    now = [1]
    return db, now, DeletionRepository(db, lambda: now[0])


def snapshot(db):
    with db.connect() as conn:
        return {
            table: [dict(row) for row in conn.execute(f"SELECT * FROM {table}")]
            for table in ("users", "app_sessions", "pending_account_deletions", "auth_generation")
        }


def pending(db):
    return snapshot(db)["pending_account_deletions"][0]


def race(action):
    start = Barrier(2, timeout=5)

    def call(token):
        start.wait()
        try:
            return action(token)
        except InvalidSessionError:
            return "invalid"

    with ThreadPoolExecutor(2) as pool:
        return list(pool.map(call, [b'a', b'b']))


def test_atomic_start_and_finalization(env):
    db, _, repo = env
    for token in (b'old', b'revoked', b'missing'):
        with pytest.raises(InvalidSessionError):
            repo.begin(token)
    outcomes = race(repo.begin)
    outcomes.remove("invalid")
    lease, = outcomes
    current = snapshot(db)
    assert current["users"][0]["status"] == "deleting"
    assert current["app_sessions"] == []
    assert current["auth_generation"][0]["generation"] == 1
    assert len(current["pending_account_deletions"]) == 1
    assert pending(db)["operation_id"] == lease.operation_id
    with pytest.raises(InvalidSessionError):
        repo.begin(b'a')
    repo.finalize(lease)
    current = snapshot(db)
    assert current["auth_generation"][0]["generation"] == 2
    assert current["users"] == current["app_sessions"] == current["pending_account_deletions"] == []
    assert repo.claim(lease.operation_id) is None


@pytest.mark.parametrize("delta", [899999, 900000, 900001])
def test_expiry_counted_once_per_generation_even_after_restart(env, delta):
    db, now, repo = env
    lease = repo.begin(b'a')
    now[0] += LEASE_MS
    assert not repo.renew(lease)
    repo.fail(lease, "cleanup_failed")
    now[0] += delta - LEASE_MS
    outcomes = race(lambda _: repo.claim(lease.operation_id))
    outcomes.remove(None)
    winner, = outcomes
    assert winner.generation == 2 and not winner.alert_pending
    assert pending(db)["lease_expiration_count"] == 1
    now[0] += LEASE_MS + 2_000_000  # late observation must not change the interval
    restarted = DeletionRepository(Database(db.path), lambda: now[0])
    latest = restarted.claim(lease.operation_id)
    assert latest.alert_pending == (delta <= 900000)
    assert restarted.claim(lease.operation_id) is None
    assert pending(db)["lease_expiration_count"] == 2
    assert pending(db)["last_lease_expired_at_ms"] == 1 + LEASE_MS + delta
    if latest.alert_pending:
        with pytest.raises(DeletionError):
            restarted.finalize(latest)
        now[0] += 2_000_000
        assert restarted.claim(lease.operation_id).alert_pending


def test_lease_fencing(env):
    db, now, repo = env
    lease = repo.begin(b'a')
    now[0] += 60000
    assert repo.renew(lease)
    now[0] += LEASE_MS - 1
    assert repo.claim(lease.operation_id) is None
    now[0] += 1
    new = repo.claim(lease.operation_id)
    before = snapshot(db)
    for stale in (lease, replace(new, generation=1), replace(new, owner="other")):
        assert not repo.renew(stale)
        repo.fail(stale, "cleanup_failed")
        with pytest.raises(DeletionError, match="deletion_incomplete"):
            repo.finalize(stale)
    assert snapshot(db) == before
    repo.finalize(new)


def test_retry_schedule_and_saturation(env, monkeypatch):
    db, now, repo = env
    lease = repo.begin(b'a')
    with pytest.raises(ValueError):
        repo.fail(lease, "arbitrary input")
    for n in range(12):
        def draw(lo, hi):
            assert hi == min(30000 * 2**n, 3600000)
            assert lo == hi // 2
            return lo

        monkeypatch.setattr("app.persistence.deletion_repository.random.randint", draw)
        repo.fail(lease, "cleanup_failed")
        row = pending(db)
        assert row["failure_count"] == n + 1
        assert row["next_attempt_at_ms"] == now[0] + min(15000 * 2**n, 1800000)
        assert row["lease_owner"] is None
        now[0] = row["next_attempt_at_ms"] - 1
        assert repo.claim(lease.operation_id) is None
        now[0] += 1
        lease = repo.claim(lease.operation_id)
        assert pending(db)["lease_expiration_count"] == 0


@pytest.mark.parametrize("initial", [True, False])
def test_statement_failure_rolls_back_whole_transaction(env, initial):
    db, _, repo = env
    if initial:
        target = "INSERT ON pending_account_deletions"
    else:
        lease = repo.begin(b'a')
        target = "DELETE ON users"
    with db.connect() as conn:
        conn.execute(f"CREATE TRIGGER reject_op BEFORE {target} BEGIN SELECT RAISE(FAIL,'fail'); END")
    before = snapshot(db)
    with pytest.raises(DeletionError) as caught:
        repo.begin(b'a') if initial else repo.finalize(lease)
    assert caught.value.code == ("deletion_not_started" if initial else "deletion_incomplete")
    assert snapshot(db) == before


@pytest.mark.parametrize("initial", [True, False])
@pytest.mark.parametrize("result", ["committed", "rolled_back", "unknown"])
@pytest.mark.parametrize("failure", [sqlite3.OperationalError, OSError])
def test_commit_failure_reconciles_using_fresh_connection(env, monkeypatch, initial, result, failure):
    db, _, repo = env
    if not initial:
        lease = repo.begin(b'a')
    original = db.connect
    before = snapshot(db)
    calls = []

    @contextmanager
    def uncertain():
        with original() as conn:
            calls.append(conn)
            if len(calls) == 1:
                yield conn
                if result != "rolled_back":
                    conn.commit()
                raise failure("uncertain")
            if result == "unknown":
                raise failure("unavailable")
            yield conn

    with monkeypatch.context() as patch:
        patch.setattr(db, "connect", uncertain)
        if result == "committed":
            if initial:
                lease = repo.begin(b'a')
            else:
                repo.finalize(lease)
        else:
            with pytest.raises(DeletionError) as caught:
                repo.begin(b'a') if initial else repo.finalize(lease)
            if result == "unknown":
                expected = "deletion_status_unknown" if initial else "deletion_finalization_unknown"
            else:
                expected = "deletion_not_started" if initial else "deletion_incomplete"
            assert caught.value.code == expected
    assert len(calls) == 2 and calls[0] is not calls[1]
    if result == "rolled_back":
        assert snapshot(db) == before
    else:
        assert not snapshot(db)["app_sessions"]
        assert bool(snapshot(db)["users"]) == initial


def test_incoherent_active_account_stops_all_work(env):
    db, _, repo = env
    lease = repo.begin(b'a')
    with db.connect() as conn:
        conn.execute("UPDATE users SET status = 'active', deletion_requested_at_ms = NULL")
        conn.execute("INSERT INTO app_sessions VALUES (X'61', 'u', 0, 100, NULL)")
    before = snapshot(db)
    for action in (lambda: repo.begin(b'a'), lambda: repo.claim(lease.operation_id),
                   lambda: repo.renew(lease), lambda: repo.fail(lease, "cleanup_failed"),
                   lambda: repo.finalize(lease)):
        with pytest.raises(AccountStateError):
            action()
    assert snapshot(db) == before


def test_alert_ack_and_loss_during_finalization(env):
    db, now, repo = env
    lease = repo.begin(b'a')
    assert not repo.acknowledge_alert(lease)
    for _ in range(2):
        now[0] += LEASE_MS
        old = lease
        lease = repo.claim(old.operation_id)
    assert not repo.acknowledge_alert(old)
    assert pending(db)["alert_pending"] == 1
    assert repo.acknowledge_alert(lease)
    assert pending(db)["alert_pending"] == 0
    before = snapshot(db)
    with pytest.raises(DeletionError, match="deletion_incomplete"):
        repo.finalize(lease, lost=lambda: True)
    assert snapshot(db) == before
    repo.finalize(lease, lost=lambda: False)


@pytest.mark.parametrize("mode", ["expired", "lost"])
def test_lease_change_after_delete_rolls_back(env, mode, monkeypatch):
    db, now, repo = env
    lease = repo.begin(b'a')
    before = snapshot(db)
    original = db.connect
    deleted = []

    @contextmanager
    def observed():
        with original() as conn:
            def observe(statement):
                if statement.startswith("DELETE FROM users"):
                    deleted.append(True)
                    if mode == "expired":
                        now[0] += LEASE_MS

            conn.set_trace_callback(observe)
            yield conn

    with monkeypatch.context() as patch:
        patch.setattr(db, "connect", observed)
        with pytest.raises(DeletionError) as error:
            repo.finalize(lease, lost=lambda: bool(deleted) and mode == "lost")
    assert deleted and error.value.code == "deletion_incomplete"
    assert snapshot(db) == before


@pytest.mark.parametrize("initial", [True, False])
def test_file_as_parent_prevents_transaction(env, initial):
    db, _, repo = env
    if not initial:
        lease = repo.begin(b'a')
    before = snapshot(db)
    unavailable = DeletionRepository(Database(db.path / "invalid"), lambda: 1)
    with pytest.raises(DeletionError) as error:
        unavailable.begin(b'a') if initial else unavailable.finalize(lease)
    assert error.value.code == ("deletion_not_started" if initial else "deletion_incomplete")
    assert snapshot(db) == before


def test_missing_generation_fails_closed(env):
    db, _, repo = env
    with db.connect() as conn:
        conn.execute("DELETE FROM auth_generation")
    before = snapshot(db)
    with pytest.raises(AccountStateError):
        repo.begin(b'a')
    assert snapshot(db) == before


def test_pending_account_rejects_stray_session(env):
    db, _, repo = env
    repo.begin(b'a')
    with db.connect() as conn:
        conn.execute("INSERT INTO app_sessions VALUES (X'61', 'u', 0, 100, NULL)")
    before = snapshot(db)
    with pytest.raises(InvalidSessionError):
        repo.begin(b'a')
    assert snapshot(db) == before
