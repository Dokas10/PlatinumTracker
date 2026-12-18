"""Small stdlib SQLite wrapper and ordered SQL migration runner."""

from __future__ import annotations

import os
import sqlite3
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator

MIGRATIONS_DIR = Path(__file__).with_name("migrations")
DEFAULT_DATABASE_PATH = Path(__file__).parents[2] / "data" / "platinum_tracker.sqlite3"


def _execute_migration(connection: sqlite3.Connection, script: str) -> None:
    # executescript would commit the transaction protecting the version check.
    # Let SQLite recognize statement boundaries, including quoted semicolons.
    start = 0
    for end, char in enumerate(script, 1):
        if char == ";" and sqlite3.complete_statement(script[start:end]):
            connection.execute(script[start:end])
            start = end
    if script[start:].strip():
        connection.execute(script[start:])


class Database:
    """Connection factory; migrations are explicit and safe to re-run."""

    def __init__(self, path: str | Path | None = None) -> None:
        configured_path = path or os.environ.get("PLATINUM_TRACKER_DB_PATH")
        if configured_path is not None and str(configured_path) == ":memory:":
            raise ValueError(
                "SQLite :memory: databases are unsupported because each operation "
                "uses a separate connection; use a temporary file instead."
            )
        self.path = Path(configured_path) if configured_path else DEFAULT_DATABASE_PATH

    @contextmanager
    def connect(self) -> Iterator[sqlite3.Connection]:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        connection = sqlite3.connect(str(self.path))
        connection.row_factory = sqlite3.Row
        connection.execute("PRAGMA foreign_keys = ON")
        try:
            yield connection
            connection.commit()
        except Exception:
            connection.rollback()
            raise
        finally:
            connection.close()

    def migrate(self) -> None:
        """Apply unapplied numbered SQL migrations in lexical order."""
        with self.connect() as connection:
            connection.execute(
                "CREATE TABLE IF NOT EXISTS schema_migrations "
                "(version TEXT PRIMARY KEY, applied_at TEXT NOT NULL DEFAULT "
                "(strftime('%Y-%m-%dT%H:%M:%fZ','now')))"
            )
            for migration_path in sorted(MIGRATIONS_DIR.glob("*.sql")):
                version = migration_path.stem
                with connection:
                    connection.execute("BEGIN IMMEDIATE")
                    applied = connection.execute(
                        "SELECT version FROM schema_migrations WHERE version = ?", (version,)
                    ).fetchone()
                    if applied is not None:
                        continue
                    _execute_migration(connection, migration_path.read_text(encoding="utf-8"))
                    connection.execute(
                        "INSERT INTO schema_migrations(version) VALUES (?)", (version,)
                    )
