"""D79–D85: real mock sessions, disposable SQLite files, no provider."""
import hashlib
import logging
import socket
import sqlite3
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier, Event
from uuid import uuid4

import pytest

from app.auth_errors import InvalidSessionError
from app.main import create_app
from app.persistence import database as storage
from app.persistence.database import Database
from app.persistence.library_repository import LibraryRepository
from app.services.deletion import DeletionService
from app.services.library import LibraryService
from app.services.synthetic_library import LibraryScenario, SyntheticLibraryService
from tests.test_auth_api import MutableClock, choose, exchange, request, start_login

PATH = "/api/v1/library"
A, B = "fixture-user-001", "fixture-user-002"


@pytest.fixture(autouse=True)
def offline(monkeypatch):
    connect = socket.socket.connect

    def deny(*args, **kwargs):
        pytest.fail("Unexpected external request")

    def local_only(sock, address):
        # Windows asyncio creates an internal loopback socket pair.
        if not isinstance(address, tuple) or address[0] not in ("127.0.0.1", "::1"):
            deny()
        return connect(sock, address)

    monkeypatch.setattr(socket, "getaddrinfo", deny)
    monkeypatch.setattr(socket.socket, "connect", local_only)
    monkeypatch.setattr(socket.socket, "connect_ex", deny)


@pytest.fixture
def env(tmp_path):
    db = Database(tmp_path / "library.sqlite")
    db.migrate()
    clock = MutableClock()
    return create_app(db, clock), db, clock, LibraryService(LibraryRepository(db, clock))


def login(app, subject=A):
    attempt, verifier, _, info = start_login(app)
    assert choose(app, info["authorization_url"], subject).status_code == 302
    result = exchange(app, attempt, verifier)
    assert result.status_code == 200
    assert result.json()["steamid64"] is None
    return result.json()["access_token"]


def headers(token):
    return {"Authorization": f"Bearer {token}"}


def get(app, token, query=""):
    return request(app, "GET", PATH + query, headers=headers(token))


def counts(db):
    with db.connect() as conn:
        return tuple(conn.execute(f"SELECT count(*) FROM {table}").fetchone()[0]
                     for table in ("library_snapshots", "library_entries"))


def test_upgrade_never_seeded_then_empty(tmp_path, monkeypatch):
    db = Database(tmp_path / "old.sqlite")
    legacy = tmp_path / "legacy"
    legacy.mkdir()
    for migration in storage.MIGRATIONS_DIR.glob("000[1-4]_*.sql"):
        (legacy / migration.name).write_bytes(migration.read_bytes())
    with monkeypatch.context() as patch:
        patch.setattr(storage, "MIGRATIONS_DIR", legacy)
        db.migrate()
    clock, uid, token = MutableClock(), str(uuid4()), "legacy-token"
    with db.connect() as conn:
        conn.execute("INSERT INTO users VALUES (?,'mock',?,NULL,'active',0,1,NULL)", (uid, A))
        conn.execute("INSERT INTO app_sessions VALUES (?,?,1,?,NULL)",
                     (hashlib.sha256(token.encode()).digest(), uid, clock() + 10000))
    db.migrate()
    app = create_app(db, clock)
    absent = get(app, token)
    assert absent.status_code == 200
    assert absent.json() == dict(data_source="synthetic", data_status=None, items=None,
                                 snapshot_id=None, synced_at=None, snapshot_is_stale=None,
                                 last_refresh=None, next_cursor=None)
    assert counts(db) == (0, 0)
    service = LibraryService(LibraryRepository(db, clock))
    sid = service.materialize(token, scenario=LibraryScenario.EMPTY)
    empty = get(app, token).json()
    assert empty["items"] == [] and empty["snapshot_id"] == sid
    assert empty["data_status"] == "available" and empty["snapshot_is_stale"] is False
    assert empty["last_refresh"]["checked_at"] == empty["synced_at"]
    assert get(app, login(app)).json() == empty
    assert counts(db) == (1, 0)


