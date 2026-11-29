# Autonomous AI Code Review & Repair System

Phase 1 scaffold. Services: `backend` (Spring Boot), `ai-agent` (FastAPI + LangGraph),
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

## Tests
```bash
(cd ai-agent && pip install -r requirements-dev.txt && pytest)
(cd sandbox && pip install pytest && pytest)
(cd backend && mvn verify)          # MigrationIT needs Docker
(cd frontend && npm install && npm test)
```

## Roadmap
See `docs/PROGRESS.md` and the 9-phase plan in your project brief. Next: Phase 2 (GitHub App, JWT auth, Redis job queue).
