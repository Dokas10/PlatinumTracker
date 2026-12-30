"""SQLite migration and catalog constraint tests."""

import sqlite3
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier, Event

import pytest

from app.persistence import database as database_module
from app.persistence.database import Database


def test_migrations_are_idempotent_and_create_catalog_and_auth_schema(tmp_path) -> None:
    database = Database(tmp_path / "test.sqlite3")

    database.migrate()
    database.migrate()

    with database.connect() as connection:
        tables = {
            row["name"]
            for row in connection.execute(
                "SELECT name FROM sqlite_master WHERE type = 'table'"
            )
        }
        versions = connection.execute(
            "SELECT version FROM schema_migrations"
        ).fetchall()

    assert tables == {
        "schema_migrations",
        "games",
        "achievement_definitions",
        "users",
        "app_sessions",
        "login_attempts",
        "auth_handoffs",
        "pending_account_deletions",
        "auth_generation",
        "deletion_worker_health", "auth_domain", "mock_handoff_bindings", "auth_barrier_metrics",
        "library_snapshots", "library_entries", "tracking_versions", "tracked_games",
    }
    assert [row["version"] for row in versions] == [
        "0001_initial",
        "0002_auth_persistence", "0003_account_deletion", "0004_mock_bindings",
        "0005_synthetic_library", "0006_synthetic_tracking",
    ]


def test_memory_database_is_rejected_instead_of_silently_losing_migrations() -> None:
    with pytest.raises(ValueError, match="memory.*unsupported"):
        Database(":memory:")


def test_auth_schema_uses_approved_primary_keys_and_exact_ttls(tmp_path) -> None:
    database = Database(tmp_path / "auth-schema.sqlite3")
    database.migrate()

    with database.connect() as connection:
        session_columns = connection.execute(
            "PRAGMA table_info(app_sessions)"
        ).fetchall()
        handoff_columns = connection.execute(
            "PRAGMA table_info(auth_handoffs)"
        ).fetchall()
        attempt_columns = connection.execute(
            "PRAGMA table_info(login_attempts)"
        ).fetchall()

    assert [row["name"] for row in session_columns if row["pk"]] == ["token_hash"]
    assert [row["name"] for row in handoff_columns if row["pk"]] == ["attempt_id"]
    assert [row["name"] for row in attempt_columns] == [
        "attempt_id",
        "state_hash",
        "code_challenge",
        "redirect_uri",
        "created_at_ms",
        "expires_at_ms",
        "completed_at_ms",
        "generation",
    ]


def test_auth_ttl_constraints_match_approved_durations(tmp_path) -> None:
    database = Database(tmp_path / "auth-ttl.sqlite3")
    database.migrate()
    attempt_id = "00000000-0000-4000-8000-000000000001"

    with database.connect() as connection:
        with pytest.raises(sqlite3.IntegrityError):
            connection.execute(
                """
                INSERT INTO login_attempts (
                    attempt_id, state_hash, code_challenge, redirect_uri,
                    created_at_ms, expires_at_ms
                ) VALUES (?, ?, ?, ?, ?, ?)
                """,
                (attempt_id, b"state-hash", "challenge", "redirect", 100, 600099),
            )
        connection.execute(
            """
            INSERT INTO login_attempts (
                attempt_id, state_hash, code_challenge, redirect_uri,
                created_at_ms, expires_at_ms
            ) VALUES (?, ?, ?, ?, ?, ?)
            """,
            (attempt_id, b"state-hash", "challenge", "redirect", 100, 600100),
        )
        with pytest.raises(sqlite3.IntegrityError):
            connection.execute(
                """
                INSERT INTO auth_handoffs (
                    attempt_id, created_at_ms, expires_at_ms
                ) VALUES (?, ?, ?)
                """,
                (attempt_id, 200, 120199),
            )


def test_failed_migration_rolls_back_ddl_and_version_record(tmp_path, monkeypatch) -> None:
    migrations = tmp_path / "migrations"
    migrations.mkdir()
    (migrations / "0001_broken.sql").write_text(
        "CREATE TABLE partial_change (id INTEGER PRIMARY KEY);\n"
        "THIS IS NOT VALID SQL;\n",
        encoding="utf-8",
    )
    monkeypatch.setattr(database_module, "MIGRATIONS_DIR", migrations)
    database = Database(tmp_path / "test.sqlite3")

    with pytest.raises(sqlite3.OperationalError):
        database.migrate()

    with database.connect() as connection:
        tables = {
            row["name"]
            for row in connection.execute(
                "SELECT name FROM sqlite_master WHERE type = 'table'"
            )
        }
        versions = connection.execute(
            "SELECT version FROM schema_migrations"
        ).fetchall()

    assert "partial_change" not in tables
    assert versions == []


