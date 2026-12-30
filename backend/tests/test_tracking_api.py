"""D88–D91 over FastAPI/ASGI with real mock sessions and isolated SQLite."""
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier

import pytest

from app.services.synthetic_library import LibraryScenario
from tests.test_library import B, env, headers, login, offline, request
from tests.test_tracking import account, four

PATH = "/api/v1/me/tracked-games"


def call(app, token, suffix="", tag=None, body=None, method="PUT"):
    auth = headers(token)
    if tag is not None:
        auth["If-Match"] = tag
    return request(app, method, PATH + suffix, headers=auth, json=body)


def read(app, token):
    response = call(app, token, method="GET")
    assert response.status_code == 200
    assert response.headers["cache-control"] == "no-store"
    assert response.json()["data_source"] == "synthetic"
    return response


def error(response, status, code):
    assert response.status_code == status
    assert "etag" not in response.headers
    assert set(response.json()) == {"error"}
    detail = response.json()["error"]
    assert set(detail) == {"code", "message"} and detail["code"] == code and detail["message"]


def test_read_only_and_lifecycle(env, account):
    app, db, clock, _ = env
    _, token = account
    with db.connect() as conn:
        before = conn.execute("PRAGMA data_version").fetchone()[0]
        empty = read(app, token)
        assert empty.json() == {"data_source": "synthetic", "items": []}
        tag = empty.headers["etag"]
        assert tag.startswith('"') and tag.endswith('"')
        assert read(app, token).headers["etag"] == tag
        assert conn.execute("PRAGMA data_version").fetchone()[0] == before
    added = call(app, token, "/620", tag)
    assert added.status_code == 200
    item = added.json()["item"]
    assert added.json() == {"data_source": "synthetic", "item": {
        "app_id": 620, "state": "active", "support_status": "supported",
        "added_at": item["added_at"], "position": 0}}
    assert item["added_at"].endswith("Z")
    current = added.headers["etag"]
    assert current != tag and read(app, token).headers["etag"] == current
    clock.advance(1000)
    error(call(app, token, "/620", tag), 412, "tracking_version_conflict")
    replay = call(app, token, "/620", current, {})
    assert replay.headers["etag"] == current and replay.json() == added.json()
    paused = call(app, token, "/620", current, {"state": "paused"})
    assert paused.json()["item"] == dict(item, state="paused")
    tag = paused.headers["etag"]
    assert call(app, token, "/620", tag).json() == paused.json()
    assert call(app, token, "/620", tag, {"state": "paused"}).headers["etag"] == tag
    error(call(app, token, "/620", tag, {"state": "archived"}), 409, "completion_required")
    resumed = call(app, token, "/620", tag, {"state": "active"})
    assert resumed.json()["item"] == item
    deleted = call(app, token, "/620", resumed.headers["etag"], method="DELETE")
    assert deleted.status_code == 204 and not deleted.content
    final = deleted.headers["etag"]
    assert read(app, token).headers["etag"] == final
    assert call(app, token, "/620", final, method="DELETE").headers["etag"] == final
    assert read(app, token).json() == empty.json()


def test_authentication_precedes_validation(env, account):
    app, db, clock, _ = env
    _, token = account
    for auth in ({}, {"Authorization": "Basic abc"}, headers("unknown"),
                 list(headers(token).items()) * 2):
        error(request(app, "PUT", PATH + "/bad", headers=auth, content=b"{"), 401, "invalid_session")
    error(request(app, "PUT", PATH + "/620", base_url="http://testserver",
                  headers=headers(token)), 400, "https_required")
    with db.connect() as conn:
        conn.execute("""CREATE TRIGGER stop_delete BEFORE DELETE ON library_entries
                        BEGIN SELECT RAISE(ABORT,'blocked'); END""")
    assert request(app, "DELETE", "/api/v1/account", headers=headers(token)).status_code == 503
    error(call(app, token, method="GET"), 401, "invalid_session")
    error(call(app, token, "/620"), 401, "invalid_session")
    other = login(app, B)
    clock.advance(30 * 86400000)
    error(call(app, other, method="GET"), 401, "invalid_session")


def test_preconditions_and_account_isolation(env, account):
    app, _, _, _ = env
    _, token = account
    other = login(app, B)
    tag = read(app, token).headers["etag"]
    for path, method, data in [("/620", "PUT", {}), ("/620", "DELETE", None),
                               ("/order", "PUT", {"app_ids": []})]:
        error(call(app, token, path, None, data, method), 428, "tracking_version_required")
        error(call(app, other, path, tag, data, method), 412, "tracking_version_conflict")
    for value in ("*", "abc", 'W/"abc"', tag + "," + tag, '"broken'):
        error(call(app, token, "/620", value), 400, "invalid_request")
    duplicates = list(headers(token).items()) + [("If-Match", tag)] * 2
    error(request(app, "PUT", PATH + "/620", headers=duplicates), 400, "invalid_request")
    error(call(app, token, "/620", '"other"'), 412, "tracking_version_conflict")
    assert call(app, token, "/620", tag).status_code == 200
    assert not read(app, other).json()["items"]


