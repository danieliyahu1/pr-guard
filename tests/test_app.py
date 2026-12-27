import hashlib
import hmac
import json
import threading
import time

from fastapi.testclient import TestClient

from pr_guard.app import create_app
from pr_guard.config import Settings
from pr_guard.metrics import Metrics
from pr_guard.queue import SerialQueue


SECRET = "test-webhook-secret"


def _signed(payload: dict) -> tuple[bytes, dict[str, str]]:
    body = json.dumps(payload).encode()
    signature = "sha256=" + hmac.new(SECRET.encode(), body, hashlib.sha256).hexdigest()
    return body, {"X-Hub-Signature-256": signature, "X-GitHub-Event": "pull_request", "Content-Type": "application/json"}


def _payload(action: str = "opened") -> dict:
    return {
        "action": action,
        "number": 3,
        "repository": {"full_name": "owner/repo", "clone_url": "https://github.com/owner/repo.git"},
        "pull_request": {"number": 3, "head": {"sha": "deadbeef"}, "base": {"ref": "master"}},
    }


def test_component_webhook_enqueues_and_worker_processes():
    processed = threading.Event()
    seen: list[str] = []

    def handler(job) -> None:
        seen.append(job.key)
        processed.set()

    metrics = Metrics()
    queue = SerialQueue()
    app = create_app(
        Settings(webhook_secret=SECRET), metrics, queue, handler=handler, start_worker=True
    )
    with TestClient(app) as client:
        health = client.get("/healthz")
        assert health.status_code == 200
        assert health.json()["status"] == "ok"

        body, headers = _signed(_payload())
        response = client.post("/webhook", content=body, headers=headers)
        assert response.status_code == 202
        assert response.json() == {"status": "queued", "key": "owner/repo#3"}
        assert processed.wait(timeout=5)
        assert seen == ["owner/repo#3"]

    assert metrics.value("pr_guard_jobs_processed_total", {"outcome": "done"}) == 1


def test_component_rejects_bad_signature_and_ignores_other_actions():
    metrics = Metrics()
    app = create_app(
        Settings(webhook_secret=SECRET),
        metrics,
        SerialQueue(),
        handler=lambda job: None,
        start_worker=False,
    )
    with TestClient(app) as client:
        body, headers = _signed(_payload())
        headers["X-Hub-Signature-256"] = "sha256=" + "0" * 64
        assert client.post("/webhook", content=body, headers=headers).status_code == 401

        body, headers = _signed(_payload("closed"))
        response = client.post("/webhook", content=body, headers=headers)
        assert response.status_code == 202
        assert response.json()["status"] == "ignored"

        body, headers = _signed(_payload())
        headers["X-GitHub-Event"] = "push"
        assert client.post("/webhook", content=body, headers=headers).json()["status"] == "ignored"

    assert metrics.value("pr_guard_webhook_requests_total", {"result": "unauthorized"}) == 1
    assert metrics.value("pr_guard_webhook_requests_total", {"result": "ignored"}) == 2
