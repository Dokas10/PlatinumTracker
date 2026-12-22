"""Mock authentication lifecycle and persistence contract tests."""

import asyncio
import base64
import hashlib
import hmac
import json
import logging
import sqlite3
import threading
import uuid
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing, contextmanager
from types import SimpleNamespace
from urllib.parse import parse_qs, urlparse

import fastapi.routing
import httpx
import pytest

from app import main as main_module
from app.api.auth import _HttpsAuthRoute
from app.main import create_app
from app.persistence import auth_repository
from app.persistence.auth_repository import (
    HANDOFF_TTL_MS,
    SESSION_TTL_MS,
    AuthRepository,
)
from app.persistence.database import Database
from app.services.auth import LOGIN_ATTEMPT_TTL_MS

FIXED_NOW_MS = 1_800_000_000_000
ATTEMPT_ERROR = {
    "error": {
        "code": "login_attempt_expired",
        "message": "The authentication attempt has expired. Please start again.",
    }
}


class MutableClock:
    def __init__(self) -> None:
        self.now_ms = FIXED_NOW_MS

    def __call__(self) -> int:
        return self.now_ms

    def advance(self, milliseconds: int) -> None:
        self.now_ms += milliseconds


def request(
    app,
    method: str,
    url: str,
    *,
    json: dict | None = None,
    content: bytes | None = None,
    headers: dict[str, str] | None = None,
    base_url: str = "https://testserver",
) -> httpx.Response:
    async def execute() -> httpx.Response:
        transport = httpx.ASGITransport(app=app, raise_app_exceptions=False)
        async with httpx.AsyncClient(
            transport=transport, base_url=base_url, follow_redirects=False
        ) as client:
            return await client.request(method, url, json=json, content=content, headers=headers)

    return asyncio.run(execute())


def pkce_challenge(verifier: str) -> str:
    return (
        base64.urlsafe_b64encode(hashlib.sha256(verifier.encode("ascii")).digest())
        .rstrip(b"=")
        .decode("ascii")
    )


@pytest.fixture
def auth_environment(tmp_path):
    database = Database(tmp_path / "auth.sqlite3")
    database.migrate()
    clock = MutableClock()
    app = create_app(database, clock)
    return app, database, clock


def start_login(app, *, verifier: str = "a" * 43, state: str | None = None):
    state = state or f"state-{uuid.uuid4()}"
    response = request(
        app,
        "POST",
        "/api/v1/auth/steam/login",
        json={
            "state": state,
            "code_challenge": pkce_challenge(verifier),
            "redirect_uri": "platinumtracker://auth/callback",
        },
    )
    assert response.status_code == 201
    result = response.json()
    attempt_id = result["attempt_id"]
    parsed = urlparse(result["authorization_url"])
    assert parsed.scheme == "https"
    assert parsed.path == "/api/v1/auth/mock/authorize"
    assert parse_qs(parsed.query) == {"attempt_id": [attempt_id]}
    assert verifier not in result["authorization_url"]
    assert state not in result["authorization_url"]
    return attempt_id, verifier, state, result


def selection(url, subject="fixture-user-001"):
    parsed = urlparse(url)
    origin = f"{parsed.scheme}://{parsed.netloc}" if parsed.netloc else "https://testserver"
    return {
        "headers": {"Origin": origin, "Content-Type": "application/x-www-form-urlencoded"},
        "content": f"subject={subject}".encode(),
    }


def choose(app, url, subject="fixture-user-001"):
    return request(app, "POST", url, **selection(url, subject))


def complete_login(app, *, verifier: str = "a" * 43):
    attempt_id, verifier, state, result = start_login(app, verifier=verifier)
    callback = choose(app, result["authorization_url"])
    assert callback.status_code == 302
    assert callback.headers["location"] == (
        f"platinumtracker://auth/callback?attempt_id={attempt_id}"
    )
    return attempt_id, verifier


def exchange(app, attempt_id: str, verifier: str = "a" * 43):
    return request(
        app,
        "POST",
        "/api/v1/auth/steam/exchange",
        json={"attempt_id": attempt_id, "code_verifier": verifier},
    )


def test_login_attempt_creation_hashes_state_and_sets_ten_minute_ttl(
    auth_environment,
) -> None:
    app, database, clock = auth_environment
    attempt_id, _, state, result = start_login(app)

    assert result["expires_at"] == "2027-01-15T08:10:00.000Z"
    with database.connect() as connection:
        attempt = connection.execute(
            "SELECT state_hash, created_at_ms, expires_at_ms "
            "FROM login_attempts WHERE attempt_id = ?",
            (attempt_id,),
        ).fetchone()

    assert bytes(attempt["state_hash"]) == hashlib.sha256(state.encode()).digest()
    assert state.encode() not in bytes(attempt["state_hash"])
    assert attempt["created_at_ms"] == clock()
    assert attempt["expires_at_ms"] - attempt["created_at_ms"] == LOGIN_ATTEMPT_TTL_MS


def test_mock_authentication_flow_returns_only_mock_identity(auth_environment) -> None:
    app, database, clock = auth_environment
    attempt_id, verifier = complete_login(app)
    with database.connect() as connection:
        assert connection.execute("SELECT COUNT(*) FROM users").fetchone()[0] == 0

    response = exchange(app, attempt_id, verifier)

    assert response.status_code == 200
    result = response.json()
    assert result["access_token"]
    assert result["token_type"] == "Bearer"
    assert result["identity_source"] == "mock"
    assert result["mock_subject"] == "fixture-user-001"
    assert result["steamid64"] is None
    assert result["expires_at"] == "2027-02-14T08:00:00.000Z"

    token_hash = hashlib.sha256(result["access_token"].encode()).digest()
    with database.connect() as connection:
        stored = connection.execute(
            "SELECT token_hash, expires_at_ms FROM app_sessions"
        ).fetchone()
        user = connection.execute(
            "SELECT identity_source, mock_subject, steamid64, last_login_at_ms FROM users"
        ).fetchone()

    assert bytes(stored["token_hash"]) == token_hash
    assert bytes(stored["token_hash"]) != result["access_token"].encode()
    assert stored["expires_at_ms"] - clock() == SESSION_TTL_MS
    assert tuple(user) == ("mock", "fixture-user-001", None, clock())


def test_wrong_pkce_verifier_does_not_consume_handoff(auth_environment) -> None:
    app, _, _ = auth_environment
    attempt_id, verifier = complete_login(app)

    invalid = exchange(app, attempt_id, "b" * 43)
    valid = exchange(app, attempt_id, verifier)

    assert invalid.status_code == 400
    assert invalid.json()["error"]["code"] == "invalid_pkce_verifier"
    assert valid.status_code == 200


def test_qa008_pkce_digest_exchange(auth_environment, monkeypatch):
    app, database, clock = auth_environment
    attempt_id, verifier = complete_login(app)
    wrong = "b" * 43
    before = _auth_rows(database)
    assert not before["users"] and not before["app_sessions"]
    assert before["auth_handoffs"][0][-1] is None
    comparisons = []

    def observe(stored, calculated):
        result = hmac.compare_digest(stored, calculated)
        comparisons.append((stored, calculated, result))
        return result

    # Scope the spy to this repository without patching the shared hmac module.
    monkeypatch.setattr(
        auth_repository, "hmac", SimpleNamespace(compare_digest=observe), raising=False
    )
    malformed = exchange(app, attempt_id, "short")
    assert malformed.status_code == 422
    assert malformed.json() == {
        "error": {"code": "invalid_request", "message": "The request is invalid."}
    }
    assert not comparisons

    invalid = exchange(app, attempt_id, wrong)
    assert invalid.status_code == 400
    assert invalid.json() == {
        "error": {"code": "invalid_pkce_verifier", "message": "The PKCE verifier is invalid."}
    }
    assert _auth_rows(database) == before
    challenge = pkce_challenge(verifier)
    assert comparisons == [(challenge, pkce_challenge(wrong), False)]

    valid = exchange(app, attempt_id, verifier)
    assert valid.status_code == 200
    assert valid.json()["identity_source"] == "mock"
    assert len(comparisons) == 2
    assert comparisons[1] == (challenge, challenge, True)
    with database.connect() as conn:
        consumed = conn.execute(
            "SELECT consumed_at_ms FROM auth_handoffs WHERE attempt_id = ?", (attempt_id,)
        ).fetchone()
        assert consumed[0] == clock()
        assert conn.execute("SELECT COUNT(*) FROM app_sessions").fetchone()[0] == 1

    replay = exchange(app, attempt_id, verifier)
    assert replay.status_code == 410
    assert replay.json() == ATTEMPT_ERROR
    assert len(comparisons) == 2
    assert len(_auth_rows(database)["app_sessions"]) == 1


def test_expired_attempt_cannot_be_authorized_or_exchanged(auth_environment) -> None:
    app, _, clock = auth_environment
    attempt_id, verifier, _, login = start_login(app)
    clock.advance(LOGIN_ATTEMPT_TTL_MS)

    callback = request(app, "GET", login["authorization_url"])
    exchanged = exchange(app, attempt_id, verifier)

    assert callback.status_code == 410
    assert callback.json() == ATTEMPT_ERROR
    assert exchanged.status_code == 410
    assert exchanged.json() == ATTEMPT_ERROR


def test_unknown_attempt_uses_exact_410_contract(auth_environment) -> None:
    app, _, _ = auth_environment
    attempt_id = str(uuid.uuid4())

    callback = request(
        app, "GET", f"/api/v1/auth/mock/authorize?attempt_id={attempt_id}"
    )
    exchanged = exchange(app, attempt_id)

    assert callback.status_code == 410
    assert callback.json() == ATTEMPT_ERROR
    assert exchanged.status_code == 410
    assert exchanged.json() == ATTEMPT_ERROR


def test_expired_attempt_is_retained_for_24_hours_then_purged(auth_environment) -> None:
    app, database, clock = auth_environment
    attempt_id, _, _, login = start_login(app)
    clock.advance(LOGIN_ATTEMPT_TTL_MS + 24 * 60 * 60 * 1000 - 1)

    before_purge = request(app, "GET", login["authorization_url"])
    with database.connect() as connection:
        retained = connection.execute(
            "SELECT 1 FROM login_attempts WHERE attempt_id = ?", (attempt_id,)
        ).fetchone()

    clock.advance(1)
    after_purge = request(app, "GET", login["authorization_url"])
    with database.connect() as connection:
        purged = connection.execute(
            "SELECT 1 FROM login_attempts WHERE attempt_id = ?", (attempt_id,)
        ).fetchone()

    assert before_purge.status_code == 410
    assert before_purge.json() == ATTEMPT_ERROR
    assert retained is not None
    assert after_purge.status_code == 410
    assert after_purge.json() == ATTEMPT_ERROR
    assert purged is None