def test_strict_input(env, account):
    app, _, _, _ = env
    _, token = account
    tag = read(app, token).headers["etag"]
    for suffix in ("/-1", "/0", "/x", "/9223372036854775808", "/620?user_id=other"):
        error(call(app, token, suffix, tag), 400, "invalid_request")
    for body in ({"state": None}, {"pause_app_id": None}, {"pause_app_id": True},
                 {"state": "other"}, {"user_id": "other"}, {"pause_app_id": "620"}):
        error(call(app, token, "/620", tag, body), 400, "invalid_request")
    for raw in (b'{', b'[]', b'null', b'{"state":"active","state":"active"}'):
        auth = dict(headers(token), **{"If-Match": tag, "Content-Type": "application/json"})
        error(request(app, "PUT", PATH + "/620", headers=auth, content=raw), 400, "invalid_request")
    error(call(app, token, "/620", tag, {}, "DELETE"), 400, "invalid_request")
    for order in ([620, 620], [True], ["620"], [0], [1.0]):
        error(call(app, token, "/order", tag, {"app_ids": order}), 400, "invalid_request")
    assert read(app, token).headers["etag"] == tag


def test_eligibility_and_order(env, account):
    app, db, _, library = env
    _, token = account
    tag = read(app, token).headers["etag"]
    for path in ("/413150", "/9000000"):
        error(call(app, token, path, tag), 409, "ineligible_game")
    error(call(app, token, "/620", tag, {"state": "paused"}), 409, "invalid_transition")
    tag = call(app, token, "/620", tag).headers["etag"]
    assert call(app, token, "/1145360", tag).status_code == 200
    library.materialize(token, scenario=LibraryScenario.EMPTY, replace=True)
    tag = read(app, token).headers["etag"]
    error(call(app, token, "/order", tag, {"app_ids": [620]}), 409, "invalid_order")
    order = {"app_ids": [1145360, 620]}
    result = call(app, token, "/order", tag, order)
    assert result.json() == read(app, token).json()
    assert [(i["app_id"], i["position"]) for i in result.json()["items"]] == [(1145360, 0), (620, 1)]
    tag = result.headers["etag"]
    assert call(app, token, "/order", tag, order).headers["etag"] == tag
    tag = call(app, token, "/620", tag, {"state": "paused"}).headers["etag"]
    error(call(app, token, "/620", tag, {"state": "active"}), 409, "ineligible_game")
    with db.connect() as conn:
        conn.execute("DELETE FROM library_snapshots")
    tag = read(app, token).headers["etag"]
    error(call(app, token, "/620", tag, {"state": "active"}), 409, "library_unavailable")
    assert call(app, token, "/620", tag, method="DELETE").status_code == 204


def test_fifth_slot_and_stale_exchange(env, account, four):
    app, _, _, _ = env
    _, token = account
    device = login(app)
    tag = read(app, token).headers["etag"]
    gate = Barrier(2, timeout=5)

    def compete(args):
        session, game = args
        gate.wait()
        return call(app, session, game, tag)

    with ThreadPoolExecutor(2) as pool:
        results = list(pool.map(compete, [(token, "/5"), (device, "/6")]))
    assert sorted(r.status_code for r in results) == [200, 412]
    full = read(app, token)
    tag = full.headers["etag"]
    target = "/5" if results[0].status_code == 412 else "/6"
    error(call(app, token, target, tag), 409, "active_limit_reached")
    error(call(app, token, target, tag, {"pause_app_id": 999}), 409, "invalid_pause_choice")
    swap = {"state": "active", "pause_app_id": 1}
    result = call(app, device, target, tag, swap)
    assert result.status_code == 200
    error(call(app, token, target, tag, swap), 412, "tracking_version_conflict")
    after = read(app, token)
    assert result.headers["etag"] == after.headers["etag"]
    assert [i["state"] for i in after.json()["items"]] == ["paused"] + ["active"] * 5
    assert after.json()["items"][-1] == result.json()["item"]


def test_media_type_and_duplicate_preconditions(env, account):
    app, _, _, _ = env
    _, token = account
    tag = read(app, token).headers["etag"]
    for media in ([], ["text/plain"], ["application/json", "application/json"]):
        fields = list(headers(token).items()) + [("If-Match", tag)]
        fields.extend(("Content-Type", value) for value in media)
        error(request(app, "PUT", PATH + "/620", headers=fields, content=b"{}"),
              400, "invalid_request")
    assert read(app, token).headers["etag"] == tag


def test_tracking_openapi(env):
    app, _, _, _ = env
    paths = app.openapi()["paths"]
    entry = paths[PATH + "/{app_id}"]
    order = paths[PATH + "/order"]["put"]
    for route in (entry["put"], entry["delete"], order):
        assert any(p["name"] == "If-Match" and p["in"] == "header" and p["required"]
                   for p in route["parameters"])
    change = entry["put"]["requestBody"]
    assert not change["required"]
    fields = change["content"]["application/json"]["schema"]["properties"]
    assert fields["pause_app_id"]["type"] == "integer"
    assert fields["state"]["enum"] == ["active", "paused", "archived"]
    assert order["requestBody"]["required"]
    assert order["requestBody"]["content"]["application/json"]["schema"]["properties"]["app_ids"]["uniqueItems"]
