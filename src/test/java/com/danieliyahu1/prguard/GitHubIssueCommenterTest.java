package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.github.GitHubApi;
import com.danieliyahu1.prguard.github.GitHubIssueCommenter;
import com.danieliyahu1.prguard.github.InstallationToken;
import com.danieliyahu1.prguard.github.InstallationTokenService;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class GitHubIssueCommenterTest {

	@Test
	void postsCommentWithInstallationToken() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		String pem = "-----BEGIN PRIVATE KEY-----\n"
				+ Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(generator.generateKeyPair().getPrivate().getEncoded())
				+ "\n-----END PRIVATE KEY-----\n";
		PrGuardProperties props = new PrGuardProperties("s", "123", pem, "key", true,
				"/app/scripts/quality_gate.py", "/opt/quality-gate/bin/python", "/data/workspaces",
				"/app/business-review.yaml", "opencode");
		List<String> posts = new ArrayList<>();
		GitHubApi api = new GitHubApi() {
			@Override
			public InstallationToken createInstallationToken(String appJwt, long installationId) {
				assertThat(installationId).isEqualTo(42L);
				return new InstallationToken("ghs_token", Instant.now().plusSeconds(3600));
			}

			@Override
			public void postPullRequestComment(String token, String repo, int prNumber, String body) {
				posts.add(token + "|" + repo + "#" + prNumber + "|" + body);
			}

			@Override
			public void postCheckRun(String token, String repo, com.danieliyahu1.prguard.github.CheckRun run) {
				throw new UnsupportedOperationException();
			}
		};
		GitHubIssueCommenter commenter = new GitHubIssueCommenter(props, new InstallationTokenService(props, api), api);
		PullRequestJob job = PullRequestJob.of("owner/repo#7", "owner/repo", 7, "opened", "abc",
				"master", "https://github.com/owner/repo.git", 42L);

		commenter.comment(job, "No issues found.");

		assertThat(posts).containsExactly("ghs_token|owner/repo#7|No issues found.");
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
		GitHubIssueCommenter commenter = new GitHubIssueCommenter(props, new InstallationTokenService(props, api), api);
		PullRequestJob job = PullRequestJob.of("owner/repo#7", "owner/repo", 7, "opened", "abc",
				"master", "https://github.com/owner/repo.git", 42L);
		commenter.comment(job, "No issues found.");
	}
}