def test_expired_handoff_uses_same_410_contract(auth_environment) -> None:
    app, _, clock = auth_environment
    attempt_id, verifier = complete_login(app)
    clock.advance(HANDOFF_TTL_MS)

    response = exchange(app, attempt_id, verifier)

    assert response.status_code == 410
    assert response.json() == ATTEMPT_ERROR


def test_mock_authorization_redirect_and_replays_return_410(auth_environment) -> None:
    app, _, _ = auth_environment
    attempt_id, verifier, _, login = start_login(app)

    completed = choose(app, login["authorization_url"])
    repeated_completion = request(app, "GET", login["authorization_url"])

    first = exchange(app, attempt_id, verifier)
    replay = exchange(app, attempt_id, verifier)

    assert completed.status_code == 302
    assert repeated_completion.status_code == 410
    assert repeated_completion.json() == ATTEMPT_ERROR
    callback_url = urlparse(completed.headers["location"])
    assert callback_url.scheme == "platinumtracker"
    assert callback_url.netloc == "auth"
    assert callback_url.path == "/callback"
    assert parse_qs(callback_url.query) == {"attempt_id": [attempt_id]}
    assert verifier not in completed.headers["location"]
    assert first.status_code == 200
    assert replay.status_code == 410
    assert replay.json() == ATTEMPT_ERROR


def test_openapi_exposes_mock_authorization_not_steam_callback(
    auth_environment,
) -> None:
    app, _, _ = auth_environment

    paths = app.openapi()["paths"]
    old_route = request(
        app,
        "GET",
        "/api/v1/auth/steam/callback?attempt_id="
        "00000000-0000-4000-8000-000000000001",
    )

    assert paths["/api/v1/auth/mock/authorize"]["get"]
    assert "/api/v1/auth/steam/callback" not in paths
    assert old_route.status_code == 404


@contextmanager
def _competing_auth_writers(monkeypatch):
    """Make both requests finish cleanup before either starts the contested write."""
    connect = sqlite3.connect
    purge = AuthRepository.purge_expired_records
    ready = threading.Barrier(2, timeout=3)
    locked = threading.Event()
    release = threading.Event()
    worker = threading.local()
    events = []

    def after_cleanup(repository, clock):
        purge(repository, clock)
        worker.position = ready.wait()

    class Writer(sqlite3.Connection):
        def execute(self, sql, parameters=()):
            position = getattr(worker, "position", None)
            if position is None or sql != "BEGIN IMMEDIATE":
                return super().execute(sql, parameters)
            del worker.position
            if position == 0:
                cursor = super().execute(sql, parameters)
                assert self.in_transaction
                events.append("locked")
                locked.set()
                assert release.wait(3)
                return cursor
            try:
                assert locked.wait(3)
                timeout = super().execute("PRAGMA busy_timeout").fetchone()[0]
                super().execute("PRAGMA busy_timeout = 0")
                with pytest.raises(sqlite3.OperationalError) as busy:
                    super().execute(sql, parameters)
                assert busy.value.sqlite_errorcode == sqlite3.SQLITE_BUSY
                assert not self.in_transaction
                events.append("busy")
                super().execute(f"PRAGMA busy_timeout = {timeout}")
            finally:
                release.set()
            # Retry only the failed lock acquisition, never the transaction body.
            cursor = super().execute(sql, parameters)
            assert self.in_transaction
            events.append("acquired")
            return cursor

    with monkeypatch.context() as patch:
        patch.setattr(AuthRepository, "purge_expired_records", after_cleanup)
        patch.setattr(sqlite3, "connect", lambda path: connect(path, factory=Writer))
        try:
            yield
        finally:
            ready.abort()
            release.set()
            locked.set()
    assert events == ["locked", "busy", "acquired"]


def test_concurrent_handoff_replay_creates_only_one_session(auth_environment, monkeypatch) -> None:
    app, database, clock = auth_environment
    attempt_id, verifier = complete_login(app)

    async def run_concurrently() -> list[httpx.Response]:
        transport = httpx.ASGITransport(app=app, raise_app_exceptions=False)
        async with httpx.AsyncClient(
            transport=transport, base_url="https://testserver"
        ) as client:
            payload = {"attempt_id": attempt_id, "code_verifier": verifier}
            return await asyncio.gather(
                client.post("/api/v1/auth/steam/exchange", json=payload),
                client.post("/api/v1/auth/steam/exchange", json=payload),
            )

    with _competing_auth_writers(monkeypatch):
        first, second = asyncio.run(asyncio.wait_for(run_concurrently(), 10))
    with database.connect() as connection:
        count = connection.execute("SELECT COUNT(*) FROM app_sessions").fetchone()[0]
        assert connection.execute("SELECT COUNT(*) FROM users").fetchone()[0] == 1
        assert connection.execute(
            "SELECT consumed_at_ms FROM auth_handoffs WHERE attempt_id = ?", (attempt_id,)
        ).fetchone()[0] == clock()

    assert sorted((first.status_code, second.status_code)) == [200, 410]
    assert count == 1
    success, rejected = sorted((first, second), key=lambda response: response.status_code)
    assert rejected.json() == ATTEMPT_ERROR
    headers = {"Authorization": "Bearer " + success.json()["access_token"]}
    identity = request(app, "GET", ME, headers=headers)
    assert identity.status_code == 200
    assert identity.json()["identity_source"] == "mock"
    replay = exchange(app, attempt_id, verifier)
    assert replay.status_code == 410
    assert replay.json() == ATTEMPT_ERROR
    assert len(_auth_rows(database)["app_sessions"]) == 1


def test_concurrent_mock_authorization_creates_one_handoff(auth_environment, monkeypatch) -> None:
    app, database, clock = auth_environment
    attempt_id, _, _, login = start_login(app)

    async def authorize_concurrently() -> list[httpx.Response]:
        arrivals = 0
        arrival_lock = asyncio.Lock()
        both_arrived = asyncio.Event()

        async def synchronized_app(scope, receive, send) -> None:
            nonlocal arrivals
            if (
                scope["type"] == "http"
                and scope["path"] == "/api/v1/auth/mock/authorize"
            ):
                async with arrival_lock:
                    arrivals += 1
                    if arrivals == 2:
                        both_arrived.set()
                await both_arrived.wait()
            await app(scope, receive, send)

        transport = httpx.ASGITransport(
            app=synchronized_app, raise_app_exceptions=False
        )
        async with httpx.AsyncClient(
            transport=transport,
            base_url="https://testserver",
            follow_redirects=False,
        ) as client:
            return await asyncio.wait_for(
                asyncio.gather(
                    client.post(login["authorization_url"], **selection(login["authorization_url"])),
                    client.post(login["authorization_url"], **selection(login["authorization_url"])),
                ),
                timeout=5,
            )

    with _competing_auth_writers(monkeypatch):
        responses = asyncio.run(authorize_concurrently())
    successful = next(response for response in responses if response.status_code == 302)
    rejected = next(response for response in responses if response.status_code == 410)

    with database.connect() as connection:
        attempt = connection.execute(
            "SELECT completed_at_ms FROM login_attempts WHERE attempt_id = ?",
            (attempt_id,),
        ).fetchone()
        handoffs = connection.execute(
            "SELECT attempt_id, created_at_ms, expires_at_ms, consumed_at_ms "
            "FROM auth_handoffs"
        ).fetchall()

    assert sorted(response.status_code for response in responses) == [302, 410]
    assert rejected.json() == ATTEMPT_ERROR
    assert successful.headers["location"] == (
        f"platinumtracker://auth/callback?attempt_id={attempt_id}"
    )
    assert attempt["completed_at_ms"] == clock()
    assert len(handoffs) == 1
    assert handoffs[0]["attempt_id"] == attempt_id
    assert handoffs[0]["created_at_ms"] == clock()
    assert handoffs[0]["expires_at_ms"] - handoffs[0]["created_at_ms"] == HANDOFF_TTL_MS
    assert handoffs[0]["consumed_at_ms"] is None
    rows = _auth_rows(database)
    assert not rows["users"] and not rows["app_sessions"]


@pytest.mark.parametrize("at_timeout", [False, True], ids=["idle", "interval_elapsed"])
def test_cleanup_shutdown_prevents_dispatch(auth_environment, monkeypatch, at_timeout):
    app, _, _ = auth_environment
    assert main_module.AUTH_CLEANUP_INTERVAL_SECONDS == 60
    assert main_module.AUTH_CLEANUP_SHUTDOWN_WARNING_SECONDS == 30
    original_wait = main_module._wait_for_cleanup_interval
    original_cleanup = main_module.AuthService.cleanup_expired_records
    calls = []

    def record_cleanup(service):
        calls.append(threading.current_thread())
        original_cleanup(service)

    async def exercise():
        ready = asyncio.Event()

        async def watch_interval(stop):
            if at_timeout:
                # The interval elapsed, but the worker has not dispatched yet.
                await original_wait(stop)
                assert not stop.is_set()
                ready.set()
                await stop.wait()
            else:
                ready.set()
                await original_wait(stop)
            assert stop.is_set()

        if at_timeout:
            monkeypatch.setattr(main_module, "AUTH_CLEANUP_INTERVAL_SECONDS", 0)
        monkeypatch.setattr(main_module, "_wait_for_cleanup_interval", watch_interval)
        monkeypatch.setattr(main_module.AuthService, "cleanup_expired_records", record_cleanup)
        async with app.router.lifespan_context(app):
            await asyncio.wait_for(ready.wait(), 2)
            worker, = cleanup_workers()
            assert not worker.done()
        assert worker.done() and not worker.cancelled()
        assert not cleanup_workers()
        assert calls == [threading.main_thread()]  # startup only

    asyncio.run(asyncio.wait_for(exercise(), 5))


def assert_cleanup_error(record, category):
    template = "event=auth_cleanup_failed operation=periodic_cleanup category=%s"
    assert record.name == main_module.logger.name
    assert record.levelno == logging.ERROR
    assert record.exc_info is None
    assert record.exc_text is None
    assert record.stack_info is None
    assert record.msg == template
    assert record.args == (category,)
    assert record.getMessage() == template % category
    # Allow normal framework fields plus the standard Formatter's cached values.
    standard = vars(logging.makeLogRecord({})).keys() | {"message", "asctime"}
    assert not (vars(record).keys() - standard)
    assert not any(isinstance(value, BaseException) for value in vars(record).values())


