# System Architecture (Phase 1 Foundation)

This document describes the high-level architecture, service boundaries, communication patterns, and security perimeter for the **Autonomous AI Code Review & Repair System**.

---

## 1. System Overview & Component Diagram

```mermaid
flowchart TD
    subgraph External["External Clients & Services"]
        GH[GitHub Webhooks]
        Browser[User Web Browser]
    end

    subgraph Edge["Edge & Frontend Tier"]
        UI["Frontend Service (Nginx / React SPA)<br/>Port 3000"]
    end

    subgraph Core["Core Application Tier"]
        BE["Backend Core API (Spring Boot 3.3 / Java 21)<br/>Port 8080"]
        AG["AI Agent Service (FastAPI / LangGraph / Python 3.12)<br/>Port 8001"]
    end

    subgraph Data["Persistence & State Tier"]
        PG[("PostgreSQL 16 Relational DB<br/>Port 5432")]
        RD[("Redis 7 Cache & Message Broker<br/>Port 6379")]
    end

    subgraph Execution["Hardened Sandbox Tier"]
        SB["Docker Sandbox Runner<br/>(cap-drop ALL, no-network, non-root)"]
    end

    GH -->|"POST /api/v1/webhooks/github<br/>(HMAC-SHA256 verified)"| BE
    Browser -->|"HTTP / (Static Assets)"| UI
    UI -->|"Proxy /api/* requests"| BE

    BE -->|"JDBC / Flyway Migrations"| PG
    BE -->|"Spring Data Redis / Health"| RD
    BE -->|"REST Probe /api/v1/system/status"| AG

    AG -->|"Async Redis Client"| RD
    AG -.->|"Future LLM Provider Calls<br/>(Abstracted in Phase 1)"| ExtLLM[LLM API]
    AG -.->|"Test Execution (Phase 2)"| SB
```

---

## 2. Component Boundaries & Responsibilities

### 2.1 Backend Core API (`backend/`)
- **Technology Stack:** Spring Boot 3.3.2, Java 21, Maven.
- **Responsibilities:**
  - Ingests and verifies GitHub webhook payloads (`X-Hub-Signature-256`) before deserializing request bodies.
  - Enforces request body buffer limits (25 MB, GitHub's own maximum; HTTP 413 on overflow).
  - Records each webhook, the pull request state and a queued review job in one transaction. Duplicate and out-of-order events are ignored, and a new commit supersedes unfinished reviews of older ones.
  - Runs review jobs in a background worker (`ReviewWorker`). PostgreSQL holds the queue; Redis only wakes workers early, and they also poll, so losing Redis delays jobs but never loses them. Each running job holds a lease renewed by a heartbeat. If the worker crashes, the lease expires and the job is run again. Failed jobs are retried with increasing delays, then marked `FAILED`. The worker stays off until a GitHub App is configured.
  - Calls GitHub as a GitHub App with read-only access. Each job stores the files changed by its commit, checking before and after that the commit is still the latest.
  - Compares its records with GitHub at startup and every 10 minutes (`GithubSync`), because GitHub does not resend webhooks that fail.
  - Signs users in with GitHub. The session cookie is HTTP-only, changes need a CSRF token, and GitHub tokens stay in the server's memory, so restarting the backend signs everyone out.
  - Shows each user only the repositories GitHub lists for them. The answer is reused for 5 minutes; if GitHub cannot be asked, access is refused.
  - Exposes `/api/v1/system/status` aggregating health across backend, database, Redis, and AI agent with a bounded 2-second timeout.
  - Exposes Spring Boot Actuator probes: `/actuator/health/liveness` and `/actuator/health/readiness` (grouping DB and Redis).
  - Injects and propagates `X-Request-Id` correlation IDs across all requests, logging MDC contexts, and error responses.
  - Returns RFC 7807 `ProblemDetail` structures for all client and server exceptions, suppressing stack traces.
  - Applies Flyway database migrations (`V1__init_schema.sql`, `V2__updated_at_trigger.sql`).

### 2.2 AI Agent Service (`ai-agent/`)
- **Technology Stack:** FastAPI, Python 3.12, LangGraph, Pydantic v2.
- **Responsibilities:**
  - Exposes lightweight `/health` (liveness) and `/ready` (verifies Redis connection) endpoints.
  - Implements asynchronous Redis client with clean FastAPI lifespan management.
  - Validates settings at startup, failing fast on invalid thresholds and masking `AGENT_LLM_API_KEY` in logs and repr.
  - Provides `LLMProvider` abstraction with `FakeLLMProvider` for isolated, offline testing.
  - Orchestrates review graphs and findings classification policies without network egress.

### 2.3 Frontend Dashboard (`frontend/`)
- **Technology Stack:** React 18, Vite 5, TypeScript 5, Tailwind CSS, TanStack Query.
- **Responsibilities:**
  - Overview dashboard rendering 4 status cards (Backend, Database, Redis, AI Agent).
  - Handles loading states, partial failure states (mixed UP/DOWN), and connection failures (`role="alert"`).
  - Configurable 15-second polling interval with manual refresh triggers.
  - Accessible landmarks, focusable navigation, skip link, and responsive layout down to 360px viewport.
  - Dedicated 404 Not Found route handling unknown paths.

### 2.4 Sandbox Execution Runner (`sandbox/`)
- **Technology Stack:** Python 3.12, Docker CLI runner.
- **Responsibilities:**
  - Builds hardened container arguments for running untrusted repository code.
  - Enforces mandatory isolation constraints:
    - `--network none` (complete network isolation)
    - `--cap-drop ALL` (drops all Linux capabilities)
    - `--security-opt no-new-privileges`
    - `--read-only` root filesystem with bounded `--tmpfs /tmp:rw,noexec,nosuid,size=64m`
    - Strict resource bounds: `--memory`, `--memory-swap`, `--cpus`, `--pids-limit`
    - Non-root user execution (`-u 10001:10001`).

---

## 3. Communication & Security Invariants

1. **Defense in Depth**: Untrusted code from pull requests will execute **only** within ephemeral sandbox containers running `--network none`.
2. **Fail-Closed Webhook Verification**: The backend rejects all webhook requests if `GITHUB_WEBHOOK_SECRET` is blank or unset, and rejects mismatched HMAC signatures with HTTP 401 without revealing internal validation errors.
3. **No Secrets in Bundles or Logs**: Sensitive keys are masked in Pydantic models, omitted from backend loggers, and excluded from frontend bundles.
4. **Bounded Latency**: System status probes across downstream dependencies operate concurrently with strict 2-second timeouts to prevent request thread starvation.
