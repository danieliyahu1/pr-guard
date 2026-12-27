package com.danieliyahu1.prguard.webhook;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.queue.SerialJobQueue;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Verifies a webhook request, filters events, and enqueues pull request jobs.
 */
@Service
public class WebhookService {

	private final PrGuardProperties properties;
	private final SerialJobQueue queue;
	private final ObjectMapper mapper;
	private final MeterRegistry registry;
	private final Counter enqueued;
	private final Counter superseded;

	public WebhookService(PrGuardProperties properties, SerialJobQueue queue, ObjectMapper mapper,
			MeterRegistry registry) {
		this.properties = properties;
		this.queue = queue;
		this.mapper = mapper;
		this.registry = registry;
		this.enqueued = registry.counter("pr_guard.jobs.enqueued");
		this.superseded = registry.counter("pr_guard.jobs.superseded");
	}

	public record Result(int status, Map<String, Object> body) {
	}

	public Result handle(byte[] body, String eventName, String signature) {
		if (!WebhookSignature.verify(properties.webhookSecret(), body, signature)) {
			return result(401, "unauthorized", Map.of("error", "invalid signature"));
		}
		JsonNode payload = decode(body);
		if (payload == null) {
			return result(400, "invalid", Map.of("error", "invalid json object"));
		}
		var job = PullRequestEventParser.parse(eventName, payload);
		if (job.isEmpty()) {
			return result(202, "ignored", Map.of("status", "ignored"));
		}
		return enqueue(job.get());
	}

	private JsonNode decode(byte[] body) {
		try {
			byte[] safe = body == null ? new byte[0] : body;
			JsonNode node = mapper.readTree(safe.length == 0 ? "{}".getBytes() : safe);
			return node != null && node.isObject() ? node : null;
		} catch (Exception error) {
			return null;
		}
	}

	private Result enqueue(PullRequestJob job) {
		boolean replaced = queue.enqueue(job);
		enqueued.increment();
		if (replaced) {
			superseded.increment();
		}
		return result(202, "queued", Map.of("status", "queued", "key", job.key()));
	}

	private Result result(int status, String label, Map<String, Object> body) {
		registry.counter("pr_guard.webhook.requests", "result", label).increment();
		return new Result(status, body);
	}
}
