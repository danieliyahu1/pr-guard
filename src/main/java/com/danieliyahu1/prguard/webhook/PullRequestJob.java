package com.danieliyahu1.prguard.webhook;

import java.util.UUID;

/**
 * A pull request update the worker should process.
 */
public record PullRequestJob(
		String key,
		String repo,
		int prNumber,
		String action,
		String headSha,
		String baseRef,
		String cloneUrl,
		Long installationId,
		String jobId) {

	public static PullRequestJob of(
			String key,
			String repo,
			int prNumber,
			String action,
			String headSha,
			String baseRef,
			String cloneUrl,
			Long installationId) {
		return new PullRequestJob(key, repo, prNumber, action, headSha, baseRef, cloneUrl,
				installationId, UUID.randomUUID().toString());
	}
}
