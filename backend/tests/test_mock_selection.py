import asyncio

import pytest

from app.main import create_app
from app.persistence.database import Database
from tests.test_auth_api import (
    ATTEMPT_ERROR, EXCHANGE, LOGIN, ME, MutableClock, choose, exchange,
    pkce_challenge, request, selection, start_login,
)


@pytest.fixture
def env(tmp_path):
    db = Database(tmp_path / "mock.sqlite3")
    db.migrate()
    return create_app(db, MutableClock()), db


def test_selection_binds_only_on_post_and_cannot_switch_afterwards(env):
    app, db = env
    owners = {}
    tokens = {}
    for subject in ("fixture-user-001", "fixture-user-002", "fixture-user-001"):
        attempt, verifier, _, login = start_login(app)
        url = login["authorization_url"]
        page = request(app, "GET", url)
        assert page.status_code == 200 and page.headers["cache-control"] == "no-store"
        assert "frame-ancestors 'none'" in page.headers["content-security-policy"]
        assert page.text.count("<button ") == 2
        assert 'method="post"' in page.text and f'value="{subject}"' in page.text
        assert verifier not in page.text
        assert exchange(app, attempt, verifier).json() == ATTEMPT_ERROR
        redirect = choose(app, url, subject)
        assert redirect.status_code == 302
        assert redirect.headers["location"] == f"platinumtracker://auth/callback?attempt_id={attempt}"
        assert choose(app, url, "fixture-user-002").status_code == 410
        response = exchange(app, attempt, verifier).json()
        assert response["mock_subject"] == subject and response["steamid64"] is None
        tokens[subject] = {"Authorization": "Bearer " + response["access_token"]}
        identity = request(app, "GET", ME, headers=tokens[subject]).json()
        assert identity["mock_subject"] == subject and identity["identity_source"] == "mock"
        assert owners.setdefault(subject, identity["user_id"]) == identity["user_id"]
    assert len(set(owners.values())) == 2
    assert request(app, "DELETE", "/api/v1/account", headers=tokens["fixture-user-001"]).status_code == 204
    other = request(app, "GET", ME, headers=tokens["fixture-user-002"]).json()
    assert other["user_id"] == owners["fixture-user-002"]
    with db.connect() as conn:
        assert conn.execute("SELECT count(*) FROM mock_handoff_bindings").fetchone()[0] == 0


def test_no_client_identity_override_or_cross_origin_selection(env):
    app, db = env
    attempt, verifier, _, login = start_login(app)
    url = login["authorization_url"]
    form = selection(url)
    for headers, body in [
        (None, form["content"]),
        ({"Origin": "https://other.invalid"}, form["content"]),
        ({"Content-Type": "application/json"}, form["content"]),
        ({}, b"subject=fixture-user-003"),
        ({}, b"subject=fixture-user-001&subject=fixture-user-002"),
    ]:
        merged = {**form["headers"], **(headers or {})}
        if headers is None:
            merged.pop("Origin")
        assert request(app, "POST", url, headers=merged, content=body).status_code == 422
    for suffix in ("&subject=fixture-user-001", f"&attempt_id={attempt}"):
        assert request(app, "GET", url + suffix).status_code == 422
        assert choose(app, url + suffix).status_code == 422
    assert request(app, "POST", LOGIN, json={
        "state": "example", "redirect_uri": "platinumtracker://auth/callback",
        "code_challenge": pkce_challenge(verifier), "mock_subject": "fixture-user-001",
    }).status_code == 422
    with db.connect() as conn:
        assert not conn.execute("SELECT * FROM auth_handoffs").fetchall()
    assert choose(app, url, "fixture-user-002").status_code == 302
    assert request(app, "POST", EXCHANGE, json={
        "attempt_id": attempt, "code_verifier": verifier, "mock_subject": "fixture-user-001",
    }).status_code == 422
    assert exchange(app, attempt, verifier).json()["mock_subject"] == "fixture-user-002"


@pytest.mark.parametrize("variable,value", [
    ("AUTH_MODE", "steam"), ("AUTH_MODE", ""), ("AUTH_MODE", "unknown"),
    ("STEAM_WEB_API_KEY", "unused"), ("STEAM_API_KEY", "unused"),
])
def test_unsupported_configuration_never_falls_back(monkeypatch, tmp_path, variable, value):
    monkeypatch.setenv(variable, value)
    db = Database(tmp_path / "unused.sqlite3")
    with pytest.raises(ValueError, match="isolated mock"):
        create_app(db)
    assert not db.path.exists()


@pytest.mark.parametrize("sql", [
    "UPDATE auth_domain SET mode='steam'",
    "DELETE FROM auth_domain",
    "INSERT INTO users(user_id,identity_source,mock_subject,status,created_at_ms) "
    "VALUES ('invalid','mock','unknown','active',1)",
])
def test_reject_foreign_domain_before_cleanup(env, sql):
    app, db = env
    with db.connect() as conn:
        conn.execute(sql)

    async def startup():
        async with app.router.lifespan_context(app):
            pytest.fail("unexpected startup")

    with pytest.raises(ValueError, match="Incompatible authentication"):
        asyncio.run(startup())


@pytest.mark.parametrize("kind", ["foreign", "missing_marker", "legacy"])
def test_only_upgrade_recognized_unmarked_databases(tmp_path, kind):
    db = Database(tmp_path / "existing.sqlite3")
    if kind == "foreign":
        with db.connect() as conn:
            conn.execute("CREATE TABLE unrelated(id INTEGER)")
    else:
        db.migrate()
        with db.connect() as conn:
            conn.execute("DROP TABLE auth_domain")
            if kind == "legacy":
                conn.execute("DELETE FROM schema_migrations WHERE version='0006_synthetic_tracking'")
                conn.execute("DROP TABLE tracked_games")
                conn.execute("DROP TABLE tracking_versions")
                conn.execute("DELETE FROM schema_migrations WHERE version='0005_synthetic_library'")
                conn.execute("DROP TABLE library_entries")
                conn.execute("DROP TABLE library_snapshots")
                conn.execute("ALTER TABLE users DROP COLUMN library_login_at_ms")
                conn.execute("DELETE FROM schema_migrations WHERE version='0004_mock_bindings'")
                conn.execute("DROP TABLE mock_handoff_bindings")
                conn.execute("DROP TABLE auth_barrier_metrics")
    app = create_app(db, MutableClock())

    async def startup():
        async with app.router.lifespan_context(app):
            assert kind == "legacy"

    if kind == "legacy":
        asyncio.run(startup())
    else:
        with pytest.raises(ValueError, match="Unrecognized authentication"):
            asyncio.run(startup())
    with db.connect() as conn:
        assert bool(conn.execute("SELECT 1 FROM sqlite_master WHERE name='auth_domain'").fetchone()) == (kind == "legacy")
