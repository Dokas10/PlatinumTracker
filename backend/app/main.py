"""FastAPI entry point for the Platinum Tracker backend."""

import asyncio
import logging
import sqlite3
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.exception_handlers import request_validation_exception_handler
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse, PlainTextResponse
from starlette.middleware.trustedhost import TrustedHostMiddleware

from .api.auth import AuthApiError, create_auth_router
from .api.achievement_catalog import create_achievement_catalog_router
from .api.games import create_game_catalog_router
from .api.health import router as health_router
from .api.library import create_library_router
from .api.tracking import create_tracking_router
from .persistence.tracking_repository import TrackingConflict
from .auth_config import AuthConfig
from .auth_errors import (
    AccountStateError,
    InvalidPkceVerifierError,
    InvalidSessionError,
    LoginAttemptExpiredError,
)
from .persistence.database import Database
from .persistence.auth_repository import MOCK_SUBJECTS
from .persistence.deletion_repository import DeletionError
from .services.deletion import DeletionService
from .services.auth import AuthService, Clock, system_clock_ms

DELETION_MESSAGES = {
    "deletion_not_started": "Account deletion could not be started. Please try again.",
    "deletion_status_unknown": "Account deletion status could not be confirmed. Please try again later.",
    "deletion_incomplete": "Account deletion is incomplete.",
    "deletion_finalization_unknown": "Account deletion completion could not be confirmed. Please try again later.",
}

AUTH_CLEANUP_INTERVAL_SECONDS = 60
AUTH_CLEANUP_SHUTDOWN_WARNING_SECONDS = 30
logger = logging.getLogger(__name__)


def _cleanup_error_category(error: Exception) -> str:
    if isinstance(error, sqlite3.OperationalError):
        return "database_operational_error"
    if isinstance(error, sqlite3.IntegrityError):
        return "database_integrity_error"
    if isinstance(error, sqlite3.DatabaseError):
        return "database_error"
    return "unexpected_error"


async def _wait_for_cleanup_interval(stop: asyncio.Event) -> None:
    try:
        await asyncio.wait_for(stop.wait(), timeout=AUTH_CLEANUP_INTERVAL_SECONDS)
    except asyncio.TimeoutError:
        pass


def _error_response(status_code: int, code: str, message: str) -> JSONResponse:
    return JSONResponse(
        status_code=status_code,
        content={"error": {"code": code, "message": message}},
    )


def _check_mock_domain(database: Database, *, migrated: bool) -> None:
    # Check before migrating or starting cleanup, including legacy mock databases.
    with database.connect() as conn:
        conn.execute("BEGIN")
        tables = {row[0] for row in conn.execute(
            "SELECT name FROM sqlite_master WHERE type IN ('table','view') AND name NOT GLOB 'sqlite_*'"
        )}
        if migrated or "auth_domain" in tables:
            row = conn.execute("SELECT mode FROM auth_domain WHERE singleton_id=1").fetchone()
            if row is None or row[0] != "mock":
                raise ValueError("Incompatible authentication database")
        elif tables:
            if "schema_migrations" not in tables:
                raise ValueError("Unrecognized authentication database")
            versions = tuple(row[0] for row in conn.execute("SELECT version FROM schema_migrations ORDER BY version"))
            legacy = ("0001_initial", "0002_auth_persistence", "0003_account_deletion")
            expected = {"schema_migrations"}
            for names in (
                {"games", "achievement_definitions"},
                {"users", "app_sessions", "login_attempts", "auth_handoffs"},
                {"pending_account_deletions", "auth_generation", "deletion_worker_health"},
            )[:len(versions)]:
                expected.update(names)
            if versions != legacy[:len(versions)] or tables != expected:
                raise ValueError("Unrecognized authentication database")
        if "users" in tables and conn.execute(
            "SELECT 1 FROM users WHERE identity_source != 'mock' OR mock_subject NOT IN (?, ?) LIMIT 1",
            MOCK_SUBJECTS,
        ).fetchone():
            raise ValueError("Incompatible authentication identities")


