import socket

from pr_guard.config import Settings
from pr_guard.metrics import Metrics
from pr_guard.metrics_server import MetricsServer


def test_render_exposes_prometheus_text_for_known_metrics():
    metrics = Metrics()
    metrics.inc("pr_guard_webhook_requests_total", {"result": "queued"})
    metrics.inc("pr_guard_jobs_enqueued_total", amount=2)
    metrics.set_gauge("pr_guard_queue_depth", 3)
    text = metrics.render()
    assert 'pr_guard_webhook_requests_total{result="queued"} 1' in text
    assert "pr_guard_jobs_enqueued_total 2" in text
    assert "pr_guard_queue_depth 3" in text
    assert 'pr_guard_build_info{version="0.1.0"} 1' in text
    assert "# TYPE pr_guard_queue_depth gauge" in text


def test_unknown_metrics_are_not_rendered():
    metrics = Metrics()
    metrics.inc("unknown_metric")
    assert "unknown_metric" not in metrics.render()


def test_metrics_server_serves_metrics_on_ephemeral_port():
    metrics = Metrics()
    metrics.inc("pr_guard_jobs_enqueued_total")
    server = MetricsServer(metrics, host="127.0.0.1", port=0)
    port = server.start()
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=2) as conn:
            conn.sendall(b"GET /metrics HTTP/1.0\r\nHost: localhost\r\n\r\n")
            chunks = []
            while True:
                chunk = conn.recv(65536)
                if not chunk:
                    break
                chunks.append(chunk)
        data = b"".join(chunks).decode()
        assert "200 OK" in data
        assert "pr_guard_jobs_enqueued_total 1" in data
    finally:
        server.stop()


def test_settings_parse_environment():
    settings = Settings.from_env(
        {"PORT": "18080", "METRICS_PORT": "19090", "GITHUB_WEBHOOK_SECRET": "s"}
    )
    assert settings.port == 18080
    assert settings.metrics_port == 19090
    assert settings.webhook_secret == "s"
