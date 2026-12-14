# ---------------------------------------------------------------------------
# RecoSphereAI backend - multi-stage production image
#
# Build stage compiles and packages the Spring Boot jar; the runtime stage uses
# a Java 21 JRE, runs as an unprivileged user, and contains no build toolchain.
# Base images are pinned by digest for reproducible deployment builds.
# ---------------------------------------------------------------------------

# syntax=docker/dockerfile:1.7

FROM maven:3.9.9-eclipse-temurin-21@sha256:3a4ab3276a087bf276f79cae96b1af04f53731bec53fb2e651aca79e4b10211e AS build
WORKDIR /workspace
COPY pom.xml ./
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp -DskipTests dependency:go-offline
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-jammy@sha256:a1f290685211bdddc1bae17d9de360807e6e2c21db84111d9420416786905e9c

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 app \
    && useradd --uid 10001 --gid 10001 --no-create-home \
       --home-dir /nonexistent --shell /usr/sbin/nologin app

WORKDIR /app
COPY --from=build /workspace/target/recosphere-backend-*.jar /app/application.jar
RUN chown -R 10001:10001 /app

USER 10001:10001
EXPOSE 8081

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/application.jar"]
