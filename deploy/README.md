# Deployment (Phase 10)

Local single-host HTTPS deployment, additive to the existing development stack.

| Path | Purpose |
|---|---|
| `docker-compose.deploy.yml` | PostgreSQL, one-shot migrate, backend, HTTPS proxy |
| `nginx/default.conf` | Loopback HTTPS on 8443, security headers, `/api` proxy |
| `postgres/init/01-roles.sh` | Least-privilege `recosphere_owner` / `recosphere_app` roles |
| `scripts/init-deploy-env.ps1` | Generates `.env.deploy` secrets without printing them |
| `scripts/generate-certs.ps1` | Local development CA + `localhost`/`127.0.0.1` certificate |
| `scripts/start-deploy.ps1` / `stop-deploy.ps1` | Start/stop; stop preserves volumes |
| `scripts/backup.ps1` / `restore-rehearsal.ps1` | Compressed dump + disposable restore test |

Quick start:

```powershell
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\init-deploy-env.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\generate-certs.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\start-deploy.ps1
```

Then open <https://localhost:8443>. The CA is local-only, not publicly trusted.
The existing `docker-compose.yml` development stack is unchanged.
Full runbook: [docs/deployment.md](../docs/deployment.md).
