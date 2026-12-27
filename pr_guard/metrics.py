"""Prometheus text metrics without an external client dependency."""

from __future__ import annotations

from collections import defaultdict
from threading import Lock
from typing import Mapping

HELP = {
    "pr_guard_webhook_requests_total": "Webhook requests handled, by result.",
    "pr_guard_jobs_enqueued_total": "Pull request jobs accepted into the queue.",
    "pr_guard_jobs_superseded_total": "Queued jobs replaced by a newer push to the same PR.",
    "pr_guard_jobs_processed_total": "Jobs finished by the worker, by outcome.",
    "pr_guard_queue_depth": "Jobs waiting in the serial queue.",
    "pr_guard_build_info": "PR Guard build information.",
}


def _labels(labels: Mapping[str, str] | None) -> str:
    if not labels:
        return ""
    inside = ",".join(
        f'{key}="{str(value).replace(chr(92), chr(92) * 2).replace(chr(34), chr(92) + chr(34))}"'
        for key, value in sorted(labels.items())
    )
    return "{" + inside + "}"


class Metrics:
    """Thread-safe counters and gauges rendered in Prometheus text format."""

    def __init__(self, version: str = "0.1.0") -> None:
        self._lock = Lock()
        self._version = version
        self._counters: dict[tuple[str, tuple[tuple[str, str], ...]], float] = defaultdict(float)
        self._gauges: dict[tuple[str, tuple[tuple[str, str], ...]], float] = defaultdict(float)

    def inc(
        self, name: str, labels: Mapping[str, str] | None = None, amount: float = 1.0
    ) -> None:
        key = (name, tuple(sorted((labels or {}).items())))
        with self._lock:
            self._counters[key] += amount

    def set_gauge(
        self, name: str, value: float, labels: Mapping[str, str] | None = None
    ) -> None:
        key = (name, tuple(sorted((labels or {}).items())))
        with self._lock:
            self._gauges[key] = value

    def value(self, name: str, labels: Mapping[str, str] | None = None) -> float:
        key = (name, tuple(sorted((labels or {}).items())))
        with self._lock:
            return self._counters.get(key, self._gauges.get(key, 0.0))

    def render(self) -> str:
        lines: list[str] = []
        with self._lock:
            counters = dict(self._counters)
            gauges = dict(self._gauges)
        for name, value in sorted(gauges.items()):
            key, label_items = name
            if key not in HELP:
                continue
            lines.append(f"# HELP {key} {HELP[key]}")
            lines.append(f"# TYPE {key} gauge")
            lines.append(f"{key}{_labels(dict(label_items))} {value:g}")
        for name, value in sorted(counters.items()):
            key, label_items = name
            if key not in HELP:
                continue
            lines.append(f"# HELP {key} {HELP[key]}")
            lines.append(f"# TYPE {key} counter")
            lines.append(f"{key}{_labels(dict(label_items))} {value:g}")
        lines.append("# HELP pr_guard_build_info PR Guard build information.")
        lines.append("# TYPE pr_guard_build_info gauge")
        lines.append(f'pr_guard_build_info{{version="{self._version}"}} 1')
        return "\n".join(lines) + "\n"
