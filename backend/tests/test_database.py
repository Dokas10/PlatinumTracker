"""SQLite migration and catalog constraint tests."""

import sqlite3

import pytest

from app.persistence import database as database_module
from app.persistence.database import Database


def test_initial_migration_is_idempotent_and_creates_catalog(tmp_path) -> None:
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

    assert tables == {"schema_migrations", "games", "achievement_definitions"}
    assert [row["version"] for row in versions] == ["0001_initial"]


def test_memory_database_is_rejected_instead_of_silently_losing_migrations() -> None:
    with pytest.raises(ValueError, match="memory.*unsupported"):
        Database(":memory:")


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
