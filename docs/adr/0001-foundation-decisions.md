# ADR 0001 - Phase 2 foundation decisions

- **Status:** Accepted for Phase 2; Phase 4 resolutions recorded in ADR 0003
- **Date:** 2026-12-12

## Context

The environment has a full C: drive (~9 GB free), an existing Oracle JDK 22 and
Temurin JDK 17, no working global Maven, no JDK 21 installation, and no Ollama.
E: has ~157 GB free. Phase 2 must create only the foundation and must not
install Ollama, download models, or start application containers.

## Decisions

### 1. Java 22 with `--release 21`

Oracle JDK 22.0.2 is a complete JDK and can emit Java 21 bytecode. Phase 2
verifies class file major version 65 with an actual compilation and execution.
No new JDK is downloaded. Global `JAVA_HOME` remains untouched.

**Consequence:** runtime used for local development is Java 22; produced
artifacts target Java 21. If a Java 21 runtime is required later, the existing
Temurin JDK 21 inside the VS Code extension pack can be evaluated, or a JDK 21
installation can be approved separately.

### 2. Spring Boot 4.2.0

The requirement was changed to prefer Boot 4.2.0, subject to verification.
Boot 4.2.0 is the current OSS-supported line and manages Spring Framework 7.1.0,
Security 7.2.0, Data 2026.1.0, Hibernate 7.4.15, Flyway 12.11.0, Testcontainers
2.0.5, and both Jackson 3.1.8 and Jackson 2.21.8.

### 3. Minimal Phase 2 dependency set

Only `webmvc`, `validation`, `actuator`, and test starters are on the backend
classpath. Persistence, Redis, Security, Flyway, Testcontainers, springdoc, and
LangChain4j are verified through a separate resolution probe and added in the
phases that use them. This keeps the Phase 2 app startable without a database
and avoids unverified dependency mixing.

### 4. Project-local Maven

Maven 3.9.9 is copied from the existing VS Code Java extension pack to
`E:\RecoSphereAI\.tools\apache-maven-3.9.9`. It is not installed globally and
does not use the C: `.m2` repository. No Maven wrapper is committed, to avoid
the wrapper distribution cache on C:.

### 5. React Router 7

React Router 7.18.7 is used, matching the approved Phase 1 plan. Version 8.5.4
is the latest and requires React >= 19.2.7, which is satisfied, but adopting a
new major is deferred until its API changes are evaluated. This is a documented
choice, not a silent downgrade.

### 6. Template-based explanations

Recommendation explanations will be derived from score components and reason
codes. No LLM is used for explanations in the initial implementation.

## Unresolved / deferred

- LangChain4j 1.25.0 declares Jackson 2.23.0, while Boot 4.2.0 manages Jackson 2
  at 2.21.8. **Resolved in Phase 4:** not used; a direct HTTP provider was
  implemented instead (ADR 0003).
- React Router 8 upgrade evaluation.
- NVIDIA driver update before relying on Ollama GPU inference. **Phase 4
  exception:** GPU use was verified on driver 537.70 without changing it; this
  remains unsupported (ADR 0003).
- Docker image/container/volume inventory requires starting Docker Desktop.
