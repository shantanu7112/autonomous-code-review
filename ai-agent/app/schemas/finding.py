from enum import Enum
from uuid import uuid4

from pydantic import BaseModel, Field, model_validator


class Severity(str, Enum):
    CRITICAL = "CRITICAL"
    HIGH = "HIGH"
    MEDIUM = "MEDIUM"
    LOW = "LOW"
    INFO = "INFO"


class Category(str, Enum):
    CORRECTNESS = "CORRECTNESS"
    SECURITY = "SECURITY"
    PERFORMANCE = "PERFORMANCE"
    MAINTAINABILITY = "MAINTAINABILITY"
    TESTING = "TESTING"


class Finding(BaseModel):
    id: str = Field(default_factory=lambda: str(uuid4()))
    file_path: str = Field(min_length=1)
    line_start: int = Field(ge=1)
    line_end: int = Field(ge=1)
    title: str = Field(min_length=1)
    description: str = Field(min_length=1)
    category: Category
    severity: Severity
    confidence: float = Field(ge=0.0, le=1.0)
    evidence: str = ""
    suggested_fix: str = ""
    auto_repairable: bool = False
    source: str = Field(min_length=1)  # e.g. "semgrep", "bandit", "llm"

    @model_validator(mode="after")
    def _check_range(self) -> "Finding":
        if self.line_end < self.line_start:
            raise ValueError("line_end must be >= line_start")
        return self
