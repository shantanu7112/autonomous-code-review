from dataclasses import dataclass

from app.schemas.finding import Finding, Severity


@dataclass(frozen=True)
class RepairPolicy:
    """Default policy from the spec; every threshold is configurable."""

    min_confidence: float = 0.8
    needs_validation_confidence: float = 0.5
    max_auto_severity_rank: int = 3  # up to MEDIUM may be auto-repaired


_RANK = {Severity.CRITICAL: 0, Severity.HIGH: 1, Severity.MEDIUM: 2, Severity.LOW: 3, Severity.INFO: 4}


def classify(finding: Finding, policy: RepairPolicy = RepairPolicy()) -> str:
    """Return one of: REPAIR, NEEDS_VALIDATION, REPORT_ONLY.

    A finding is never dropped because of low confidence; it is only denied automatic repair.
    CRITICAL findings are always surfaced and never auto-repaired without human approval.
    """
    if finding.severity == Severity.CRITICAL:
        return "REPORT_ONLY"
    if not finding.auto_repairable:
        return "REPORT_ONLY"
    if finding.confidence >= policy.min_confidence and _RANK[finding.severity] <= policy.max_auto_severity_rank:
        return "REPAIR"
    if finding.confidence >= policy.needs_validation_confidence:
        return "NEEDS_VALIDATION"
    return "REPORT_ONLY"