@pytest.mark.parametrize(("error_type", "category"), [
    (sqlite3.OperationalError, "database_operational_error"),
    (sqlite3.IntegrityError, "database_integrity_error"),
    (sqlite3.ProgrammingError, "database_error"),
    (None, "unexpected_error"),
])
def test_periodic_cleanup_log_privacy(auth_environment, monkeypatch, caplog, error_type, category):
    app, _, _ = auth_environment
    conversions = []

    class SyntheticPrivateClassMarker(Exception):
        def __str__(self):
            conversions.append("str")
            return super().__str__()

        def __repr__(self):
            conversions.append("repr")
            return super().__repr__()

    markers = (
        "fake-session-token", "fake-token-hash", "fake-raw-state", "fake-state-hash",
        "fake-pkce-verifier", "fake-pkce-challenge", "fake-handoff", "fake-user-id",
        "/synthetic/private/path", "SELECT fake_column FROM fake_table",
        "fake-database-content", "fake-exception-detail",
    )
    failure = error_type or SyntheticPrivateClassMarker
    original = AuthRepository._purge_expired
    attempts = []

    def fail_periodic(connection, now_ms):
        original(connection, now_ms)
        if threading.current_thread() is not threading.main_thread():
            attempts.append(now_ms)
            raise failure(" ".join(markers))

    async def exercise():
        finished = asyncio.Event()
        counts = []

        async def next_interval(stop):
            if attempts:
                counts.append(len(caplog.records))
            if len(attempts) >= 2:
                finished.set()
                await stop.wait()

        monkeypatch.setattr(AuthRepository, "_purge_expired", staticmethod(fail_periodic))
        monkeypatch.setattr(main_module, "_wait_for_cleanup_interval", next_interval)
        async with app.router.lifespan_context(app):
            await asyncio.wait_for(finished.wait(), 5)
        assert not cleanup_workers()
        assert len(attempts) == 2
        assert counts == [1, 2]

    asyncio.run(asyncio.wait_for(exercise(), 8))
    records = caplog.records
    assert len(records) == 2
    # Check for source data without printing exception contents on failure.
    if any(record.exc_info is not None for record in records):
        pytest.fail("Periodic cleanup retained exception information")
    for record in records:
        assert_cleanup_error(record, category)
        for marker in (*markers, SyntheticPrivateClassMarker.__name__):
            assert marker not in caplog.text
            assert marker not in logging.Formatter().format(record)
            assert all(marker not in field for field in vars(record).values()
                       if isinstance(field, str))
    assert not conversions


def test_cleanup_worker_recovers_after_failure(auth_environment, monkeypatch, caplog):
    app, database, clock = auth_environment
    complete_login(app)
    original_wait = main_module._wait_for_cleanup_interval
    original_purge = AuthRepository._purge_expired
    attempts = []
    connections = []
    closed = []
    original_cleanup = main_module.AuthService.cleanup_expired_records

    def verify_closure(service):
        try:
            original_cleanup(service)
        finally:
            if threading.current_thread() is not threading.main_thread():
                with pytest.raises(sqlite3.ProgrammingError, match="closed"):
                    connections[-1].execute("SELECT 1")
                closed.append(True)

    def fail_once(connection, now_ms):
        original_purge(connection, now_ms)
        if threading.current_thread() is not threading.main_thread():
            connections.append(connection)
            attempts.append(now_ms)
            if len(attempts) == 1:
                connection.execute("DELETE FROM nonexistent_cleanup_table")

    async def exercise():
        retried = asyncio.Event()

        async def controlled_interval(stop):
            if attempts:
                with database.connect() as db:
                    count = db.execute("SELECT COUNT(*) FROM auth_handoffs").fetchone()[0]
                if len(attempts) == 1:
                    assert count == 1  # rollback before the next interval
                else:
                    assert count == 0  # second cleanup committed
                    retried.set()
                    await stop.wait()
                    return
            await original_wait(stop)

        monkeypatch.setattr(main_module, "AUTH_CLEANUP_INTERVAL_SECONDS", 0)
        monkeypatch.setattr(main_module, "_wait_for_cleanup_interval", controlled_interval)
        monkeypatch.setattr(AuthRepository, "_purge_expired", staticmethod(fail_once))
        monkeypatch.setattr(main_module.AuthService, "cleanup_expired_records", verify_closure)
        async with app.router.lifespan_context(app):
            clock.advance(HANDOFF_TTL_MS)
            await asyncio.wait_for(retried.wait(), 5)
        assert attempts == [clock(), clock()]
        assert closed == [True, True]
        error, = caplog.records
        assert_cleanup_error(error, "database_operational_error")
        assert not cleanup_workers()

    asyncio.run(asyncio.wait_for(exercise(), 8))


def cleanup_workers():
    return [
        task for task in asyncio.all_tasks()
        if "cleanup_loop" in task.get_coro().__qualname__
    ]


@pytest.mark.parametrize("outcome", ["success", "delayed", "failure", "delayed_failure"])
def test_shutdown_during_threaded_cleanup_is_safe(
    auth_environment, monkeypatch, caplog, outcome
):
    app, database, clock = auth_environment
    delayed = outcome in ("delayed", "delayed_failure")
    failed = outcome in ("failure", "delayed_failure")
    purge_age = LOGIN_ATTEMPT_TTL_MS + 24 * 60 * 60 * 1000
    old_id, _ = complete_login(app)
    clock.advance(1)
    retained_id, _ = complete_login(app)
    monkeypatch.setattr(main_module, "AUTH_CLEANUP_INTERVAL_SECONDS", 0)

    entered = threading.Event()
    release = threading.Event()
    returned = threading.Event()
    closed = threading.Event()
    connections = []
    original_purge = AuthRepository._purge_expired
    original_cleanup = main_module.AuthService.cleanup_expired_records

    def pause_in_transaction(connection, now_ms):
        original_purge(connection, now_ms)
        if threading.current_thread() is threading.main_thread():
            return
        connections.append(connection)
        assert connection.in_transaction
        entered.set()
        if not release.wait(5):
            raise TimeoutError("Test did not release cleanup")
        if failed:
            connection.execute("DELETE FROM nonexistent_cleanup_table")

    def track_cleanup(service):
        try:
            original_cleanup(service)
        finally:
            if threading.current_thread() is not threading.main_thread():
                returned.set()
                # Check on SQLite's owning thread so thread affinity cannot mask closure.
                with pytest.raises(sqlite3.ProgrammingError, match="closed"):
                    connections[-1].execute("SELECT 1")
                closed.set()

    monkeypatch.setattr(AuthRepository, "_purge_expired", staticmethod(pause_in_transaction))
    monkeypatch.setattr(main_module.AuthService, "cleanup_expired_records", track_cleanup)

    def verify_records(rolled_back):
        with database.connect() as db:
            ids = {row[0] for row in db.execute("SELECT attempt_id FROM login_attempts")}
            assert ids == ({old_id, retained_id} if rolled_back else {retained_id})
            assert db.execute("SELECT COUNT(*) FROM auth_handoffs").fetchone()[0] == (
                2 if rolled_back else 0
            )
            assert db.execute("SELECT COUNT(*) FROM schema_migrations").fetchone()[0] == 4
            tables = {row[0] for row in db.execute(
                "SELECT name FROM sqlite_master WHERE type = 'table'"
            )}
            assert {"users", "app_sessions", "login_attempts", "auth_handoffs"} <= tables

    async def exercise():
        loop = asyncio.get_running_loop()
        stopping = asyncio.Event()
        start_shutdown = asyncio.Event()
        timer_handles = []
        schedule = loop.call_later

        def observe_timer(delay, callback, *args, **kwargs):
            handle = schedule(delay, callback, *args, **kwargs)
            if delay == 30:
                timer_handles.append(handle)
                stopping.set()
            return handle

        async def lifespan():
            async with app.router.lifespan_context(app):
                clock.advance(purge_age - 1)
                await start_shutdown.wait()
            assert returned.is_set(), "Lifespan exited before synchronous cleanup returned"
            assert len(connections) == 1
            assert closed.is_set()
            assert not cleanup_workers()

        def warnings():
            return [record for record in caplog.records if record.levelname == "WARNING"]

        with monkeypatch.context() as patch:
            patch.setattr(loop, "call_later", observe_timer)
            task = asyncio.create_task(lifespan())
            task.add_done_callback(lambda _: stopping.set())
            try:
                assert await asyncio.wait_for(asyncio.to_thread(entered.wait, 5), 6)
                worker, = cleanup_workers()
                start_shutdown.set()
                await asyncio.wait_for(stopping.wait(), 2)
                if task.done():
                    await task
                assert not task.done() and not returned.is_set()
                assert not worker.done() and not worker.cancelling()
                assert len(timer_handles) == 1
                assert not warnings()
                if delayed:
                    # Move only the loop's monotonic clock. Drain due timers at each step.
                    monotonic = loop.time
                    deadline = timer_handles[0].when()
                    offset = 0
                    patch.setattr(loop, "time", lambda: monotonic() + offset)
                    for instant in (deadline - 5, deadline, deadline + 90):
                        offset = instant - monotonic()
                        drained = asyncio.Event()
                        loop.call_at(instant, drained.set)
                        await asyncio.wait_for(drained.wait(), 2)
                        if instant < deadline:
                            assert not warnings()
                            continue
                        warning, = warnings()
                        assert warning.getMessage() == "Authentication cleanup still running during shutdown."
                        assert not warning.args and warning.exc_info is None
                        assert warning.exc_text is None and warning.stack_info is None
                        assert not task.done() and not returned.is_set()
            finally:
                start_shutdown.set()
                release.set()
                await asyncio.wait_for(task, 6)

        assert returned.is_set()
        assert len(warnings()) == (1 if delayed else 0)
        errors = [record for record in caplog.records if record.levelname == "ERROR"]
        assert len(errors) == (1 if failed else 0)
        if errors:
            assert_cleanup_error(errors[0], "database_operational_error")
            assert "nonexistent_cleanup_table" not in caplog.text
        if delayed and failed:
            assert caplog.records == [warnings()[0], errors[0]]
        verify_records(failed)

        # A fresh lifespan on the same file must finish startup cleanup independently.
        monkeypatch.setattr(main_module, "AUTH_CLEANUP_INTERVAL_SECONDS", 60)
        restarted = create_app(database, clock)
        async with restarted.router.lifespan_context(restarted):
            new_worker, = cleanup_workers()
            assert new_worker is not worker and worker.done()
            verify_records(False)
        assert new_worker.done() and not cleanup_workers()
        assert len(connections) == 1

    asyncio.run(asyncio.wait_for(exercise(), 150))


