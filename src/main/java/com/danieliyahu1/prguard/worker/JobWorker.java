package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.queue.SerialJobQueue;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Single background thread that drains the serial queue one job at a time.
 */
@Component
public class JobWorker {

	private static final Logger log = LoggerFactory.getLogger(JobWorker.class);
	private static final long POLL_MILLIS = 500;

	private final SerialJobQueue queue;
	private final JobHandler handler;
	private final MeterRegistry registry;
	private final boolean enabled;
	private volatile boolean stopping;
	private Thread thread;

	public JobWorker(SerialJobQueue queue, JobHandler handler, MeterRegistry registry,
			PrGuardProperties properties) {
		this.queue = queue;
		this.handler = handler;
		this.registry = registry;
		this.enabled = properties.workerEnabled();
		Gauge.builder("pr_guard.queue.depth", queue, SerialJobQueue::depth).register(registry);
	}

	@EventListener(ApplicationReadyEvent.class)
	public void start() {
		if (!enabled || thread != null) {
			return;
		}
		stopping = false;
		thread = new Thread(this::runLoop, "pr-guard-worker");
		thread.setDaemon(true);
		thread.start();
	}

	private void runLoop() {
		while (!stopping) {
			PullRequestJob job;
			try {
				job = queue.take(POLL_MILLIS);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				return;
			}
			if (job == null) {
				continue;
			}
			process(job);
		}
	}

	void process(PullRequestJob job) {
		try {
			if (!queue.isCancelled(job)) {
				handler.handle(job);
				registry.counter("pr_guard.jobs.processed", "outcome", "done").increment();
			}
		} catch (Exception error) {
			log.error("job failed: {}", job.key(), error);
			registry.counter("pr_guard.jobs.processed", "outcome", "error").increment();
		} finally {
			queue.complete(job);
		}
	}

	@PreDestroy
	public void stop() {
		stopping = true;
		queue.close();
		if (thread != null) {
			thread.interrupt();
		}
	}

	Counter processedCounter(String outcome) {
		return registry.counter("pr_guard.jobs.processed", "outcome", outcome);
	}
}
