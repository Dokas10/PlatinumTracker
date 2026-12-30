"""D87–D91. Real authenticated SQLite transactions, synthetic fixtures only."""
import sqlite3
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier

import pytest

from app.auth_errors import InvalidSessionError
from app.catalog import CatalogGame
from app.persistence import database as storage
from app.persistence.database import Database
from app.persistence.library_repository import LibraryRepository
from app.persistence.tracking_repository import TrackingConflict, TrackingRepository
from app.services.deletion import DeletionService
from app.services.synthetic_library import LibraryScenario
from app.services.tracking import TrackingService
from tests.test_library import B, env, get, headers, login, offline, request


def tracker(db, clock):
    return TrackingService(TrackingRepository(LibraryRepository(db, clock)))


@pytest.fixture
def account(env):
    app, db, clock, service = env
    return tracker(db, clock), login(app)


def test_upgrade_preserves_session_and_snapshot(tmp_path, monkeypatch):
    from app.main import create_app
    from tests.test_auth_api import MutableClock

    db, clock = Database(tmp_path / "old.db"), MutableClock()
    old = tmp_path / "old"
    old.mkdir()
    for path in storage.MIGRATIONS_DIR.glob("000[1-5]_*.sql"):
        (old / path.name).write_bytes(path.read_bytes())
    with monkeypatch.context() as patch:
        patch.setattr(storage, "MIGRATIONS_DIR", old)
        db.migrate()
        app = create_app(db, clock)
        token = login(app)
        before = get(app, token).json()
        assert before["items"]
    db.migrate()
    db.migrate()
    assert get(app, token).json() == before
    assert tracker(db, clock).repository.read(token).items == ()


def test_lifecycle_and_order(env, account):
    app, db, clock, _ = env
    service, token = account
    original = get(app, token).json()
    empty = service.repository.read(token)
    first = service.put(token, empty.version, 620)
    clock.advance(1000)
    second = service.put(token, first.version, 1145360)
    paused = service.put(token, second.version, 620, "paused")
    assert service.put(token, paused.version, 620) == paused
    assert service.put(token, paused.version, 620, "paused") == paused
    for ids in [(620, 620), (620,), (620, 413150)]:
        with pytest.raises(TrackingConflict, match="invalid_order"):
            service.reorder(token, paused.version, ids)
    ordered = service.reorder(token, paused.version, (1145360, 620))
    assert ordered.items == paused.items[::-1]
    assert service.reorder(token, ordered.version, (1145360, 620)) == ordered
    resumed = service.put(token, ordered.version, 620, "active")
    assert resumed.items == second.items[::-1]
    assert tracker(Database(db.path), clock).repository.read(token) == resumed
    removed = service.remove(token, resumed.version, 1145360)
    assert removed.items == first.items
    assert service.remove(token, removed.version, 1145360) == removed
    cleared = service.remove(token, removed.version, 620)
    assert not cleared.items and cleared.version != empty.version
    again = service.put(token, cleared.version, 620)
    assert again.items[0].added_at_ms > first.items[0].added_at_ms
    assert again.version != first.version
    assert get(app, token).json() == original


def test_isolation_and_rejection(env, account):
    app, db, clock, _ = env
    service, token = account
    other = login(app, B)
    initial = service.repository.read(token)
    b = service.repository.read(other)
    with pytest.raises(TrackingConflict, match="tracking_version_conflict"):
        service.put(other, initial.version, 620)
    for game in (413150, 9000000):
        with pytest.raises(TrackingConflict, match="ineligible_game"):
            service.put(token, initial.version, game)
    with pytest.raises(TrackingConflict, match="invalid_transition"):
        service.put(token, initial.version, 620, "paused")
    active = service.put(token, initial.version, 620)
    with pytest.raises(TrackingConflict, match="completion_required"):
        service.put(token, active.version, 620, "archived")
    with pytest.raises(TrackingConflict, match="invalid_pause_choice"):
        service.put(token, active.version, 1145360, pause_app_id=620)
    assert service.repository.read(other) == b
    assert service.repository.read(token) == active


def test_loss_and_missing_snapshot(env, account, monkeypatch):
    _, db, _, library = env
    service, token = account
    first = service.put(token, service.repository.read(token).version, 620)
    two = service.put(token, first.version, 1145360)
    with monkeypatch.context() as patch:
        patch.setattr(service.repository.catalog, "get_game", lambda _: None)
        lost = service.repository.read(token)
        assert not lost.items[0].supported and lost.version != two.version
        paused = service.put(token, lost.version, 620, "paused")
        with pytest.raises(TrackingConflict, match="ineligible_game"):
            service.put(token, paused.version, 620, "active")
    library.materialize(token, scenario=LibraryScenario.EMPTY, replace=True)
    retained = service.repository.read(token)
    assert [item.state for item in retained.items] == ["paused", "active"]
    with pytest.raises(TrackingConflict, match="ineligible_game"):
        service.put(token, retained.version, 620, "active")
    with db.connect() as conn:
        conn.execute("DELETE FROM library_snapshots")
    missing = service.repository.read(token)
    assert missing.items == retained.items and missing.version != retained.version
    with pytest.raises(TrackingConflict, match="library_unavailable"):
        service.put(token, missing.version, 620, "active")
    reordered = service.reorder(token, missing.version, (1145360, 620))
    paused = service.put(token, reordered.version, 1145360, "paused")
    assert len(service.remove(token, paused.version, 620).items) == 1


