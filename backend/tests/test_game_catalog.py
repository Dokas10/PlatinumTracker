import asyncio

import httpx

from app.main import app


def get(path: str) -> httpx.Response:
    async def request() -> httpx.Response:
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport,
            base_url="http://testserver",
        ) as client:
            return await client.get(path)

    return asyncio.run(request())


def test_list_games_returns_fixture_catalog_in_spec_order() -> None:
    response = get("/api/v1/games")

    assert response.status_code == 200
    assert response.json() == {
        "data_source": "fixture",
        "items": [
            {
                "app_id": 620,
                "name": "Portal 2",
                "artwork_url": None,
                "metadata_updated_at": None,
            },
            {
                "app_id": 413150,
                "name": "Stardew Valley",
                "artwork_url": None,
                "metadata_updated_at": None,
            },
            {
                "app_id": 1145360,
                "name": "Hades",
                "artwork_url": None,
                "metadata_updated_at": None,
            },
            {
                "app_id": 105600,
                "name": "Terraria",
                "artwork_url": None,
                "metadata_updated_at": None,
            },
        ],
    }


def test_get_game_returns_fixture_details() -> None:
    response = get("/api/v1/games/620")

    assert response.status_code == 200
    assert response.json() == {
        "data_source": "fixture",
        "game": {
            "app_id": 620,
            "name": "Portal 2",
            "artwork_url": None,
            "metadata_updated_at": None,
        },
    }


def test_get_unknown_game_returns_stable_not_found_error() -> None:
    response = get("/api/v1/games/1")

    assert response.status_code == 404
    assert response.json() == {
        "error": {"code": "game_not_found", "message": "Game not found."}
    }
