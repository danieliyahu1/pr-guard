package com.danieliyahu1.prguard.webhook;

import tools.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.Set;

/**
 * Turns an eligible pull_request webhook payload into a job, or empty when ignored.
 */
public final class PullRequestEventParser {

	private static final Set<String> ALLOWED_ACTIONS = Set.of("opened", "synchronize", "reopened");

	private PullRequestEventParser() {
	}

	public static Optional<PullRequestJob> parse(String eventName, JsonNode payload) {
		if (!"pull_request".equals(eventName) || payload == null || !payload.isObject()) {
			return Optional.empty();
		}
		String action = text(payload, "action");
		if (action == null || !ALLOWED_ACTIONS.contains(action)) {
			return Optional.empty();
		}
		return identity(payload, action);
	}

	private static Optional<PullRequestJob> identity(JsonNode payload, String action) {
		JsonNode pr = payload.path("pull_request");
		JsonNode repo = payload.path("repository");
		String repoFull = text(repo, "full_name");
		JsonNode numberNode = payload.has("number") ? payload.get("number") : pr.get("number");
		String headSha = text(pr.path("head"), "sha");
		if (repoFull == null || numberNode == null || !numberNode.isIntegralNumber() || headSha == null) {
			return Optional.empty();
		}
		int number = numberNode.asInt();
		JsonNode base = pr.path("base");
		String baseRef = text(base, "ref");
		String cloneUrl = text(repo, "clone_url");
		JsonNode installation = payload.path("installation").path("id");
		Long installationId = installation.isIntegralNumber() ? installation.asLong() : null;
		return Optional.of(PullRequestJob.of(
				repoFull + "#" + number,
				repoFull,
				number,
				action,
				headSha,
				baseRef == null ? "master" : baseRef,
				cloneUrl == null ? "https://github.com/" + repoFull + ".git" : cloneUrl,
				installationId));
	}

	private static String text(JsonNode node, String field) {
		if (node == null || !node.hasNonNull(field) || !node.get(field).isTextual()) {
			return null;
		}
		String value = node.get(field).asText();
		return value.isEmpty() ? null : value;
	}
}
