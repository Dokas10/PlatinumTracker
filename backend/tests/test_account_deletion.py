"""Account deletion through HTTPS, including durable failure and race paths."""

import asyncio
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier, Event

import pytest

from app.main import create_app
from app.persistence.database import Database
from app.persistence.deletion_repository import DeletionError, DeletionRepository
from tests.test_auth_api import (
    ATTEMPT_ERROR, MutableClock, complete_login, exchange, request, start_login, submit_login,
)

ACCOUNT = "/api/v1/account"
INVALID = {"error": {"code": "invalid_session", "message": "The session is invalid or has expired."}}


@pytest.fixture
def env(tmp_path):
    db = Database(tmp_path / "deletion.sqlite3")
    db.migrate()
    clock = MutableClock()
    app = create_app(db, clock)
    return app, db, clock


def sign_in(app):
    token = exchange(app, *complete_login(app)).json()["access_token"]
    return {"Authorization": f"Bearer {token}"}


def delete(app, headers):
    return request(app, "DELETE", ACCOUNT, headers=headers)


def rows(db, table):
    with db.connect() as conn:
        return [dict(row) for row in conn.execute(f"SELECT * FROM {table}")]


def test_transport_before_auth_and_no_effects(env):
    app, db, _ = env
    valid = sign_in(app)
    before = rows(db, "app_sessions")
    response = request(app, "DELETE", ACCOUNT, base_url="http://testserver",
                       headers={**valid, "X-Forwarded-Proto": "https"})
    assert response.status_code == 400
    assert response.json()["error"]["code"] == "https_required"
    denied = delete(app, {**valid, "Host": "untrusted.invalid"})
    assert denied.status_code == 400 and denied.text == "Invalid host header"
    for headers in ({}, {"Authorization": "Basic wrong"}, {"Authorization": "Bearer invalid"}):
        response = delete(app, headers)
        assert response.status_code == 401 and response.json() == INVALID
    assert before == rows(db, "app_sessions")


def test_deletion_invalidates_attempts_and_keeps_catalog_and_state_retention(env):
    app, db, _ = env
    first, second = sign_in(app), sign_in(app)
    original = rows(db, "users")[0]["user_id"]
    attempt, _, state, login = start_login(app)
    ready = complete_login(app)
    with db.connect() as conn:
        conn.execute("INSERT INTO games(app_id, name) VALUES (620, 'Pilot')")
    response = delete(app, first)
    assert response.status_code == 204 and not response.content
    assert not rows(db, "users") and not rows(db, "app_sessions")
    assert not rows(db, "pending_account_deletions")
    assert rows(db, "games")[0]["app_id"] == 620
    assert rows(db, "auth_generation")[0]["generation"] == 2
    for headers in first, second:
        assert delete(app, headers).json() == INVALID
        assert request(app, "GET", "/api/v1/me", headers=headers).status_code == 401
    assert request(app, "GET", login["authorization_url"]).json() == ATTEMPT_ERROR
    assert exchange(app, *ready).json() == ATTEMPT_ERROR
    assert any(row["attempt_id"] == attempt for row in rows(db, "login_attempts"))
    assert submit_login(app, state).status_code == 422
    assert not rows(db, "users")
    sign_in(app)
    assert rows(db, "users")[0]["user_id"] != original
    assert exchange(app, *ready).status_code == 410


