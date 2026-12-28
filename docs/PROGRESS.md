# Project Progress & Roadmap

## Phase 1: Foundation (COMPLETED)

### Overview
Phase 1 establishes the production-ready foundation for the Autonomous AI Code Review & Repair System. All core services (`backend`, `ai-agent`, `frontend`, `sandbox`, `postgres`, `redis`) are configured, hardened, documented, and backed by comprehensive passing test suites.

### Deliverables Completed
1. **Repository Baseline & Health (Section 5.1):**
   - Repackaged Spring Boot 3.3.2 with `spring-boot-starter-data-redis` and `maven-failsafe-plugin`.
   - Verified Python suites in `ai-agent/` and `sandbox/`.
   - Integrated `ruff check` and `bandit -r app -q` security audits.
   - Built and tested React frontend with Vitest and TypeScript.

2. **Backend Service (Section 5.2):**
   - Configured Spring profiles: `local`, `test`, `prod` (with fail-fast validation in `ProductionConfig.java`).
   - Integrated Redis connectivity with Spring Data Redis and exposed Redis in Actuator health indicators.
   - Enabled Kubernetes liveness and readiness probes (`/actuator/health/readiness` checking DB + Redis).
   - Implemented `/api/v1/system/status` returning `{backend, database, redis, aiAgent, version, timestamp}` with bounded 2s timeouts and non-500 fallback reporting.
   - Configured `GlobalExceptionHandler` returning RFC 7807 `ProblemDetail` for all error codes (400, 401, 403, 404, 405, 413, 415, 500) with zero stack trace leakage.
   - Added `CorrelationIdFilter` for `X-Request-Id` validation, sanitization, MDC logging, and header propagation.
   - Hardened `GithubWebhookController` with 1 MB payload limits, HMAC SHA-256 validation, `ping` handling, and fail-closed security.
   - Added `V2__updated_at_trigger.sql` for automated PostgreSQL `updated_at` trigger maintenance.

3. **AI Agent Service (Section 5.3):**
   - Created `/health` (liveness) and `/ready` (readiness probing Redis).
   - Validated settings via Pydantic v2 with `SecretStr` masking for LLM API keys.
   - Implemented async Redis client with lifespan connection management.
   - Added pure ASGI `RequestIdMiddleware` for request ID propagation and JSON structured logging.
   - Implemented `LLMProvider` abstraction with `FakeLLMProvider` for offline testing.
   - Validated LangGraph review workflow and findings routing.

4. **Sandbox Runner (Section 5.4):**
   - Hardened workspace path normalization and profile injection validation.
   - Tested timeout cleanup with `docker rm -f` and non-zero exit code handling.
   - Hardened Python and Java sandbox Dockerfiles for non-root execution (`runner`, uid 10001).

5. **Frontend Dashboard (Section 5.5):**
   - Developed Overview dashboard showing 4 component status cards (Backend, Database, Redis, AI Agent).
   - Handled loading skeletons, partial failures, error banners (`role="alert"`), and malformed payloads.
   - Configured 15-second auto-refresh and manual refresh button.
   - Added 404 Not Found page and accessible landmarks with keyboard navigation.
   - Configured Axios client with configurable `VITE_API_BASE_URL` and typed error handling.
   - Added Playwright end-to-end smoke test spec and configuration.

6. **Docker Compose & Deployment (Section 5.6):**
   - Configured healthchecks for all 5 services (`postgres`, `redis`, `ai-agent`, `backend`, `frontend`).
   - Enforced deterministic startup ordering with `condition: service_healthy`.
   - Installed `curl` in JRE and Python containers for reliable health probes.
   - Configured non-root container users and named volume `pgdata`.
   - Added comprehensive `.dockerignore` files for all services and root.
   - Validated `docker compose config` succeeds with `.env.example` copied to `.env`.

7. **Continuous Integration (Section 5.7):**
   - Maintained existing jobs (`backend`, `ai-agent`, `sandbox`, `frontend`).
   - Added `compose-smoke` job verifying end-to-end stack startup and status endpoint `UP` assertions.
   - Added non-blocking Trivy filesystem security scanner and npm audit jobs (report-only).

8. **Documentation (Section 5.8):**
   - Authored `docs/Environment-Setup.md`.
   - Authored `docs/Troubleshooting.md`.
   - Authored `docs/database/ER-diagram.md`.
   - Updated `docs/architecture/architecture.md`.

---

## Phase 1 Test Verification Summary

| Test Suite | Total Tests | Passed | Failed | Skipped | Status / Note |
| :--- | :---: | :---: | :---: | :---: | :--- |
| **Backend Unit & Slice** | 37 | 37 | 0 | 0 | PASSED (`mvn -B verify` Surefire; includes 3 new `RedisConfigProfileTest` profile checks) |
| **Backend Integration (`MigrationIT`)** | 7 | 7 | 0 | 0 | PASSED (`mvn -B verify` Failsafe with Testcontainers `1.21.4` against Docker Desktop) |
| **AI Agent (`ai-agent/`)** | 23 | 23 | 0 | 0 | PASSED (`pytest -v`) |
| **AI Agent Security & Lint** | 2 | 2 | 0 | 0 | PASSED (`ruff check .`, `bandit -r app -q`) |
| **Sandbox Unit & Live Container** | 7 | 7 | 0 | 0 | PASSED (`pytest -v` with Docker access, including live container isolation test) |
| **Frontend Unit & RTL** | 8 | 8 | 0 | 0 | PASSED (`npm test`) |
| **Frontend Typecheck & Production Build** | 2 | 2 | 0 | 0 | PASSED (`npx tsc --noEmit`, `npm run build`) |
| **Docker Compose Config & Full Stack** | 5 services | 5 | 0 | 0 | PASSED (`docker compose config --quiet` + `BACKEND_HOST_PORT=18080 docker compose up --build -d --wait`; all 5 services healthy; `/api/v1/system/status` returns all `UP`) |
| **Playwright Smoke Test** | 2 | 0 | 2 | 0 | NOT RUNNABLE LOCALLY (Playwright Chromium headless binary missing from local cache; requires `npx playwright install`) |

