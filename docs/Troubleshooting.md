# Troubleshooting & Failure Mode Diagnostics

This guide covers known operational failure modes, symptoms, diagnostic commands, and recovery procedures across all Phase 1 services.

---

## Quick Reference Table

| Symptom / Failure Mode | Affected Service | Root Cause | Immediate Resolution |
| :--- | :--- | :--- | :--- |
| **Startup Crash with `IllegalStateException`** | Backend (`prod`) | Missing `DB_URL`, `DB_PASSWORD`, or `GITHUB_WEBHOOK_SECRET` | Provide required production environment variables. |
| **HTTP 503 on `/actuator/health/readiness`** | Backend | PostgreSQL or Redis is unreachable. | Inspect container status and network connectivity. |
| **`aiAgent: DOWN` in `/api/v1/system/status`** | Backend | FastAPI service stopped, port unreachable, or timed out. | Start/restart `ai-agent` service on port 8001. |
| **HTTP 503 on `/ready`** | AI Agent | Redis connection failure or timeout. | Verify Redis connectivity on `AGENT_REDIS_URL`. |
| **HTTP 401 on `/api/v1/webhooks/github`** | Backend Webhooks | Invalid HMAC signature or missing header. | Check webhook secret alignment with GitHub. |
| **HTTP 413 on `/api/v1/webhooks/github`** | Backend Webhooks | Webhook payload exceeded 1 MB buffer limit. | Split webhook delivery or configure larger payload limits. |
| **HTTP 400 ProblemDetail on JSON Endpoints** | Backend | Malformed JSON request body syntax. | Verify JSON payload syntax; inspect `detail` in response. |
| **`address already in use` during startup** | Backend / Postgres | Port 8080 or 5432 already occupied on host. | Terminate conflicting process or rebind ports in compose. |
| **Docker daemon unavailable** | All / IT Tests | Docker Desktop or daemon service not active. | Start Docker engine or run integration tests with skip flags. |
| **Frontend displays alert: "Cannot reach backend"** | Frontend | Backend down or CORS blocked. | Ensure backend runs on 8080 and `CORS_ALLOWED_ORIGINS` includes frontend. |

---

## 1. Backend Service (`backend/`)

### 1.1 Production Profile Fail-Fast on Startup
- **Symptom:** Backend process exits immediately upon launch with log message:
  ```
  IllegalStateException: Missing required environment variable for 'prod' profile: [DB_URL, DB_PASSWORD, GITHUB_WEBHOOK_SECRET]
  ```
- **Diagnostic:** Check active profile and environment variables:
  ```bash
  echo "Profile: $SPRING_PROFILES_ACTIVE"
  echo "DB_URL: $DB_URL"
  ```
- **Fix:** In `prod` profile, default fallbacks are strictly prohibited. Export valid values for `DB_URL`, `DB_PASSWORD`, and `GITHUB_WEBHOOK_SECRET`, or switch to `SPRING_PROFILES_ACTIVE=local` for local development.

### 1.2 Database or Redis Dependency Outage
- **Symptom:** System status `/api/v1/system/status` returns HTTP 200 with `database: DOWN` or `redis: DOWN`. Actuator readiness `/actuator/health/readiness` returns HTTP 503 Service Unavailable.
- **Diagnostic:**
  ```bash
  # Check PostgreSQL connection
  pg_isready -h localhost -p 5432 -U codereview
  # Check Redis ping
  redis-cli -h localhost -p 6379 ping
  ```
- **Fix:**
  - Verify PostgreSQL container is running: `docker compose ps postgres`.
  - Check database credentials match `DB_USER` and `DB_PASSWORD`.
  - Restart the failed container: `docker compose restart postgres` or `docker compose restart redis`.
  - Once healthy, the backend readiness probe recovers automatically without requiring a backend restart.

### 1.3 Port Conflict (e.g., Port 8080 or 5432 Already In Use)
- **Symptom:**
  ```
  Web server failed to start. Port 8080 was already in use.
  ```
- **Diagnostic:**
  ```bash
  # Find PID occupying the port
  lsof -i :8080
  lsof -i :5432
  ```
- **Fix:** Kill the rogue process (`kill -9 <PID>`) or map the port in `.env` or `docker-compose.yml` (e.g. `"8081:8080"`).

