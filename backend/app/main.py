"""FastAPI entry point for the minimal backend foundation."""

from fastapi import FastAPI

from .api.achievement_catalog import create_achievement_catalog_router
from .api.games import create_game_catalog_router
from .api.health import router as health_router

app = FastAPI(title="Platinum Tracker API", version="1.0.0")
app.include_router(health_router)
app.include_router(create_game_catalog_router())
app.include_router(create_achievement_catalog_router())
