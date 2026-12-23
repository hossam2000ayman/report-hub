# One deployable image (ADR-002, ADR-007): Vue SPA built into the Spring Boot jar.
# Build from the repo root:  docker build -t reporthub .
# Tests are NOT run here (Testcontainers needs Docker); CI runs them before this build.

# ---- 1. Frontend: build the Vue app into frontend/dist ----
FROM node:24-alpine AS frontend
WORKDIR /src/frontend
RUN corepack enable
COPY frontend/package.json frontend/pnpm-lock.yaml ./
RUN --mount=type=cache,target=/root/.local/share/pnpm/store pnpm install --frozen-lockfile
COPY frontend/ ./
COPY api/ /src/api/
RUN pnpm build

# ---- 2. Backend: copy the SPA into static/ and build the jar ----
FROM eclipse-temurin:25-jdk AS backend
WORKDIR /src/backend
COPY backend/gradlew backend/settings.gradle.kts backend/build.gradle.kts ./
COPY backend/gradle/ gradle/
RUN --mount=type=cache,target=/root/.gradle sh gradlew --no-daemon dependencies > /dev/null
COPY backend/src/ src/
COPY --from=frontend /src/frontend/dist/ src/main/resources/static/
RUN --mount=type=cache,target=/root/.gradle sh gradlew --no-daemon bootJar \
    && cp build/libs/*.jar /app.jar

# ---- 3. Runtime: small JRE image, non-root user ----
FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=backend /app.jar app.jar
USER app
EXPOSE 8080
ENV SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=5 \
    CMD wget -qO- http://localhost:8080/actuator/health/liveness | grep -q '"status":"UP"' || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
