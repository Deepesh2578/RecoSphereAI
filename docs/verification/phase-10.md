# Phase 10 verification report

Date: 2026-12-14 (local). Scope: production hardening for a **local single-host
HTTPS deployment**, operational readiness, database privilege separation,
fail-fast configuration validation, Origin/CSRF/session hardening, log redaction,
bounded limits, backups with a restore rehearsal, and this report.

Phase 10 is deployment hardening for one trusted local machine. It is **not** a
production-readiness claim, not a security certification, and not a
public-internet deployment. The development workflow, ports, and data were
preserved.

## Result

Phase 10 is implemented and verified for the local single-host scope. All
executed checks passed unless explicitly marked unavailable:

- Backend: **276 passed, 0 failed, 0 errors, 0 skipped**.
- Frontend: **74 passed**; ESLint clean; TypeScript + Vite production build
  succeeded.
- Schema: no new migration; Flyway remains **V1–V7** plus the repeatable seed.
  The deployment database has **7 migrations, 0 catalog rows, 0 seeded users**
  (verification accounts were deleted afterwards).
- Compose validation: `docker compose config --quiet` exit `0`.
- Images: backend and frontend built from digest-pinned base images; all
  deployment containers healthy.
- HTTPS: TLS 1.3 and TLS 1.2 verified against the generated local CA; TLS 1.1
  rejected. SPA routes, assets, API proxying, and security headers verified.
- Origin/CSRF/session/cookie regressions: **passed** (matrix below).
- Database privileges: both deployment roles are
  `NOSUPERUSER/NOCREATEDB/NOCREATEROLE`; migrations were applied by
  `recosphere_owner`; live JDBC sessions run as `recosphere_app`.
- Fail-fast: empty, placeholder, plain-HTTP, insecure-cookie, and unapproved-seed
  configurations were refused before startup.
- Health: with PostgreSQL stopped, readiness returned `503` while liveness
  returned `200`; readiness recovered to `200` after PostgreSQL restarted.
- Backups: dump **30,618 bytes**, SHA-256
  `c03b7dc2db93dbb4f5d753ba2c8ff6f7dead8408bef1213dea2882745d48a8b8`; restore
  rehearsal into a disposable database passed and dropped only that database.
- Persistence: `docker compose down` (no `-v`) + `up -d` retained Flyway history
  and user rows; the migration container reported "No migration necessary".
- Log redaction: search canary, password-like strings, and `JSESSIONID=` values
  were absent from both backend and proxy logs.
- Dependency scans: OSV **0 findings across 99 runtime Maven purls**; `npm audit`
  **0 vulnerabilities**. Docker Scout required authentication and was
  **unavailable**; it is reported as unavailable, not clean.
- Disk: C: 3.37 GB → a 1.82 GB low during image work → **3.85 GB** final; E:
  152.06 GB → **149.12 GB** (deployment images, volume, and backup on E:).

## 1. Scope compliance

Implemented:

- local single-host HTTPS on `127.0.0.1:8443` using `nginx-unprivileged`;
- additive deployment artifacts under `deploy/` (the development
  `docker-compose.yml` is unchanged);
- generated local development CA and `localhost`/`127.0.0.1` server certificate,
  with documented trust import/removal;
- separate migration (`recosphere_owner`) and runtime (`recosphere_app`) roles,
  both least-privilege;
- fail-fast deployment validation before the application context starts;
- explicit Origin validation for unsafe methods and a trusted-proxy filter;
- hardened session/CSRF cookies (`Secure`, `HttpOnly`, `SameSite`);
- removal of raw search text and sensitive exception details from logs/responses;
- seed disabled by default with an explicit opt-in;
- liveness/readiness separation, readiness DB check, bounded Ollama indicator;
- request/header/body limits, pool/connection timeouts, graceful shutdown, and
  Compose resource limits;
- manual backup with SHA-256 and a disposable restore rehearsal;
- one-off dependency scans and documentation.