def test_me_validates_session_and_invalid_sessions_return_401(auth_environment) -> None:
    app, _, _ = auth_environment
    attempt_id, verifier = complete_login(app)
    token = exchange(app, attempt_id, verifier).json()["access_token"]

    authenticated = request(
        app, "GET", "/api/v1/me", headers={"Authorization": f"Bearer {token}"}
    )
    invalid = request(
        app, "GET", "/api/v1/me", headers={"Authorization": "Bearer invalid"}
    )
    missing = request(app, "GET", "/api/v1/me")

    assert authenticated.status_code == 200
    assert authenticated.json()["identity_source"] == "mock"
    assert authenticated.json()["mock_subject"] == "fixture-user-001"
    assert authenticated.json()["steamid64"] is None
    assert invalid.status_code == missing.status_code == 401
    assert invalid.json()["error"]["code"] == "invalid_session"
    assert missing.json()["error"]["code"] == "invalid_session"


def test_session_expiration_returns_invalid_session(auth_environment) -> None:
    app, _, clock = auth_environment
    attempt_id, verifier = complete_login(app)
    token = exchange(app, attempt_id, verifier).json()["access_token"]
    clock.advance(SESSION_TTL_MS)

    response = request(
        app, "GET", "/api/v1/me", headers={"Authorization": f"Bearer {token}"}
    )

    assert response.status_code == 401
    assert response.json()["error"]["code"] == "invalid_session"


def test_logout_revokes_only_current_session_and_preserves_user(auth_environment) -> None:
    app, database, _ = auth_environment
    first_attempt, first_verifier = complete_login(app)
    first_token = exchange(app, first_attempt, first_verifier).json()["access_token"]
    second_attempt, second_verifier = complete_login(app)
    second_token = exchange(app, second_attempt, second_verifier).json()["access_token"]

    logged_out = request(
        app,
        "POST",
        "/api/v1/auth/logout",
        headers={"Authorization": f"Bearer {first_token}"},
    )
    first_session = request(
        app, "GET", "/api/v1/me", headers={"Authorization": f"Bearer {first_token}"}
    )
    second_session = request(
        app,
        "GET",
        "/api/v1/me",
        headers={"Authorization": f"Bearer {second_token}"},
    )
    with database.connect() as connection:
        users = connection.execute("SELECT COUNT(*) FROM users").fetchone()[0]
        sessions = connection.execute(
            "SELECT COUNT(*) FROM app_sessions WHERE revoked_at_ms IS NULL"
        ).fetchone()[0]

    assert logged_out.status_code == 204
    assert first_session.status_code == 401
    assert second_session.status_code == 200
    assert users == 1
    assert sessions == 1


def test_logout_rejects_invalid_session(auth_environment) -> None:
    app, _, _ = auth_environment

    response = request(
        app,
        "POST",
        "/api/v1/auth/logout",
        headers={"Authorization": "Bearer invalid"},
    )

    assert response.status_code == 401
    assert response.json()["error"]["code"] == "invalid_session"


def test_auth_routes_reject_http_without_fallback(auth_environment) -> None:
    app, _, _ = auth_environment

    response = request(
        app,
        "POST",
        "/api/v1/auth/steam/login",
        json={
            "state": "state",
            "code_challenge": pkce_challenge("a" * 43),
            "redirect_uri": "platinumtracker://auth/callback",
        },
        base_url="http://testserver",
    )

    assert response.status_code == 400
    assert response.json()["error"]["code"] == "https_required"


def test_malformed_request_uses_stable_error_envelope(auth_environment) -> None:
    app, _, _ = auth_environment

    response = request(
        app,
        "POST",
        "/api/v1/auth/steam/login",
        json={"state": "state"},
    )

    assert response.status_code == 422
    assert response.json() == {
        "error": {"code": "invalid_request", "message": "The request is invalid."}
    }


def test_application_startup_runs_migrations(tmp_path) -> None:
    database = Database(tmp_path / "startup.sqlite3")
    app = create_app(database, MutableClock())

    async def start_and_stop() -> set[str]:
        async with app.router.lifespan_context(app):
            with database.connect() as connection:
                return {
                    row["name"]
                    for row in connection.execute(
                        "SELECT name FROM sqlite_master WHERE type = 'table'"
                    )
                }

    tables = asyncio.run(start_and_stop())

    assert {"users", "app_sessions", "login_attempts", "auth_handoffs"} <= tables


def test_foreign_keys_cascade_for_attempt_handoff_and_session(auth_environment) -> None:
    _, database, _ = auth_environment
    user_id = str(uuid.uuid4())
    attempt_id = str(uuid.uuid4())

    with database.connect() as connection:
        assert connection.execute("PRAGMA foreign_keys").fetchone()[0] == 1
        connection.execute(
            """
            INSERT INTO users (
                user_id, identity_source, mock_subject, status, created_at_ms
            ) VALUES (?, 'mock', 'fixture-user-001', 'active', ?)
            """,
            (user_id, FIXED_NOW_MS),
        )
        connection.execute(
            """
            INSERT INTO login_attempts (
                attempt_id, state_hash, code_challenge, redirect_uri,
                created_at_ms, expires_at_ms
            ) VALUES (?, ?, ?, ?, ?, ?)
            """,
            (
                attempt_id,
                hashlib.sha256(b"state").digest(),
                pkce_challenge("a" * 43),
                "platinumtracker://auth/callback",
                FIXED_NOW_MS,
                FIXED_NOW_MS + LOGIN_ATTEMPT_TTL_MS,
            ),
        )
        connection.execute(
            """
            INSERT INTO auth_handoffs (
                attempt_id, created_at_ms, expires_at_ms
            ) VALUES (?, ?, ?)
            """,
            (attempt_id, FIXED_NOW_MS, FIXED_NOW_MS + HANDOFF_TTL_MS),
        )
        connection.execute(
            """
            INSERT INTO app_sessions (
                token_hash, user_id, created_at_ms, expires_at_ms
            ) VALUES (?, ?, ?, ?)
            """,
            (
                hashlib.sha256(b"token").digest(),
                user_id,
                FIXED_NOW_MS,
                FIXED_NOW_MS + SESSION_TTL_MS,
            ),
        )
        connection.execute(
            "DELETE FROM login_attempts WHERE attempt_id = ?", (attempt_id,)
        )
        assert connection.execute("SELECT COUNT(*) FROM auth_handoffs").fetchone()[0] == 0
        connection.execute("DELETE FROM users WHERE user_id = ?", (user_id,))
        assert connection.execute("SELECT COUNT(*) FROM app_sessions").fetchone()[0] == 0


def test_exchange_rolls_back_handoff_consumption_if_session_insert_fails(
    auth_environment,
) -> None:
    app, database, _ = auth_environment
    attempt_id, verifier = complete_login(app)
    with database.connect() as connection:
        connection.execute(
            """
            CREATE TRIGGER reject_session_insert BEFORE INSERT ON app_sessions
            BEGIN
                SELECT RAISE(ABORT, 'test-only session insert failure');
            END
            """
        )

    response = exchange(app, attempt_id, verifier)
    with database.connect() as connection:
        handoff = connection.execute(
            "SELECT consumed_at_ms FROM auth_handoffs WHERE attempt_id = ?",
            (attempt_id,),
        ).fetchone()
        sessions = connection.execute("SELECT COUNT(*) FROM app_sessions").fetchone()[0]
        users = connection.execute("SELECT COUNT(*) FROM users").fetchone()[0]

    assert response.status_code == 500
    assert handoff["consumed_at_ms"] is None
    assert sessions == 0
    assert users == 0


def contend(monkeypatch, database, clock, operation, *, skip=1, read=False):
    """Block the selected statement, advancing time only after real SQLITE_BUSY."""
    connect = sqlite3.connect
    blocked = threading.Event()
    resume = threading.Event()

    class ContendedConnection(sqlite3.Connection):
        def execute(self, sql, parameters=()):
            nonlocal skip
            target = "FROM app_sessions" in sql if read else sql == "BEGIN IMMEDIATE"
            if target:
                # Login, authorization and exchange first take a separate cleanup lock.
                skip -= 1
                if skip == -1:
                    with closing(connect(database.path)) as writer:
                        writer.execute("BEGIN EXCLUSIVE" if read else "BEGIN IMMEDIATE")
                        super().execute("PRAGMA busy_timeout = 0")
                        with pytest.raises(sqlite3.OperationalError, match="database is locked"):
                            super().execute(sql, parameters)
                        blocked.set()
                        if not resume.wait(5):
                            raise TimeoutError("Clock was not advanced")
                    # The blocker is closed. Retry the same statement and parameters.
            return super().execute(sql, parameters)

    with monkeypatch.context() as patch, ThreadPoolExecutor(max_workers=1) as pool:
        patch.setattr(
            sqlite3, "connect", lambda path: connect(path, factory=ContendedConnection)
        )
        future = pool.submit(operation)
        try:
            assert blocked.wait(5), "Expected SQLite lock contention"
            clock.advance(1)
        finally:
            resume.set()
        return future.result(timeout=10)


@pytest.mark.parametrize("stage", ["authorize", "exchange_attempt", "exchange_handoff"])
def test_contention_expiry_rejects_attempt_or_handoff(auth_environment, monkeypatch, stage):
    app, database, clock = auth_environment
    attempt_id, verifier, _, login = start_login(app)
    if stage != "exchange_handoff":
        clock.advance(LOGIN_ATTEMPT_TTL_MS - 1)

    def authorize():
        return choose(app, login["authorization_url"])

    if stage == "authorize":
        operation = authorize
    else:
        assert authorize().status_code == 302
        if stage == "exchange_handoff":
            clock.advance(HANDOFF_TTL_MS - 1)

        def operation():
            return exchange(app, attempt_id, verifier)

    response = contend(monkeypatch, database, clock, operation)
    assert response.status_code == 410
    assert response.json() == ATTEMPT_ERROR
    with database.connect() as db:
        attempt = db.execute(
            "SELECT completed_at_ms, expires_at_ms FROM login_attempts"
        ).fetchone()
        handoff = db.execute(
            "SELECT consumed_at_ms, expires_at_ms FROM auth_handoffs"
        ).fetchone()
        assert db.execute("SELECT COUNT(*) FROM users").fetchone()[0] == 0
        assert db.execute("SELECT COUNT(*) FROM app_sessions").fetchone()[0] == 0
    assert attempt is not None
    if stage == "authorize":
        assert attempt["completed_at_ms"] is None
        assert handoff is None
    elif stage == "exchange_attempt":
        assert attempt["expires_at_ms"] == clock() < handoff["expires_at_ms"]
        assert handoff["consumed_at_ms"] is None
    else:
        assert handoff["expires_at_ms"] == clock() < attempt["expires_at_ms"]
        assert handoff["consumed_at_ms"] is None


