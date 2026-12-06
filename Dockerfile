# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline
COPY src src
RUN ./mvnw -B package -DskipTests

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -g 1001 -S ledgerlock && adduser -u 1001 -S ledgerlock -G ledgerlock
WORKDIR /app
COPY --from=build /workspace/target/*.jar app.jar
RUN chown -R ledgerlock:ledgerlock /app
USER 1001:1001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
