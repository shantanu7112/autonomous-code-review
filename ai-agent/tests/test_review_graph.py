from app.graphs.review_graph import build_review_graph
from app.schemas.finding import Severity

from tests.test_classification import make


def test_no_findings_goes_straight_to_save():
    out = build_review_graph().invoke({"review_session_id": "s1", "findings": []})
    assert out["status"] == "COMPLETED"
    assert out.get("repair_queue") == []


def test_missing_optional_keys_or_empty_state_does_not_raise():
    # Calling invoke with empty dict or missing findings key
    out = build_review_graph().invoke({})
    assert out["status"] == "COMPLETED"
    assert out.get("findings") == []
    assert out.get("repair_queue") == []


def test_eligible_finding_takes_repair_branch_then_saves():
    out = build_review_graph().invoke({"review_session_id": "s1", "findings": [make()]})
    assert len(out["repair_queue"]) == 1
    assert out["status"] == "COMPLETED"


def test_duplicate_findings_are_normalized_keeping_highest_confidence():
    f1, f2 = make(confidence=0.7), make(confidence=0.95)
    out = build_review_graph().invoke({"review_session_id": "s1", "findings": [f1, f2]})
    assert len(out["findings"]) == 1
    assert out["findings"][0].confidence == 0.95


def test_same_title_different_line_ranges_not_merged():
    f1 = make(line_start=1, line_end=5, title="Bug")
    f2 = make(line_start=10, line_end=15, title="Bug")
    out = build_review_graph().invoke({"review_session_id": "s1", "findings": [f1, f2]})
    assert len(out["findings"]) == 2


def test_critical_finding_is_reported_and_not_queued_for_repair():
    critical = make(severity=Severity.CRITICAL, confidence=0.99)
    out = build_review_graph().invoke({"review_session_id": "s1", "findings": [critical]})
    assert len(out["findings"]) == 1
    assert out["repair_queue"] == []
    assert out["status"] == "COMPLETED"