@pytest.mark.parametrize("read", [True, False], ids=["me", "logout"])
def test_contention_expired_session(auth_environment, monkeypatch, read):
    app, database, clock = auth_environment
    token = exchange(app, *complete_login(app)).json()["access_token"]
    clock.advance(SESSION_TTL_MS - 1)
    method, url = ("GET", "/api/v1/me") if read else ("POST", "/api/v1/auth/logout")

    def operation():
        return request(app, method, url, headers={"Authorization": f"Bearer {token}"})

    response = contend(monkeypatch, database, clock, operation, skip=0, read=read)
    assert response.status_code == 401
    assert response.json()["error"]["code"] == "invalid_session"
    with database.connect() as db:
        session = db.execute("SELECT expires_at_ms, revoked_at_ms FROM app_sessions").fetchone()
        assert tuple(session) == (clock(), None)
        assert db.execute("SELECT COUNT(*) FROM users").fetchone()[0] == 1


def test_contention_valid_flow_uses_protected_creation_times(auth_environment, monkeypatch):
    app, database, clock = auth_environment
    attempt_id, verifier, _, login = contend(
        monkeypatch, database, clock, lambda: start_login(app)
    )
    created = clock()
    response = contend(
        monkeypatch, database, clock, lambda: choose(app, login["authorization_url"])
    )
    assert response.status_code == 302
    authorized = clock()
    result = contend(monkeypatch, database, clock, lambda: exchange(app, attempt_id, verifier))
    assert result.status_code == 200
    issued = clock()
    with database.connect() as db:
        assert tuple(db.execute(
            "SELECT created_at_ms, expires_at_ms, completed_at_ms FROM login_attempts"
        ).fetchone()) == (created, created + LOGIN_ATTEMPT_TTL_MS, authorized)
        assert tuple(db.execute(
            "SELECT created_at_ms, expires_at_ms, consumed_at_ms FROM auth_handoffs"
        ).fetchone()) == (authorized, authorized + HANDOFF_TTL_MS, issued)
        assert tuple(db.execute(
            "SELECT created_at_ms, expires_at_ms FROM app_sessions"
        ).fetchone()) == (issued, issued + SESSION_TTL_MS)
        assert tuple(db.execute(
            "SELECT created_at_ms, last_login_at_ms FROM users"
        ).fetchone()) == (issued, issued)


def test_contention_cleanup_uses_time_after_lock(auth_environment, monkeypatch):
    app, database, clock = auth_environment
    _, _, _, login = start_login(app)
    clock.advance(LOGIN_ATTEMPT_TTL_MS + 24 * 60 * 60 * 1000 - 1)
    response = contend(
        monkeypatch, database, clock,
        lambda: request(app, "GET", login["authorization_url"]),
        skip=0,
    )
    assert response.status_code == 410
    assert response.json() == ATTEMPT_ERROR
    with database.connect() as db:
        assert db.execute("SELECT COUNT(*) FROM login_attempts").fetchone()[0] == 0


def submit_login(app, state, verifier="a" * 43):
    return request(
        app, "POST", "/api/v1/auth/steam/login",
        json={
            "state": state,
            "code_challenge": pkce_challenge(verifier),
            "redirect_uri": "platinumtracker://auth/callback",
        },
    )


def assert_duplicate_response(response):
    assert response.status_code == 422
    assert response.json() == {
        "error": {"code": "invalid_request", "message": "The request is invalid."}
    }
    assert "location" not in response.headers


def login_records(database, state):
    with database.connect() as db:
        attempts = db.execute("SELECT * FROM login_attempts").fetchall()
        assert len(attempts) == 1
        assert attempts[0]["state_hash"] == hashlib.sha256(state.encode()).digest()
        assert db.execute("SELECT COUNT(*) FROM users").fetchone()[0] == 0
        assert db.execute("SELECT COUNT(*) FROM app_sessions").fetchone()[0] == 0
        handoffs = db.execute("SELECT * FROM auth_handoffs").fetchall()
    return dict(attempts[0]), [dict(row) for row in handoffs]


@pytest.mark.parametrize("stage", ["active", "completed", "retained", "different_challenge"])
def test_duplicate_state_preserves_original(auth_environment, stage):
    app, database, clock = auth_environment
    attempt_id, verifier, state, login = start_login(app)
    if stage == "completed":
        assert choose(app, login["authorization_url"]).status_code == 302
    before = login_records(database, state)
    assert before[0]["attempt_id"] == attempt_id
    assert before[0]["code_challenge"] == pkce_challenge(verifier)
    assert len(before[1]) == (1 if stage == "completed" else 0)
    clock.advance(LOGIN_ATTEMPT_TTL_MS if stage == "retained" else 1)
    second_verifier = "b" * 43 if stage == "different_challenge" else verifier
    assert_duplicate_response(submit_login(app, state, second_verifier))
    assert login_records(database, state) == before
    if stage == "completed":
        assert exchange(app, attempt_id, verifier).status_code == 200


def test_duplicate_state_available_after_purge(auth_environment):
    app, database, clock = auth_environment
    old_id, verifier, state, login = start_login(app)
    assert choose(app, login["authorization_url"]).status_code == 302
    original, issued = login_records(database, state)
    assert original["attempt_id"] == issued[0]["attempt_id"] == old_id
    clock.advance(LOGIN_ATTEMPT_TTL_MS + 24 * 60 * 60 * 1000)
    # Exercise opportunistic cleanup before reusing the state.
    rejected = request(app, "GET", login["authorization_url"])
    assert rejected.status_code == 410
    assert rejected.json() == ATTEMPT_ERROR
    with database.connect() as db:
        assert db.execute("SELECT COUNT(*) FROM login_attempts").fetchone()[0] == 0
        assert db.execute("SELECT COUNT(*) FROM auth_handoffs").fetchone()[0] == 0
    purged = exchange(app, old_id, verifier)
    assert purged.status_code == 410
    assert purged.json() == ATTEMPT_ERROR
    assert_empty_auth(database)
    new_id, _, _, _ = start_login(app, state=state)
    attempt, handoffs = login_records(database, state)
    assert attempt["attempt_id"] == new_id != old_id
    assert attempt["created_at_ms"] == clock()
    assert attempt["expires_at_ms"] == clock() + LOGIN_ATTEMPT_TTL_MS
    assert attempt["completed_at_ms"] is None
    assert not handoffs


def test_duplicate_state_concurrent_writers(auth_environment, monkeypatch):
    app, database, _ = auth_environment
    state = str(uuid.uuid4())
    connect = sqlite3.connect
    purge = AuthRepository.purge_expired_records
    writers = threading.Barrier(2, timeout=5)
    first_locked = threading.Event()
    contended = threading.Event()
    worker = threading.local()

    def synchronize_after_cleanup(repository, clock):
        purge(repository, clock)
        worker.position = writers.wait()

    class CompetingConnection(sqlite3.Connection):
        def execute(self, sql, parameters=()):
            position = getattr(worker, "position", None)
            if sql == "BEGIN IMMEDIATE" and position is not None:
                if position == 0:
                    cursor = super().execute(sql, parameters)
                    first_locked.set()
                    assert contended.wait(5)
                    return cursor
                assert first_locked.wait(5)
                super().execute("PRAGMA busy_timeout = 0")
                with pytest.raises(sqlite3.OperationalError, match="database is locked"):
                    super().execute(sql, parameters)
                super().execute("PRAGMA busy_timeout = 5000")
                contended.set()
            return super().execute(sql, parameters)

    with monkeypatch.context() as patch, ThreadPoolExecutor(max_workers=2) as pool:
        patch.setattr(AuthRepository, "purge_expired_records", synchronize_after_cleanup)
        patch.setattr(
            sqlite3, "connect", lambda path: connect(path, factory=CompetingConnection)
        )
        futures = [pool.submit(submit_login, app, state) for _ in range(2)]
        responses = [future.result(timeout=15) for future in futures]

    assert contended.is_set()
    assert sorted(response.status_code for response in responses) == [201, 422]
    created, rejected = sorted(responses, key=lambda response: response.status_code)
    assert_duplicate_response(rejected)
    attempt, handoffs = login_records(database, state)
    assert attempt["attempt_id"] == created.json()["attempt_id"]
    assert attempt["completed_at_ms"] is None
    assert not handoffs


def test_duplicate_state_does_not_mask_unrelated_integrity_failure(auth_environment):
    app, database, _ = auth_environment
    old_id, _, state, _ = start_login(app)
    before = login_records(database, state)
    with database.connect() as db:
        # FAIL leaves the insert pending until the repository transaction rolls back.
        db.execute("""
            CREATE TRIGGER reject_login AFTER INSERT ON login_attempts
            BEGIN
                SELECT RAISE(FAIL, 'test-only unrelated login failure');
            END
        """)
    response = submit_login(app, str(uuid.uuid4()))
    assert response.status_code == 500
    assert "test-only unrelated login failure" not in response.text
    assert before[0]["attempt_id"] == old_id
    assert login_records(database, state) == before


LOCAL_ORIGIN = "https://10.0.2.2:8000"
LOCAL_HOSTS = "10.0.2.2,localhost,127.0.0.1"


@pytest.fixture
def local_auth(tmp_path, monkeypatch):
    monkeypatch.setenv("AUTH_BASE_URL", LOCAL_ORIGIN)
    monkeypatch.setenv("ALLOWED_HOSTS", LOCAL_HOSTS)
    database = Database(tmp_path / "local.sqlite3")
    database.migrate()
    return create_app(database, MutableClock()), database


def local_login(app, host, headers=None, scheme="https"):
    return request(
        app, "POST", "/api/v1/auth/steam/login",
        base_url=f"{scheme}://{host}",
        headers=headers,
        json={
            "state": str(uuid.uuid4()),
            "code_challenge": pkce_challenge("a" * 43),
            "redirect_uri": "platinumtracker://auth/callback",
        },
    )


def assert_empty_auth(database):
    with database.connect() as db:
        for table in ("login_attempts", "auth_handoffs", "users", "app_sessions"):
            assert db.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0] == 0


@pytest.mark.parametrize("host", ["10.0.2.2:8000", "localhost:8000", "127.0.0.1:8000"])
def test_trusted_origin_local_hosts(local_auth, host):
    app, database = local_auth
    response = local_login(app, host)
    assert response.status_code == 201
    result = response.json()
    with database.connect() as db:
        attempt = db.execute("SELECT attempt_id FROM login_attempts").fetchone()[0]
    assert result["attempt_id"] == attempt
    assert result["authorization_url"] == (
        f"{LOCAL_ORIGIN}/api/v1/auth/mock/authorize?attempt_id={attempt}"
    )


@pytest.mark.parametrize("path", ["login", "health"])
def test_trusted_origin_rejects_untrusted_host(local_auth, path):
    app, database = local_auth
    headers = {
        "Host": "untrusted.invalid",
        "X-Forwarded-Host": "localhost",
        "Forwarded": "host=localhost;proto=https",
    }
    if path == "login":
        response = local_login(app, "localhost:8000", headers)
    else:
        response = request(app, "GET", "/health", headers=headers, base_url=LOCAL_ORIGIN)
    assert response.status_code == 400
    assert response.text == "Invalid host header"
    assert "location" not in response.headers
    assert_empty_auth(database)


