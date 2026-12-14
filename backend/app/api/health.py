"""Process health route; it does not imply Steam or database readiness."""

from fastapi import APIRouter

from .health_contract import HealthResponse, health_payload

router = APIRouter()


@router.get("/health", response_model=HealthResponse)
def health() -> HealthResponse:
    """Report that the API process can serve requests."""
    return health_payload()
