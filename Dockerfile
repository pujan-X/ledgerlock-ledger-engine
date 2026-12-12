# syntax=docker/dockerfile:1

FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /workspace
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline
COPY src src
RUN ./mvnw -B package -DskipTests \
    && mkdir -p target/extracted \
    && java -Djarmode=layertools -jar target/*.jar extract --destination target/extracted

FROM eclipse-temurin:25-jre-alpine AS runtime
RUN addgroup -g 1001 -S ledgerlock && adduser -u 1001 -S ledgerlock -G ledgerlock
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
