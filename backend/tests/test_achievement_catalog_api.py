import asyncio

import httpx
from fastapi import FastAPI

from app.api.achievement_catalog import create_achievement_catalog_router
from app.integrations.steam.mock_provider import PILOT_GAMES
from app.integrations.steam.models import AchievementSchemaResult, SteamAchievement
from app.main import app


def get(application: FastAPI, path: str) -> httpx.Response:
    async def request() -> httpx.Response:
        transport = httpx.ASGITransport(app=application)
        async with httpx.AsyncClient(
            transport=transport,
            base_url="http://testserver",
        ) as client:
            return await client.get(path)

    return asyncio.run(request())


def test_pilot_catalog_returns_synthetic_definition_only_contract() -> None:
    for game in PILOT_GAMES:
        response = get(
            app,
            f"/api/v1/games/{game.app_id}/achievements/catalog",
        )

        assert response.status_code == 200
        payload = response.json()
        assert payload["data_source"] == "fixture"
        assert payload["schema_status"] == "fixture"
        assert len(payload["achievements"]) == 1
        achievement = payload["achievements"][0]
        assert set(achievement) == {
            "api_name",
            "display_name",
            "description",
            "icon_url",
            "hidden",
            "display_order",
        }
        assert achievement["api_name"].startswith("FIXTURE_")
        assert "synthetic" in achievement["display_name"].lower()
        assert isinstance(achievement["description"], str)
        assert "synthetic" in achievement["description"].lower()
        assert achievement["icon_url"] is None
        assert achievement["hidden"] is False
        assert achievement["display_order"] == 0
        assert "steam_state" not in achievement
        assert "manual_state" not in achievement


def test_catalog_supports_empty_fixture() -> None:
    class EmptyFixtureProvider:
        def get_achievement_schema(self, app_id: int) -> AchievementSchemaResult:
            if app_id != 620:
                return AchievementSchemaResult(
                    app_id=app_id,
                    data_status="unavailable",
                    achievements=(),
                    fixture_only=True,
                )
            return AchievementSchemaResult(
                app_id=app_id,
                data_status="fixture",
                achievements=(),
                fixture_only=True,
            )

        def get_library(self):
            raise AssertionError("catalog reads must not query a user library")

        def get_player_achievements(self, app_id: int):
            raise AssertionError("catalog reads must not query player progress")

    application = FastAPI()
    application.include_router(
        create_achievement_catalog_router(EmptyFixtureProvider())
    )

    response = get(
        application,
        "/api/v1/games/620/achievements/catalog",
    )

    assert response.status_code == 200
    assert response.json() == {
        "data_source": "fixture",
        "schema_status": "fixture",
        "achievements": [],
    }


def test_catalog_orders_definitions_by_display_order() -> None:
    class OrderedFixtureProvider:
        def get_achievement_schema(self, app_id: int) -> AchievementSchemaResult:
            return AchievementSchemaResult(
                app_id=app_id,
                data_status="fixture",
                achievements=(
                    SteamAchievement("FIXTURE_SECOND", name="Synthetic second", display_order=2),
                    SteamAchievement("FIXTURE_FIRST", name="Synthetic first", display_order=0),
                ),
                fixture_only=True,
            )

        def get_library(self):
            raise AssertionError("catalog reads must not query a user library")

        def get_player_achievements(self, app_id: int):
            raise AssertionError("catalog reads must not query player progress")

    application = FastAPI()
    application.include_router(
        create_achievement_catalog_router(OrderedFixtureProvider())
    )

    response = get(application, "/api/v1/games/620/achievements/catalog")

    assert response.status_code == 200
    achievements = response.json()["achievements"]
    assert [item["api_name"] for item in achievements] == [
        "FIXTURE_FIRST",
        "FIXTURE_SECOND",
    ]


def test_unknown_game_returns_stable_game_not_found_error() -> None:
    response = get(app, "/api/v1/games/1/achievements/catalog")

    assert response.status_code == 404
    assert response.json() == {
        "error": {"code": "game_not_found", "message": "Game not found."}
    }
