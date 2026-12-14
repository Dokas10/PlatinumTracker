"""Typed catalog records in the initial backend foundation."""

from dataclasses import dataclass
from datetime import datetime


@dataclass(frozen=True, slots=True)
class Game:
    app_id: int
    name: str
    metadata_updated_at: datetime | None = None


@dataclass(frozen=True, slots=True)
class AchievementDefinition:
    app_id: int
    api_name: str
    name: str | None = None
    description: str | None = None
    schema_updated_at: datetime | None = None