FORWARDED_HEADERS = {
    "X-Forwarded-Host": "untrusted.invalid:9000",
    "Forwarded": "host=untrusted.invalid;proto=http",
    "X-Forwarded-Proto": "http",
}


@pytest.mark.parametrize("headers", [
    *({name: value} for name, value in FORWARDED_HEADERS.items()),
    FORWARDED_HEADERS,
])
def test_trusted_origin_ignores_forwarded_headers(local_auth, headers):
    app, _ = local_auth
    response = local_login(app, "localhost:8000", headers)
    assert response.status_code == 201
    result = response.json()
    assert result["authorization_url"] == (
        f"{LOCAL_ORIGIN}/api/v1/auth/mock/authorize?attempt_id={result['attempt_id']}"
    )


@pytest.mark.parametrize("headers", [
    {}, {"X-Forwarded-Proto": "https"}, {"Forwarded": "proto=https"},
    {"X-Forwarded-Proto": "https", "Forwarded": "proto=https"},
])
def test_trusted_origin_http_stays_rejected(local_auth, headers):
    app, database = local_auth
    response = local_login(app, "localhost:8000", headers, scheme="http")
    assert response.status_code == 400
    assert response.json()["error"]["code"] == "https_required"
    assert_empty_auth(database)


INVALID_ORIGINS = [
    None, "", "http://localhost", "ftp://localhost", "https://", "https:///localhost",
    "https://localhost:", "https://localhost:0", "https://localhost:65536",
    "https://localhost:abc", "https://localhost:80:80", "https://user@localhost",
    "https://user:pass@localhost", "https://localhost?", "https://localhost?x=1",
    "https://localhost#", "https://localhost#part", "https://localhost/auth",
    "https://localhost//", "https://localhost\\other", " https://localhost",
    "https://localhost ", "https://local\nhost", "https://localhost\t",
    "https://localhost\x1f", "https://localhost%2fother", "https://-localhost",
    "https://unlisted.invalid",
]
INVALID_HOSTS = [
    None, "", ",localhost", "localhost,", "localhost,,example.org", "localhost, ",
    "localhost,*", "localhost,*.example.org", "localhost,https://example.org",
    "localhost,localhost:8000", "localhost,user@example.org", "localhost,host/path",
    "localhost,host?x", "localhost,host#part", "localhost,host..name",
    "localhost,host-", "localhost,127.1", "localhost,127.0.0.256",
    "localhost,0177.0.0.1", "localhost,0x7f000001", "localhost,local\thost",
    "localhost," + "a" * 64, "127.0.0.1",
]


@pytest.mark.parametrize(("setting", "value"), [
    *(("AUTH_BASE_URL", value) for value in INVALID_ORIGINS),
    *(("ALLOWED_HOSTS", value) for value in INVALID_HOSTS),
])
def test_invalid_auth_config_fails_before_database(tmp_path, monkeypatch, setting, value):
    path = tmp_path / "must-not-exist.sqlite3"
    monkeypatch.setenv("PLATINUM_TRACKER_DB_PATH", str(path))
    monkeypatch.setenv("AUTH_BASE_URL", "https://localhost")
    monkeypatch.setenv("ALLOWED_HOSTS", LOCAL_HOSTS)
    if value is None:
        monkeypatch.delenv(setting)
    else:
        monkeypatch.setenv(setting, value)
    with pytest.raises(ValueError):
        create_app()
    assert not path.exists()


@pytest.mark.parametrize("suffix", ["", "/"])
def test_configured_origin_full_flow(tmp_path, monkeypatch, suffix):
    monkeypatch.setenv("AUTH_BASE_URL", LOCAL_ORIGIN + suffix)
    monkeypatch.setenv("ALLOWED_HOSTS", LOCAL_HOSTS)
    database = Database(tmp_path / "flow.sqlite3")
    database.migrate()
    app = create_app(database, MutableClock())
    login = local_login(app, "localhost:8000")
    assert login.status_code == 201
    attempt_id = login.json()["attempt_id"]
    url = login.json()["authorization_url"]
    assert url == f"{LOCAL_ORIGIN}/api/v1/auth/mock/authorize?attempt_id={attempt_id}"
    redirect = choose(app, url)
    assert redirect.status_code == 302
    assert redirect.headers["location"] == f"platinumtracker://auth/callback?attempt_id={attempt_id}"

    def exchange_local(verifier):
        return request(
            app, "POST", "/api/v1/auth/steam/exchange", base_url=LOCAL_ORIGIN,
            json={"attempt_id": attempt_id, "code_verifier": verifier},
        )

    wrong = exchange_local("b" * 43)
    assert wrong.status_code == 400
    assert wrong.json()["error"]["code"] == "invalid_pkce_verifier"
    session = exchange_local("a" * 43)
    assert session.status_code == 200
    headers = {"Authorization": "Bearer " + session.json()["access_token"]}
    me = request(app, "GET", "/api/v1/me", headers=headers, base_url=LOCAL_ORIGIN)
    assert me.status_code == 200
    assert me.json()["identity_source"] == "mock"
    logout = request(app, "POST", "/api/v1/auth/logout", headers=headers, base_url=LOCAL_ORIGIN)
    assert logout.status_code == 204
    revoked = request(app, "GET", "/api/v1/me", headers=headers, base_url=LOCAL_ORIGIN)
    assert revoked.status_code == 401
    assert revoked.json()["error"]["code"] == "invalid_session"


@pytest.mark.parametrize("path", [
    "/health", "/api/v1/games", "/api/v1/games/620",
    "/api/v1/games/620/achievements/catalog",
])
def test_local_host_public_endpoints(local_auth, path):
    app, _ = local_auth
    assert request(app, "GET", path, base_url=LOCAL_ORIGIN).status_code == 200


def test_only_explicit_hosts_are_trusted(tmp_path, monkeypatch):
    monkeypatch.setenv("AUTH_BASE_URL", "https://www.example.org")
    monkeypatch.setenv("ALLOWED_HOSTS", "www.example.org")
    app = create_app(Database(tmp_path / "restricted.sqlite3"))
    for host in ("example.org", "localhost", "127.0.0.1", "10.0.2.2"):
        response = request(app, "GET", "/health", base_url=f"https://{host}")
        assert response.status_code == 400
        assert response.text == "Invalid host header"
        assert "location" not in response.headers


LOGIN = "/api/v1/auth/steam/login"
AUTHORIZE = "/api/v1/auth/mock/authorize"
EXCHANGE = "/api/v1/auth/steam/exchange"
ME = "/api/v1/me"
LOGOUT = "/api/v1/auth/logout"
PROTECTED = {LOGIN: "POST", AUTHORIZE: "GET", EXCHANGE: "POST", ME: "GET", LOGOUT: "POST"}


def test_qa007_included_routes(auth_environment):
    app = auth_environment[0]
    response, observed = _probe(app, "POST", AUTHORIZE, body=b"subject=fixture-user-002")
    _assert_transport_rejected(response, observed)
    assert isinstance(observed["route"], _HttpsAuthRoute)
    for path, method in PROTECTED.items():
        _, observed = _probe(app, method, path)
        route = observed["route"]
        assert isinstance(route, _HttpsAuthRoute)
        assert (route.path, route.methods) == (path, {method})
    for path in ("/health", "/api/v1/games", "/api/v1/games/620",
                 "/api/v1/games/620/achievements/catalog"):
        _, observed = _probe(app, "GET", path)
        assert isinstance(observed["route"], fastapi.routing.APIRoute)
        assert not isinstance(observed["route"], _HttpsAuthRoute)


def _probe(app, method, path, *, scheme="http", headers=None, body=None):
    observed = {"reads": 0}

    async def instrument(scope, receive, send):
        async def counted_receive():
            observed["reads"] += 1
            return await receive()

        await app(scope, counted_receive, send)
        observed["route"] = scope.get("route")

    async def run():
        async with httpx.AsyncClient(
            transport=httpx.ASGITransport(app=instrument), base_url=f"{scheme}://testserver"
        ) as client:
            return await client.request(
                method, path, content=body,
                headers={"Content-Type": "application/json", **(headers or {})},
            )

    return asyncio.run(run()), observed


def _auth_rows(database):
    with database.connect() as conn:
        return {
            table: [tuple(row) for row in conn.execute(f"SELECT * FROM {table} ORDER BY rowid")]
            for table in ("login_attempts", "auth_handoffs", "users", "app_sessions")
        }


@contextmanager
def _guarded_requests(auth_environment, monkeypatch):
    app, database, _ = auth_environment
    before = _auth_rows(database)
    calls = []
    solve = fastapi.routing.solve_dependencies

    async def counted_solve(*args, **kwargs):
        calls.append("dependencies")
        return await solve(*args, **kwargs)

    def forbidden(*args, **kwargs):
        calls.append(True)
        pytest.fail("Rejected request reached authentication processing")

    with monkeypatch.context() as patch:
        patch.setattr(fastapi.routing, "solve_dependencies", counted_solve)
        patch.setattr(database, "connect", forbidden)
        for name in (
            "create_login_attempt", "complete_mock_authorization", "exchange",
            "authenticate", "logout", "cleanup_expired_records",
        ):
            patch.setattr(main_module.AuthService, name, forbidden)
        yield app
    assert not calls
    assert _auth_rows(database) == before


@pytest.fixture
def guarded_requests(auth_environment, monkeypatch):
    with _guarded_requests(auth_environment, monkeypatch) as app:
        yield app


def _assert_transport_rejected(response, observed):
    assert (response.status_code, observed["reads"]) == (400, 0)
    assert response.json() == {
        "error": {"code": "https_required", "message": "HTTPS is required for authentication routes."}
    }
    assert "location" not in response.headers


@pytest.mark.parametrize("path,body", [
    (path, body)
    for path in (LOGIN, EXCHANGE)
    for body in (b"{", None, b"{}", b'{"state":false,"attempt_id":42}', b'{"extra":1}')
] + [
    (LOGIN, b'{"state":"fixture","code_challenge":"bad","redirect_uri":"platinumtracker://auth/callback"}'),
    (EXCHANGE, b'{"attempt_id":"00000000-0000-4000-8000-000000000001","code_verifier":"bad"}'),
    (AUTHORIZE, None), (AUTHORIZE + "?attempt_id=bad", None), (ME, None), (LOGOUT, None),
])
def test_qa007_malformed_http(guarded_requests, path, body):
    method = PROTECTED[path.split("?")[0]]
    _assert_transport_rejected(*_probe(guarded_requests, method, path, body=body))


