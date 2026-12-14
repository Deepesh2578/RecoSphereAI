# Dependency matrix

Verified on 2026-12-13 against Maven Central, the npm registry, and the official
Ollama release. Versions were resolved with the actual Spring Boot 4.2.0 BOM,
not copied from Boot 3.x. Everything listed as active below was compiled,
tested, or pulled through Phase 4.

## Backend

| Component | Version | Source |
|---|---|---|
| Java target | 21 (class major 65) | Project POM, verified by compilation |
| Compiler runtime | Oracle JDK 22.0.2 | Existing installation |
| Maven | 3.9.9 | Existing VS Code extension copy, relocated to E: |
| Spring Boot | 4.2.0 | `spring-boot-starter-parent` |
| Spring Framework | 7.1.0 | Boot BOM |
| Spring Security | 7.2.0 | Boot BOM |
| Spring Data | 2026.1.0 (artifacts 4.2.0) | Boot BOM |
| Hibernate ORM | 7.4.15.Final | Boot BOM |
| Hibernate Validator | 9.1.6.Final | Boot BOM |
| Tomcat | 11.0.27 | Boot BOM |
| Jackson 3 | 3.1.8 (`tools.jackson`) | Boot BOM |
| Jackson 2 | 2.21.8 (`com.fasterxml.jackson`) | Boot BOM (dual BOM) |
| Flyway | 12.11.0 | Boot BOM |
| PostgreSQL JDBC | 42.7.14 | Boot BOM |
| Testcontainers | 2.0.5 | Boot BOM |
| Micrometer | 1.18.0 | Boot BOM |
| Maven Compiler Plugin | 3.16.0 | Boot parent |
| Maven Surefire | 3.6.1 | Boot parent |
| springdoc-openapi | 3.2.1 | Explicit (Boot 4 line) |
| LangChain4j | 1.25.0 | Explicit (`langchain4j-ollama`) |

### Active backend dependencies (Phase 7)

`backend/pom.xml` contains:

- `spring-boot-starter-webmvc` 4.2.0
- `spring-boot-starter-validation` 4.2.0
- `spring-boot-starter-actuator` 4.2.0
- `spring-boot-starter-data-jpa` 4.2.0
- `spring-boot-starter-flyway` 4.2.0
- `spring-boot-starter-security` 4.2.0 (Spring Security 7.2.0)
- `flyway-database-postgresql` 12.11.0
- `postgresql` 42.7.14 (runtime)
- `spring-boot-starter-test` 4.2.0 (test)
- `spring-boot-starter-webmvc-test` 4.2.0 (test)
- `spring-boot-starter-security-test` 4.2.0 (test)
- `testcontainers-postgresql` 2.0.5 (test)
- `testcontainers-junit-jupiter` 2.0.5 (test)

**Phase 7 added only the two Security starters.** Sessions, CSRF, BCrypt, and
the security filter chain come from Spring Security; no JWT, OAuth, or session
store library was added.

The following were resolved in the Phase 2 probe and remain deferred until the
phase that needs them:

- `spring-boot-starter-data-redis` → Spring Data Redis 4.2.0
- `springdoc-openapi-starter-webmvc-ui` → 3.2.1
- `langchain4j-ollama` → 1.25.0

### Spring Boot 4 modular auto-configuration

Boot 4 moved auto-configuration out of the monolithic
`spring-boot-autoconfigure` jar. Adding only `flyway-core` does **not** activate
Flyway. Phase 3 uses the BOM-managed `spring-boot-starter-flyway`, which brings
`spring-boot-flyway` and `flyway-core`. This was proven when the first build
failed schema validation because Flyway had not run.

## Testcontainers 2.x coordinate change

Testcontainers 2.0.5 renamed modules. The old `org.testcontainers:postgresql`
and `org.testcontainers:junit-jupiter` coordinates return HTTP 404.

Use:

- `org.testcontainers:testcontainers-postgresql`
- `org.testcontainers:testcontainers-junit-jupiter`

Both POMs were fetched successfully, resolved, and **executed** in Phases 3-4:
five `CatalogIntegrationTest` cases, nine `EmbeddingPersistenceIntegrationTest`
cases, and two live `OllamaEmbeddingIntegrationTest` cases started real
`pgvector/pgvector:1.0.0-pg17` containers. All passed.

## LangChain4j / Jackson finding

`langchain4j-ollama:1.25.0` declares Jackson 2.23.0, but the Boot 4.2.0 BOM
manages Jackson 2 at **2.21.8**, so Maven resolves:

