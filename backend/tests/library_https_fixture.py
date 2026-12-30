"""Disposable loopback fixture for Android LibraryHttpsTest. Run as a module."""
import os
import sys
import time
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

import uvicorn


def run(cert: Path, key: Path) -> None:
    with TemporaryDirectory(prefix="library-https-") as directory:
        os.environ.update(
            AUTH_MODE="mock",
            AUTH_BASE_URL="https://127.0.0.1:18453",
            ALLOWED_HOSTS="127.0.0.1",
            PLATINUM_TRACKER_DB_PATH=str(Path(directory) / "library.sqlite"),
        )
        from app.main import app
        from app.services.library import LibraryService
        from app.services.synthetic_library import LibraryScenario

        # Select the existing large scenario without introducing an HTTP switch.
        materialize = LibraryService.materialize

        def large(self, token):
            return materialize(self, token, scenario=LibraryScenario.LARGE)

        config = uvicorn.Config(
            app, host="127.0.0.1", port=18453, proxy_headers=False,
            ssl_certfile=str(cert), ssl_keyfile=str(key), access_log=False,
            log_level="critical", limit_max_requests=100,
        )
        deadline = time.monotonic() + 300

        class FixtureServer(uvicorn.Server):
            async def on_tick(self, counter: int) -> bool:
                return (time.monotonic() >= deadline or cert.with_suffix(".stop").exists()
                        or await super().on_tick(counter))

        with patch.object(LibraryService, "materialize", large):
            FixtureServer(config).run()


if __name__ == "__main__":
    run(Path(sys.argv[1]), Path(sys.argv[2]))
