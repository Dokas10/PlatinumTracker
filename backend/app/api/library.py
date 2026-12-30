from typing import Literal
from uuid import UUID

from fastapi import APIRouter, Depends, Request, Response
from fastapi.responses import JSONResponse
from fastapi.security import HTTPAuthorizationCredentials
from pydantic import BaseModel

from app.api.auth import AuthApiError, _HttpsAuthRoute, _utc_timestamp, bearer_scheme
from app.auth_errors import InvalidSessionError
from app.persistence.library_repository import InvalidCursor, SnapshotChanged
from app.services.library import InvalidLimit, LibraryService


class LibraryItem(BaseModel):
    app_id: int
    name: str
    playtime_minutes: int = 0
    last_played_at: None = None
    artwork_url: None = None
    support_status: Literal["supported", "unsupported"]
    support_label: Literal["Not yet supported"] | None


class LastRefresh(BaseModel):
    outcome: Literal["success", "failed"]
    data_status: Literal["available", "unavailable"]
    checked_at: str


class LibraryResponse(BaseModel):
    data_source: Literal["synthetic"] = "synthetic"
    data_status: Literal["available"] | None
    items: list[LibraryItem] | None
    next_cursor: str | None
    snapshot_id: UUID | None
    synced_at: str | None
    snapshot_is_stale: bool | None
    last_refresh: LastRefresh | None


def create_library_router(service: LibraryService) -> APIRouter:
    router = APIRouter(route_class=_HttpsAuthRoute)

    @router.get("/api/v1/library", response_model=LibraryResponse)
    def library(
        request: Request, response: Response,
        snapshot_id: str | None = None, cursor: str | None = None, limit: str = "50",
        credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
    ):
        if credentials is None or credentials.scheme.lower() != "bearer":
            raise InvalidSessionError
        query = request.query_params
        if len(query.getlist("limit")) > 1:
            limit = ""
        if len(query.getlist("cursor")) > 1 or len(query.getlist("snapshot_id")) > 1:
            cursor = ""
        try:
            page = service.read(credentials.credentials, snapshot_id, cursor, limit)
        except InvalidLimit:
            raise AuthApiError(400, "invalid_limit", "The page limit must be between 1 and 100.") from None
        except InvalidCursor:
            raise AuthApiError(400, "invalid_cursor", "The Library cursor is invalid.") from None
        except SnapshotChanged as changed:
            return JSONResponse(
                status_code=409, headers={"Cache-Control": "no-store"},
                content={"error": {
                    "code": "snapshot_changed", "message": "The Library snapshot has changed.",
                    "current_snapshot_id": changed.current,
                }},
            )
        response.headers["Cache-Control"] = "no-store"
        available = page.snapshot_id is not None
        checked = _utc_timestamp(page.checked_at_ms) if page.checked_at_ms is not None else None
        return LibraryResponse(
            data_status="available" if available else None,
            items=None if page.items is None else [
                LibraryItem(
                    app_id=game.app_id, name=game.name, support_status=game.support_status,
                    support_label=None if game.support_status == "supported" else "Not yet supported",
                ) for game in page.items
            ],
            next_cursor=page.next_cursor, snapshot_id=page.snapshot_id,
            synced_at=checked if available else None,
            snapshot_is_stale=False if available else None,
            last_refresh=None if checked is None else LastRefresh(
                outcome="success" if available else "failed",
                data_status="available" if available else "unavailable", checked_at=checked,
            ),
        )

    return router
