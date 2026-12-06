import pytest
from pydantic import ValidationError

from app.schemas.finding import Category, Finding, Severity
from app.services.classification import RepairPolicy, classify


def make(**kw) -> Finding:
    base = {
        "file_path": "A.java",
        "line_start": 1,
        "line_end": 1,
        "title": "t",
        "description": "d",
        "category": Category.CORRECTNESS,
        "severity": Severity.MEDIUM,
        "confidence": 0.9,
        "auto_repairable": True,
        "source": "llm",
    }
    base.update(kw)
    return Finding(**base)


def test_high_confidence_low_risk_goes_to_repair():
    assert classify(make()) == "REPAIR"


def test_low_confidence_never_auto_repaired():
    assert classify(make(confidence=0.3)) == "REPORT_ONLY"


def test_medium_confidence_needs_validation():
    assert classify(make(confidence=0.6)) == "NEEDS_VALIDATION"


def test_critical_is_reported_not_auto_repaired():
    assert classify(make(severity=Severity.CRITICAL)) == "REPORT_ONLY"


def test_boundary_values_exact_thresholds():
    # Exactly at min_confidence (0.8) -> REPAIR
    assert classify(make(confidence=0.8)) == "REPAIR"
    # Just below min_confidence (0.799) -> NEEDS_VALIDATION
    assert classify(make(confidence=0.799)) == "NEEDS_VALIDATION"
    # Exactly at needs_validation_confidence (0.5) -> NEEDS_VALIDATION
    assert classify(make(confidence=0.5)) == "NEEDS_VALIDATION"
    # Just below needs_validation_confidence (0.499) -> REPORT_ONLY
    assert classify(make(confidence=0.499)) == "REPORT_ONLY"


def test_every_severity_classification():
    assert classify(make(severity=Severity.CRITICAL, confidence=1.0)) == "REPORT_ONLY"
    assert classify(make(severity=Severity.HIGH, confidence=0.9)) == "REPAIR"
    assert classify(make(severity=Severity.MEDIUM, confidence=0.9)) == "REPAIR"
    assert classify(make(severity=Severity.LOW, confidence=0.9)) == "REPAIR"
    assert classify(make(severity=Severity.INFO, confidence=0.9)) == "NEEDS_VALIDATION"


def test_auto_repairable_false_always_report_only():
    assert classify(make(confidence=1.0, auto_repairable=False)) == "REPORT_ONLY"


def test_custom_policy_overrides():
    strict_policy = RepairPolicy(min_confidence=0.95, needs_validation_confidence=0.8)
    assert classify(make(confidence=0.9), policy=strict_policy) == "NEEDS_VALIDATION"
    assert classify(make(confidence=0.7), policy=strict_policy) == "REPORT_ONLY"
    assert classify(make(confidence=0.96), policy=strict_policy) == "REPAIR"


def test_finding_schema_validation():
    # Invalid line ranges
    with pytest.raises(ValidationError):
        make(line_start=10, line_end=2)

    with pytest.raises(ValidationError):
        make(line_start=0, line_end=1)

    # Invalid confidence
    with pytest.raises(ValidationError):
        make(confidence=1.5)

    with pytest.raises(ValidationError):
        make(confidence=-0.1)

    # Empty required strings
    with pytest.raises(ValidationError):
        make(file_path="")

    with pytest.raises(ValidationError):
        make(title="")

    with pytest.raises(ValidationError):
        make(description="")

    with pytest.raises(ValidationError):
        make(source="")

    # Unknown enum values
    with pytest.raises(ValidationError):
        make(severity="SUPER_CRITICAL")

    with pytest.raises(ValidationError):
        make(category="MAGIC")


def test_finding_json_roundtrip_preserves_fields():
    original = make(evidence="sample trace", suggested_fix="x = 1;")
    json_str = original.model_dump_json()
    restored = Finding.model_validate_json(json_str)

    assert restored.id == original.id
    assert restored.file_path == original.file_path
    assert restored.line_start == original.line_start
    assert restored.line_end == original.line_end
    assert restored.title == original.title
    assert restored.description == original.description
    assert restored.category == original.category
    assert restored.severity == original.severity
    assert restored.confidence == original.confidence
    assert restored.evidence == original.evidence
    assert restored.suggested_fix == original.suggested_fix
    assert restored.auto_repairable == original.auto_repairable
    assert restored.source == original.source
