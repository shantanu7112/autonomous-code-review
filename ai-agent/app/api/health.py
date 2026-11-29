from fastapi import APIRouter, status
from fastapi.responses import JSONResponse

from app.services.redis_client import redis_client

router = APIRouter()


@router.get("/health")
def health() -> dict[str, str]:
    """Liveness probe: returns 200 without checking external dependencies."""
    return {"status": "UP", "service": "ai-agent"}


@router.get("/ready")
async def ready() -> JSONResponse:
    """Readiness probe: validates connectivity to Redis."""
    redis_ok = await redis_client.ping(timeout=2.0)
    component_status = "UP" if redis_ok else "DOWN"

    body = {
        "status": component_status,
        "components": {
            "redis": component_status,
        },
    }

    if not redis_ok:
        return JSONResponse(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, content=body)

    return JSONResponse(status_code=status.HTTP_200_OK, content=body)