def test_catalog_primary_and_foreign_key_constraints(tmp_path) -> None:
    database = Database(tmp_path / "test.sqlite3")
    database.migrate()

    with database.connect() as connection:
        connection.execute("INSERT INTO games(app_id, name) VALUES (620, 'Portal 2')")
        connection.execute(
            "INSERT INTO achievement_definitions(app_id, api_name) VALUES (620, 'FIXTURE_ONE')"
        )
        with pytest.raises(sqlite3.IntegrityError):
            connection.execute(
                "INSERT INTO achievement_definitions(app_id, api_name) VALUES (620, 'FIXTURE_ONE')"
            )
        with pytest.raises(sqlite3.IntegrityError):
            connection.execute(
                "INSERT INTO achievement_definitions(app_id, api_name) VALUES (999, 'ORPHAN')"
            )


def _migration_snapshot(db):
    with db.connect() as conn:
        assert conn.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
        assert not conn.execute("PRAGMA foreign_key_check").fetchall()
        return {
            table: [tuple(row) for row in conn.execute(f"SELECT * FROM {table}")]
            for table in (
                "schema_migrations", "games", "achievement_definitions", "users",
                "app_sessions", "login_attempts", "auth_handoffs",
                "pending_account_deletions", "auth_generation", "deletion_worker_health",
                "auth_domain", "mock_handoff_bindings", "auth_barrier_metrics",
                "library_snapshots", "library_entries", "tracking_versions", "tracked_games",
            )
        }


@pytest.mark.parametrize("populated", [False, True])
def test_qa006_parallel_initializers(tmp_path, monkeypatch, populated):
    db = Database(tmp_path / "parallel.db")
    if populated:
        db.migrate()
        with db.connect() as conn:
            conn.execute("INSERT INTO games VALUES (620, 'Fixture', NULL)")
            conn.execute("INSERT INTO achievement_definitions VALUES (620,'A','a','b',NULL)")
            conn.execute("INSERT INTO users VALUES ('u','mock','subject',NULL,'active',0,0,NULL,NULL)")
            conn.execute("INSERT INTO app_sessions VALUES (zeroblob(32),'u',0,2592000000,NULL)")
            conn.execute(
                "INSERT INTO login_attempts VALUES "
                "('a',zeroblob(32),?,'fixture://callback',0,600000,1,0)", ("A" * 43,)
            )
            conn.execute("INSERT INTO auth_handoffs VALUES ('a',1,120001,NULL)")
        before = _migration_snapshot(db)
        db.migrate()

    start = Barrier(2, timeout=5)
    closed = []
    statements = []
    connect = sqlite3.connect

    class ParallelConnection(sqlite3.Connection):
        def close(self):
            super().close()
            closed.append(self)

    def synchronized_connect(path):
        conn = connect(path, factory=ParallelConnection)
        conn.set_trace_callback(statements.append)
        try:
            start.wait()
        except Exception:
            conn.close()
            raise
        return conn

    with monkeypatch.context() as patch, ThreadPoolExecutor(2) as pool:
        patch.setattr(sqlite3, "connect", synchronized_connect)
        jobs = [pool.submit(db.migrate) for _ in range(2)]
        for job in jobs:
            job.result(timeout=15)
    assert len(closed) == 2 and closed[0] is not closed[1]
    after = _migration_snapshot(db)
    assert [row[0] for row in after["schema_migrations"]] == [
        "0001_initial", "0002_auth_persistence", "0003_account_deletion", "0004_mock_bindings",
        "0005_synthetic_library", "0006_synthetic_tracking",
    ]
    for table in after.keys() - {"schema_migrations"}:
        assert sum(f"CREATE TABLE {table} (" in sql for sql in statements) == int(not populated)
    if populated:
        assert after == before


