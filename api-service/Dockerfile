# Multi-stage Dockerfile for api-service (Spring Boot 4.2.0 / Pure Java 25)
# Build from the repository root:
#   docker build -f api-service/Dockerfile -t ias-entitlement-api:0.1.0 .
#
# Note: entitlement-mappings-kotlin is intentionally NOT bundled here.
# It is loaded dynamically at runtime via URLClassLoader from POLICY_JAR_PATH
# (mounted by the load-policy-jar initContainer in k8s/openshift/deployment.yaml).

# -----------------------------------------------------------------------------
# Stage 1: Build executable Spring Boot JAR
# -----------------------------------------------------------------------------
FROM eclipse-temurin:25-jdk AS builder

WORKDIR /workspace

# Copy Gradle wrapper and build metadata first to maximize layer caching
COPY gradlew gradlew.bat settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle

# Ensure wrapper is executable
RUN chmod +x gradlew

# Copy module build scripts
COPY entitlement-contract/build.gradle.kts ./entitlement-contract/
COPY api-service/build.gradle.kts ./api-service/
COPY entitlement-mappings-kotlin/build.gradle.kts ./entitlement-mappings-kotlin/

# Copy source code for api-service and its compile-time contract only
COPY entitlement-contract/src ./entitlement-contract/src
COPY api-service/src ./api-service/src

# Build the Spring Boot fat JAR (skip tests; run tests in CI)
RUN ./gradlew :api-service:bootJar --no-daemon -x test

# -----------------------------------------------------------------------------
# Stage 2: Minimal runtime image (OpenShift restricted-v2 SCC compatible)
# -----------------------------------------------------------------------------
FROM eclipse-temurin:25-jre AS runtime

WORKDIR /app

# Create directory structure matching k8s/openshift/deployment.yaml mount points
# and make /app readable/executable by group 0 for OpenShift arbitrary UID support
RUN mkdir -p /opt/policies \
    && chgrp -R 0 /app /opt/policies \
    && chmod -R g=u /app /opt/policies

COPY --from=builder --chown=1001:0 /workspace/api-service/build/libs/*.jar /app/app.jar

# Default non-root user; OpenShift restricted-v2 SCC may override UID with one in GID 0
USER 1001

ENV SERVER_PORT=8080 \
    POLICY_JAR_PATH=/opt/policies/entitlement-mappings.jar \
    SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+UseContainerSupport -Djava.io.tmpdir=/tmp"

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
