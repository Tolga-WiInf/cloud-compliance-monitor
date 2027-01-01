# Stage 1: Build & Protobuf-Codegen
FROM maven:3.9.9-eclipse-temurin-21 AS builder
WORKDIR /build

COPY services/audit-api/pom.xml ./pom.xml
COPY proto/compliance.proto ./src/main/proto/compliance.proto
COPY services/audit-api/src ./src

RUN mvn -B clean package -DskipTests

# Stage 2: Minimale Non-Root-Runtime (Security by Design)
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S -g 1001 appgroup && adduser -S -u 1001 -G appgroup appuser
COPY --from=builder /build/target/audit-api-1.0.0.jar /app/app.jar
RUN chown -R 1001:1001 /app

USER 1001:1001
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-Djava.io.tmpdir=/tmp", "-jar", "/app/app.jar"]