Not implemented (intentional): Kubernetes/cloud orchestration, public DNS or
publicly trusted certificates, Redis/Spring Session, distributed rate limiting,
CI vulnerability gates, WAF/IDS, audit logging, MFA, and Phase 11.

No new application dependency, no Flyway change, and no change to the
development storage-only Compose stack.

## 2. Preserved baseline

| Item | Observed before/after |
|---|---|
| Development database | PostgreSQL 17.12 + pgvector 1.0.0, `127.0.0.1:5433`, 13 catalog items, 0 users, Flyway 7 versioned + 1 repeatable |
| Development services | `recosphere-postgres`, `recosphere-redis` unchanged |
| SecureAuth | `secureauth-*` containers and port 8080 untouched |
| Development credentials | `.env` `change-me` remains development-only; deployment validator rejects it |
| Ollama | Local v0.40.22 on `127.0.0.1:11434`; deployment reaches it via `host.docker.internal` |
| Development workflow | Host backend on 8081 and Vite on 5173 unchanged |
| Migrations | `V1`–`V7` untouched; no `V8` added |
| Dependencies | No new Maven/npm dependency |

The deployment uses a new volume, `recosphere-deploy-postgres-data`, and a new
network, `recosphere-deploy-internal` (`172.28.0.0/24`).

## 3. Deployment topology

| Service | Image | Exposure | Role |
|---|---|---|---|
| `frontend` | `recosphere-frontend:phase10` (82.1 MB) | `127.0.0.1:8443` | nginx TLS + SPA + `/api` proxy |
| `backend` | `recosphere-backend:phase10` (638 MB) | internal `8081` only | Spring Boot runtime |
| `migrate` | same backend image | none, exits after Flyway | one-shot migrations as owner |
| `postgres` | `pgvector/pgvector:1.0.0-pg17` | internal `5432` only | database |

Base images are pinned by digest:

- `maven:3.9.9-eclipse-temurin-21@sha256:3a4ab327…0211e`
- `eclipse-temurin:21-jre-jammy@sha256:a1f29068…05e9c`
- `node:24-alpine@sha256:0b019592…477c4`
- `nginxinc/nginx-unprivileged:1.29-alpine@sha256:0c79d56a…7fbe6`

Redis is not in the deployment. The application does not use it, and adding
Spring Session/Redis was explicitly out of scope.

## 4. TLS and reverse proxy

Certificate: `CN=localhost`, issuer `CN=RecoSphereAI Local Development CA`, SAN
`DNS:localhost, IP Address:127.0.0.1`, valid 2026-12-14 → 2029-03-18 (825 days).
CA private key and server key are gitignored and ACL-restricted to the current
user.

| Check | Result |
|---|---|
| TLS 1.3 + local CA | `TLS_AES_256_GCM_SHA384`, Verification OK |
| TLS 1.2 + local CA | `ECDHE-RSA-AES256-GCM-SHA384`, Verification OK |
| TLS 1.1 | Rejected (`no protocols available`) |
| HSTS | `max-age=3600` (deliberately short for a local CA) |
| Other headers | CSP, `X-Content-Type-Options`, `X-Frame-Options: DENY`, `Referrer-Policy`, Permissions-Policy |
| SPA routes | `/`, `/catalog`, `/profile`, `/admin` → `200 text/html` |
| API through proxy | `/api/v1/system/info` → `200 application/json` |
| Static asset | fingerprinted JS → `200`, 364,233 bytes |

Forwarding contract: nginx overwrites `X-Forwarded-For` with `$remote_addr`,
sets `X-Real-IP`, `X-Forwarded-Proto/Host/Port`, and the backend sets
`forward-headers-strategy: none`. `TrustedProxyClientIpFilter` trusts only the
last hop from `172.28.0.10/32` and ignores forwarded headers from any other peer.
Loopback clients all appear as `127.0.0.1`, so rate limiting is effectively one
bucket on this host; documented as a limitation.