@pytest.fixture
def four(env, account, monkeypatch):
    _, _, _, library = env
    service, token = account
    monkeypatch.setattr(type(service.repository.catalog), "get_game", lambda self, i: CatalogGame(i, "Test"))
    with library.repository.transaction(token, write=True) as (conn, account_id):
        library.repository.replace(conn, account_id.user_id,
                                   ((i, "Test", "supported") for i in range(1, 7)))
    current = service.repository.read(token)
    for game in range(1, 5):
        current = service.put(token, current.version, game)
    return current


def test_fifth_slot_race_and_explicit_exchange(account, four):
    service, token = account
    gate = Barrier(2, timeout=5)

    def compete(game):
        gate.wait()
        try:
            service.put(token, four.version, game)
            return "added"
        except TrackingConflict as exc:
            return str(exc)

    with ThreadPoolExecutor(2) as pool:
        assert sorted(pool.map(compete, [5, 6])) == ["added", "tracking_version_conflict"]
    full = service.repository.read(token)
    assert len(full.items) == 5
    sixth = 11 - full.items[-1].app_id
    with pytest.raises(TrackingConflict, match="active_limit_reached"):
        service.put(token, full.version, sixth)
    for source in (sixth, 999):
        with pytest.raises(TrackingConflict, match="invalid_pause_choice"):
            service.put(token, full.version, sixth, pause_app_id=source)
    swapped = service.put(token, full.version, sixth, pause_app_id=1)
    assert [i.state for i in swapped.items] == ["paused"] + ["active"] * 5
    with pytest.raises(TrackingConflict, match="tracking_version_conflict"):
        service.put(token, full.version, sixth, pause_app_id=1)
    with pytest.raises(TrackingConflict, match="invalid_pause_choice"):
        service.put(token, swapped.version, sixth, pause_app_id=2)
    restored = service.put(token, swapped.version, 1, "active", pause_app_id=sixth)
    assert restored.items[:5] == full.items and restored.items[-1].state == "paused"


def test_rollback_after_source_pause_and_revision(env, account, four):
    _, db, clock, _ = env
    service, token = account
    full = service.put(token, four.version, 5)
    with db.connect() as conn:
        conn.execute("""CREATE TRIGGER reject_target BEFORE INSERT ON tracked_games
                        WHEN NEW.app_id=6 AND EXISTS
                        (SELECT 1 FROM tracked_games WHERE app_id=1 AND state='paused')
                        BEGIN SELECT RAISE(ABORT,'target blocked'); END""")
    with pytest.raises(sqlite3.IntegrityError, match="target blocked"):
        service.put(token, full.version, 6, pause_app_id=1)
    assert tracker(Database(db.path), clock).repository.read(token) == full


def test_retained_games_still_count(env, account, four):
    _, _, _, library = env
    service, token = account
    service.put(token, four.version, 5)
    with library.repository.transaction(token, write=True) as (conn, identity):
        library.repository.replace(conn, identity.user_id, iter([(6, "Test", "supported")]))
    current = service.repository.read(token)
    with pytest.raises(TrackingConflict, match="active_limit_reached"):
        service.put(token, current.version, 6)
    assert service.put(token, current.version, 6, pause_app_id=1).items[0].state == "paused"


def test_deletion_recovery_and_recreation(env, account):
    app, db, clock, _ = env
    service, token = account
    other = login(app, B)
    original = service.put(token, service.repository.read(token).version, 620)
    keep = service.put(other, service.repository.read(other).version, 620)
    with db.connect() as conn:
        conn.execute("""CREATE TRIGGER stop_delete BEFORE DELETE ON tracked_games
                        BEGIN SELECT RAISE(ABORT,'blocked'); END""")
    result = request(app, "DELETE", "/api/v1/account", headers=headers(token))
    assert result.status_code == 503 and result.json()["error"]["code"] == "deletion_incomplete"
    with pytest.raises(InvalidSessionError):
        service.remove(token, original.version, 620)
    with db.connect() as conn:
        assert conn.execute("SELECT count(*) FROM tracked_games").fetchone()[0] == 2
        conn.execute("DROP TRIGGER stop_delete")
    clock.advance(31000)
    DeletionService(Database(db.path), clock).recover()
    assert service.repository.read(other) == keep
    with db.connect() as conn:
        assert conn.execute("SELECT count(*) FROM tracked_games").fetchone()[0] == 1
        assert conn.execute("SELECT count(*) FROM tracking_versions").fetchone()[0] == 1
        assert not conn.execute("PRAGMA foreign_key_check").fetchall()
    assert not service.repository.read(login(app)).items


def test_snapshot_replacement_invalidates_version_even_with_same_members(env, account):
    app, _, _, library = env
    service, token = account
    second_device = login(app)
    initial = service.repository.read(token)
    assert service.repository.read(second_device) == initial
    library.materialize(token, replace=True)
    with pytest.raises(TrackingConflict, match="tracking_version_conflict"):
        service.put(second_device, initial.version, 620)
    current = service.repository.read(second_device)
    assert current.items == initial.items and current.version != initial.version
    added = service.put(second_device, current.version, 620)
    assert service.repository.read(token) == added


def test_database_constraints(env, account):
    _, db, _, _ = env
    service, token = account
    first = service.put(token, service.repository.read(token).version, 620)
    with db.connect() as conn:
        user = conn.execute("SELECT user_id FROM tracked_games").fetchone()[0]
        for values in [(user, 620, "active", 1), (user, 1, "paused", 0),
                       (user, 1, "unknown", 1), (user, 1, "paused", -1),
                       ("orphan", 1, "active", 1)]:
            with pytest.raises(sqlite3.IntegrityError):
                conn.execute("INSERT INTO tracked_games VALUES (?,?,?,?,0)", values)
    assert service.repository.read(token) == first
