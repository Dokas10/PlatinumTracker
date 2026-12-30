from __future__ import annotations

import base64
import hashlib
import secrets
import uuid
from dataclasses import dataclass
from typing import Callable

from app.auth_errors import InvalidSessionError
from app.persistence.auth_repository import AuthRepository, AuthenticatedIdentity
from app.persistence.database import Database
from app.persistence.library_repository import LibraryRepository
from app.services.library import LibraryService

LOGIN_ATTEMPT_TTL_MS = 10 * 60 * 1000
ALLOWED_REDIRECT_URI = "platinumtracker://auth/callback"
Clock = Callable[[], int]


def system_clock_ms() -> int:
    import time

    return time.time_ns() // 1_000_000


@dataclass(frozen=True)
class LoginAttempt:
    attempt_id: str
    expires_at_ms: int


@dataclass(frozen=True)
class SessionExchange:
    access_token: str
    expires_at_ms: int
    identity: AuthenticatedIdentity


class AuthService:
    def __init__(self, database: Database, clock: Clock = system_clock_ms) -> None:
        self._repository = AuthRepository(database)
        self.library = LibraryService(LibraryRepository(database, clock))
        self._clock = clock

    def cleanup_expired_records(self) -> None:
        self._repository.purge_expired_records(self._clock)

    def create_login_attempt(
        self, *, state: str, code_challenge: str, redirect_uri: str
    ) -> LoginAttempt:
        if redirect_uri != ALLOWED_REDIRECT_URI:
            raise ValueError("Unsupported authentication redirect URI.")
        attempt_id = str(uuid.uuid4())
        expires_at_ms = self._repository.create_login_attempt(
            attempt_id=attempt_id,
            state_hash=hashlib.sha256(state.encode("utf-8")).digest(),
            code_challenge=code_challenge,
            redirect_uri=redirect_uri,
            clock=self._clock,
            ttl_ms=LOGIN_ATTEMPT_TTL_MS,
        )
        return LoginAttempt(attempt_id=attempt_id, expires_at_ms=expires_at_ms)

    def validate_mock_attempt(self, attempt_id: str) -> None:
        self._repository.validate_mock_attempt(attempt_id=attempt_id, clock=self._clock)

    def complete_mock_authorization(self, attempt_id: str, mock_subject: str) -> str:
        return self._repository.complete_mock_authorization(
            attempt_id=attempt_id,
            mock_subject=mock_subject,
            clock=self._clock,
        )

    def exchange(self, *, attempt_id: str, code_verifier: str) -> SessionExchange:
        verifier_challenge = base64.urlsafe_b64encode(
            hashlib.sha256(code_verifier.encode("ascii")).digest()
        ).rstrip(b"=").decode("ascii")
        access_token = secrets.token_urlsafe(32)
        session, identity = self._repository.exchange_handoff(
            attempt_id=attempt_id,
            verifier_challenge=verifier_challenge,
            user_id=str(uuid.uuid4()),
            token_hash=hashlib.sha256(access_token.encode("ascii")).digest(),
            clock=self._clock,
        )
        self.library.after_login(access_token)
        return SessionExchange(
            access_token=access_token,
            expires_at_ms=session.expires_at_ms,
            identity=identity,
        )

    def authenticate(self, access_token: str) -> AuthenticatedIdentity:
        identity = self._repository.get_active_identity(
            token_hash=hashlib.sha256(access_token.encode("utf-8")).digest(),
            clock=self._clock,
        )
        if identity is None:
            raise InvalidSessionError
        return identity

    def logout(self, access_token: str) -> None:
        revoked = self._repository.revoke_active_session(
            token_hash=hashlib.sha256(access_token.encode("utf-8")).digest(),
            clock=self._clock,
        )
        if not revoked:
            raise InvalidSessionError
