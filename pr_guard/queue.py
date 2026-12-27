"""Serial job queue: one job at a time; newest push for a PR supersedes older ones."""

from __future__ import annotations

from collections import OrderedDict
from threading import Condition, Lock
from typing import Callable

from .events import PullRequestJob


class SerialQueue:
    """A FIFO queue keyed by repo+PR with supersede/cancel semantics."""

    def __init__(self) -> None:
        self._lock = Lock()
        self._changed = Condition(self._lock)
        self._pending: "OrderedDict[str, PullRequestJob]" = OrderedDict()
        self._running: PullRequestJob | None = None
        self._cancelled: set[str] = set()
        self._closed = False

    def enqueue(self, job: PullRequestJob) -> bool:
        """Queue a job. Returns True when it replaced or cancelled an older job."""

        with self._lock:
            superseded = False
            if job.key in self._pending:
                self._pending[job.key] = job
                superseded = True
            else:
                self._pending[job.key] = job
            if self._running is not None and self._running.key == job.key:
                self._cancelled.add(self._running.job_id)
                superseded = True
            self._changed.notify_all()
            return superseded

    def take(self, timeout: float | None = None) -> PullRequestJob | None:
        """Wait for the next job; returns None on timeout or close."""

        with self._lock:
            if not self._pending and not self._closed:
                self._changed.wait(timeout)
            if self._pending:
                _, job = self._pending.popitem(last=False)
                self._running = job
                return job
            return None

    def complete(self, job: PullRequestJob) -> None:
        with self._lock:
            if self._running is not None and self._running.job_id == job.job_id:
                self._running = None
            self._cancelled.discard(job.job_id)
            self._changed.notify_all()

    def is_cancelled(self, job: PullRequestJob) -> bool:
        with self._lock:
            return job.job_id in self._cancelled

    def depth(self) -> int:
        with self._lock:
            return len(self._pending)

    def close(self) -> None:
        with self._lock:
            self._closed = True
            self._changed.notify_all()


def run_worker_loop(
    queue: SerialQueue,
    handler: Callable[[PullRequestJob], None],
    stop: Callable[[], bool],
) -> None:
    """Process queued jobs one at a time until stop() becomes true."""

    while not stop():
        job = queue.take(timeout=0.5)
        if job is None:
            continue
        try:
            if not queue.is_cancelled(job):
                handler(job)
        finally:
            queue.complete(job)
