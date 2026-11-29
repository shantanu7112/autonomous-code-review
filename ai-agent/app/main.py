import logging
import uuid
from collections.abc import AsyncGenerator
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException, Request, status
from fastapi.responses import JSONResponse

from app.api.health import router as health_router
from app.config import get_settings
from app.middleware import (
    SAFE_REQUEST_ID_PATTERN,
    RequestIdMiddleware,
    request_id_ctx,
    setup_logging,
)
from app.services.redis_client import redis_client

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI) -> AsyncGenerator[None, None]:
    setup_logging()
    settings = get_settings()
    logger.info("Starting AI Agent service with llm_provider=%s", settings.llm_provider)
    await redis_client.connect(settings.redis_url)
    try:
        yield
    finally:
        logger.info("Shutting down AI Agent service")
        await redis_client.close()


def _resolve_request_id(request: Request) -> str:
    req_id = getattr(request.state, "request_id", None) or request_id_ctx.get()
    if not req_id:
        raw = request.headers.get("X-Request-Id")
        if raw and SAFE_REQUEST_ID_PATTERN.match(raw.strip()):
            req_id = raw.strip()
        else:
            req_id = str(uuid.uuid4())
    return req_id


def create_app() -> FastAPI:
    app = FastAPI(title="Code Review AI Agent Service", version="0.1.0", lifespan=lifespan)

    app.add_middleware(RequestIdMiddleware)

    @app.exception_handler(HTTPException)
    async def http_exception_handler(request: Request, exc: HTTPException) -> JSONResponse:
        req_id = _resolve_request_id(request)
        return JSONResponse(
            status_code=exc.status_code,
            content={
                "title": "HTTP Error",
                "status": exc.status_code,
                "detail": exc.detail,
                "requestId": req_id,
            },
            headers={"X-Request-Id": req_id},
        )

    @app.exception_handler(Exception)
    async def unhandled_exception_handler(request: Request, exc: Exception) -> JSONResponse:
        req_id = _resolve_request_id(request)
        logger.exception("Unhandled error occurred during request processing: %s", exc)
        return JSONResponse(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            content={
                "title": "Internal Server Error",
                "status": 500,
                "detail": "An unexpected error occurred. Please contact support.",
                "requestId": req_id,
            },
            headers={"X-Request-Id": req_id},
        )

    app.include_router(health_router)
    return app


app = create_app()
