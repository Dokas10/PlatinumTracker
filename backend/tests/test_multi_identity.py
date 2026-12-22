"""Exercise D51 with independent connections and synthetic identities only."""

import logging
import sqlite3
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from uuid import uuid4

import pytest

from app.auth_errors import InvalidSessionError, LoginAttemptExpiredError
from app.persistence.auth_repository import AuthRepository, MOCK_SUBJECTS
from app.persistence.database import Database
from app.persistence.deletion_repository import DeletionError, DeletionRepository, LEASE_MS

A, B = MOCK_SUBJECTS


def clock():
    return 100


@pytest.fixture
def db(tmp_path):
    database = Database(tmp_path / "mock.db")
    database.migrate()
    return database


def attempt(db, subject=None, now=clock):
    key = str(uuid4())
    AuthRepository(db).create_login_attempt(
        attempt_id=key, state_hash=uuid4().bytes, code_challenge="x" * 43,
        redirect_uri="fixture://callback", clock=now, ttl_ms=600000,
    )
    if subject:
        bind(db, key, subject, now)
    return key


def bind(db, key, subject, now=clock):
    return AuthRepository(db).complete_mock_authorization(
        attempt_id=key, mock_subject=subject, clock=now,
    )


def exchange(db, key, now=clock):
    token = uuid4().bytes
    _, user = AuthRepository(db).exchange_handoff(
        attempt_id=key, verifier_challenge="x" * 43, user_id=str(uuid4()),
        token_hash=token, clock=now,
    )
    return token, user


def metrics(db):
    with db.connect() as conn:
        return tuple(conn.execute(
            "SELECT anonymous_invalidations, bound_invalidations FROM auth_barrier_metrics"
        ).fetchone())


def test_both_barriers_preserve_other_subject_and_fence_recreation(db, caplog):
    token, old = exchange(db, attempt(db, A))
    other, identity = exchange(db, attempt(db, B))
    anonymous, stale, safe = attempt(db), attempt(db, A), attempt(db, B)
    lease = DeletionRepository(db, clock).begin(token)
    assert metrics(db) == (1, 1)
    with db.connect() as conn:
        assert [r[0] for r in conn.execute("SELECT mock_subject FROM mock_handoff_bindings")] == [B]
    caplog.set_level(logging.INFO)
    with pytest.raises(LoginAttemptExpiredError):
        bind(db, anonymous, B)
    assert caplog.messages == ["auth_anonymous_barrier_restart_required"]
    during = attempt(db)
    with pytest.raises(LoginAttemptExpiredError):
        bind(db, during, A)
    with pytest.raises(LoginAttemptExpiredError):
        exchange(db, stale)
    second = attempt(db, B)
    reopened = Database(db.path)
    reopened.migrate()
    DeletionRepository(reopened, clock).finalize(lease)
    assert metrics(db) == (2, 1)
    assert exchange(reopened, safe)[1] == exchange(reopened, second)[1] == identity
    assert AuthRepository(db).get_active_identity(token_hash=other, clock=clock) == identity
    assert AuthRepository(db).get_active_identity(token_hash=token, clock=clock) is None
    with pytest.raises(LoginAttemptExpiredError):
        bind(db, during, A)
    with pytest.raises(LoginAttemptExpiredError):
        exchange(db, stale)
    with db.connect() as conn:
        assert not conn.execute("SELECT * FROM users WHERE mock_subject=?", (A,)).fetchall()
        assert not conn.execute("SELECT * FROM mock_handoff_bindings").fetchall()
    assert exchange(db, attempt(db, A))[1].user_id != old.user_id
    for key in (stale, safe, second):
        with pytest.raises(LoginAttemptExpiredError):
            exchange(db, key)


@pytest.mark.parametrize("final", [False, True])
def test_rollback_restores_barrier_and_proofs(db, final):
    token, identity = exchange(db, attempt(db, A))
    repo = DeletionRepository(db, clock)
    if final:
        lease = repo.begin(token)
    key, proof = attempt(db), attempt(db, B if final else A)
    event = "DELETE ON users" if final else "INSERT ON pending_account_deletions"
    with db.connect() as conn:
        conn.execute(f"CREATE TRIGGER stop BEFORE {event} BEGIN SELECT RAISE(ABORT,'stop'); END")
    with pytest.raises(DeletionError) as error:
        repo.finalize(lease) if final else repo.begin(token)
    assert error.value.code == ("deletion_incomplete" if final else "deletion_not_started")
    assert metrics(db) == (0, 0)
    bind(db, key, B)
    assert exchange(db, proof)[1].mock_subject == (B if final else A)
    assert AuthRepository(db).get_active_identity(token_hash=token, clock=clock) == (
        None if final else identity
    )


