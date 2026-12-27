package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.danieliyahu1.prguard.worker.JobHandler;
import tools.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Boots the whole application and drives webhooks through its real HTTP entry
 * point. Only the worker handler is mocked.
 */
@SpringBootTest(properties = "pr-guard.webhook-secret=test-webhook-secret")
@AutoConfigureMockMvc
class WebhookComponentTest {

	private static final String SECRET = "test-webhook-secret";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private MeterRegistry registry;

	@MockitoBean
	private JobHandler handler;

	private static String sign(byte[] body) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
	}

	private static byte[] payload(String action) throws Exception {
		return new ObjectMapper().writeValueAsBytes(Map.of(
				"action", action,
				"number", 3,
				"repository", Map.of("full_name", "owner/repo",
						"clone_url", "https://github.com/owner/repo.git"),
				"pull_request", Map.of("number", 3,
						"head", Map.of("sha", "deadbeef"),
						"base", Map.of("ref", "master"))));
	}

	@Test
	void signedWebhookIsQueuedAndProcessedByWorker() throws Exception {
		CountDownLatch processed = new CountDownLatch(1);
		AtomicReference<String> seenKey = new AtomicReference<>();
		doAnswer(invocation -> {
			seenKey.set(invocation.getArgument(0, com.danieliyahu1.prguard.webhook.PullRequestJob.class).key());
			processed.countDown();
			return null;
		}).when(handler).handle(any());
		byte[] body = payload("opened");
		double processedBefore = registry.counter("pr_guard.jobs.processed", "outcome", "done").count();

		mockMvc.perform(post("/webhook")
						.contentType(MediaType.APPLICATION_JSON)
						.header("X-GitHub-Event", "pull_request")
						.header("X-Hub-Signature-256", sign(body))
						.content(body))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("queued"))
				.andExpect(jsonPath("$.key").value("owner/repo#3"));

		assertThat(processed.await(5, TimeUnit.SECONDS)).isTrue();
		assertThat(seenKey.get()).isEqualTo("owner/repo#3");
		awaitCounter("pr_guard.jobs.processed", "done", processedBefore + 1);
		assertThat(registry.counter("pr_guard.jobs.enqueued").count()).isGreaterThanOrEqualTo(1);
	}

	private void awaitCounter(String name, String outcome, double expected) throws Exception {
		long deadline = System.currentTimeMillis() + 5000;
		while (System.currentTimeMillis() < deadline
				&& registry.counter(name, "outcome", outcome).count() < expected) {
			Thread.sleep(25);
		}
		assertThat(registry.counter(name, "outcome", outcome).count()).isGreaterThanOrEqualTo(expected);
	}

	@Test
	void rejectsBadSignatureAndIgnoresOtherActions() throws Exception {
		byte[] body = payload("opened");
		mockMvc.perform(post("/webhook")
						.contentType(MediaType.APPLICATION_JSON)
						.header("X-GitHub-Event", "pull_request")
						.header("X-Hub-Signature-256", "sha256=" + "0".repeat(64))
						.content(body))
				.andExpect(status().isUnauthorized());

		byte[] closed = payload("closed");
		mockMvc.perform(post("/webhook")
						.contentType(MediaType.APPLICATION_JSON)
						.header("X-GitHub-Event", "pull_request")
						.header("X-Hub-Signature-256", sign(closed))
						.content(closed))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("ignored"));

		byte[] push = payload("opened");
		mockMvc.perform(post("/webhook")
						.contentType(MediaType.APPLICATION_JSON)
						.header("X-GitHub-Event", "push")
						.header("X-Hub-Signature-256", sign(push))
						.content(push))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("ignored"));

		assertThat(registry.counter("pr_guard.webhook.requests", "result", "unauthorized").count())
				.isGreaterThanOrEqualTo(1);
		assertThat(registry.counter("pr_guard.webhook.requests", "result", "ignored").count())
				.isGreaterThanOrEqualTo(2);
	}
}