@pytest.mark.parametrize("path", [ME, LOGOUT])
def test_qa007_invalid_http_credentials(guarded_requests, path):
    _assert_transport_rejected(*_probe(
        guarded_requests, PROTECTED[path], path, headers={"Authorization": "Bearer invalid"}
    ))


@pytest.fixture
def valid_requests(auth_environment):
    app, database, clock = auth_environment
    session = exchange(app, *complete_login(app))
    assert session.status_code == 200
    headers = {"Authorization": "Bearer " + session.json()["access_token"]}
    attempt, verifier = complete_login(app)
    pending = start_login(app)[0]
    with database.connect() as conn:
        conn.execute(
            "INSERT INTO login_attempts VALUES (?,randomblob(32),?,?,0,600000,NULL,0)",
            (str(uuid.uuid4()), pkce_challenge(verifier), "platinumtracker://auth/callback"),
        )
    assert all(_auth_rows(database).values())
    return [
        (LOGIN, json.dumps(dict(state="fresh", code_challenge=pkce_challenge(verifier),
                                redirect_uri="platinumtracker://auth/callback")), {}),
        (AUTHORIZE + "?attempt_id=" + pending, None, {}),
        (EXCHANGE, json.dumps(dict(attempt_id=attempt, code_verifier=verifier)), {}),
        (ME, None, headers), (LOGOUT, None, headers),
    ]


def test_qa007_valid_http(valid_requests, auth_environment, monkeypatch):
    with _guarded_requests(auth_environment, monkeypatch) as app:
        for path, body, headers in valid_requests:
            _assert_transport_rejected(*_probe(
                app, PROTECTED[path.split("?")[0]], path, body=body, headers=headers
            ))


@pytest.mark.parametrize("scheme", ["http", "https"])
def test_qa007_host_first(guarded_requests, scheme):
    for path, method in PROTECTED.items():
        response, observed = _probe(
            guarded_requests, method, path, scheme=scheme, body=b"{",
            headers={"Host": "invalid.example", "X-Forwarded-Host": "testserver"},
        )
        assert (response.status_code, response.text, observed["reads"]) == (400, "Invalid host header", 0)
        assert "location" not in response.headers


@pytest.mark.parametrize("headers", [
    {"X-Forwarded-Proto": "https"}, {"Forwarded": "proto=https"},
    {"X-Forwarded-Host": "invalid.example"},
])
def test_qa007_forwarded(guarded_requests, headers):
    _assert_transport_rejected(*_probe(guarded_requests, "POST", LOGIN, headers=headers, body=b"{"))


@pytest.mark.parametrize("path", [LOGIN, EXCHANGE])
@pytest.mark.parametrize("body", [b"{", b"{}"])
def test_qa007_https_body_control(auth_environment, path, body):
    response, observed = _probe(auth_environment[0], "POST", path, scheme="https", body=body)
    assert observed["reads"] > 0
    assert_duplicate_response(response)


@pytest.mark.parametrize("scheme", ["http", "https"])
def test_qa007_public_and_routing(auth_environment, scheme):
    app = auth_environment[0]
    for path, status in (
        ("/health", 200), ("/api/v1/games", 200), ("/api/v1/games/620", 200),
        ("/api/v1/games/620/achievements/catalog", 200), ("/api/v1/games/bad", 422),
        (LOGIN + "/unknown", 404), (LOGIN, 405),
    ):
        response, _ = _probe(app, "GET", path, scheme=scheme)
        assert response.status_code == status
    redirect, _ = _probe(app, "POST", LOGIN + "/", scheme=scheme)
    assert redirect.status_code == 307
    assert redirect.headers["location"] == f"{scheme}://testserver{LOGIN}"


def test_mock_authorization_rolls_back_when_handoff_insert_fails(auth_environment, monkeypatch):
    app, database, clock = auth_environment
    attempt_id, verifier, state, login = start_login(app)
    original, handoffs = login_records(database, state)
    assert original["completed_at_ms"] is None and not handoffs
    with database.connect() as conn:
        conn.execute("""
            CREATE TRIGGER reject_handoff BEFORE INSERT ON auth_handoffs
            BEGIN
                SELECT observe_completion(completed_at_ms) FROM login_attempts
                WHERE attempt_id = NEW.attempt_id;
                SELECT RAISE(ABORT, 'fixture handoff failure');
            END
        """)

    observed = []
    connect = sqlite3.connect

    def instrument(path):
        conn = connect(path)
        conn.create_function("observe_completion", 1, observed.append)
        return conn

    with monkeypatch.context() as patch:
        patch.setattr(sqlite3, "connect", instrument)
        failed = choose(app, login["authorization_url"])
    assert observed == [clock()]
    assert failed.status_code == 500
    assert "location" not in failed.headers
    assert "fixture handoff failure" not in failed.text
    assert login_records(database, state) == (original, [])
    with database.connect() as conn:
        conn.execute("BEGIN IMMEDIATE")
        conn.execute("DROP TRIGGER reject_handoff")

    clock.advance(1)
    retry = choose(app, login["authorization_url"])
    assert retry.status_code == 302
    assert retry.headers["location"] == f"platinumtracker://auth/callback?attempt_id={attempt_id}"
    completed, handoffs = login_records(database, state)
    assert completed == {**original, "completed_at_ms": clock()}
    assert handoffs == [{
        "attempt_id": attempt_id, "created_at_ms": clock(),
        "expires_at_ms": clock() + HANDOFF_TTL_MS, "consumed_at_ms": None,
    }]
    assert exchange(app, attempt_id, verifier).status_code == 200
    assert len(_auth_rows(database)["app_sessions"]) == 1


def _reject_login_field(app, database, **field):
    payload = {
        "state": str(uuid.uuid4()),
        "code_challenge": pkce_challenge("a" * 43),
        "redirect_uri": "platinumtracker://auth/callback",
        **field,
    }
    response = request(app, "POST", LOGIN, json=payload)
    assert_duplicate_response(response)  # Shared generic invalid_request envelope.
    assert_empty_auth(database)


@pytest.mark.parametrize("redirect", ["https://example.invalid/callback", "not a URI"])
def test_https_login_rejects_unapproved_redirect_uri(auth_environment, redirect):
    app, database, _ = auth_environment
    _reject_login_field(app, database, redirect_uri=redirect)


@pytest.mark.parametrize("challenge", ["A" * 42, "A" * 44, "A" * 42 + "+"])
def test_https_login_rejects_malformed_pkce_challenge(auth_environment, challenge):
    app, database, _ = auth_environment
    _reject_login_field(app, database, code_challenge=challenge)


@pytest.mark.parametrize("invalid", ["A" * 129, "A" * 42 + "+"])
def test_https_exchange_rejects_malformed_pkce_verifier_shape(auth_environment, monkeypatch, invalid):
    app, database, _ = auth_environment
    attempt_id, verifier = complete_login(app)
    before = _auth_rows(database)
    assert before["auth_handoffs"][0][-1] is None
    assert not before["users"] and not before["app_sessions"]
    comparisons = []

    def observe(stored, calculated):
        result = hmac.compare_digest(stored, calculated)
        comparisons.append(result)
        return result

    monkeypatch.setattr(auth_repository, "hmac", SimpleNamespace(compare_digest=observe))
    assert_duplicate_response(exchange(app, attempt_id, invalid))
    assert not comparisons
    assert _auth_rows(database) == before
    assert exchange(app, attempt_id, verifier).status_code == 200
    assert comparisons == [True]
    assert len(_auth_rows(database)["app_sessions"]) == 1


def test_startup_cleanup_preserves_valid_and_retained_auth_records(auth_environment):
    seed_app, database, clock = auth_environment
    pending = start_login(seed_app)[0]
    live = complete_login(seed_app)[0]
    consumed, verifier = complete_login(seed_app)
    assert exchange(seed_app, consumed, verifier).status_code == 200
    now = clock()
    retention = 24 * 60 * 60 * 1000
    # Seed past boundaries directly so no request can clean them before startup.
    with database.connect() as conn:
        def seed(expiry):
            attempt_id = str(uuid.uuid4())
            created = expiry - LOGIN_ATTEMPT_TTL_MS
            conn.execute(
                "INSERT INTO login_attempts VALUES (?,randomblob(32),?,?,?,?,?,0)",
                (attempt_id, pkce_challenge(verifier), "platinumtracker://auth/callback",
                 created, expiry, created),
            )
            conn.execute(
                "INSERT INTO auth_handoffs VALUES (?,?,?,NULL)",
                (attempt_id, created, created + HANDOFF_TTL_MS),
            )
            return attempt_id

        purge = seed(now - retention)
        retained = seed(now - retention + 1)
        expired = seed(now - 1)
        boundary = seed(now - HANDOFF_TTL_MS + LOGIN_ATTEMPT_TTL_MS)
        conn.execute("INSERT INTO games(app_id, name) VALUES (620, 'Fixture')")

    before = _auth_rows(database)
    assert {row[0] for row in before["auth_handoffs"]} == {
        live, consumed, purge, retained, expired, boundary,
    }
    assert any(row[0] == consumed and row[3] == now for row in before["auth_handoffs"])
    assert len(before["app_sessions"]) == 1
    expected = {
        **before,
        "login_attempts": [row for row in before["login_attempts"] if row[0] != purge],
        "auth_handoffs": [row for row in before["auth_handoffs"] if row[0] == live],
    }
    assert {row[0] for row in expected["login_attempts"]} == {
        pending, live, consumed, retained, expired, boundary,
    }

    async def startup():
        app = create_app(Database(database.path), clock)
        async with app.router.lifespan_context(app):
            # No await or HTTP request between startup and the independent read.
            assert _auth_rows(database) == expected
            with database.connect() as conn:
                conn.execute("BEGIN IMMEDIATE")
                assert not conn.execute("PRAGMA foreign_key_check").fetchall()
                assert conn.execute("SELECT name FROM games WHERE app_id=620").fetchone()[0] == "Fixture"
        assert not cleanup_workers()

    asyncio.run(startup())


