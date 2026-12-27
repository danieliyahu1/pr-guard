package com.danieliyahu1.prguard.github;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Posts a PR comment using a freshly minted installation token.
 */
@Component
public class GitHubIssueCommenter implements IssueCommenter {

	private static final Logger log = LoggerFactory.getLogger(GitHubIssueCommenter.class);

	private final PrGuardProperties properties;
	private final InstallationTokenService tokens;
	private final GitHubApi api;

	public GitHubIssueCommenter(PrGuardProperties properties, InstallationTokenService tokens, GitHubApi api) {
		this.properties = properties;
		this.tokens = tokens;
		this.api = api;
	}

	@Override
	public void comment(PullRequestJob job, String body) {
		if (job.installationId() == null || properties.githubAppId() == null
				|| properties.githubAppId().isBlank() || properties.githubAppPrivateKey() == null
				|| properties.githubAppPrivateKey().isBlank()) {
			log.warn("cannot comment on {}: GitHub App credentials or installation id missing", job.key());
			return;
		}
		String token = tokens.tokenFor(job.installationId()).token();
		api.postPullRequestComment(token, job.repo(), job.prNumber(), body);
	}
}
