# PR Guard image for the OCI k3s box (Ampere / arm64).
#
# One image, one process: the FastAPI webhook service and the serial worker
# (PRGD-9) share the image. The quality gate runs Maven/JaCoCo against the
# reviewed repository, so the runtime carries JDK 21 + Maven + git + Python.
FROM eclipse-temurin:21-jdk-jammy AS build

ENV DEBIAN_FRONTEND=noninteractive PYTHONDONTWRITEBYTECODE=1
RUN apt-get update && apt-get install -y --no-install-recommends \
      python3 python3-venv python3-pip ca-certificates \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /build
RUN python3 -m venv /opt/venv
COPY pyproject.toml README.md ./
COPY pr_guard ./pr_guard
RUN /opt/venv/bin/pip install --no-cache-dir .

FROM eclipse-temurin:21-jdk-jammy AS runtime

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PATH="/opt/venv/bin:${PATH}" \
    HOME=/data

RUN apt-get update && apt-get install -y --no-install-recommends \
      python3 git maven ca-certificates curl \
    && rm -rf /var/lib/apt/lists/*

# Explicit numeric UID/GID so Kubernetes can enforce runAsNonRoot.
RUN useradd --uid 10001 --gid 10001 --create-home --shell /usr/sbin/nologin prguard \
    && mkdir -p /app /data && chown -R prguard:prguard /app /data

COPY --from=build /opt/venv /opt/venv
WORKDIR /app
COPY --chown=prguard:prguard pr_guard ./pr_guard
COPY --chown=prguard:prguard scripts ./scripts
COPY --chown=prguard:prguard business-review.yaml ./business-review.yaml
COPY --chown=prguard:prguard pyproject.toml README.md ./

USER 10001

EXPOSE 8080 9090

CMD ["python", "-m", "pr_guard"]
