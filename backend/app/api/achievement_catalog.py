"""Public fixture-only achievement definitions, separate from player progress."""

from typing import Literal

from fastapi import APIRouter
from fastapi.responses import JSONResponse
from pydantic import BaseModel

from ..integrations.steam.mock_provider import MockSteamProvider
from ..integrations.steam.models import SteamProvider
from .games import CatalogError


class AchievementCatalogItemResponse(BaseModel):
    api_name: str
    display_name: str
    description: str
    icon_url: str | None
    hidden: bool
    display_order: int


class AchievementCatalogResponse(BaseModel):
    data_source: Literal["fixture"]
    schema_status: Literal["fixture"]
    achievements: list[AchievementCatalogItemResponse]


def create_achievement_catalog_router(
    provider: SteamProvider | None = None,
) -> APIRouter:
    steam_provider = provider or MockSteamProvider()
    router = APIRouter(prefix="/api/v1/games", tags=["achievement-catalog"])

    @router.get(
        "/{app_id}/achievements/catalog",
        response_model=AchievementCatalogResponse,
        responses={404: {"model": CatalogError}},
    )
    def get_achievement_catalog(
        app_id: int,
    ) -> AchievementCatalogResponse | JSONResponse:
        schema = steam_provider.get_achievement_schema(app_id)
        if schema.data_status != "fixture":
            return JSONResponse(
                status_code=404,
                content={
                    "error": {
                        "code": "game_not_found",
                        "message": "Game not found.",
                    }
                },
            )

        ordered_achievements = sorted(
            schema.achievements,
            key=lambda achievement: achievement.display_order,
        )
        return AchievementCatalogResponse(
            data_source="fixture",
            schema_status="fixture",
            achievements=[
                AchievementCatalogItemResponse(
                    api_name=achievement.api_name,
                    display_name=achievement.name or achievement.api_name,
                    description=achievement.description or "",
                    icon_url=achievement.icon_url,
                    hidden=achievement.hidden,
                    display_order=achievement.display_order,
                )
                for achievement in ordered_achievements
            ],
        )

    return router