def test_qa006_pending_under_contention(tmp_path, monkeypatch):
    db = Database(tmp_path / "pending.db")
    first = tmp_path / "first"
    first.mkdir()
    initial = database_module.MIGRATIONS_DIR / "0001_initial.sql"
    (first / initial.name).write_bytes(initial.read_bytes())
    with monkeypatch.context() as patch:
        patch.setattr(database_module, "MIGRATIONS_DIR", first)
        db.migrate()

    locked, busy, committed = Event(), Event(), Event()
    events = []
    connect = sqlite3.connect

    class Writer(sqlite3.Connection):
        def close(self):
            super().close()
            events.append("writer closed")

    def trace_writer(sql):
        # Pause inside the real write transaction, before the first pending DDL.
        if "CREATE TABLE users" in sql:
            locked.set()
            events.append("DDL" if busy.wait(5) else "timeout")

    class Contender(sqlite3.Connection):
        def compete(self, run, sql):
            events.append("attempt")
            try:
                return run(sql)
            except sqlite3.OperationalError as error:
                assert error.sqlite_errorcode == sqlite3.SQLITE_BUSY
                assert not self.in_transaction
                events.append("busy")
                busy.set()
                assert committed.wait(5)
                # Only the test retries the failed BEGIN after a real busy result.
                return run(sql)

        def executescript(self, sql):
            return self.compete(super().executescript, sql)

        def execute(self, sql, parameters=()):
            if sql.startswith("BEGIN IMMEDIATE") and not busy.is_set():
                result = self.compete(super().execute, sql)
                assert self.in_transaction
                events.append("acquired")
                return result
            if "SELECT" in sql and "schema_migrations" in sql:
                events.append("protected" if self.in_transaction else "unprotected")
                if self.in_transaction:
                    assert super().execute("SELECT count(*) FROM schema_migrations").fetchone()[0] == 6
            return super().execute(sql, parameters)

        def close(self):
            super().close()
            events.append("contender closed")

    def instrument(path):
        if locked.is_set():
            return connect(path, timeout=0, factory=Contender)
        conn = connect(path, factory=Writer)
        conn.set_trace_callback(trace_writer)
        return conn

    with monkeypatch.context() as patch, ThreadPoolExecutor(2) as pool:
        patch.setattr(sqlite3, "connect", instrument)
        writer = pool.submit(db.migrate)
        try:
            assert locked.wait(5)
            contender = pool.submit(db.migrate)
            assert busy.wait(5)
            writer.result(timeout=6)
        finally:
            busy.set()
            committed.set()
        contender.result(timeout=6)
    assert events == [
        "attempt", "busy", "DDL", "writer closed", "acquired",
        "protected", "protected", "protected", "protected", "protected", "protected", "contender closed",
    ]
    assert len(_migration_snapshot(db)["schema_migrations"]) == 6


@pytest.mark.parametrize("failure", ["sql", "version", "conflict", "timeout"])
def test_qa006_failure_and_recovery(tmp_path, monkeypatch, failure):
    db = Database(tmp_path / "failure.db")
    monkeypatch.setattr(database_module, "MIGRATIONS_DIR", tmp_path)
    pending = tmp_path / "0002_next.sql"
    script = "CREATE TABLE partial(x); INSERT INTO partial VALUES ('a;b'); CREATE TABLE next(x);"
    pending.write_text(script + (" INVALID SQL;" if failure == "sql" else ""), encoding="utf-8")
    setup = {
        "version": "CREATE TRIGGER reject_version BEFORE INSERT ON schema_migrations "
                   "WHEN NEW.version='0002_next' BEGIN SELECT RAISE(ABORT,'blocked'); END;",
        "conflict": "CREATE TABLE next(original); INSERT INTO next VALUES (7);",
    }.get(failure, "")
    first = tmp_path / "0001_base.sql"
    first.write_text("CREATE TABLE base(x); INSERT INTO base VALUES (42);" + setup, encoding="utf-8")
    connect = sqlite3.connect
    closed = []
    trace = []

    class Observed(sqlite3.Connection):
        def close(self):
            super().close()
            closed.append(self)

    def observe(path):
        conn = connect(path, timeout=0.05, factory=Observed)
        conn.set_trace_callback(trace.append)
        return conn

    with db.connect() as blocker:
        if failure == "timeout":
            with monkeypatch.context() as patch:
                # Initialize only the first version before holding the lock.
                directory = tmp_path / "base"
                directory.mkdir()
                (directory / first.name).write_bytes(first.read_bytes())
                patch.setattr(database_module, "MIGRATIONS_DIR", directory)
                db.migrate()
            blocker.execute("BEGIN IMMEDIATE")
        expected = sqlite3.IntegrityError if failure == "version" else sqlite3.OperationalError
        with monkeypatch.context() as patch:
            patch.setattr(sqlite3, "connect", observe)
            with pytest.raises(expected) as caught:
                db.migrate()
    assert len(closed) == 1
    if failure == "timeout":
        assert caught.value.sqlite_errorcode == sqlite3.SQLITE_BUSY
    else:
        assert any("CREATE TABLE partial" in sql for sql in trace)
        assert "ROLLBACK" in trace
    if failure == "version":
        assert caught.value.sqlite_errorcode == sqlite3.SQLITE_CONSTRAINT_TRIGGER
        assert any("CREATE TABLE next" in sql for sql in trace)
    if failure == "conflict":
        assert "already exists" in str(caught.value)

    with db.connect() as conn:
        conn.execute("BEGIN IMMEDIATE")
        assert conn.execute("SELECT x FROM base").fetchone()[0] == 42
        assert [r[0] for r in conn.execute("SELECT version FROM schema_migrations")] == ["0001_base"]
        tables = {r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
        assert "partial" not in tables
        if failure == "conflict":
            assert conn.execute("SELECT original FROM next").fetchone()[0] == 7
            return
        assert "next" not in tables
        if failure == "version":
            conn.execute("DROP TRIGGER reject_version")

    if failure == "sql":
        pending.write_text(script, encoding="utf-8")
    db.migrate()
    with db.connect() as conn:
        assert conn.execute("SELECT x FROM base").fetchone()[0] == 42
        assert conn.execute("SELECT x FROM partial").fetchone()[0] == "a;b"
        assert conn.execute("SELECT count(*) FROM next").fetchone()[0] == 0
        assert [r[0] for r in conn.execute("SELECT version FROM schema_migrations ORDER BY rowid")] == [
            "0001_base", "0002_next",
        ]


def test_m3_upgrade_preserves_existing_attempts_and_generation(tmp_path, monkeypatch):
    legacy = tmp_path / "legacy"
    legacy.mkdir()
    for name in ("0001_initial.sql", "0002_auth_persistence.sql"):
        (legacy / name).write_bytes((database_module.MIGRATIONS_DIR / name).read_bytes())
    db = Database(tmp_path / "upgrade.db")
    with monkeypatch.context() as patch:
        patch.setattr(database_module, "MIGRATIONS_DIR", legacy)
        db.migrate()
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO login_attempts VALUES "
            "('old',zeroblob(32),?,'fixture://callback',0,600000,1)", ("A" * 43,)
        )
        conn.execute("INSERT INTO auth_handoffs VALUES ('old',1,120001,NULL)")

    db.migrate()
    with db.connect() as conn:
        assert not conn.execute("SELECT * FROM mock_handoff_bindings").fetchall()
        assert conn.execute("SELECT mode FROM auth_domain").fetchone()[0] == "mock"
        assert conn.execute("SELECT generation FROM auth_generation").fetchone()[0] == 0
        assert conn.execute(
            "SELECT generation FROM login_attempts JOIN auth_handoffs USING(attempt_id) "
            "WHERE attempt_id='old' AND consumed_at_ms IS NULL"
        ).fetchone()[0] == 0
        conn.execute("UPDATE auth_generation SET generation=2")
    db.migrate()
    with db.connect() as conn:
        assert conn.execute("SELECT generation FROM auth_generation").fetchone()[0] == 2
        assert conn.execute("SELECT generation FROM login_attempts").fetchone()[0] == 0
        assert not conn.execute("PRAGMA foreign_key_check").fetchall()


