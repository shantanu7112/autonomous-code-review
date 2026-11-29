import asyncio
import logging

import redis.asyncio as aioredis
from redis.asyncio import Redis

logger = logging.getLogger(__name__)


class RedisClientWrapper:
    def __init__(self) -> None:
        self._client: Redis | None = None
        self._url: str | None = None

    async def connect(self, redis_url: str) -> None:
        self._url = redis_url
        self._client = aioredis.from_url(
            redis_url,
            socket_timeout=2.0,
            socket_connect_timeout=2.0,
            decode_responses=True,
        )

    async def close(self) -> None:
        if self._client is not None:
            await self._client.aclose()
            self._client = None

    async def ping(self, timeout: float = 2.0) -> bool:
        if self._client is None and self._url:
            await self.connect(self._url)
        if self._client is None:
            return False
        try:
            res = await asyncio.wait_for(self._client.ping(), timeout=timeout)
            return bool(res)
        except (aioredis.RedisError, TimeoutError, OSError) as e:
            logger.warning("Redis ping probe failed: %s", e)
            return False

    @property
    def client(self) -> Redis | None:
        return self._client


redis_client = RedisClientWrapper()
