from __future__ import annotations

from collections.abc import Callable, Coroutine
from datetime import datetime, timezone
from typing import Any, Literal
from uuid import UUID

from fastapi import APIRouter, Depends, Request
from fastapi.routing import APIRoute
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import BaseModel, ConfigDict, Field
from starlette.datastructures import URL
from starlette.responses import HTMLResponse, RedirectResponse, Response
from starlette.concurrency import run_in_threadpool

from app.auth_errors import (
    DuplicateLoginStateError,
    InvalidPkceVerifierError,
    InvalidSessionError,
    LoginAttemptExpiredError,
)
from app.persistence.auth_repository import AuthenticatedIdentity, MOCK_SUBJECTS
from app.services.auth import AuthService
from app.services.deletion import DeletionService


class AuthApiError(Exception):
    def __init__(self, status_code: int, code: str, message: str) -> None:
        self.status_code = status_code
        self.code = code
        self.message = message


class LoginRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    state: str = Field(min_length=1, max_length=512)
    code_challenge: str = Field(pattern=r"^[A-Za-z0-9_-]{43}$")
    redirect_uri: Literal["platinumtracker://auth/callback"]


class LoginResponse(BaseModel):
    attempt_id: UUID
    authorization_url: str
    expires_at: str


class ExchangeRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    attempt_id: UUID
    code_verifier: str = Field(pattern=r"^[A-Za-z0-9._~-]{43,128}$")


MockSubject = Literal["fixture-user-001", "fixture-user-002"]


class ExchangeResponse(BaseModel):
    access_token: str
    token_type: Literal["Bearer"]
    expires_at: str
    identity_source: Literal["mock"]
    mock_subject: MockSubject
    steamid64: None


class IdentityResponse(BaseModel):
    user_id: UUID
    identity_source: Literal["mock"]
    mock_subject: MockSubject
    steamid64: None


bearer_scheme = HTTPBearer(auto_error=False)


def _utc_timestamp(timestamp_ms: int) -> str:
    return (
        datetime.fromtimestamp(timestamp_ms / 1000, tz=timezone.utc)
        .isoformat(timespec="milliseconds")
        .replace("+00:00", "Z")
    )


def _require_https(request: Request) -> None:
    if request.url.scheme.lower() != "https":
        raise AuthApiError(
            400, "https_required", "HTTPS is required for authentication routes."
        )


class _HttpsAuthRoute(APIRoute):
    def get_route_handler(self) -> Callable[[Request], Coroutine[Any, Any, Response]]:
        handler = super().get_route_handler()

        async def guarded(request: Request) -> Response:
            _require_https(request)
            return await handler(request)

        return guarded


def _identity_response(identity: AuthenticatedIdentity) -> IdentityResponse:
    return IdentityResponse(
        user_id=UUID(identity.user_id),
        identity_source="mock",
        mock_subject=identity.mock_subject,
        steamid64=None,
    )