The proxy access log uses a custom format with `$uri` and no `$args`, so search
text cannot leak into nginx logs.

## 5. Database roles and migrations

| Check | Observed |
|---|---|
| `recosphere_app` attributes | `rolsuper=false`, `rolcreatedb=false`, `rolcreaterole=false`, login allowed |
| `recosphere_owner` attributes | same least-privilege attributes, login allowed |
| Database/schema owner | `recosphere_owner` |
| Flyway `installed_by` | `recosphere_owner` |
| Live JDBC sessions | `recosphere_app` |
| `recosphere_app` `CREATE DATABASE` | denied |
| `recosphere_app` `CREATE ROLE` | denied |
| `recosphere_app` `CREATE TABLE public.…` | denied |
| `recosphere_app` DML | insert/rollback and select succeeded |
| Runtime Flyway | disabled; startup would be refused if enabled |
| Migration `ddl-auto` | `none`; runtime `validate` |

The `vector` extension is created by the container superuser in the init script
before ownership moves, because the extension is not trusted. V1's
`CREATE EXTENSION IF NOT EXISTS` then succeeds as the owner.

Seed behaviour: the migrate container uses `classpath:db/migration` only. A run
with `classpath:db/migration,classpath:db/seed` but
`DEPLOY_ALLOW_SEED=false` was refused with:

```text
the demo seed is opt-in: set DEPLOY_ALLOW_SEED=true to include db/seed
```

The verified deployment contains 0 catalog items and 0 seeded users. The backup
used for the restore rehearsal was taken while one verification account existed
(`users=1` in the restored counts); that account was deleted afterwards, and the
live deployment ended with 0 users, 0 feedback, and 0 catalog rows.


## 6. Fail-fast validation

`DeploymentEnvironmentPostProcessor` runs before the context is created. Two
live container runs were made with the built image:

Empty deployment environment:

```text
Refusing to start with an invalid deployment configuration:
 - DB password is required
 - RECOSPHERE_ALLOWED_ORIGINS must list at least one HTTPS origin
 - RECOSPHERE_TRUSTED_PROXIES must list the reverse-proxy address or CIDR
```

Placeholder password + plain-HTTP origin + insecure cookie:

```text
 - DB password must not be a placeholder or default value
 - session cookies must be Secure in deployment
 - RECOSPHERE_ALLOWED_ORIGINS must use https origins
```

Exit code `1` in both cases; no server socket was opened. The same guard rejects
runtime migrations, exposed health details, non-graceful shutdown, wrong
`ddl-auto`, public Ollama hosts, and incomplete bootstrap credentials. It never
echoes values. A unit test also asserts the processor is registered in
`META-INF/spring.factories` under `org.springframework.boot.EnvironmentPostProcessor`.

## 7. Origin, CSRF, session, and cookie regressions

All requests used the HTTPS deployment with a valid CSRF cookie unless noted.

| Case | Result |
|---|---|
| `POST` register, missing `Origin`/`Referer` | `403` |
| Malformed `Origin` | `403` |
| Disallowed `Origin` (`https://evil.test`) | `403` |
| Allowed `Origin`, missing CSRF token | `403` |
| Allowed `Origin` + CSRF token | `201` |
| `POST` logout without CSRF | `403` |
| Login | `200` |
| Authenticated `/auth/me` | `200` |
| Logout | `204` |
| `/auth/me` after logout | `401` |
| Account deletion | `204` |
| Old session after account deletion | `401` |
| `XSRF-TOKEN` attributes | `Path=/; Secure; SameSite=lax` |
| `JSESSIONID` attributes | `Path=/; Secure; HttpOnly; SameSite=Lax` |
| Session fixation | id rotated on login (existing Phase 7 test + live behaviour) |

Rate limiting behind the proxy: after one successful registration, four further
attempts returned `400` and the next two returned `429` (`5/60 s`), confirming
the limiter applied the trusted client address rather than skipping.

