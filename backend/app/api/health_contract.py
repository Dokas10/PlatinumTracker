"""Typed response contract for process health."""

from typing import Literal
from pydantic import BaseModel


class HealthResponse(BaseModel):
    status: Literal["ok"]


def health_payload() -> HealthResponse:
    """Return process liveness only; it does not assert provider readiness."""
    return HealthResponse(status="ok")
