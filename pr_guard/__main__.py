"""Entrypoint: public webhook API on PORT and internal metrics server on METRICS_PORT."""

from __future__ import annotations

import logging

import uvicorn

from .app import create_app
from .config import Settings
from .metrics import Metrics
from .metrics_server import MetricsServer
from .queue import SerialQueue


def main() -> None:
    settings = Settings.from_env()
    logging.basicConfig(level=settings.log_level.upper())
    metrics = Metrics()
    app = create_app(settings, metrics, SerialQueue())
    metrics_server = MetricsServer(metrics, port=settings.metrics_port)
    metrics_server.start()
    try:
        uvicorn.run(app, host="0.0.0.0", port=settings.port, log_level=settings.log_level)
    finally:
        metrics_server.stop()


if __name__ == "__main__":
    main()