Request limits:

| Case | Result |
|---|---|
| 300 KB JSON through nginx | `413` |
| 300 KB form post directly to backend with allowed Origin | `413` |
| 20 KB request header through nginx | `400` |
| 300 KB JSON without Origin | `403` (Origin rejected before body limit) |

## 8. Health, shutdown, and resources

| Check | Result |
|---|---|
| `/actuator/health` | `200` UP when healthy |
| `/actuator/health/liveness` | `200` UP with DB stopped |
| `/actuator/health/readiness` | `503` DOWN with DB stopped |
| `/actuator/health/dependencies` | `503` DOWN with DB stopped (db + ollama group) |
| Readiness after PostgreSQL restart | `200` without restarting the backend |
| Health details | `never`; only `health`/`info` exposed |
| Ollama indicator | bounded 2 s connect / 3 s request cap; reachability only |

Graceful shutdown was observed in backend logs:

```text
Commencing graceful shutdown. Waiting for active requests to complete
Graceful shutdown complete
```

Compose resource limits were confirmed in `docker inspect`: backend 1.5 CPU /
1 GiB, PostgreSQL 1 CPU / 1 GiB, frontend 0.5 CPU / 128 MiB. Stop grace periods
are 30 s (backend/Postgres) and 15 s (frontend).

## 9. Logging and privacy

After exercising auth, origin failures, search, and rate limiting:

| Canary | Backend logs | Proxy logs |
|---|---|---|
| `SEARCH_CANARY_FINAL_555` | 0 | 0 |
| Password-like deployment values | 0 | 0 |
| `JSESSIONID=` values | 0 | 0 |

Dependency failures now return generic messages and log exception class names
only. Tests were updated where they previously asserted the old
exception-derived `503` messages; the contract change is intentional.

## 10. Backup, restore rehearsal, and persistence

Backup run (repeated after the cleanup fix; both runs produced the same 30,618
bytes and the same restored counts):

```text
Backup   : E:\RecoSphereAI\infrastructure\data\backups\recosphere-20261214-104440.dump
Bytes    : 30618
SHA-256  : c03b7dc2db93dbb4f5d753ba2c8ff6f7dead8408bef1213dea2882745d48a8b8
```

Restore rehearsal:

- checksum verified;
- created `recosphere_restore_20261214104443`;
- restored with `--no-owner --no-privileges --exit-on-error`;
- restored counts: `flyway_history=7`, `schema_version=7`, `catalog_items=0`,
  `users=1`, `feedback=0`;
- dropped only the disposable database; the live database was not modified;
- no dump file was left in the container `/tmp`.

Persistence: `docker compose down` (without `-v`) followed by `up -d` recreated
the containers and retained users/Flyway history. The migrate container
validated 7 migrations and logged `Schema "public" is up to date. No migration
necessary.`

A cleanup bug in `restore-rehearsal.ps1` was found: `docker cp` creates the dump
as root, so `docker exec -u postgres rm` failed. The script now removes it without
`-u postgres`; the leftover file was removed manually and the rehearsal logic is
otherwise unchanged.

## 11. Scans

| Scan | Result |
|---|---|
| OSV querybatch, backend runtime purls | 99 purls, **0 vulnerable** |
| `npm audit` (frontend, all dependencies) | **0** info/low/moderate/high/critical |
| Docker Scout CVEs | **Unavailable** — requires Docker Hub authentication; no result claimed |
| Image signing / SBOM attestation | Not performed |

## 12. Tests and builds

Backend (full suite, JDK 22 compiler targeting Java 21, Docker available):

