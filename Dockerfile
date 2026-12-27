# ==============================================================================
# Stage 1: Build the Spring Boot fat JAR (Java 21 / Maven)
# ==============================================================================
FROM eclipse-temurin:21-jdk-alpine AS build

WORKDIR /build

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

COPY src/ src/
RUN ./mvnw package -DskipTests -B && \
    mv target/*.jar target/app.jar

# ==============================================================================
# Stage 2: Runtime image (arm64-friendly Alpine, JDK 21 + Maven + Python)
# ==============================================================================
FROM eclipse-temurin:21-jdk-alpine AS runtime

# The worker runs `mvn`/JaCoCo against reviewed Java projects, so the runtime
# carries Maven, git and Python (for scripts/quality_gate.py).
RUN apk add --no-cache tini git maven python3

RUN addgroup -S -g 10001 prguard && adduser -S -u 10001 -G prguard prguard
RUN mkdir -p /app /data && chown -R prguard:prguard /app /data

COPY --from=build --chown=prguard:prguard /build/target/app.jar /app/app.jar
COPY --chown=prguard:prguard scripts/ /app/scripts/
COPY --chown=prguard:prguard business-review.yaml /app/business-review.yaml

USER prguard
WORKDIR /app

EXPOSE 8080 9090

ENTRYPOINT ["tini", "--"]
CMD ["java", "-Xms256m", "-Xmx768m", "-jar", "app.jar"]