def test_login_persistence_and_read_only(env, monkeypatch):
    app, db, clock, _ = env
    token = login(app)
    assert counts(db) == (1, 4)
    first = get(app, token)
    assert first.headers["cache-control"] == "no-store"
    body = first.json()
    assert body["data_source"] == "synthetic" and body["last_refresh"]["outcome"] == "success"
    assert [g["app_id"] for g in body["items"]] == [620, 1145360, 9000000, 9000001]
    assert body["items"][0] == dict(app_id=620, name="Portal 2", playtime_minutes=0,
                                    last_played_at=None, artwork_url=None,
                                    support_status="supported", support_label=None)
    assert body["items"][-1]["support_label"] == "Not yet supported"
    assert body["items"][-1]["support_status"] == "unsupported"
    monkeypatch.setattr(SyntheticLibraryService, "for_identity",
                        lambda *_: pytest.fail("Unexpected fixture generation"))
    clock.advance(1000)
    restarted = create_app(Database(db.path), clock)
    assert get(restarted, token).json() == get(restarted, login(restarted)).json() == body
    assert get(app, token, "?limit=100").json() == body
    assert request(app, "GET", PATH, headers=headers(token), base_url="http://testserver").status_code == 400
    assert request(app, "GET", PATH).status_code == 401
    assert request(app, "POST", "/api/v1/auth/logout", headers=headers(token)).status_code == 204
    assert get(app, token, "?limit=0").status_code == 401


def test_stable_paging_and_replacement(env):
    app, db, clock, service = env
    token = login(app)
    sid = service.materialize(token, scenario=LibraryScenario.LARGE, replace=True)
    first = get(app, token).json()
    assert len(first["items"]) == 50 and first["snapshot_id"] == sid
    ids = [g["app_id"] for g in first["items"]]
    app = create_app(Database(db.path), clock)
    page = first
    while page["next_cursor"]:
        query = f"?snapshot_id={sid}&cursor={page['next_cursor']}&limit=100"
        page = get(app, token, query).json()
        assert page["snapshot_id"] == sid and 0 < len(page["items"]) <= 100
        ids.extend(g["app_id"] for g in page["items"])
        assert len(ids) <= 516
    assert ids == [620, 1145360, 9000000, 9000001, *range(9000100, 9000612)]
    latest = service.materialize(token, scenario=LibraryScenario.LARGE, replace=True)
    assert latest != sid and counts(db) == (1, 516)
    conflict = get(app, token, query)
    assert conflict.status_code == 409
    assert conflict.json()["error"]["current_snapshot_id"] == latest
    assert conflict.json()["error"]["code"] == "snapshot_changed"
    assert get(app, token, f"?snapshot_id={latest}").json()["items"] == first["items"]
    assert get(app, token, f"?snapshot_id={latest}&cursor={first['next_cursor']}").status_code == 400


@pytest.mark.parametrize("limit", ["0", "101", "-1", "", "1.5", "1&limit=2", "9"*500])
def test_invalid_limit(env, limit):
    app, *_ = env
    result = get(app, login(app), "?limit=" + limit)
    assert result.status_code == 400 and result.json()["error"]["code"] == "invalid_limit"


def test_no_cross_account_disclosure(env):
    app, db, _, _ = env
    a, b = login(app), login(app, B)
    first, other = (get(app, token, "?limit=1").json() for token in (a, b))
    sid, cursor = first["snapshot_id"], first["next_cursor"]
    own = other["snapshot_id"]
    assert own != sid and counts(db) == (2, 9)
    changed = ("a" if cursor[0] != "a" else "b") + cursor[1:]
    for query in (f"cursor={cursor}", f"snapshot_id={own}&cursor={cursor}",
                  f"snapshot_id={own}&cursor={changed}", f"snapshot_id={own}&cursor=",
                  f"snapshot_id={own}&cursor={other['next_cursor']}&cursor={cursor}"):
        response = get(app, b, "?" + query)
        assert response.status_code == 400 and response.json()["error"]["code"] == "invalid_cursor"
    for foreign in (sid, str(uuid4())):
        result = get(app, b, f"?snapshot_id={foreign}&cursor={cursor}")
        assert result.status_code == 409 and result.json()["error"]["current_snapshot_id"] == own
        assert sid not in result.text and cursor not in result.text
    assert get(app, a, f"?snapshot_id={sid}&cursor={changed}").status_code == 400


@pytest.mark.parametrize("table", ["library_entries", "library_snapshots"])
def test_failed_seed_preserves_session_and_retries_only_on_login(env, table, caplog):
    app, db, clock, _ = env
    with db.connect() as conn:
        conn.execute(f"""CREATE TRIGGER reject_seed AFTER INSERT ON {table}
                       BEGIN SELECT RAISE(ABORT,'private-marker'); END""")
    with caplog.at_level(logging.ERROR):
        token = login(app)
    assert [r.message for r in caplog.records if r.levelno >= logging.ERROR] == [
        "event=library_materialization_failed"]
    assert "private-marker" not in caplog.text and token not in caplog.text
    assert request(app, "GET", "/api/v1/me", headers=headers(token)).status_code == 200
    with db.connect() as conn:
        conn.execute("DROP TRIGGER reject_seed")
    app = create_app(Database(db.path), clock)
    for _ in range(2):
        body = get(app, token).json()
        assert body["last_refresh"]["outcome"] == "failed"
        assert body["last_refresh"]["data_status"] == "unavailable"
        assert body["last_refresh"]["checked_at"]
        assert body["items"] is body["snapshot_id"] is body["data_status"] is None
    assert counts(db) == (0, 0)
    assert get(app, login(app)).json()["items"]
    assert get(app, token).json()["last_refresh"]["outcome"] == "success"