```text
Tests run: 276, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

New Phase 10 tests:

| Test | Coverage |
|---|---|
| `OriginPolicyTest` | normalization, invalid origins, Referer extraction, allow-list parsing |
| `OriginValidationFilterTest` | allowed, missing, malformed, disallowed, safe methods, inert dev allow-list |
| `TrustedProxyClientIpFilterTest` | trusted/untrusted peer, malformed and multi-hop headers, no configuration |
| `DeploymentValidatorTest` | valid runtime/migration, placeholder/short/equal password, wrong role, insecure cookies, origins, proxies, seed opt-in, runtime migrations, bootstrap pairing, public Ollama, profile clash |
| `DeploymentEnvironmentPostProcessorTest` | `spring.factories` registration under the Boot 4 interface |
| `OllamaHealthIndicatorTest` | UP, unreachable DOWN, timeout bound via JDK `HttpServer` |

Frontend:

```text
Test Files  11 passed (11)
Tests       74 passed (74)
ESLint      exit 0
Build       tsc -b && vite build, success
```

## 13. Disk usage

| Point | C: free | E: free |
|---|---|---|
| Before deployment pulls/builds | 3.37 GB | 152.06 GB |
| After backend image build | 3.36 GB | 150.56 GB |
| Lowest observed during work | **1.82 GB** | ~149.75 GB |
| Final (deployment running) | **3.85 GB** | **149.12 GB** |

C: dropped below the 3 GB guard during image work. Safe caches were cleared
(stale VS Code cached VSIXs, npm cache, temp files older than three days) to
restore headroom; no Docker volume, image, or SecureAuth file was deleted. All
deployment caches/artifacts/backups remain on E:.

No Docker prune, volume deletion, or image deletion was performed. The
development containers and SecureAuth remained running throughout.

## 14. Limitations and non-claims

1. Local single-host only; the CA is not publicly trusted and covers only
   `localhost`/`127.0.0.1` (not `::1` or LAN names).
2. Sessions and rate limiting are in-memory; a backend restart signs users out,
   and all loopback clients share one rate-limit bucket.
3. Backups are manual, same-host dumps without PITR, off-host copies, encryption
   at rest, or automated schedules. The rehearsal does not restore over the live
   database.
4. Docker Scout did not run; OSV/npm scans were one-off, not a CI gate.
5. No WAF/IDS, audit trail, MFA, account lockout, centralized monitoring, or
   independent penetration test.
6. Docker health status is reported but does not trigger a restart.
7. The validator checks configuration only; database privileges were verified
   separately with SQL.
8. Verified on Windows + Docker Desktop only; scripts are PowerShell and TLS
   trust steps are Windows/Firefox-specific.
9. HSTS is short by design; no preload decision.
10. The deployment still runs the same single-node application architecture and
    public read surfaces; hardening does not make it multi-tenant or
    internet-ready.

Do not describe this as production ready, publicly trusted, or security
certified.

## 15. Evidence and commands

| Evidence | Location |
|---|---|
| Live deployment checks (TLS, headers, health, origin matrix, cookies, limits, logs, roles) | `E:\RecoSphereAI\.cache\phase10\live-check.txt` |
| Backup + checksum | `E:\RecoSphereAI\infrastructure\data\backups\recosphere-20261214-104440.dump{.sha256}` |
| Maven Surefire reports | `E:\RecoSphereAI\backend\target\surefire-reports` |
| Deployment source | `E:\RecoSphereAI\deploy` |

Primary commands:

```powershell
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\init-deploy-env.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\generate-certs.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\start-deploy.ps1

docker compose --env-file .\deploy\.env.deploy -f .\deploy\docker-compose.deploy.yml config --quiet
docker compose --env-file .\deploy\.env.deploy -f .\deploy\docker-compose.deploy.yml ps

powershell -ExecutionPolicy Bypass -File .\deploy\scripts\backup.ps1
powershell -ExecutionPolicy Bypass -File .\deploy\scripts\restore-rehearsal.ps1

mvn -f .\backend\pom.xml test
cd .\frontend; npm.cmd test; npm.cmd run lint; npm.cmd run build
```

The deployment stack was stopped without deleting its volume after verification.