```text
com.fasterxml.jackson.core:jackson-core:2.21.8
com.fasterxml.jackson.core:jackson-databind:2.21.8
com.fasterxml.jackson.core:jackson-annotations:2.21
```

This is a downward mediation of LangChain4j's declared version. Jackson 3.1.8
is a separate `tools.jackson` stack and does not collide at the package level.

**Status:** not used. Phase 4 implemented the embedding provider with a direct
JDK `HttpClient` + Jackson 3 and made real Ollama calls successfully. The
LangChain4j/Jackson 2 mediation risk is therefore avoided rather than resolved.
If LangChain4j is adopted later, re-run the compatibility proof first.

## Frontend (installed and verified)

| Package | Version |
|---|---|
| React / React DOM | 19.3.1 |
| React Router | 7.18.7 |
| TanStack Query | 5.108.7 |
| TypeScript | 5.9.3 |
| Vite | 8.4.2 |
| `@vitejs/plugin-react` | 6.3.1 |
| Tailwind CSS | 4.3.5 |
| `@tailwindcss/vite` | 4.3.5 |
| Vitest | 5.1.2 |
| ESLint | 10.17.0 |
| `@eslint/js` | 10.0.1 |
| typescript-eslint | 8.75.0 |
| eslint-plugin-react-hooks | 7.1.1 |
| eslint-plugin-react-refresh | 0.5.8 |
| Prettier | 3.10.2 |
| Node.js | 24.14.0 |
| npm | 10.2.0 |

Notes:

- TypeScript is pinned to 5.9.3 because typescript-eslint 8.75.0 supports
  `>=4.8.4 <6.1.0`; TypeScript 7.0.2 is not compatible with that toolchain.
- React Router 8.5.4 is the latest; 7.18.7 is used for API stability, matching
  the approved Phase 1 plan.
- `@eslint/js` versions independently of ESLint; 10.0.1 is the current release.

## Docker images

| Image | Tag | Evidence |
|---|---|---|
| pgvector | `pgvector/pgvector:1.0.0-pg17` | Pulled, ran PostgreSQL 17.12, migrations through V4, `sha256:5b07d56d9dff59b4dcfa6bb385f1870c9c4a2f30389bab4444e8d361e0739061` |
| Redis | `redis:8.2.13-alpine` | Pulled, healthy, `sha256:c2f846a0f0768d6b8049518442de3de14b71e07e12a1450fcb2573602ac0dcf3` |
| Temurin JRE (future backend image) | `eclipse-temurin:21-jre` | Tag verified only |
| nginx (future frontend image) | `nginx:1.29-alpine` | Tag verified only |
| Node (future frontend build) | `node:24.14.0-alpine` | Tag verified only |

## Ollama and model (Phase 4)

| Item | Value |
|---|---|
| Ollama | v0.40.22, portable Windows ZIP |
| Asset SHA-256 | `8c07d3b7cdc20d8d5a5e129b44f2001e1bd55a06623c448ddcfa91673103f0a8` |
| Model | `nomic-embed-text:v1.5` |
| Model digest | `0a109f422b47e3a30ba2b10eca18548e944e8a23073ee3f3e947efcf3c45e59f` |
| Model size | 274,302,450 bytes |
| Dimensions | 768 |
| Context reported by Ollama | 2048 tokens |
| Runtime | `100% GPU` on RTX 3050 Laptop, 4 GB VRAM |

## Official sources

- Spring Boot 4.2.0 BOM: `repo1.maven.org/maven2/org/springframework/boot/spring-boot-dependencies/4.2.0/`
- springdoc 3.2.1: `repo1.maven.org/maven2/org/springdoc/springdoc-openapi-starter-webmvc-ui/3.2.1/`
- Testcontainers 2.0.5 BOM: `repo1.maven.org/maven2/org/testcontainers/testcontainers-bom/2.0.5/`
- LangChain4j 1.25.0: `repo1.maven.org/maven2/dev/langchain4j/langchain4j-ollama/1.25.0/`
- Docker Hub tag API: `hub.docker.com/v2/repositories/...`
- npm registry: `registry.npmjs.org/...`

## Unresolved compatibility items

1. LangChain4j 1.25.0 runtime behavior under Jackson 2.21.8 - avoided in Phase 4;
   re-verify only if LangChain4j is adopted later.
2. React Router 8 upgrade evaluation.
3. NVIDIA driver 537.70 is below Ollama's documented 551.61 minimum. GPU
   inference works now but is not a supported configuration.
4. Tokenizer-accurate input limits are not implemented; the 6,000-character cap
   is an approximation of the 2,048-token context.
