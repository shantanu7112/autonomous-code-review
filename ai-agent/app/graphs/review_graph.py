"""Explicit LangGraph state graph for the review workflow.

Phase 1 ships the skeleton: real state schema, real routing, stub node bodies.
Each stub is replaced in a later phase (see docs/PROGRESS.md).
"""
from typing import TypedDict

from langgraph.graph import END, START, StateGraph

from app.schemas.finding import Finding
from app.services.classification import classify


class ReviewState(TypedDict, total=False):
    review_session_id: str
    repo_full_name: str
    commit_sha: str
    diff: str
    findings: list[Finding]
    repair_queue: list[str]  # finding ids eligible for repair
    status: str
    errors: list[str]


def initialize(state: ReviewState) -> ReviewState:
    return {"status": "INITIALIZED", "findings": state.get("findings") or [], "errors": []}


def retrieve_context(state: ReviewState) -> ReviewState:  # Phase 3
    return {}


def run_static_analysis(state: ReviewState) -> ReviewState:  # Phase 3
    return {}


def ai_review(state: ReviewState) -> ReviewState:  # Phase 3
    return {}


def normalize_findings(state: ReviewState) -> ReviewState:
    # Deduplicate on (file, line range, title); keep the highest-confidence copy.
    best: dict[tuple, Finding] = {}
    for f in (state.get("findings") or []):
        key = (f.file_path, f.line_start, f.line_end, f.title.lower())
        if key not in best or f.confidence > best[key].confidence:
            best[key] = f
    return {"findings": list(best.values())}


def classify_findings(state: ReviewState) -> ReviewState:
    queue = [f.id for f in (state.get("findings") or []) if classify(f) == "REPAIR"]
    return {"repair_queue": queue}


def route_after_classify(state: ReviewState) -> str:
    return "generate_patch" if state.get("repair_queue") else "save_findings"


def generate_patch(state: ReviewState) -> ReviewState:  # Phase 4
    return {"status": "REPAIR_PENDING"}


def save_findings(state: ReviewState) -> ReviewState:  # Phase 3: persist via backend API
    return {"status": "COMPLETED"}


def build_review_graph():
    g = StateGraph(ReviewState)
    g.add_node("initialize", initialize)
    g.add_node("retrieve_context", retrieve_context)
    g.add_node("run_static_analysis", run_static_analysis)
    g.add_node("ai_review", ai_review)
    g.add_node("normalize_findings", normalize_findings)
    g.add_node("classify_findings", classify_findings)
    g.add_node("generate_patch", generate_patch)
    g.add_node("save_findings", save_findings)

    g.add_edge(START, "initialize")
    g.add_edge("initialize", "retrieve_context")
    g.add_edge("retrieve_context", "run_static_analysis")
    g.add_edge("run_static_analysis", "ai_review")
    g.add_edge("ai_review", "normalize_findings")
    g.add_edge("normalize_findings", "classify_findings")
    g.add_conditional_edges(
        "classify_findings",
        route_after_classify,
        {"generate_patch": "generate_patch", "save_findings": "save_findings"},
    )
    g.add_edge("generate_patch", "save_findings")  # Phase 4 inserts validate/sandbox/retry loop here
    g.add_edge("save_findings", END)
    return g.compile()
