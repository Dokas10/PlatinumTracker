"""BC.0.1. Synthetic observations only. No provider, storage or account access."""
from dataclasses import dataclass
from enum import StrEnum
from hashlib import sha256


class Status(StrEnum):
    COMPLETE = "complete"
    EMPTY = "empty"
    PRIVATE = "private"
    UNAVAILABLE = "unavailable"
    UNSUPPORTED = "unsupported"
    STALE = "stale"
    PARTIAL = "partial"
    CONTRADICTORY = "contradictory"


class Access(StrEnum):
    OWNED = "owned"
    TEMPORARY = "temporary"
    UNKNOWN = "unknown"


def access(visibility: Status, claims: tuple[Access, ...]) -> Access:
    """One title only. Presence alone supplies no claim."""
    if type(claims) is not tuple:
        return Access.UNKNOWN
    if visibility is Status.COMPLETE and len(claims) == 1 and type(claims[0]) is Access:
        return claims[0]
    return Access.UNKNOWN


def set_id(names: tuple[str, ...]) -> str:
    """D93 v1, scoped externally by game. Preserve the original Unicode spelling."""
    if type(names) is not tuple:
        raise ValueError("Invalid collection")
    encoded = set()
    for name in names:
        if type(name) is not str or not name.strip():
            raise ValueError("Invalid identifier")
        try:
            raw = name.encode("utf-8")
        except UnicodeError:
            raise ValueError("Invalid identifier") from None
        if raw in encoded:
            raise ValueError("Duplicate identifier")
        encoded.add(raw)
    digest = sha256(b"PT-SET-v1\x00")
    for raw in sorted(encoded):
        digest.update(len(raw).to_bytes(8, "big"))
        digest.update(raw)
    return digest.hexdigest()


@dataclass(frozen=True)
class Schema:
    status: Status
    base: tuple[str, ...]
    dlc: tuple[str, ...]
    covers_all_dlc: bool
    age_seconds: int


@dataclass(frozen=True)
class Player:
    status: Status
    rows: tuple[tuple[str, bool], ...]


@dataclass(frozen=True)
class Assessment:
    status: Status
    identity: str | None = None
    unlocked: int | None = None
    total: int | None = None


def assess(schema: Schema, player: Player) -> Assessment:
    """Inputs describe the same synthetic game. No historical milestones are written."""
    invalid = Assessment(Status.CONTRADICTORY)
    for source in (schema, player):
        if type(source.status) is not Status:
            return invalid
    if type(schema.base) is not tuple or type(schema.dlc) is not tuple or type(player.rows) is not tuple:
        return invalid
    names = schema.base + schema.dlc
    if (schema.status is Status.EMPTY and names) or (player.status is Status.EMPTY and player.rows):
        return invalid
    for status in (schema.status, player.status):
        if status is not Status.COMPLETE:
            return Assessment(status)
    if type(schema.age_seconds) is not int or schema.age_seconds < 0:
        return invalid
    if schema.age_seconds >= 86400:
        return Assessment(Status.STALE)
    if schema.covers_all_dlc is not True:
        return Assessment(Status.PARTIAL)
    if not names:
        return Assessment(Status.EMPTY) if not player.rows else invalid
    try:
        identity = set_id(names)
    except ValueError:
        return invalid
    observed = {}
    for row in player.rows:
        if type(row) is not tuple or len(row) != 2:
            return invalid
        name, unlocked = row
        if type(name) is not str or type(unlocked) is not bool or name in observed:
            return invalid
        observed[name] = unlocked
    expected = set(names)
    if observed.keys() - expected:
        return invalid
    if observed.keys() != expected:
        return Assessment(Status.PARTIAL)
    return Assessment(Status.COMPLETE, identity, sum(observed.values()), len(names))
