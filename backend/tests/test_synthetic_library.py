"""D78. Authenticate against isolated mock databases, never a provider."""

import base64
import hashlib
import json
import socket
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from dataclasses import asdict, replace
from pathlib import Path
from threading import Barrier
from uuid import uuid4

import pytest

from app.auth_errors import InvalidSessionError
from app.catalog import PILOT_CATALOG
from app.persistence.auth_repository import MOCK_SUBJECTS
from app.persistence.database import Database
from app.services.auth import ALLOWED_REDIRECT_URI, AuthService, system_clock_ms
from app.services.deletion import DeletionService
from app.services.synthetic_library import LibraryScenario, SyntheticLibraryService

A, B = MOCK_SUBJECTS


@pytest.fixture(autouse=True)
def forbid_network(monkeypatch):
    def deny(*args, **kwargs):
        pytest.fail("A synthetic library must not use the network")

    monkeypatch.setattr(socket, "getaddrinfo", deny)
    monkeypatch.setattr(socket.socket, "connect", deny)
    monkeypatch.setattr(socket.socket, "connect_ex", deny)


@pytest.fixture
def db(tmp_path):
    database = Database(tmp_path / "mock.sqlite")
    database.migrate()
    return database


def login(auth, subject):
    verifier = "a" * 43
    digest = hashlib.sha256(verifier.encode()).digest()
    attempt = auth.create_login_attempt(
        state=str(uuid4()), code_challenge=base64.urlsafe_b64encode(digest).decode().rstrip("="),
        redirect_uri=ALLOWED_REDIRECT_URI,
    )
    auth.complete_mock_authorization(attempt.attempt_id, subject)
    return auth.exchange(attempt_id=attempt.attempt_id, code_verifier=verifier)


@pytest.mark.parametrize("subject", MOCK_SUBJECTS)
@pytest.mark.parametrize("scenario", LibraryScenario)
def test_deterministic_across_processes(db, subject, scenario):
    auth = AuthService(db)
    session = login(auth, subject)
    service = SyntheticLibraryService(auth)
    result = service.load(session.access_token, scenario=scenario)
    assert result == service.load(login(auth, subject).access_token, scenario=scenario)
    assert result.user_id == session.identity.user_id
    assert session.identity.identity_source == "mock" and session.identity.steamid64 is None
    assert result.data_source == "synthetic" and result.data_status == "available"
    assert len({game.app_id for game in result.items}) == len(result.items)
    assert len(result.items) == {
        LibraryScenario.EMPTY: 0, LibraryScenario.SMALL: 4 if subject == A else 5,
        LibraryScenario.LARGE: 516 if subject == A else 517,
    }[scenario]
    script = """
import json, socket, sys
from dataclasses import asdict
from app.persistence.database import Database
from app.services.auth import AuthService
from app.services.synthetic_library import LibraryScenario, SyntheticLibraryService
def deny(*args, **kwargs):
    raise AssertionError("Unexpected network access")
socket.getaddrinfo = socket.socket.connect = socket.socket.connect_ex = deny
service = SyntheticLibraryService(AuthService(Database(sys.argv[1])))
print(json.dumps(asdict(service.load(sys.stdin.read(), scenario=LibraryScenario(sys.argv[2])))))
"""
    restarted = subprocess.run(
        [sys.executable, "-B", "-c", script, str(db.path), scenario.value],
        cwd=Path(__file__).resolve().parents[1], text=True, input=session.access_token,
        capture_output=True, check=True,
    )
    assert json.loads(restarted.stdout) == json.loads(json.dumps(asdict(result)))


def test_overlap_and_concurrent_isolation(db):
    auth = AuthService(db)
    service = SyntheticLibraryService(auth)
    sessions = (login(auth, A), login(auth, B))
    expected = [service.load(s.access_token) for s in sessions]
    assert expected[0].user_id != expected[1].user_id
    ids = [{g.app_id for g in library.items} for library in expected]
    assert ids[0] & ids[1] == {620, 9000000}
    assert ids[0] - ids[1] == {1145360, 9000001}
    assert ids[1] - ids[0] == {413150, 105600, 9000002}
    catalog = {g.app_id: g.name for g in PILOT_CATALOG}
    for session, library in zip(sessions, expected):
        assert library.user_id == session.identity.user_id
        for game in library.items:
            if game.app_id in catalog:
                assert game.support_status == "supported" and game.name == catalog[game.app_id]
            else:
                assert game.support_status == "unsupported" and game.name.startswith("Synthetic Game ")

    barrier = Barrier(2, timeout=10)

    def load(index):
        barrier.wait()
        return service.load(sessions[index].access_token)

    with ThreadPoolExecutor(max_workers=2) as pool:
        assert list(pool.map(load, [0, 1] * 5)) == expected * 5


def test_logout_expiry_and_recreation(db):
    auth = AuthService(db)
    service = SyntheticLibraryService(auth)
    a, b = login(auth, A), login(auth, B)
    original = service.load(a.access_token)
    other = service.load(b.access_token)
    auth.logout(a.access_token)
    with pytest.raises(InvalidSessionError):
        service.load(a.access_token)
    current = login(auth, A)
    DeletionService(db, system_clock_ms).delete(current.access_token)
    recreated = login(auth, A)
    assert recreated.identity.user_id != original.user_id
    assert service.load(recreated.access_token) == replace(original, user_id=recreated.identity.user_id)
    assert service.load(b.access_token) == other
    for token in ("invalid", current.access_token, original.user_id):
        with pytest.raises(InvalidSessionError):
            service.load(token, scenario=LibraryScenario.EMPTY)
    expired = SyntheticLibraryService(AuthService(db, lambda: recreated.expires_at_ms))
    with pytest.raises(InvalidSessionError):
        expired.load(recreated.access_token)


def test_no_fallback_for_invalid_identity_or_scenario(db, monkeypatch):
    auth = AuthService(db)
    session = login(auth, A)
    service = SyntheticLibraryService(auth)
    with pytest.raises(ValueError):
        service.load(session.access_token, scenario="unknown")
    for identity in (replace(session.identity, identity_source="other"),
                     replace(session.identity, mock_subject=None),
                     replace(session.identity, mock_subject="unknown")):
        monkeypatch.setattr(auth, "authenticate", lambda _: identity)
        with pytest.raises(InvalidSessionError):
            service.load(session.access_token)
