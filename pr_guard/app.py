"""FastAPI webhook service: verify GitHub signatures and enqueue PR jobs."""

from __future__ import annotations

import json
import logging
import threading
from contextlib import asynccontextmanager
from typing import AsyncIterator, Callable

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from .config import Settings
from .events import PullRequestJob, parse_pull_request_event, verify_signature
from .metrics import Metrics
from .queue import SerialQueue, run_worker_loop

logger = logging.getLogger("pr_guard")


def default_handler(job: PullRequestJob) -> None:
    """Placeholder worker: PRGD-9 fills in clone, quality gate and posting."""

    logger.info("accepted job %s %s @ %s", job.key, job.action, job.head_sha)


class WebhookHandler:
    """Turns a signed webhook request into a queued job and metrics."""

    def __init__(self, settings: Settings, metrics: Metrics, queue: SerialQueue) -> None:
        self._settings = settings
        self._metrics = metrics
        self._queue = queue

    def handle(
        self, body: bytes, event_name: str | None, signature: str | None
    ) -> tuple[int, dict[str, str]]:
        if not verify_signature(self._settings.webhook_secret, body, signature):
            return self._result(401, "unauthorized", {"error": "invalid signature"})
        payload = self._decode(body)
        if payload is None:
            return self._result(400, "invalid", {"error": "invalid json object"})
        job = parse_pull_request_event(event_name, payload)
        if job is None:
            return self._result(202, "ignored", {"status": "ignored"})
        return self._enqueue(job)

    def _decode(self, body: bytes) -> dict | None:
        try:
            payload = json.loads(body or b"{}")
        except json.JSONDecodeError:
            return None
        return payload if isinstance(payload, dict) else None

    def _enqueue(self, job: PullRequestJob) -> tuple[int, dict[str, str]]:
        superseded = self._queue.enqueue(job)
        self._metrics.inc("pr_guard_jobs_enqueued_total")
        if superseded:
            self._metrics.inc("pr_guard_jobs_superseded_total")
        self._metrics.set_gauge("pr_guard_queue_depth", self._queue.depth())
        return self._result(202, "queued", {"status": "queued", "key": job.key})

    def _result(
        self, status: int, label: str, body: dict[str, str]
    ) -> tuple[int, dict[str, str]]:
        self._metrics.inc("pr_guard_webhook_requests_total", {"result": label})
        return status, body


def _wrap_handler(
    process: Callable[[PullRequestJob], None],
    metrics: Metrics,
    queue: SerialQueue,
) -> Callable[[PullRequestJob], None]:
    def wrapped(job: PullRequestJob) -> None:
        try:
            process(job)
            metrics.inc("pr_guard_jobs_processed_total", {"outcome": "done"})
        except Exception:  # noqa: BLE001 - one bad job must not kill the worker
            logger.exception("job failed: %s", job.key)
            metrics.inc("pr_guard_jobs_processed_total", {"outcome": "error"})
        finally:
            metrics.set_gauge("pr_guard_queue_depth", queue.depth())

    return wrapped


def create_app(
    settings: Settings | None = None,
    metrics: Metrics | None = None,
    queue: SerialQueue | None = None,
    handler: Callable[[PullRequestJob], None] | None = None,
    start_worker: bool = True,
) -> FastAPI:
    config = settings or Settings.from_env()
    counters = metrics or Metrics()
    jobs = queue or SerialQueue()
    process = handler or default_handler
    stop = threading.Event()
    worker: threading.Thread | None = None
    webhook_handler = WebhookHandler(config, counters, jobs)

    @asynccontextmanager
    async def lifespan(_app: FastAPI) -> AsyncIterator[None]:
        nonlocal worker
        if start_worker:
            worker = threading.Thread(
                target=run_worker_loop,
                args=(jobs, _wrap_handler(process, counters, jobs), stop.is_set),
                name="pr-guard-worker",
                daemon=True,
            )
            worker.start()
        try:
            yield
        finally:
            stop.set()
            if worker is not None:
                worker.join(timeout=5)

    app = FastAPI(title="pr-guard", version="0.1.0", lifespan=lifespan)
    app.state.settings = config
    app.state.metrics = counters
    app.state.queue = jobs

    @app.get("/healthz")
    def healthz() -> dict[str, str]:
        return {"status": "ok", "service": "pr-guard"}

    @app.post("/webhook")
    async def webhook(request: Request) -> JSONResponse:
        status, body = webhook_handler.handle(
            await request.body(),
            request.headers.get("X-GitHub-Event"),
            request.headers.get("X-Hub-Signature-256"),
        )
        return JSONResponse(body, status_code=status)

    return app
