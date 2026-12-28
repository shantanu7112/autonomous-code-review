# Autonomous AI Code Review & Repair System

Connects to GitHub, finds pull requests and fetches their changed files. AI review is the next phase;
no code is reviewed yet.

Services: `backend` (Spring Boot), `ai-agent` (FastAPI + LangGraph),
`frontend` (React + Vite + Tailwind), `sandbox` (hardened Docker runner), Postgres, Redis.

## Run locally
```bash
cp .env.example .env      # fill in secrets
docker compose up --build
```
- Dashboard: http://localhost:3000
- Backend: http://localhost:8080 (Swagger: /swagger-ui.html, health: /actuator/health)
- Agent: http://localhost:8001/health
- Connectivity check: `curl localhost:8080/api/v1/system/status`

Signing in and seeing pull requests needs a GitHub App. See `docs/Environment-Setup.md`.

## Tests
```bash
(cd ai-agent && pip install -r requirements-dev.txt && pytest)
(cd sandbox && pip install pytest && pytest)
(cd backend && mvn verify)          # integration tests need Docker
(cd frontend && npm install && npm test)
```

## Roadmap
| Phase | Scope | Status |
| :--- | :--- | :--- |
| 1 | Foundation: services, database, health dashboard, CI | Done |
| 2 | GitHub App, webhooks, durable review jobs, sign-in, dashboard | Done |
| 3 | AI review: reports bugs it can prove with a failing test. Never changes the repository | Next |
| 4 | Autonomous repair: fixes tested in the sandbox and approved by a person. Never merges automatically | Planned |

Production readiness (Azure, Terraform, observability) follows Phase 4. Details are in `docs/PROGRESS.md`.
