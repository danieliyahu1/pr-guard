"""Runtime settings parsed once from the environment."""

from __future__ import annotations

import os
from dataclasses import dataclass
from typing import Mapping


def _port(env: Mapping[str, str], name: str, default: int) -> int:
    raw = env.get(name, "").strip()
    if not raw:
        return default
    value = int(raw)
    if not 1 <= value <= 65535:
        raise ValueError(f"{name} must be a TCP port, got {value}")
    return value


@dataclass(frozen=True)
class Settings:
    """Everything the service reads from its environment."""

    webhook_secret: str = ""
    github_app_id: str = ""
    github_app_private_key: str = ""
    opencode_api_key: str = ""
    port: int = 8080
    metrics_port: int = 9090
    data_dir: str = "/data"
    log_level: str = "info"

    @classmethod
    def from_env(cls, env: Mapping[str, str] | None = None) -> "Settings":
        source = os.environ if env is None else env
        return cls(
            webhook_secret=source.get("GITHUB_WEBHOOK_SECRET", ""),
            github_app_id=source.get("GITHUB_APP_ID", ""),
            github_app_private_key=source.get("GITHUB_APP_PRIVATE_KEY", ""),
            opencode_api_key=source.get("OPENCODE_API_KEY", ""),
            port=_port(source, "PORT", 8080),
            metrics_port=_port(source, "METRICS_PORT", 9090),
            data_dir=source.get("DATA_DIR", "/data"),
            log_level=source.get("LOG_LEVEL", "info").lower(),
        )
