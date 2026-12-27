package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.github.InstallationTokenService;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Clones `refs/pull/N/head` with history and fetches the base branch using a
 * fresh installation token over HTTPS.
 */
@Component
public class GitCliRepositoryCloner implements RepositoryCloner {

	private final InstallationTokenService tokens;
	private final PrGuardProperties properties;

	public GitCliRepositoryCloner(InstallationTokenService tokens, PrGuardProperties properties) {
		this.tokens = tokens;
		this.properties = properties;
	}

	static String authenticatedUrl(String cloneUrl, String token) {
		if (token == null || token.isEmpty()) {
			return cloneUrl;
		}
		if (!cloneUrl.startsWith("https://")) {
			throw new IllegalArgumentException("only https clone URLs are supported");
		}
		return "https://x-access-token:" + token + "@" + cloneUrl.substring("https://".length());
	}

	@Override
	public Path clonePullRequest(PullRequestJob job, Path workspace) {
		Path repo = workspace.resolve("repo");
		try {
			Files.createDirectories(workspace);
			String token = tokenFor(job);
			String url = authenticatedUrl(job.cloneUrl(), token);
			git(workspace, "init", "-q", repo.toString());
			git(repo, "remote", "add", "origin", url);
			git(repo, "fetch", "--no-tags", "--prune", "origin",
					"+refs/pull/" + job.prNumber() + "/head:refs/remotes/origin/pr-" + job.prNumber());
			git(repo, "fetch", "--no-tags", "origin",
					"+refs/heads/" + job.baseRef() + ":refs/remotes/origin/" + job.baseRef());
			git(repo, "checkout", "-q", "-B", "pr-" + job.prNumber(), "origin/pr-" + job.prNumber());
			return repo;
		} catch (IOException | InterruptedException error) {
			if (error instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new IllegalStateException("could not clone " + job.key() + ": " + error.getMessage(), error);
		}
	}

	private String tokenFor(PullRequestJob job) {
		if (job.installationId() == null) {
			return null;
		}
		boolean configured = properties.githubAppId() != null && !properties.githubAppId().isBlank()
				&& properties.githubAppPrivateKey() != null && !properties.githubAppPrivateKey().isBlank();
		if (!configured) {
			return null;
		}
		return tokens.tokenFor(job.installationId()).token();
	}

	private static void git(Path directory, String... args) throws IOException, InterruptedException {
		List<String> command = new java.util.ArrayList<>();
		command.add("git");
		command.addAll(List.of(args));
		Process process = new ProcessBuilder(command)
				.directory(directory.toFile())
				.redirectErrorStream(true)
				.start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		int exit = process.waitFor();
		if (exit != 0) {
			throw new IOException("git " + String.join(" ", args) + " failed (" + exit + "): " + output.trim());
		}
	}
}