def create_auth_router(
    service: AuthService, auth_base_url: str, deletion: DeletionService
) -> APIRouter:
    router = APIRouter(route_class=_HttpsAuthRoute)
    authorize_path = "/api/v1/auth/mock/authorize"
    authorize_url = URL(auth_base_url).replace(path=authorize_path)

    def current_identity(
        credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
    ) -> AuthenticatedIdentity:
        if credentials is None or credentials.scheme.lower() != "bearer":
            raise InvalidSessionError
        return service.authenticate(credentials.credentials)

    @router.post(
        "/api/v1/auth/steam/login",
        response_model=LoginResponse,
        status_code=201,
    )
    def create_login(payload: LoginRequest) -> LoginResponse:
        try:
            attempt = service.create_login_attempt(
                state=payload.state,
                code_challenge=payload.code_challenge,
                redirect_uri=payload.redirect_uri,
            )
        except DuplicateLoginStateError:
            raise AuthApiError(422, "invalid_request", "The request is invalid.") from None
        authorization_url = authorize_url.include_query_params(attempt_id=attempt.attempt_id)
        return LoginResponse(
            attempt_id=UUID(attempt.attempt_id),
            authorization_url=str(authorization_url),
            expires_at=_utc_timestamp(attempt.expires_at_ms),
        )

    origin = auth_base_url
    page_headers = {
        "Cache-Control": "no-store",
        "Referrer-Policy": "same-origin",
        "Content-Security-Policy": "default-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self' platinumtracker:",
        "X-Content-Type-Options": "nosniff",
    }

    def check_target(request: Request, attempt_id: UUID) -> None:
        if (str(request.url).split("?", 1)[0] != str(authorize_url)
                or list(request.query_params.multi_items()) != [("attempt_id", str(attempt_id))]):
            raise AuthApiError(422, "invalid_request", "The request is invalid.")

    @router.get(authorize_path, name="mock_authorize", response_class=HTMLResponse)
    def mock_authorize(request: Request, attempt_id: UUID) -> HTMLResponse:
        check_target(request, attempt_id)
        service.validate_mock_attempt(str(attempt_id))
        buttons = "".join(
            f'<p><button name="subject" value="{subject}">{subject}</button></p>'
            for subject in MOCK_SUBJECTS
        )
        return HTMLResponse(
            '<!doctype html><html lang="en"><meta charset="utf-8">'
            '<meta name="viewport" content="width=device-width, initial-scale=1">'
            '<title>Platinum Tracker · Mock sign-in</title><main>'
            '<h1>Choose a mock account</h1><p>Local development only. No Steam connection.</p>'
            f'<form method="post">{buttons}</form></main></html>',
            headers=page_headers,
        )

    @router.post(authorize_path, name="select_mock_identity", status_code=302)
    async def select_mock_identity(request: Request, attempt_id: UUID) -> RedirectResponse:
        check_target(request, attempt_id)
        if request.headers.getlist("origin") != [origin]:
            raise AuthApiError(422, "invalid_request", "The request is invalid.")
        if request.headers.getlist("content-type") != ["application/x-www-form-urlencoded"]:
            raise AuthApiError(422, "invalid_request", "The request is invalid.")
        # Accept exactly one of the two encoded submit buttons. Never accept an
        # identity in the login, callback, exchange or authorization query.
        choices = {f"subject={s}".encode("ascii"): s for s in MOCK_SUBJECTS}
        body = bytearray()
        async for chunk in request.stream():
            if len(body) + len(chunk) > max(map(len, choices)):
                raise AuthApiError(422, "invalid_request", "The request is invalid.")
            body.extend(chunk)
        subject = choices.get(bytes(body))
        if subject is None:
            raise AuthApiError(422, "invalid_request", "The request is invalid.")
        redirect_uri = await run_in_threadpool(
            service.complete_mock_authorization, str(attempt_id), subject
        )
        target_url = URL(redirect_uri).include_query_params(
            attempt_id=str(attempt_id)
        )
        return RedirectResponse(str(target_url), status_code=302, headers={"Cache-Control": "no-store"})

    @router.post(
        "/api/v1/auth/steam/exchange",
        response_model=ExchangeResponse,
    )
    def exchange(payload: ExchangeRequest) -> ExchangeResponse:
        result = service.exchange(
            attempt_id=str(payload.attempt_id),
            code_verifier=payload.code_verifier,
        )
        return ExchangeResponse(
            access_token=result.access_token,
            token_type="Bearer",
            expires_at=_utc_timestamp(result.expires_at_ms),
            identity_source="mock",
            mock_subject=result.identity.mock_subject,
            steamid64=None,
        )

    @router.get("/api/v1/me", response_model=IdentityResponse)
    def current_user(
        identity: AuthenticatedIdentity = Depends(current_identity),
    ) -> IdentityResponse:
        return _identity_response(identity)

    @router.post("/api/v1/auth/logout", status_code=204)
    def logout(
        credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
    ) -> None:
        if credentials is None or credentials.scheme.lower() != "bearer":
            raise InvalidSessionError
        service.logout(credentials.credentials)

    @router.delete("/api/v1/account", status_code=204)
    def delete_account(
        credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
    ) -> None:
        if credentials is None or credentials.scheme.lower() != "bearer":
            raise InvalidSessionError
        # The repository authenticates inside the initial write transaction.
        deletion.delete(credentials.credentials)

    return router


__all__ = ["AuthApiError", "create_auth_router"]
