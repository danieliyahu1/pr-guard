import threading

from pr_guard.events import PullRequestJob
from pr_guard.queue import SerialQueue, run_worker_loop


def _job(key: str, sha: str = "abc") -> PullRequestJob:
    repo, number = key.split("#")
    return PullRequestJob(
        key=key,
        repo=repo,
        pr_number=int(number),
        action="synchronize",
        head_sha=sha,
        base_ref="master",
        clone_url=f"https://github.com/{repo}.git",
    )


def test_jobs_run_in_order_one_at_a_time():
    queue = SerialQueue()
    first, second = _job("o/r#1"), _job("o/r#2")
    queue.enqueue(first)
    queue.enqueue(second)
    assert queue.take(timeout=0.01) == first
    assert queue.depth() == 1
    queue.complete(first)
    assert queue.take(timeout=0.01) == second
    queue.complete(second)
    assert queue.take(timeout=0.01) is None


def test_newer_push_for_same_pr_replaces_pending_job():
    queue = SerialQueue()
    old, new, other = _job("o/r#1", "old"), _job("o/r#1", "new"), _job("o/r#2")
    assert queue.enqueue(old) is False
    assert queue.enqueue(other) is False
    assert queue.enqueue(new) is True
    taken = queue.take(timeout=0.01)
    assert taken == new  # the superseded slot is reused, newer commit wins
    queue.complete(new)
    assert queue.take(timeout=0.01) == other
    queue.complete(other)
    assert queue.depth() == 0


def test_newer_push_cancels_running_job_for_same_pr():
    queue = SerialQueue()
    running = _job("o/r#1", "old")
    queue.enqueue(running)
    assert queue.take(timeout=0.01) == running
    assert queue.enqueue(_job("o/r#1", "new")) is True
    assert queue.is_cancelled(running)
    queue.complete(running)
    assert not queue.is_cancelled(running)


def test_worker_loop_skips_cancelled_job_before_calling_handler():
    cancelled = _job("o/r#1", "cancelled")
    current = _job("o/r#1", "current")
    returned = [cancelled, current]
    stop = threading.Event()
    seen: list[str] = []
    completed: list[str] = []

    class FakeQueue:
        def take(self, timeout=None):
            return returned.pop(0) if returned else None

        def is_cancelled(self, job):
            return job is cancelled

        def complete(self, job):
            completed.append(job.head_sha)

    def handler(job: PullRequestJob) -> None:
        seen.append(job.head_sha)
        stop.set()

    run_worker_loop(FakeQueue(), handler, stop.is_set)
    assert seen == ["current"]
    assert completed == ["cancelled", "current"]


def test_worker_loop_stops_after_last_job():
    queue = SerialQueue()
    seen: list[str] = []
    stop = threading.Event()

    def handler(job: PullRequestJob) -> None:
        seen.append(job.key)
        stop.set()

    queue.enqueue(_job("o/r#9"))
    thread = threading.Thread(target=run_worker_loop, args=(queue, handler, stop.is_set))
    thread.start()
    thread.join(timeout=5)
    assert seen == ["o/r#9"]
