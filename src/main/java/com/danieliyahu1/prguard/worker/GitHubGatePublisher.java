package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.github.GitHubApi;
import com.danieliyahu1.prguard.github.InstallationTokenService;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Posts the quality-gate check run and result comment with one installation token.
 */
@Component
public class GitHubGatePublisher implements GatePublisher {

	private static final Logger log = LoggerFactory.getLogger(GitHubGatePublisher.class);

	private final PrGuardProperties properties;
	private final InstallationTokenService tokens;
	private final GitHubApi api;
	private final GateReportFormatter formatter;

	public GitHubGatePublisher(PrGuardProperties properties, InstallationTokenService tokens,
			GitHubApi api, GateReportFormatter formatter) {
		this.properties = properties;
		this.tokens = tokens;
		this.api = api;
		this.formatter = formatter;
	}

	@Override
	public void publish(PullRequestJob job, GateResult result) {
		GateReport report = formatter.format(job, result);
		if (job.installationId() == null || properties.githubAppId() == null
				|| properties.githubAppId().isBlank() || properties.githubAppPrivateKey() == null
				|| properties.githubAppPrivateKey().isBlank()) {
			log.warn("cannot publish gate results for {}: GitHub App credentials or installation id missing",
					job.key());
			return;
		}
		String token = tokens.tokenFor(job.installationId()).token();
		api.postCheckRun(token, job.repo(), report.checkRun());
		api.postPullRequestComment(token, job.repo(), job.prNumber(), report.comment());
	}
}
