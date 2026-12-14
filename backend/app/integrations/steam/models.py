"""Typed values returned by the Steam provider boundary."""

from dataclasses import dataclass
from typing import Literal, Protocol

DataStatus = Literal["fixture", "available", "private", "unavailable"]


@dataclass(frozen=True, slots=True)
class SteamGame:
    app_id: int
    name: str
    playtime_minutes: int | None = None


@dataclass(frozen=True, slots=True)
class SteamAchievement:
    """Achievement definition data; deliberately separate from player progress."""

    api_name: str
    name: str | None = None
    description: str | None = None
    icon_url: str | None = None
    hidden: bool = False
    display_order: int = 0


@dataclass(frozen=True, slots=True)
class SteamPlayerAchievement:
    api_name: str
    unlocked: bool | None = None
    unlock_time: str | None = None


@dataclass(frozen=True, slots=True)
class LibraryResult:
    data_status: DataStatus
    games: tuple[SteamGame, ...] | None
    fixture_only: bool


@dataclass(frozen=True, slots=True)
class AchievementSchemaResult:
    app_id: int
    data_status: DataStatus
    achievements: tuple[SteamAchievement, ...]
    fixture_only: bool


@dataclass(frozen=True, slots=True)
class PlayerAchievementsResult:
    app_id: int
    data_status: DataStatus
    achievements: tuple[SteamPlayerAchievement, ...]
    fixture_only: bool


class SteamProvider(Protocol):
    """Provider interface consumed by application services; no network semantics here."""

    def get_library(self) -> LibraryResult: ...

    def get_achievement_schema(self, app_id: int) -> AchievementSchemaResult: ...

    def get_player_achievements(self, app_id: int) -> PlayerAchievementsResult: ...