def create_app(
    database: Database | None = None, clock: Clock = system_clock_ms
) -> FastAPI:
    auth_config = AuthConfig.from_env()
    configured_database = database or Database()
    auth_service = AuthService(configured_database, clock)
    deletion = DeletionService(configured_database, clock)

    @asynccontextmanager
    async def lifespan(_: FastAPI) -> AsyncIterator[None]:
        _check_mock_domain(configured_database, migrated=False)
        configured_database.migrate()
        _check_mock_domain(configured_database, migrated=True)
        auth_service.cleanup_expired_records()
        stop = asyncio.Event()
        active = False

        async def cleanup_loop() -> None:
            nonlocal active
            while not stop.is_set():
                await _wait_for_cleanup_interval(stop)
                # Shutdown and the interval timeout may become ready together.
                if stop.is_set():
                    return
                active = True
                try:
                    await asyncio.to_thread(auth_service.cleanup_expired_records)
                except Exception as error:
                    logger.error(
                        "event=auth_cleanup_failed operation=periodic_cleanup category=%s",
                        _cleanup_error_category(error),
                    )
                finally:
                    active = False

        def warn_if_active() -> None:
            if active:
                logger.warning("Authentication cleanup still running during shutdown.")

        watchdog = asyncio.create_task(deletion.watchdog(stop))
        try:
            await deletion.startup()
        except BaseException:
            stop.set()
            await watchdog
            raise
        recovery = asyncio.create_task(deletion.run(stop))
        cleanup_task = asyncio.create_task(cleanup_loop())
        try:
            yield
        finally:
            stop.set()
            warning = None
            if active:
                warning = asyncio.get_running_loop().call_later(
                    AUTH_CLEANUP_SHUTDOWN_WARNING_SECONDS, warn_if_active
                )
            try:
                # The worker owns the thread await until its database operation returns.
                await asyncio.shield(cleanup_task)
            finally:
                if warning is not None:
                    warning.cancel()
                await asyncio.shield(asyncio.gather(recovery, watchdog))

    application = FastAPI(
        title="Platinum Tracker API", version="1.0.0", lifespan=lifespan
    )
    application.add_middleware(
        TrustedHostMiddleware, allowed_hosts=auth_config.allowed_hosts, www_redirect=False
    )
    application.include_router(health_router)
    application.include_router(create_game_catalog_router())
    application.include_router(create_achievement_catalog_router())
    application.include_router(create_auth_router(auth_service, auth_config.base_url, deletion))
    application.include_router(create_library_router(auth_service.library))
    application.include_router(create_tracking_router(auth_service))

    @application.exception_handler(TrackingConflict)
    async def tracking_conflict(request: Request, exception: TrackingConflict) -> JSONResponse:
        code = str(exception)
        if code == "tracking_version_conflict":
            return _error_response(412, code, "The Tracking list has changed.")
        return _error_response(409, code, "The requested Tracking change is not allowed.")

    @application.exception_handler(AccountStateError)
    async def account_state_handler(request: Request, exception: AccountStateError) -> PlainTextResponse:
        logger.error("event=account_state_inconsistent")
        return PlainTextResponse("Internal Server Error", status_code=500)

    @application.exception_handler(DeletionError)
    async def deletion_error_handler(request: Request, exception: DeletionError) -> JSONResponse:
        return _error_response(503, exception.code, DELETION_MESSAGES[exception.code])

    @application.exception_handler(AuthApiError)
    async def auth_api_error_handler(
        request: Request, exception: AuthApiError
    ) -> JSONResponse:
        return _error_response(
            exception.status_code, exception.code, exception.message
        )

    @application.exception_handler(LoginAttemptExpiredError)
    async def expired_attempt_handler(
        request: Request, exception: LoginAttemptExpiredError
    ) -> JSONResponse:
        logger.info("event=auth_attempt_rejected reason=expired_or_ineligible")
        return _error_response(
            410,
            "login_attempt_expired",
            "The authentication attempt has expired. Please start again.",
        )

    @application.exception_handler(InvalidPkceVerifierError)
    async def invalid_pkce_handler(
        request: Request, exception: InvalidPkceVerifierError
    ) -> JSONResponse:
        return _error_response(
            400, "invalid_pkce_verifier", "The PKCE verifier is invalid."
        )

    @application.exception_handler(InvalidSessionError)
    async def invalid_session_handler(
        request: Request, exception: InvalidSessionError
    ) -> JSONResponse:
        return _error_response(
            401, "invalid_session", "The session is invalid or has expired."
        )

    @application.exception_handler(RequestValidationError)
    async def validation_error_handler(
        request: Request, exception: RequestValidationError
    ) -> JSONResponse:
        is_auth_route = request.url.path.startswith("/api/v1/auth/") or (
            request.url.path == "/api/v1/me"
        )
        if is_auth_route:
            return _error_response(422, "invalid_request", "The request is invalid.")
        return await request_validation_exception_handler(request, exception)

    return application


app = create_app()
