# ==============================================================================
# Stage 1: Node stage with the OpenCode CLI for the business-review agent
# ==============================================================================
FROM node:lts-slim AS node

RUN npm install -g --allow-scripts=@opencode/cli @opencode/cli@2

# ==============================================================================
# Stage 2: Build the Spring Boot fat JAR (Java 21 / Maven)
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
# Stage 3: Runtime image (JDK 21 + Maven + Python quality gate + opencode CLI)
# ==============================================================================
# Python 3.12 (Ubuntu 24.04) is required by crapper >= 3.11.
FROM eclipse-temurin:21-jdk-noble AS runtime

ENV DEBIAN_FRONTEND=noninteractive

# The worker runs git, Maven/JaCoCo and Python (crapper + dryer) against the
# reviewed Java/Maven project, so all of them live in the image.
RUN apt-get update && apt-get install -y --no-install-recommends \
      tini git maven python3 python3-venv ca-certificates curl \
    && rm -rf /var/lib/apt/lists/*

RUN python3 -m venv /opt/quality-gate \
    && /opt/quality-gate/bin/pip install --no-cache-dir --quiet \
      'git+https://github.com/unclebob/crapper@fdd0c01387e4211c74b23c2cdd11c06d90883838' \
      'git+https://github.com/unclebob/dryer@ad371d460854b937039410d2c3889a4da94a753a' \
      'tree-sitter-language-pack<2'

# Node + `opencode run` for the advisory business review.
COPY --from=node /usr/local/bin /usr/local/bin
COPY --from=node /usr/local/lib/node_modules /usr/local/lib/node_modules

RUN (getent group 10001 >/dev/null || groupadd --gid 10001 prguard) \
    && (id -u 10001 >/dev/null 2>&1 || useradd --uid 10001 --gid 10001 --create-home --shell /usr/sbin/nologin prguard) \
    && mkdir -p /app /data/workspaces && chown -R 10001:10001 /app /data

COPY --from=build --chown=prguard:prguard /build/target/app.jar /app/app.jar
COPY --chown=prguard:prguard scripts/ /app/scripts/
COPY --chown=prguard:prguard business-review.yaml /app/business-review.yaml

USER 10001
WORKDIR /app

EXPOSE 8080 9090

ENTRYPOINT ["tini", "--"]
CMD ["java", "-Xms256m", "-Xmx768m", "-jar", "app.jar"]
