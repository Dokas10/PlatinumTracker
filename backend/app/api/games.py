"""Public game catalog API backed by deterministic pilot fixtures."""

from typing import Literal

from fastapi import APIRouter
from fastapi.responses import JSONResponse
from pydantic import BaseModel

from ..catalog import FixtureGameCatalogRepository, GameCatalogRepository


class CatalogGameResponse(BaseModel):
    app_id: int
    name: str
    artwork_url: None = None
    metadata_updated_at: None = None


class GameCatalogListResponse(BaseModel):
    data_source: Literal["fixture"]
    items: list[CatalogGameResponse]


class GameCatalogDetailResponse(BaseModel):
    data_source: Literal["fixture"]
    game: CatalogGameResponse


class CatalogErrorDetail(BaseModel):
    code: str
    message: str


class CatalogError(BaseModel):
    error: CatalogErrorDetail


def create_game_catalog_router(
    repository: GameCatalogRepository | None = None,
) -> APIRouter:
    catalog = repository or FixtureGameCatalogRepository()
    router = APIRouter(prefix="/api/v1/games", tags=["game-catalog"])

    @router.get("", response_model=GameCatalogListResponse)
    def list_games() -> GameCatalogListResponse:
        return GameCatalogListResponse(
            data_source="fixture",
            items=[
                CatalogGameResponse(app_id=game.app_id, name=game.name)
                for game in catalog.list_games()
            ],
        )

    @router.get(
        "/{app_id}",
        response_model=GameCatalogDetailResponse,
        responses={404: {"model": CatalogError}},
    )
    def get_game(app_id: int) -> GameCatalogDetailResponse | JSONResponse:
        game = catalog.get_game(app_id)
        if game is None:
            return JSONResponse(
                status_code=404,
                content={"error": {"code": "game_not_found", "message": "Game not found."}},
            )

        return GameCatalogDetailResponse(
            data_source="fixture",
            game=CatalogGameResponse(app_id=game.app_id, name=game.name),
        )

    return router
