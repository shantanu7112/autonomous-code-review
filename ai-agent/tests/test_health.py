from unittest.mock import AsyncMock, patch

import pytest
from fastapi.testclient import TestClient
from pydantic import ValidationError

from app.config import Settings
from app.main import app
from app.services.llm import FakeLLMProvider, LLMProvider, get_llm_provider
from app.services.redis_client import redis_client


def test_health_returns_200_without_redis():
    with patch.object(redis_client, "ping", new=AsyncMock(return_value=False)):
        client = TestClient(app)
        r = client.get("/health")
        assert r.status_code == 200
        assert r.json() == {"status": "UP", "service": "ai-agent"}


def test_ready_returns_200_when_redis_up():
    with patch.object(redis_client, "ping", new=AsyncMock(return_value=True)):
        client = TestClient(app)
        r = client.get("/ready")
        assert r.status_code == 200
        data = r.json()
        assert data["status"] == "UP"
        assert data["components"]["redis"] == "UP"


def test_ready_returns_503_when_redis_down():
    with patch.object(redis_client, "ping", new=AsyncMock(return_value=False)):
        client = TestClient(app)
        r = client.get("/ready")
        assert r.status_code == 503
        data = r.json()
        assert data["status"] == "DOWN"
        assert data["components"]["redis"] == "DOWN"


def test_request_id_middleware_propagation_and_generation():
    client = TestClient(app)

    # 1. Propagate valid request ID
    valid_id = "req-12345_abc-xyz"
    r = client.get("/health", headers={"X-Request-Id": valid_id})
    assert r.status_code == 200
    assert r.headers["X-Request-Id"] == valid_id

    # 2. Generate UUID when absent
    r_absent = client.get("/health")
    assert r_absent.status_code == 200
    gen_id = r_absent.headers["X-Request-Id"]
    assert len(gen_id) >= 10

    # 3. Replace overlong or unsafe ID
    overlong = "a" * 80
    r_overlong = client.get("/health", headers={"X-Request-Id": overlong})
    assert r_overlong.status_code == 200
    assert r_overlong.headers["X-Request-Id"] != overlong

    # 4. Replace control characters
    unsafe = "test\r\ninjection"
    r_unsafe = client.get("/health", headers={"X-Request-Id": unsafe})
    assert r_unsafe.status_code == 200
    assert "\r" not in r_unsafe.headers["X-Request-Id"]


def test_unhandled_exception_returns_consistent_json_without_traceback():
    client = TestClient(app, raise_server_exceptions=False)

    with patch.object(redis_client, "ping", side_effect=RuntimeError("Secret internal database failure")):
        r = client.get("/ready")
        assert r.status_code == 500
        data = r.json()
        assert data["status"] == 500
        assert data["title"] == "Internal Server Error"
        assert "Secret internal database failure" not in r.text
        assert "traceback" not in r.text
        assert "Traceback" not in r.text
        assert "X-Request-Id" in r.headers


def test_settings_validation_and_secret_masking():
    # 1. Defaults load
    s = Settings(_env_file=None)
    assert s.max_repair_attempts == 3
    assert s.repair_min_confidence == 0.8

    # 2. Secret masking in repr
    s_secret = Settings(llm_api_key="sk-real-super-secret-key-12345")
    assert "sk-real-super-secret-key-12345" not in repr(s_secret)
    assert "**********" in repr(s_secret)

    # 3. Invalid max_repair_attempts (< 1)
    with pytest.raises(ValidationError):
        Settings(max_repair_attempts=0)

    # 4. Invalid repair_min_confidence outside 0..1
    with pytest.raises(ValidationError):
        Settings(repair_min_confidence=1.5)

    with pytest.raises(ValidationError):
        Settings(repair_min_confidence=-0.1)


@pytest.mark.asyncio
async def test_llm_provider_selection_and_fake_provider():
    # 1. FakeLLMProvider satisfies LLMProvider interface
    fake = FakeLLMProvider(fixed_response="Custom test response")
    assert isinstance(fake, LLMProvider)
    result = await fake.complete("test prompt")
    assert result == "Custom test response"
    assert len(fake.call_history) == 1

    # 2. Config-driven factory selection
    s_fake = Settings(llm_provider="fake")
    provider = get_llm_provider(s_fake)
    assert isinstance(provider, LLMProvider)

    # 3. Unknown provider name raises clear ValueError
    s_invalid = Settings(llm_provider="unsupported-vendor-xyz")
    with pytest.raises(ValueError, match="Unknown LLM provider: 'unsupported-vendor-xyz'"):
        get_llm_provider(s_invalid)
