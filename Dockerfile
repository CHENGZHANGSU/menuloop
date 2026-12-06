# ============================================================
# MenuLoop — single-JAR production image
#
# The Maven build runs from the repository ROOT (multi-module parent POM),
# which triggers frontend-maven-plugin: it downloads Node v22, runs
# `npm install` + `npm run build`, and copies the Vite output into
# backend/src/main/resources/static/. The final JAR therefore serves
# BOTH the Vue SPA and /api/** on one port.
#
# Build:  docker build -t menuloop .
# Run:    docker run -p 8080:8080 -e DB_PASSWORD=... -e MENULOOP_JWT_SECRET=... menuloop
# ============================================================

# ---------- Stage 1: build (Maven + JDK 17) ----------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app

# Copy POMs first so dependency download is cached as its own layer.
COPY pom.xml ./
COPY backend/pom.xml backend/
COPY frontend/pom.xml frontend/

# Warm the Maven cache. Ignore failures here: the full offline resolution
# is not guaranteed on first run, but downloads still populate the cache.
RUN mvn -B dependency:go-offline -DskipTests || true

# Copy sources and build the complete app (frontend + backend).
COPY backend/src backend/src
COPY frontend/src frontend/src
COPY frontend/package.json frontend/package-lock.json frontend/
COPY frontend/index.html frontend/
COPY frontend/vite.config.js frontend/

# NOTE: .m2-settings.xml is deliberately NOT copied. In Docker the default
# ~/.m2/repository is writable, so no workspace-local repo workaround is
# needed (and the file is gitignored / machine-specific anyway).
RUN mvn -B clean package -DskipTests

# ---------- Stage 2: runtime (JRE 17 only) ----------
FROM eclipse-temurin:17-jre
WORKDIR /app

COPY --from=build /app/backend/target/backend-0.0.1-SNAPSHOT.jar app.jar

# PaaS platforms (Railway/Render/Koyeb) inject PORT at runtime; Spring reads
# it via ${PORT:8088}. Expose 8080 as a neutral default for local docker run.
ENV PORT=8080
EXPOSE 8080

# Fixed secret is injected by the platform; see README "Environment variables".
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
