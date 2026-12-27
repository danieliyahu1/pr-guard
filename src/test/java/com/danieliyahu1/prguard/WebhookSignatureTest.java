package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;

import com.danieliyahu1.prguard.webhook.PullRequestEventParser;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import com.danieliyahu1.prguard.webhook.WebhookSignature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class WebhookSignatureTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static String sign(String secret, byte[] body) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
	}

	@Test
	void acceptsMatchingSignature() throws Exception {
		byte[] body = "{\"hello\":\"world\"}".getBytes(StandardCharsets.UTF_8);
		assertThat(WebhookSignature.verify("secret", body, sign("secret", body))).isTrue();
	}

	@Test
	void rejectsWrongMissingOrMalformedSignatures() throws Exception {
		byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
		assertThat(WebhookSignature.verify("secret", body, sign("other", body))).isFalse();
		assertThat(WebhookSignature.verify("secret", body, null)).isFalse();
		assertThat(WebhookSignature.verify("", body, "sha256=00")).isFalse();
		assertThat(WebhookSignature.verify("secret", body, "md5=abc")).isFalse();
	}

	private static JsonNode payload(String action, String headSha, Object number) {
		return MAPPER.valueToTree(java.util.Map.of(
				"action", action,
				"number", number,
				"installation", java.util.Map.of("id", 42),
				"repository", java.util.Map.of(
						"full_name", "owner/repo",
						"clone_url", "https://github.com/owner/repo.git"),
				"pull_request", java.util.Map.of(
						"number", 7,
						"head", java.util.Map.of("sha", headSha),
						"base", java.util.Map.of("ref", "master"))));
	}

	@Test
	void parsesEligiblePullRequestActions() {
		for (String action : java.util.List.of("opened", "synchronize", "reopened")) {
			var job = PullRequestEventParser.parse("pull_request", payload(action, "abc123", 7));
			assertThat(job).isPresent();
			PullRequestJob value = job.get();
			assertThat(value.key()).isEqualTo("owner/repo#7");
			assertThat(value.action()).isEqualTo(action);
			assertThat(value.headSha()).isEqualTo("abc123");
			assertThat(value.baseRef()).isEqualTo("master");
			assertThat(value.installationId()).isEqualTo(42L);
			assertThat(value.jobId()).isNotBlank();
		}
	}

	@Test
	void ignoresOtherEventsActionsAndInvalidPayloads() {
		assertThat(PullRequestEventParser.parse("push", payload("opened", "abc", 7))).isEmpty();
		assertThat(PullRequestEventParser.parse("pull_request", payload("closed", "abc", 7))).isEmpty();
		assertThat(PullRequestEventParser.parse("pull_request", payload("opened", "abc", "x"))).isEmpty();
		assertThat(PullRequestEventParser.parse("pull_request", payload("opened", "", 7))).isEmpty();
		assertThat(PullRequestEventParser.parse("pull_request", null)).isEmpty();
	}

	@Test
	void jobIdsAreUniquePerEvent() {
		PullRequestJob first = PullRequestEventParser.parse("pull_request", payload("opened", "abc", 7)).orElseThrow();
		PullRequestJob second = PullRequestEventParser.parse("pull_request", payload("opened", "abc", 7)).orElseThrow();
		assertThat(first.jobId()).isNotEqualTo(second.jobId());
		assertThat(first.installationId()).isEqualTo(42L);
	}
}
