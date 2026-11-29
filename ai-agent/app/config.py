from functools import lru_cache

from pydantic import Field, SecretStr
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """All configuration comes from environment variables. No secrets in code."""

    model_config = SettingsConfigDict(env_prefix="AGENT_", env_file=".env", extra="ignore")

    llm_provider: str = "openai"  # provider is pluggable; never hardcode a model elsewhere
    llm_model: str = "set-me-in-env"
    llm_api_key: SecretStr = SecretStr("")
    redis_url: str = "redis://localhost:6379/0"
    max_repair_attempts: int = Field(default=3, ge=1)
    repair_min_confidence: float = Field(default=0.8, ge=0.0, le=1.0)


@lru_cache
def get_settings() -> Settings:
    return Settings()