@pytest.mark.parametrize("final", [False, True])
def test_parallel_binding_exchange_and_deletion(db, final):
    token, _ = exchange(db, attempt(db, A))
    repo = DeletionRepository(db, clock)
    if final:
        lease = repo.begin(token)
    pending, safe = attempt(db), attempt(db, B)
    proof = attempt(db, B if final else A)
    gate = Barrier(4, timeout=10)

    def race(action):
        gate.wait()
        try:
            return action()
        except LoginAttemptExpiredError:
            return None

    with ThreadPoolExecutor(4) as pool:
        binding = pool.submit(race, lambda: bind(db, pending, B))
        issuing = pool.submit(race, lambda: exchange(db, proof))
        other = pool.submit(race, lambda: exchange(db, safe))
        deleting = pool.submit(race, lambda: repo.finalize(lease) if final else repo.begin(token))
        result = deleting.result()
        assert other.result()[1].mock_subject == B
        if binding.result():
            assert exchange(db, pending)[1].mock_subject == B
        else:
            with pytest.raises(LoginAttemptExpiredError):
                bind(db, pending, B)
        if final:
            assert issuing.result()[1].mock_subject == B
        else:
            repo.finalize(result)
            if issuing.result():
                assert AuthRepository(db).get_active_identity(
                    token_hash=issuing.result()[0], clock=clock
                ) is None
        with pytest.raises(LoginAttemptExpiredError):
            exchange(db, proof)


def test_recovery_rechecks_subject_and_clears_residual_binding(db):
    token, _ = exchange(db, attempt(db, A))
    lease = DeletionRepository(db, clock).begin(token)

    def later():
        return clock() + LEASE_MS

    restarted = DeletionRepository(Database(db.path), later)
    recovered = restarted.claim(lease.operation_id)
    key = attempt(db, B, later)
    # Simulate residual binding from an interrupted older implementation.
    with db.connect() as conn:
        conn.execute("UPDATE mock_handoff_bindings SET mock_subject=?", (A,))
    with pytest.raises(LoginAttemptExpiredError):
        exchange(db, key, later)
    restarted.finalize(recovered)
    assert metrics(db) == (0, 1)
    with pytest.raises(LoginAttemptExpiredError):
        exchange(db, key, later)


def test_missing_or_unrecognized_binding_never_defaults(db):
    key = attempt(db)
    with pytest.raises(LoginAttemptExpiredError):
        bind(db, key, "unknown")
    bind(db, key, A)
    with db.connect() as conn:
        with pytest.raises(sqlite3.IntegrityError):
            conn.execute("UPDATE mock_handoff_bindings SET mock_subject='unknown'")
        conn.execute("DELETE FROM mock_handoff_bindings")
    with pytest.raises(LoginAttemptExpiredError):
        exchange(db, key)
    with pytest.raises(LoginAttemptExpiredError):
        bind(db, key, B)


@pytest.mark.parametrize("subject", [None, "unknown"])
def test_foreign_sessions_are_rejected(db, subject):
    token, _ = exchange(db, attempt(db, A))
    with db.connect() as conn:
        conn.execute("UPDATE users SET identity_source=?, mock_subject=?, steamid64=?",
                     ("mock", subject, None) if subject else ("steam", None, "foreign"))
    auth = AuthRepository(db)
    assert auth.get_active_identity(token_hash=token, clock=clock) is None
    assert not auth.revoke_active_session(token_hash=token, clock=clock)
    with pytest.raises(InvalidSessionError):
        DeletionRepository(db, clock).begin(token)


def test_late_handoff_loses_binding_at_attempt_expiry(db):
    key = attempt(db)
    bind(db, key, B, lambda: clock() + 599999)
    with pytest.raises(LoginAttemptExpiredError):
        exchange(db, key, lambda: clock() + 600000)
    with db.connect() as conn:
        assert not conn.execute("SELECT * FROM mock_handoff_bindings").fetchall()
        assert conn.execute("SELECT COUNT(*) FROM login_attempts").fetchone()[0] == 1