### Phase 1 Audit Repairs Applied
- Added `redis>=5.0` to `ai-agent/requirements.txt` and verified clean Docker build & `redis.asyncio` import.
- Removed invalid `${REDIS_URL:#{null}}` fallback from `backend/src/main/resources/application.yml` and added `OptionalRedisUrlEnvironmentPostProcessor` so `REDIS_URL` binds when non-blank and falls back cleanly to `host`/`port` across `local`, `test`, and `prod` profiles.
- Fixed Ruff `I001` import ordering in `ai-agent/tests/test_classification.py`, `test_health.py`, and `test_review_graph.py`.
- Upgraded Testcontainers to `1.21.4` in `backend/pom.xml` for Docker Engine 29.x API compatibility.
- Parameterized backend host port in `docker-compose.yml` (`${BACKEND_HOST_PORT:-8080}:8080`) and updated frontend healthcheck to use `http://127.0.0.1:80/` to avoid Alpine `localhost` IPv6 resolution mismatches.

---

## Phase 2: GitHub Integration & Review Jobs (COMPLETED)

A completed review job means the pull request's changed files were fetched. Nothing is reviewed yet.

### Deliverables Completed
- **GitHub App:** read-only access to code and pull requests, using short-lived installation tokens.
- **Webhooks:** signature check, then the event, pull request state and review job are saved in one transaction. Duplicate and out-of-order events are ignored.
- **Review jobs:** a PostgreSQL queue with leases, heartbeats, retries and crash recovery. Redis only wakes the workers.
- **Sync:** compares records with GitHub at startup and every 10 minutes, to catch missed webhooks.
- **Sign-in and dashboard:** GitHub sign-in, and pages for repositories, pull requests and review jobs. Users see only repositories they can access on GitHub.
- **Database:** migrations `V3__github_integration.sql` and `V4__keep_installations_when_owner_is_deleted.sql`.

### Test Results
49 backend unit, 70 backend integration and 18 frontend tests pass. Sign-in, the sync and a review job were also checked against GitHub itself.

### Security Upgrade
Spring Boot 3.3.2 was out of support, so it was upgraded to 4.1.4, along with React Router 7 and a newer axios. A Trivy scan on 2026-12-28 found no known issues in the backend and frontend libraries the app ships (previously 16 critical and 46 high).

The containers moved to supported versions of nginx and Node.js, and install pending system updates when they are built. The web server image went from 3 critical and 77 high issues to none. All ports are now limited to the computer running the stack, and CI scans the container images as well as the libraries.

### Known Limits
- Real webhook deliveries are untested, because they need a public address. The sync covers for them.
- Sessions are kept in memory, so restarting the backend signs everyone out.
- The Analytics and Settings pages are placeholders.
- The Playwright tests do not run in CI.
- The Python, PostgreSQL and Redis images still have high-severity issues in their Linux packages. Debian has not released fixes, and the PostgreSQL and Redis images have not been rebuilt with Alpine's.

---

## Phase 3: AI Review (NEXT)

Finds bugs in the Java code of a pull request and reports only those it can prove with a failing test. It never changes the repository.

### How a Bug Is Proven
1. The AI lists possible bugs in the changed files and writes a small test for each.
2. The sandbox runs each test on the code before and after the change. Our code judges the result, not the AI.
3. A test that passes before and fails after proves the bug.

New code has no earlier version to compare with, so there the AI must also quote the line in the pull request or docs that says what the code should do. Anything unproven appears only in the dashboard, marked as unproven.

In a trial on 2026-12-28, a bug planted in a copy of `WebhookSignatureVerifier` was proven this way, in 14 to 20 seconds per run.

### Steps
1. **Sandbox:** run a single Java test with no network and no secrets.
2. **Reviewer:** connect the AI, keep the proven bugs, and save findings with severity, explanation and the cost of each review.
3. **Dashboard:** show each finding with its test.
4. **Accuracy test:** 40 changes with a known bug and 40 without, to measure how many bugs are found and how many reports are wrong. AI models are compared here.
5. **GitHub comments:** one comment per pull request, with proven bugs only. Off by default, and needs permission to write to pull requests. Check results can follow later.

### Safety Rules
- Only pull requests from people with write access are reviewed, because anyone can open one on a public repository.
- The part that runs code never holds the AI or GitHub keys.
- Dependencies come from the main branch's files, never from the pull request's.
- Spending is limited per review and per month.
- Private repositories are off by default.

### Scope
- Java first, because most of the code is Java. Python and TypeScript can follow.
- One AI provider at first, behind the existing `LLMProvider` interface. It is not chosen yet; Claude Opus 5.6 is the suggested start. A review is estimated to cost $0.03 to $1.30, depending on the model.
- Semgrep, PMD and SonarQube are left out for now, because their warnings come without proof.

---

## Phase 4: Autonomous Repair (PLANNED)

Every patch needs a person's approval, and nothing is merged automatically.
- Fixes for proven bugs, built and tested in the Phase 3 sandbox.
- Multi-iteration patch and repair loop.

---

## Production Readiness (AFTER PHASE 4)

- Terraform modules for Azure.
- Observability.
