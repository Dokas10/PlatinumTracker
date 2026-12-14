"""HTTP-level health route tests."""

import asyncio

import httpx

from app.main import app


def test_get_health_returns_typed_ok_response() -> None:
    async def get_health() -> httpx.Response:
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://testserver"
        ) as client:
            return await client.get("/health")

    response = asyncio.run(get_health())

    assert response.status_code == 200
    assert response.json() == {"status": "ok"}


def test_health_response_model_is_exposed_in_openapi() -> None:
    async def get_openapi() -> dict:
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://testserver"
        ) as client:
            response = await client.get("/openapi.json")
            response.raise_for_status()
            return response.json()

    schema = asyncio.run(get_openapi())

    operation = schema["paths"]["/health"]["get"]
    assert operation["responses"]["200"]["content"]["application/json"]["schema"]["$ref"].endswith(
        "/HealthResponse"
    )
