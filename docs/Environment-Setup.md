# Environment Setup & Local Development Guide

This document outlines the prerequisites, configuration options, and instructions for running the **Autonomous AI Code Review & Repair System** locally, either via Docker Compose or as standalone processes outside Docker.

---

## 1. Prerequisites

Ensure the following tools are installed in your environment:

| Tool | Recommended Version | Verification Command | Installation Instructions |
| :--- | :--- | :--- | :--- |
| **Java (JDK)** | 21 (Temurin / OpenJDK) | `java --version` | [Adoptium Temurin 21](https://adoptium.net/) or `brew install openjdk@21` |
| **Maven** | 3.9+ | `mvn -version` | `brew install maven` or `apt-get install maven` |
| **Python** | 3.12+ (or 3.13+) | `python3 --version` | [python.org](https://www.python.org/) or `brew install python@3.12` |
| **Node.js** | 24 LTS | `node -v` && `npm -v` | [nodejs.org](https://nodejs.org/) or `nvm install 24` |
| **Docker & Compose** | Docker 24+, Compose v2 | `docker compose version` | [Docker Desktop](https://www.docker.com/products/docker-desktop/) |

---

## 2. Configuration & Environment Variables

Copy the provided `.env.example` template to `.env`:

```bash
cp .env.example .env
```

> [!WARNING]
> Never commit `.env` or production credentials to version control. The `.env` file is explicitly ignored in `.gitignore`.

### Environment Variable Reference

| Variable | Target Service | Default (Local) | Required in `prod` | Description |
| :--- | :--- | :--- | :---: | :--- |
| `SPRING_PROFILES_ACTIVE` | Backend | `local` | Yes | Active Spring profile: `local`, `test`, or `prod`. |
| `DB_USER` | Backend / Postgres | `codereview` | Yes | PostgreSQL username. |
| `DB_PASSWORD` | Backend / Postgres | `change-me-local-password` | **Yes** | PostgreSQL password. In `prod`, missing/blank fails startup. |
| `DB_URL` | Backend | `jdbc:postgresql://localhost:5432/codereview` | **Yes** | JDBC database URL. In `prod`, missing/blank fails startup. |
| `REDIS_HOST` | Backend | `localhost` | No | Hostname of the Redis server. |
| `REDIS_PORT` | Backend | `6379` | No | Port of the Redis server. |
| `REDIS_URL` | Backend | `redis://localhost:6379/0` | No | Redis URI for Spring Data Redis. |
| `AGENT_SERVICE_URL` | Backend | `http://localhost:8001` | No | Base URL for downstream FastAPI AI agent service. |
| `GITHUB_WEBHOOK_SECRET` | Backend | `local-dev-secret-do-not-use-in-prod` | **Yes** | HMAC SHA-256 secret. In `prod`, missing/blank fails startup. |
| `APP_REVIEW_WORKER_CONCURRENCY` | Backend | `2` | No | Review jobs run at once per backend instance. Other worker timings are listed in `ReviewWorkerProperties`. |
| `GITHUB_APP_ID` | Backend | *(blank)* | No | ID of the GitHub App. If this or the key path is blank, the backend never calls GitHub and review jobs stay queued. |
| `GITHUB_APP_PRIVATE_KEY_PATH` | Backend | *(blank)* | No | Absolute path of the app's private key on your machine. Keep it outside the repository. Docker Compose mounts it read-only. |
| `GITHUB_APP_CLIENT_ID`, `GITHUB_APP_CLIENT_SECRET` | Backend | *(blank)* | No | Enable sign-in with GitHub. If blank, the dashboard shows only system status. |
| `GITHUB_APP_SLUG` | Backend | *(blank)* | No | The app's name in its GitHub URL. Adds the "Connect repositories" link. |
| `APP_BASE_URL` | Backend | `http://localhost:3000` | No | Where users open the dashboard. The GitHub App's callback URL must be this followed by `/api/v1/auth/callback/github`. |
| `CORS_ALLOWED_ORIGINS` | Backend | `http://localhost:3000` | No | Comma-separated list of allowed CORS origins. |
| `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE` | Backend | `health,info,prometheus` | No | Actuator web management endpoints exposed. |
| `AGENT_REDIS_URL` | AI Agent | `redis://localhost:6379/0` | Yes | Redis URL for AI agent state and caching. |
| `AGENT_LLM_PROVIDER` | AI Agent | `fake` | Yes | LLM provider: `fake`, `openai`, `anthropic`, or `azure`. |
| `AGENT_LLM_MODEL` | AI Agent | `fake-model-v1` | Yes | Model identifier passed to the LLM provider. |
| `AGENT_LLM_API_KEY` | AI Agent | `fake-api-key-masked` | No | Provider API key (automatically masked in logs and repr). |
| `AGENT_MAX_REPAIR_ATTEMPTS` | AI Agent | `3` | No | Maximum automated repair iterations per finding (must be $\ge 1$). |
| `AGENT_REPAIR_MIN_CONFIDENCE` | AI Agent | `0.85` | No | Minimum confidence score threshold ($0.0 \le c \le 1.0$). |
| `AGENT_REPAIR_NEEDS_VALIDATION_CONFIDENCE` | AI Agent | `0.70` | No | Threshold triggering human validation ($0.0 \le c \le 1.0$). |
| `AGENT_LOG_LEVEL` | AI Agent | `INFO` | No | Python logging level (`DEBUG`, `INFO`, `WARNING`, `ERROR`). |
| `VITE_API_BASE_URL` | Frontend | `/api/v1` | No | Base path for frontend API calls. |
| `VITE_BACKEND_URL` | Frontend | `http://localhost:8080` | No | Backend target for Vite dev server reverse proxy. |
| `SANDBOX_TIMEOUT` | Sandbox | `30` | No | Sandbox command execution timeout in seconds. |

---

## 3. Running with Docker Compose (Recommended)

To start the entire stack with deterministic startup ordering and healthchecks:

```bash
# 1. Ensure .env is populated
cp .env.example .env

# 2. Build and start all services in detached mode
docker compose up --build -d --wait

# 3. Check container status
docker compose ps

# 4. Verify end-to-end system health
curl http://localhost:8080/api/v1/system/status
```

Access the user interfaces:
- **Frontend Dashboard:** [http://localhost:3000](http://localhost:3000)
- **Backend Swagger UI:** [http://localhost:8080/swagger-ui/index.html](http://localhost:8080/swagger-ui/index.html)
- **Backend Health Check:** [http://localhost:8080/actuator/health](http://localhost:8080/actuator/health)
- **AI Agent Liveness:** [http://localhost:8001/health](http://localhost:8001/health)

All ports are published on `127.0.0.1` only, so other devices on your network cannot reach them.

Rebuild the containers about once a month to pick up security updates:
```bash
docker compose pull postgres redis
docker compose build --pull --no-cache
docker compose up -d --wait
```

To tear down all containers and clean up volumes:
```bash
docker compose down -v
```

---

## 4. Running Services Locally (Outside Docker)

When developing individual components, you can run services directly on your host machine.

### Step 4.1: Start Supporting Infrastructure (PostgreSQL & Redis)
If Docker is available, start only the persistence tier:
```bash
docker run -d --name local-postgres -p 127.0.0.1:5432:5432 -e POSTGRES_DB=codereview -e POSTGRES_USER=codereview -e POSTGRES_PASSWORD=codereview postgres:16-alpine
docker run -d --name local-redis -p 127.0.0.1:6379:6379 redis:7-alpine
```
*(Or use locally installed `postgresql` and `redis-server` services).*

### Step 4.2: Run the Backend (Spring Boot)
```bash
cd backend
mvn spring-boot:run
```
- Flyway migrations automatically execute on startup against `localhost:5432/codereview`.
- API becomes available at `http://localhost:8080`.

### Step 4.3: Run the AI Agent (FastAPI)
```bash
cd ai-agent
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements-dev.txt

uvicorn app.main:app --port 8001 --reload
```
- Health endpoints become available at `http://localhost:8001/health` and `http://localhost:8001/ready`.

### Step 4.4: Run the Frontend (React + Vite)
```bash
cd frontend
npm install
npm run dev
```
- Development server starts at `http://localhost:5173` with proxying to `http://localhost:8080`.

### Step 4.5: Run the Test Suites Locally
- **Backend:** `cd backend && mvn clean test`
- **AI Agent:** `cd ai-agent && pytest`
- **Sandbox:** `cd sandbox && pytest`
- **Frontend:** `cd frontend && npm test -- --run`
