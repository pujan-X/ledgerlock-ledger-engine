# syntax=docker/dockerfile:1

FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace
COPY pom.xml ./
RUN --mount=type=cache,target=/root/.m2 \
    attempt=1 \
    && until mvn -B dependency:go-offline; do \
        if [ "$attempt" -ge 3 ]; then \
            echo "mvn dependency:go-offline failed after $attempt attempts" >&2; \
            exit 1; \
        fi; \
        echo "mvn dependency:go-offline failed (attempt $attempt/3), retrying in 5s..." >&2; \
        attempt=$((attempt + 1)); \
        sleep 5; \
    done
COPY src src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B package -DskipTests \
    && mkdir -p target/extracted \
    && java -Djarmode=layertools -jar target/*.jar extract --destination target/extracted

FROM eclipse-temurin:21-jre-alpine AS runtime
ARG APK_CACHE_BUST=0
RUN echo "APK cache bust: ${APK_CACHE_BUST}" \
    && apk upgrade --no-cache \
    && addgroup -g 1001 -S ledgerlock \
    && adduser -u 1001 -S ledgerlock -G ledgerlock
WORKDIR /app

# Copy Spring Boot layers from least-frequently to most-frequently changing
COPY --from=build --chown=1001:1001 /workspace/target/extracted/dependencies/ ./
COPY --from=build --chown=1001:1001 /workspace/target/extracted/spring-boot-loader/ ./
COPY --from=build --chown=1001:1001 /workspace/target/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=1001:1001 /workspace/target/extracted/application/ ./

USER 1001:1001
EXPOSE 8080

HEALTHCHECK --interval=10s --timeout=3s --start-period=25s --retries=5 \
    CMD wget --no-verbose --tries=1 --spider http://127.0.0.1:${PORT:-8080}/actuator/health || exit 1

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "org.springframework.boot.loader.launch.JarLauncher"]
