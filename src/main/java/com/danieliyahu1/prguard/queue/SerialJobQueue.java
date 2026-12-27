package com.danieliyahu1.prguard.queue;

import com.danieliyahu1.prguard.webhook.PullRequestJob;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Component;

/**
 * Serial FIFO queue keyed by repo+PR. One job runs at a time; a newer push for
 * the same PR replaces a pending job and cancels a running one.
 */
@Component
public class SerialJobQueue {

	private final ReentrantLock lock = new ReentrantLock();
	private final Condition changed = lock.newCondition();
	private final Map<String, PullRequestJob> pending = new LinkedHashMap<>();
	private final Set<String> cancelled = new HashSet<>();
	private PullRequestJob running;
	private boolean closed;

	/**
	 * Queue a job. Returns true when it replaced or cancelled an older job.
	 */
	public boolean enqueue(PullRequestJob job) {
		lock.lock();
		try {
			boolean superseded = pending.containsKey(job.key());
			pending.put(job.key(), job);
			if (running != null && running.key().equals(job.key())) {
				cancelled.add(running.jobId());
				superseded = true;
			}
			changed.signalAll();
			return superseded;
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Wait for the next job; returns null on timeout or close.
	 */
	public PullRequestJob take(long timeoutMillis) throws InterruptedException {
		lock.lock();
		try {
			if (pending.isEmpty() && !closed) {
				changed.await(timeoutMillis, TimeUnit.MILLISECONDS);
			}
			if (pending.isEmpty()) {
				return null;
			}
			var iterator = pending.entrySet().iterator();
			var entry = iterator.next();
			iterator.remove();
			running = entry.getValue();
			return running;
		} finally {
			lock.unlock();
		}
	}

	public void complete(PullRequestJob job) {
		lock.lock();
		try {
			if (running != null && running.jobId().equals(job.jobId())) {
				running = null;
			}
			cancelled.remove(job.jobId());
			changed.signalAll();
		} finally {
			lock.unlock();
		}
	}

	public boolean isCancelled(PullRequestJob job) {
		lock.lock();
		try {
			return cancelled.contains(job.jobId());
		} finally {
			lock.unlock();
		}
	}

	public int depth() {
		lock.lock();
		try {
			return pending.size();
		} finally {
			lock.unlock();
		}
	}

	public void close() {
		lock.lock();
		try {
			closed = true;
			changed.signalAll();
		} finally {
			lock.unlock();
		}
	}
}
