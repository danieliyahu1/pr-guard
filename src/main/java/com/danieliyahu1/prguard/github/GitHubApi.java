package com.danieliyahu1.prguard.github;

/**
 * Minimal GitHub API surface needed so far; implemented over HTTP in production
 * and faked in tests.
 */
public interface GitHubApi {

	InstallationToken createInstallationToken(String appJwt, long installationId);

	void postPullRequestComment(String installationToken, String repo, int prNumber, String body);

	void postCheckRun(String installationToken, String repo, CheckRun checkRun);
}
