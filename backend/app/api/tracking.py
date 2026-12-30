"""D87–D91 authenticated synthetic Tracking, with collection-wide preconditions."""
import json
import re
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Request, Response
from fastapi.security import HTTPAuthorizationCredentials
from pydantic import BaseModel, ConfigDict, Field

from app.api.auth import AuthApiError, _HttpsAuthRoute, _utc_timestamp, bearer_scheme
from app.auth_errors import InvalidSessionError
from app.persistence.tracking_repository import TrackingList, TrackingRepository
from app.services.auth import AuthService
from app.services.tracking import TrackingService

State = Literal["active", "paused", "archived"]
AppId = Annotated[int, Field(strict=True, gt=0, le=2**63 - 1)]


class Change(BaseModel):
    model_config = ConfigDict(extra="forbid")
    state: State | None = None
    pause_app_id: AppId | None = None


class Order(BaseModel):
    model_config = ConfigDict(extra="forbid")
    app_ids: list[AppId]


class Item(BaseModel):
    app_id: int
    state: State
    support_status: Literal["supported", "unsupported"]
    added_at: str
    position: int


class Collection(BaseModel):
    data_source: Literal["synthetic"] = "synthetic"
    items: list[Item]


class Entry(BaseModel):
    data_source: Literal["synthetic"] = "synthetic"
    item: Item


def _invalid() -> AuthApiError:
    return AuthApiError(400, "invalid_request", "The Tracking request is invalid.")


def _object(pairs: list[tuple[str, object]]) -> dict:
    fields = dict(pairs)
    if len(fields) != len(pairs) or None in fields.values():
        raise _invalid()
    return fields


def _version(request: Request) -> str:
    values = request.headers.getlist("if-match")
    if not values:
        raise AuthApiError(428, "tracking_version_required", "A Tracking version is required.")
    # One strong opaque entity tag. Unknown but well-formed tags reach the 412 check.
    if len(values) != 1 or not re.fullmatch(r'"[!\x23-\x7e\x80-\xff]*"', values[0]):
        raise _invalid()
    return values[0][1:-1]


def _app_id(value: str) -> int:
    if not re.fullmatch("[1-9][0-9]{0,18}", value) or int(value) >= 2**63:
        raise _invalid()
    return int(value)


def _headers(response: Response, tracking: TrackingList) -> None:
    response.headers["ETag"] = f'"{tracking.version}"'
    response.headers["Cache-Control"] = "no-store"


def _collection(response: Response, tracking: TrackingList) -> Collection:
    _headers(response, tracking)
    return Collection(items=[
        Item(app_id=item.app_id, state=item.state, position=index,
             added_at=_utc_timestamp(item.added_at_ms),
             support_status="supported" if item.supported else "unsupported")
        for index, item in enumerate(tracking.items)
    ])


def _mutation_schema(model: type[BaseModel] | None = None) -> dict:
    # Parse after authentication, but still describe the wire format to clients.
    extra = {"parameters": [{
        "name": "If-Match", "in": "header", "required": True,
        "description": "One strong quoted ETag from the Tracking collection.",
        "schema": {"type": "string"},
    }]}
    if model is not None:
        schema = model.model_json_schema()
        if model is Change:
            # Omission is valid. Explicit null is rejected by the JSON parser.
            for name, field in schema["properties"].items():
                schema["properties"][name] = next(
                    variant for variant in field["anyOf"] if variant["type"] != "null"
                )
        else:
            schema["properties"]["app_ids"]["uniqueItems"] = True
        extra["requestBody"] = {
            "required": model is Order, "content": {"application/json": {"schema": schema}}
        }
    return extra


def create_tracking_router(auth: AuthService) -> APIRouter:
    router = APIRouter(prefix="/api/v1/me/tracked-games", route_class=_HttpsAuthRoute)
    service = TrackingService(TrackingRepository(auth.library.repository))

    def authenticated(request: Request, credentials: HTTPAuthorizationCredentials | None
                      = Depends(bearer_scheme)) -> str:
        if credentials is None or len(request.headers.getlist("authorization")) != 1:
            raise InvalidSessionError
        # Reject invalid sessions before parsing. The transaction rechecks under lock.
        auth.authenticate(credentials.credentials)
        return credentials.credentials

    async def payload(request: Request, token: str = Depends(authenticated)) -> dict:
        raw = await request.body()
        if request.query_params or (raw and request.method != "PUT"):
            raise _invalid()
        if not raw:
            return {}
        types = request.headers.getlist("content-type")
        if len(types) != 1 or types[0].partition(";")[0].strip().lower() != "application/json":
            raise _invalid()
        try:
            body = json.loads(raw.decode("utf-8"), object_pairs_hook=_object)
        except (ValueError, RecursionError):
            raise _invalid() from None
        if not isinstance(body, dict):
            raise _invalid()
        return body

    @router.get("")
    def read(response: Response, token: str = Depends(authenticated),
             _body: dict = Depends(payload)) -> Collection:
        return _collection(response, service.repository.read(token))

    @router.put("/order", openapi_extra=_mutation_schema(Order))
    def reorder(request: Request, response: Response, token: str = Depends(authenticated),
                body: dict = Depends(payload)) -> Collection:
        try:
            ids = Order.model_validate(body, strict=True).app_ids
        except ValueError:
            raise _invalid() from None
        if len(ids) != len(set(ids)):
            raise _invalid()
        return _collection(response, service.reorder(token, _version(request), tuple(ids)))

    @router.put("/{app_id}", openapi_extra=_mutation_schema(Change))
    def put(app_id: str, request: Request, response: Response, token: str = Depends(authenticated),
            body: dict = Depends(payload)) -> Entry:
        target = _app_id(app_id)
        try:
            change = Change.model_validate(body, strict=True)
        except ValueError:
            raise _invalid() from None
        result = service.put(token, _version(request), target, change.state,
                             pause_app_id=change.pause_app_id)
        items = _collection(response, result).items
        return Entry(item=next(item for item in items if item.app_id == target))

    @router.delete("/{app_id}", status_code=204, openapi_extra=_mutation_schema())
    def remove(app_id: str, request: Request, token: str = Depends(authenticated),
               _body: dict = Depends(payload)) -> Response:
        target = _app_id(app_id)
        result = service.remove(token, _version(request), target)
        response = Response(status_code=204)
        _headers(response, result)
        return response

    return router