def test_delete_incomplete_restart_and_replay(env, caplog):
    app, db, clock = env
    first, second = sign_in(app), sign_in(app)
    ready = complete_login(app)
    with db.connect() as conn:
        conn.execute("""CREATE TRIGGER reject_final BEFORE DELETE ON users BEGIN
                        SELECT RAISE(ABORT, 'sensitive detail'); END""")
    response = delete(app, first)
    assert response.status_code == 503
    assert response.json() == {"error": {
        "code": "deletion_incomplete", "message": "Account deletion is incomplete.",
    }}
    assert "sensitive detail" not in caplog.text
    assert not rows(db, "app_sessions")
    assert rows(db, "users")[0]["status"] == "deleting"
    for headers in first, second:
        denied = delete(app, headers)
        assert denied.status_code == 401 and denied.json() == INVALID
    pending, = rows(db, "pending_account_deletions")
    assert pending["state"] == "retry_wait" and pending["failure_count"] == 1
    assert 15_000 <= pending["next_attempt_at_ms"] - clock() <= 30_000
    _, _, _, login = start_login(app)
    assert request(app, "GET", login["authorization_url"]).status_code == 410
    with db.connect() as conn:
        conn.execute("DROP TRIGGER reject_final")

    async def restart():
        reopened = create_app(Database(db.path), clock)
        async with reopened.router.lifespan_context(reopened):
            pass

    clock.now_ms = pending["next_attempt_at_ms"] - 1
    asyncio.run(restart())
    assert rows(db, "pending_account_deletions") == [pending]
    clock.advance(1)
    asyncio.run(restart())
    assert not rows(db, "pending_account_deletions") and not rows(db, "users")
    assert rows(db, "deletion_worker_health")[0]["last_successful_recovery_at_ms"] == clock()
    assert request(app, "GET", login["authorization_url"]).status_code == 410
    assert exchange(app, *ready).status_code == 410
    assert not rows(db, "users")


@pytest.mark.parametrize(("code", "message"), [
    ("deletion_not_started", "Account deletion could not be started. Please try again."),
    ("deletion_status_unknown", "Account deletion status could not be confirmed. Please try again later."),
    ("deletion_finalization_unknown", "Account deletion completion could not be confirmed. Please try again later."),
])
def test_failure_envelopes(env, monkeypatch, code, message):
    app, db, _ = env
    headers = sign_in(app)

    def fail(*args, **kwargs):
        raise DeletionError(code)

    final = code == "deletion_finalization_unknown"
    monkeypatch.setattr(DeletionRepository, "finalize" if final else "begin", fail)
    response = delete(app, headers)
    assert response.status_code == 503
    assert response.json() == {"error": {"code": code, "message": message}}
    if final:
        assert not rows(db, "app_sessions")
        assert rows(db, "pending_account_deletions")[0]["state"] == "leased"


def test_invalid_state_does_not_authorize_cleanup(env, caplog):
    app, db, clock = env
    headers = sign_in(app)
    with db.connect() as conn:
        conn.execute("UPDATE users SET status='deleting', deletion_requested_at_ms=?", (clock(),))
    response = delete(app, headers)
    assert response.status_code == 500 and response.text == "Internal Server Error"
    assert "event=account_state_inconsistent" in caplog.text
    assert rows(db, "users")[0]["status"] == "deleting"
    assert not rows(db, "pending_account_deletions")
    assert len(rows(db, "app_sessions")) == 1


def test_concurrent_delete_and_exchange_after_durable_start(env, monkeypatch):
    app, db, _ = env
    first, second = sign_in(app), sign_in(app)
    old = complete_login(app)
    entered, release = Event(), Event()
    finalize = DeletionRepository.finalize

    def pause(self, lease, **kwargs):
        entered.set()
        assert release.wait(5)
        return finalize(self, lease, **kwargs)

    monkeypatch.setattr(DeletionRepository, "finalize", pause)
    with ThreadPoolExecutor(2) as pool:
        future = pool.submit(delete, app, first)
        try:
            assert entered.wait(5)
            assert not rows(db, "app_sessions")
            assert delete(app, second).status_code == 401
            assert exchange(app, *old).status_code == 410
            assert len(rows(db, "pending_account_deletions")) == 1
            _, _, _, during = start_login(app)
        finally:
            release.set()
        assert future.result(timeout=5).status_code == 204
    assert request(app, "GET", during["authorization_url"]).status_code == 410
    assert not rows(db, "users")


def test_competing_deletes_have_one_winner(env):
    app, db, _ = env
    first, second = sign_in(app), sign_in(app)
    barrier = Barrier(2, timeout=5)

    def compete(headers):
        barrier.wait()
        return delete(app, headers).status_code

    with ThreadPoolExecutor(2) as pool:
        assert sorted(pool.map(compete, [first, second])) == [204, 401]
    assert rows(db, "auth_generation")[0]["generation"] == 2
    assert not rows(db, "users") and not rows(db, "pending_account_deletions")
