from abc import ABC, abstractmethod

from app.config import Settings, get_settings


class LLMProvider(ABC):
    """Abstract interface for LLM operations. All provider calls must go through this."""

    @abstractmethod
    async def complete(self, prompt: str, **kwargs) -> str:
        """Generate text completion for prompt."""


class FakeLLMProvider(LLMProvider):
    """Deterministic fake LLM provider for tests and local development without API keys."""

    def __init__(self, fixed_response: str = "Fake LLM completion response") -> None:
        self.fixed_response = fixed_response
        self.call_history: list[dict] = []

    async def complete(self, prompt: str, **kwargs) -> str:
        self.call_history.append({"prompt": prompt, "kwargs": kwargs})
        return self.fixed_response


def get_llm_provider(settings: Settings | None = None) -> LLMProvider:
    if settings is None:
        settings = get_settings()

    provider = settings.llm_provider.lower().strip()
    if provider in ("fake", "mock", "test"):
        return FakeLLMProvider()
    elif provider in ("openai", "anthropic", "azure"):
        # Returns provider stub (real network calls excluded in Phase 1)
        return FakeLLMProvider(fixed_response=f"Stub response for {provider} model={settings.llm_model}")
    else:
        raise ValueError(f"Unknown LLM provider: '{settings.llm_provider}'")