---

## 2. GitHub Webhook Hardening & Security

### 2.1 Webhook Signature Failure (HTTP 401 Unauthorized)
- **Symptom:** GitHub deliveries fail with HTTP 401 Unauthorized. The response body is an RFC 7807 ProblemDetail:
  ```json
  {
    "type": "about:blank",
    "title": "Unauthorized",
    "status": 401,
    "detail": "Invalid or missing webhook signature"
  }
  ```
- **Diagnostic:**
  - Ensure the client request passes the `X-Hub-Signature-256` header formatted as `sha256=<hex-digest>`.
  - Ensure the secret configured on GitHub matches `GITHUB_WEBHOOK_SECRET`.
  - Verify request body has not been tampered with or modified by reverse proxies.
- **Fail-Closed Protection:** If `GITHUB_WEBHOOK_SECRET` is left empty or blank, the backend verifier automatically rejects **100% of incoming webhooks** to prevent unauthenticated access.

### 2.2 Payload Size Exceeded (HTTP 413 Payload Too Large)
- **Symptom:** Webhook returns HTTP 413 with detail `Webhook payload exceeds maximum allowed size of 1048576 bytes`.
- **Diagnostic:** Check the payload size (`wc -c payload.json`).
- **Fix:** Payloads larger than 1 MB are rejected to prevent Denial-of-Service memory exhaustion. Ensure large diffs or file attachments are not sent inline within webhook delivery payloads.

---

## 3. AI Agent Service (`ai-agent/`)

### 3.1 AI Agent Unreachable or Times Out
- **Symptom:** System status `/api/v1/system/status` reports `aiAgent: DOWN`, but backend returns HTTP 200.
- **Diagnostic:**
  ```bash
  curl -i http://localhost:8001/health
  ```
- **Fix:**
  - Check if the AI Agent service is running: `docker compose ps ai-agent`.
  - If the agent is slow or hung, inspect container logs: `docker compose logs -f ai-agent`.
  - Note: The backend enforces a strict 2-second probe timeout (`Duration.ofSeconds(2)`) so slow agent responses never delay or degrade backend availability.

### 3.2 Redis Unavailable in AI Agent (`/ready` Returns HTTP 503)
- **Symptom:** `curl http://localhost:8001/ready` returns:
  ```json
  {"status": "DOWN", "detail": "Redis ping failed"}
  ```
- **Fix:**
  - Verify Redis is running and reachable on `AGENT_REDIS_URL`.
  - Check network alias `redis` in Docker Compose.

---

## 4. Frontend Service (`frontend/`)

### 4.1 "Cannot reach the backend" Error Banner
- **Symptom:** Overview dashboard displays a red error banner (`role="alert"`): "Cannot reach the backend. Check that the backend service is running on port 8080."
- **Diagnostic:**
  - Open Browser Developer Tools -> Network tab. Inspect requests to `/api/v1/system/status`.
  - Check if backend is alive: `curl http://localhost:8080/api/v1/system/status`.
  - Check CORS configuration: In backend logs, verify that the browser origin (e.g. `http://localhost:3000`) is present in `CORS_ALLOWED_ORIGINS`.
- **Fix:**
  - Start the backend service.
  - Set `CORS_ALLOWED_ORIGINS=http://localhost:3000,http://localhost:5173`.

### 4.2 Handling Malformed API Responses
- **Behavior:** If the backend status endpoint returns an empty payload `{}` or omits component keys, the UI does not crash with a blank screen. It gracefully displays `"UNKNOWN"` badges for missing components.

---

## 5. Docker & Integration Test Environment

### 5.1 Docker Daemon Inactive
- **Symptom:** Running Testcontainers or docker commands produces:
  ```
  Cannot connect to the Docker daemon at unix:///var/run/docker.sock. Is the docker daemon running?
  ```
- **Behavior & Handling:**
  - Unit and slice test suites execute 100% offline without Docker.
  - Integration tests requiring Docker (`MigrationIT` in backend, live container run in sandbox) leverage conditional runners (`DockerAvailableCondition`, `pytest.skip`) and gracefully mark tests as **SKIPPED**.
  - In environments without Docker, run the test suites directly via Maven, Pytest, and Vitest.