def test_failed_replacement_rolls_back(env):
    app, db, _, service = env
    token = login(app)
    before = get(app, token).json()
    with db.connect() as conn:
        conn.execute("""CREATE TRIGGER refuse BEFORE INSERT ON library_entries
                        WHEN NEW.app_id=9000101 BEGIN SELECT RAISE(ABORT,'stop'); END""")
    with pytest.raises(sqlite3.IntegrityError):
        service.materialize(token, scenario=LibraryScenario.LARGE, replace=True)
    assert get(app, token).json() == before and counts(db) == (1, 4)


def test_reader_during_replacement_observes_only_committed_snapshot(env, monkeypatch):
    app, _, _, service = env
    token = login(app)
    before = get(app, token).json()
    inserted, resume = Event(), Event()
    original = service.repository.replace

    def pause_before_commit(*args):
        result = original(*args)
        inserted.set()
        assert resume.wait(10)
        return result

    monkeypatch.setattr(service.repository, "replace", pause_before_commit)
    with ThreadPoolExecutor(1) as pool:
        job = pool.submit(service.materialize, token, scenario=LibraryScenario.EMPTY, replace=True)
        try:
            assert inserted.wait(10)
            assert get(app, token).json() == before
        finally:
            resume.set()
        current = job.result(timeout=10)
    after = get(app, token).json()
    assert after["snapshot_id"] == current != before["snapshot_id"]
    assert after["items"] == []


def test_deletion_rollback_and_recovery(env):
    app, db, clock, service = env
    token, other = login(app), login(app, B)
    keep = get(app, other).json()
    with db.connect() as conn:
        conn.execute("""CREATE TRIGGER block_cleanup BEFORE DELETE ON library_entries
                        BEGIN SELECT RAISE(ABORT,'stop'); END""")
    result = request(app, "DELETE", "/api/v1/account", headers=headers(token))
    assert result.status_code == 503 and result.json()["error"]["code"] == "deletion_incomplete"
    assert counts(db) == (2, 9) and get(app, token).status_code == 401
    with pytest.raises(InvalidSessionError):
        service.materialize(token, replace=True)
    with db.connect() as conn:
        conn.execute("DROP TRIGGER block_cleanup")
    clock.advance(31000)
    DeletionService(Database(db.path), clock).recover()
    assert counts(db) == (1, 5) and get(app, other).json() == keep
    with db.connect() as conn:
        assert not conn.execute("PRAGMA foreign_key_check").fetchall()
        assert not conn.execute("SELECT 1 FROM pending_account_deletions").fetchall()


def test_concurrent_login_and_late_seed_after_deletion(env, monkeypatch):
    app, db, _, _ = env
    gate = Barrier(2, timeout=10)

    def sign_in():
        gate.wait()
        return login(app)

    with ThreadPoolExecutor(2) as pool:
        jobs = [pool.submit(sign_in) for _ in range(2)]
        a, b = [job.result(timeout=15) for job in jobs]
    old = get(app, a).json()["snapshot_id"]
    assert old == get(app, b).json()["snapshot_id"] and counts(db) == (1, 4)

    entered, resume = Event(), Event()
    original = LibraryService.after_login

    def delayed(self, token):
        entered.set()
        assert resume.wait(10)
        original(self, token)

    with ThreadPoolExecutor(1) as pool:
        with monkeypatch.context() as patch:
            patch.setattr(LibraryService, "after_login", delayed)
            job = pool.submit(login, app)
            assert entered.wait(10)
        try:
            assert request(app, "DELETE", "/api/v1/account", headers=headers(a)).status_code == 204
            assert counts(db) == (0, 0)
            recreated = login(app)
            current = get(app, recreated).json()
            assert current["snapshot_id"] != old
        finally:
            resume.set()
        stale = job.result(timeout=10)
    assert get(app, stale).status_code == 401
    assert get(app, recreated).json() == current and counts(db) == (1, 4)
