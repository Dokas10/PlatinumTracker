"""Explicit test settings must be in place before importing app.main."""

from pathlib import Path
from tempfile import TemporaryDirectory

import pytest


def pytest_configure(config):
    directory = TemporaryDirectory(prefix="platinum-auth-tests-")
    config.add_cleanup(directory.cleanup)
    env = pytest.MonkeyPatch()
    config.add_cleanup(env.undo)
    env.setenv("PLATINUM_TRACKER_DB_PATH", str(Path(directory.name) / "app.sqlite3"))
    env.setenv("AUTH_BASE_URL", "https://testserver")
    env.setenv("ALLOWED_HOSTS", "testserver")