def test_deletion_schema_enforces_lease_invariants(tmp_path):
    db = Database(tmp_path / "deletion.db")
    db.migrate()
    with db.connect() as conn:
        indexes = conn.execute("PRAGMA index_list(pending_account_deletions)").fetchall()
        assert {index["name"] for index in indexes if index["partial"]} == {
            "idx_deletion_retry_due", "idx_deletion_lease_expiry"
        }
        conn.execute("INSERT INTO users VALUES ('u','mock','subject',NULL,'deleting',0,0,1,NULL)")
        insert = (
            "INSERT INTO pending_account_deletions "
            "(operation_id,user_id,state,created_at_ms,updated_at_ms,next_attempt_at_ms) "
            "VALUES (?,?,'retry_wait',1,1,100)"
        )
        conn.execute(insert, ("first", "u"))
        for args in (("second", "u"), ("third", "absent")):
            with pytest.raises(sqlite3.IntegrityError):
                conn.execute(insert, args)
        for clause in (
            "state='invalid'", "state='leased'", "lease_owner='owner'",
            "lease_expires_at_ms=2", "next_attempt_at_ms=NULL", "alert_pending=2",
            "lease_generation=-1", "lease_expiration_count=-1", "attempt_count=-1",
            "failure_count=-1",
        ):
            with pytest.raises(sqlite3.IntegrityError):
                conn.execute(f"UPDATE pending_account_deletions SET {clause}")
        with pytest.raises(sqlite3.IntegrityError):
            conn.execute("INSERT INTO auth_generation VALUES (2, 0)")
        with pytest.raises(sqlite3.IntegrityError):
            conn.execute("UPDATE auth_generation SET generation=-1")
        with pytest.raises(sqlite3.IntegrityError):
            conn.execute("INSERT INTO deletion_worker_health VALUES (2, 0, NULL, NULL)")
        conn.execute("DELETE FROM users WHERE user_id='u'")
        assert not conn.execute("SELECT 1 FROM pending_account_deletions").fetchall()