def test_authentication_state_and_flows_survive_sequential_restart(tmp_path):
    path = tmp_path / "restart.sqlite3"
    clock = MutableClock()

    def establish(app):
        revoked = exchange(app, *complete_login(app))
        assert revoked.status_code == 200
        revoked_headers = {"Authorization": "Bearer " + revoked.json()["access_token"]}
        assert request(app, "POST", LOGOUT, headers=revoked_headers).status_code == 204
        pending = start_login(app)[0]
        ready = complete_login(app)
        used = complete_login(app)
        valid = exchange(app, *used)
        assert valid.status_code == 200
        headers = {"Authorization": "Bearer " + valid.json()["access_token"]}
        identity = request(app, "GET", ME, headers=headers)
        assert identity.status_code == 200
        return pending, ready, used, headers, revoked_headers, identity.json()

    def resume(app, db, pending, ready, used, headers, revoked_headers, identity):
        me = request(app, "GET", ME, headers=headers)
        assert me.status_code == 200 and me.json() == identity
        rejected = request(app, "GET", ME, headers=revoked_headers)
        assert rejected.status_code == 401
        assert rejected.json() == {
            "error": {"code": "invalid_session", "message": "The session is invalid or has expired."}
        }
        replay = exchange(app, *used)
        assert replay.status_code == 410 and replay.json() == ATTEMPT_ERROR
        assert len(_auth_rows(db)["app_sessions"]) == 2
        callback = choose(app, f"{AUTHORIZE}?attempt_id={pending}")
        assert callback.status_code == 302
        assert callback.headers["location"] == f"platinumtracker://auth/callback?attempt_id={pending}"
        result = exchange(app, *ready)
        assert result.status_code == 200
        new_headers = {"Authorization": "Bearer " + result.json()["access_token"]}
        new_me = request(app, "GET", ME, headers=new_headers)
        assert new_me.status_code == 200 and new_me.json() == identity

    async def restart():
        original = Database(path)
        first = create_app(original, clock)
        async with first.router.lifespan_context(first):
            first_worker, = cleanup_workers()
            state = await asyncio.to_thread(establish, first)
            before = _auth_rows(original)
            assert len(before["users"]) == 1
            assert len(before["app_sessions"]) == 2
            assert sum(row[-1] is not None for row in before["app_sessions"]) == 1
            assert len(before["auth_handoffs"]) == 2
        assert first_worker.done() and not cleanup_workers()

        clock.advance(1000)
        reopened = Database(path)
        second = create_app(reopened, clock)
        async with second.router.lifespan_context(second):
            worker, = cleanup_workers()
            assert worker is not first_worker
            live = [row for row in before["auth_handoffs"] if row[3] is None]
            assert len(live) == 1 and live[0][0] == state[1][0]
            assert _auth_rows(reopened) == {**before, "auth_handoffs": live}
            await asyncio.to_thread(resume, second, reopened, *state)
            after = _auth_rows(reopened)
            assert len(after["users"]) == 1
            assert len(after["app_sessions"]) == 3
            assert after["app_sessions"][:2] == before["app_sessions"]
            assert [row[:6] for row in after["login_attempts"]] == [
                row[:6] for row in before["login_attempts"]
            ]
        assert worker.done() and not cleanup_workers()

    asyncio.run(restart())


def test_deleting_account_rejects_exchange_and_existing_session(auth_environment):
    app, database, clock = auth_environment
    token = exchange(app, *complete_login(app)).json()["access_token"]
    headers = {"Authorization": f"Bearer {token}"}
    assert request(app, "GET", "/api/v1/me", headers=headers).status_code == 200
    attempt_id, verifier = complete_login(app)

    # Leave the session unrevoked to isolate the account-status check.
    with database.connect() as conn:
        updated = conn.execute(
            "UPDATE users SET status = 'deleting', deletion_requested_at_ms = ? "
            "WHERE status = 'active'",
            (clock(),),
        )
        assert updated.rowcount == 1
        conn.execute(
            """
            INSERT INTO pending_account_deletions
                (operation_id, user_id, state, created_at_ms, updated_at_ms, next_attempt_at_ms)
            SELECT ?, user_id, 'retry_wait', ?, ?, ? FROM users
            """,
            (str(uuid.uuid4()), clock(), clock(), clock() + 30000),
        )
        handoff = conn.execute(
            "SELECT consumed_at_ms FROM auth_handoffs WHERE attempt_id = ?", (attempt_id,)
        ).fetchone()
        assert handoff["consumed_at_ms"] is None

    before = _auth_rows(database)
    assert len(before["app_sessions"]) == 1
    rejected = exchange(app, attempt_id, verifier)
    assert rejected.status_code == 410
    assert rejected.json() == ATTEMPT_ERROR
    assert _auth_rows(database) == before

    denied = request(app, "GET", "/api/v1/me", headers=headers)
    assert denied.status_code == 401
    assert denied.json()["error"]["code"] == "invalid_session"
    assert _auth_rows(database) == before


@pytest.mark.parametrize(
    "authorization", [None, "Bearer", "Basic {token}"], ids=["missing", "malformed", "non-bearer"]
)
def test_https_logout_rejects_invalid_credentials_without_revocation(
    auth_environment, authorization
):
    app, database, _ = auth_environment
    tokens = [exchange(app, *complete_login(app)).json()["access_token"] for _ in range(2)]
    before = _auth_rows(database)
    assert len(before["app_sessions"]) == 2
    headers = {} if authorization is None else {
        "Authorization": authorization.format(token=tokens[0])
    }
    response = request(app, "POST", "/api/v1/auth/logout", headers=headers)
    assert response.status_code == 401
    assert response.json() == {
        "error": {"code": "invalid_session", "message": "The session is invalid or has expired."}
    }
    assert _auth_rows(database) == before
    for token in tokens:
        valid = request(app, "GET", "/api/v1/me", headers={"Authorization": f"Bearer {token}"})
        assert valid.status_code == 200


@pytest.mark.parametrize(
    "host",
    ["caf\u00e9.example", ".".join(["a" * 63] * 3 + ["b" * 62])],
    ids=["non-ascii", "254-characters"],
)
def test_invalid_allowed_host_rejected_before_database_construction(monkeypatch, host):
    monkeypatch.setenv("ALLOWED_HOSTS", f"testserver,{host}")
    monkeypatch.setattr(main_module, "Database", lambda: pytest.fail("Database initialized"))
    with pytest.raises(ValueError, match="^Invalid authentication hostname$"):
        create_app()


def test_service_rejects_unauthorized_redirect_without_writes(auth_environment):
    from app.services.auth import AuthService

    app, database, clock = auth_environment
    complete_login(app)
    before = _auth_rows(database)
    service = AuthService(database, clock)
    with pytest.raises(ValueError, match=r"^Unsupported authentication redirect URI\.$"):
        service.create_login_attempt(
            state=f"state-{uuid.uuid4()}",
            code_challenge=pkce_challenge("a" * 43),
            redirect_uri="platinumtracker://auth/callback/extra",
        )
    assert _auth_rows(database) == before


@pytest.mark.parametrize("status", ["active", "deleting"])
def test_account_state_mismatch_refuses_authentication(auth_environment, status):
    app, database, clock = auth_environment
    token = exchange(app, *complete_login(app)).json()["access_token"]
    headers = {"Authorization": f"Bearer {token}"}
    handoff = complete_login(app)
    authorization = start_login(app)[3]["authorization_url"]
    with database.connect() as conn:
        if status == "active":
            conn.execute(
                """
                INSERT INTO pending_account_deletions
                    (operation_id, user_id, state, created_at_ms, updated_at_ms, next_attempt_at_ms)
                SELECT ?, user_id, 'retry_wait', ?, ?, ? FROM users
                """,
                (str(uuid.uuid4()), clock(), clock(), clock()),
            )
        else:
            conn.execute(
                "UPDATE users SET status='deleting', deletion_requested_at_ms=?", (clock(),)
            )
        pending = conn.execute("SELECT * FROM pending_account_deletions").fetchall()

    before = _auth_rows(database)
    for result in (
        request(app, "GET", "/api/v1/me", headers=headers),
        request(app, "POST", "/api/v1/auth/logout", headers=headers),
        choose(app, authorization),
        exchange(app, *handoff),
    ):
        assert result.status_code == 500
        assert result.text == "Internal Server Error"
    assert _auth_rows(database) == before
    with database.connect() as conn:
        assert conn.execute("SELECT * FROM pending_account_deletions").fetchall() == pending
    clock.advance(SESSION_TTL_MS)
    assert request(app, "GET", "/api/v1/me", headers=headers).status_code == 401


def test_generation_invalidates_attempts_without_releasing_states(auth_environment):
    from app.persistence.deletion_repository import DeletionRepository

    app, db, clock = auth_environment
    token = exchange(app, *complete_login(app)).json()["access_token"]
    old = start_login(app)
    old_handoff = complete_login(app)
    repo = DeletionRepository(db, clock)
    lease = repo.begin(hashlib.sha256(token.encode()).digest())
    assert lease is not None
    during = start_login(app)
    with db.connect() as conn:
        generations = dict(conn.execute("SELECT attempt_id, generation FROM login_attempts"))
    assert generations[old[0]] == generations[old_handoff[0]] == 0
    assert generations[during[0]] == 1
    assert choose(app, during[3]["authorization_url"]).status_code == 410
    repo.finalize(lease)

    restarted = create_app(Database(db.path), clock)
    for attempt in (old, during):
        response = request(restarted, "GET", attempt[3]["authorization_url"])
        assert response.status_code == 410
        assert response.json() == ATTEMPT_ERROR
        assert_duplicate_response(submit_login(restarted, attempt[2]))
    response = exchange(restarted, *old_handoff)
    assert response.status_code == 410
    assert response.json() == ATTEMPT_ERROR
    assert not _auth_rows(db)["users"]
    assert exchange(restarted, *complete_login(restarted)).status_code == 200
    assert _auth_rows(db)["users"][0][0] != lease.user_id
    clock.advance(LOGIN_ATTEMPT_TTL_MS + 24 * 60 * 60 * 1000)
    assert submit_login(restarted, old[2]).status_code == 201


@pytest.mark.parametrize("step", ["authorize", "exchange"])
def test_deletion_between_opportunistic_cleanup_and_auth_write(auth_environment, monkeypatch, step):
    from app.persistence.deletion_repository import DeletionRepository

    app, db, clock = auth_environment
    token = exchange(app, *complete_login(app)).json()["access_token"]
    authorization = start_login(app)[3]["authorization_url"]
    handoff = complete_login(app)
    purge = AuthRepository.purge_expired_records
    paused = threading.Event()
    resume = threading.Event()

    def pause_after_purge(repository, now):
        purge(repository, now)
        paused.set()
        assert resume.wait(5)

    monkeypatch.setattr(AuthRepository, "purge_expired_records", pause_after_purge)
    with ThreadPoolExecutor(1) as pool:
        if step == "authorize":
            worker = pool.submit(choose, app, authorization)
        else:
            worker = pool.submit(exchange, app, *handoff)
        try:
            assert paused.wait(5)
            repo = DeletionRepository(db, clock)
            lease = repo.begin(hashlib.sha256(token.encode()).digest())
            assert lease is not None
            repo.finalize(lease)
            before = _auth_rows(db)
            assert not before["users"] and not before["app_sessions"]
        finally:
            resume.set()
        response = worker.result(timeout=5)
    assert response.status_code == 410
    assert response.json() == ATTEMPT_ERROR
    assert _auth_rows(db) == before
