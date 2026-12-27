package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.github.GitHubApi;
import com.danieliyahu1.prguard.github.InstallationToken;
import com.danieliyahu1.prguard.github.InstallationTokenService;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import com.danieliyahu1.prguard.worker.GateReportFormatter;
import com.danieliyahu1.prguard.worker.GateResult;
import com.danieliyahu1.prguard.worker.GitHubGatePublisher;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class GitHubGatePublisherTest {

	private static String pem() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		return "-----BEGIN PRIVATE KEY-----\n"
				+ Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(generator.generateKeyPair().getPrivate().getEncoded())
				+ "\n-----END PRIVATE KEY-----\n";
	}

	@Test
	void publishesCheckRunAndCommentWithOneToken() throws Exception {
		PrGuardProperties props = new PrGuardProperties("s", "123", pem(), "key", true,
				"/app/scripts/quality_gate.py", "/opt/quality-gate/bin/python", "/data/workspaces",
				"/app/business-review.yaml", "opencode");
		List<String> calls = new ArrayList<>();
		GitHubApi api = new GitHubApi() {
			@Override
			public InstallationToken createInstallationToken(String appJwt, long installationId) {
				calls.add("token:" + installationId);
				return new InstallationToken("ghs_token", Instant.now().plusSeconds(3600));
			}

			@Override
			public void postPullRequestComment(String token, String repo, int prNumber, String body) {
				calls.add("comment:" + token + ":" + repo + "#" + prNumber + ":" + body.split("\n")[0]);
			}

			@Override
			public void postCheckRun(String token, String repo, com.danieliyahu1.prguard.github.CheckRun run) {
				calls.add("check:" + token + ":" + repo + ":" + run.conclusion() + ":" + run.name());
			}
		};
		GitHubGatePublisher publisher = new GitHubGatePublisher(props,
				new InstallationTokenService(props, api), api, new GateReportFormatter());
		PullRequestJob job = PullRequestJob.of("owner/repo#7", "owner/repo", 7, "opened", "abc",
				"master", "https://github.com/owner/repo.git", 42L);

		publisher.publish(job, new GateResult(0, "CRAP gate: ok", null));

		assertThat(calls).containsExactly(
				"token:42",
				"check:ghs_token:owner/repo:success:quality-gate",
				"comment:ghs_token:owner/repo#7:## Quality gate passed");
	}

	@Test
	void skipsWhenAppIsNotConfigured() {
		PrGuardProperties props = new PrGuardProperties("s", "", "", "key", true,
				"/app/scripts/quality_gate.py", "/opt/quality-gate/bin/python", "/data/workspaces",
				"/app/business-review.yaml", "opencode");
		GitHubApi api = new GitHubApi() {
			@Override
			public InstallationToken createInstallationToken(String appJwt, long installationId) {
				throw new AssertionError("should not mint");
			}

			@Override
			public void postPullRequestComment(String token, String repo, int prNumber, String body) {
				throw new AssertionError("should not post");
			}

			@Override
			public void postCheckRun(String token, String repo, com.danieliyahu1.prguard.github.CheckRun run) {
				throw new AssertionError("should not post");
			}
		};
		GitHubGatePublisher publisher = new GitHubGatePublisher(props,
				new InstallationTokenService(props, api), api, new GateReportFormatter());
		PullRequestJob job = PullRequestJob.of("owner/repo#7", "owner/repo", 7, "opened", "abc",
				"master", "https://github.com/owner/repo.git", 42L);
		publisher.publish(job, new GateResult(0, "CRAP gate: ok", null));
	}
}
