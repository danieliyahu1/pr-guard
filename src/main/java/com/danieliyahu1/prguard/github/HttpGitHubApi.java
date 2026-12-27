package com.danieliyahu1.prguard.github;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Calls GitHub's REST API to mint installation access tokens.
 */
@Component
public class HttpGitHubApi implements GitHubApi {

	private static final String API_ROOT = "https://api.github.com";
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final HttpClient client;

	public HttpGitHubApi() {
		this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	}

	@Override
	public InstallationToken createInstallationToken(String appJwt, long installationId) {
		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(API_ROOT + "/app/installations/" + installationId + "/access_tokens"))
				.timeout(Duration.ofSeconds(15))
				.header("Authorization", "Bearer " + appJwt)
				.header("Accept", "application/vnd.github+json")
				.header("X-GitHub-Api-Version", "2022-11-28")
				.POST(HttpRequest.BodyPublishers.noBody())
				.build();
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 201 && response.statusCode() != 200) {
				throw new IllegalStateException("GitHub token request failed with HTTP " + response.statusCode());
			}
			JsonNode body = MAPPER.readTree(response.body());
			String token = body.path("token").asText("");
			String expires = body.path("expires_at").asText("");
			if (token.isEmpty() || expires.isEmpty()) {
				throw new IllegalStateException("GitHub token response missing token or expires_at");
			}
			return new InstallationToken(token, Instant.parse(expires));
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("GitHub token request interrupted", interrupted);
		} catch (IllegalStateException error) {
			throw error;
		} catch (Exception error) {
			throw new IllegalStateException("GitHub token request failed", error);
		}
	}

	@Override
	public void postPullRequestComment(String installationToken, String repo, int prNumber, String body) {
		try {
			String json = MAPPER.writeValueAsString(java.util.Map.of("body", body));
			HttpRequest request = HttpRequest.newBuilder()
					.uri(URI.create(API_ROOT + "/repos/" + repo + "/issues/" + prNumber + "/comments"))
					.timeout(Duration.ofSeconds(30))
					.header("Authorization", "Bearer " + installationToken)
					.header("Accept", "application/vnd.github+json")
					.header("X-GitHub-Api-Version", "2022-11-28")
					.header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(json))
					.build();
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 201 && response.statusCode() != 200) {
				throw new IllegalStateException("GitHub comment request failed with HTTP " + response.statusCode());
			}
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("GitHub comment request interrupted", interrupted);
		} catch (IllegalStateException error) {
			throw error;
		} catch (Exception error) {
			throw new IllegalStateException("GitHub comment request failed", error);
		}
	}

	@Override
	public void postCheckRun(String installationToken, String repo, CheckRun checkRun) {
		try {
			String json = MAPPER.writeValueAsString(java.util.Map.of(
					"name", checkRun.name(),
					"head_sha", checkRun.headSha(),
					"status", "completed",
					"conclusion", checkRun.conclusion(),
					"output", java.util.Map.of(
							"title", checkRun.title(),
							"summary", checkRun.summary())));
			HttpRequest request = HttpRequest.newBuilder()
					.uri(URI.create(API_ROOT + "/repos/" + repo + "/check-runs"))
					.timeout(Duration.ofSeconds(30))
					.header("Authorization", "Bearer " + installationToken)
					.header("Accept", "application/vnd.github+json")
					.header("X-GitHub-Api-Version", "2022-11-28")
					.header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(json))
					.build();
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 201 && response.statusCode() != 200) {
				throw new IllegalStateException("GitHub check-run request failed with HTTP " + response.statusCode());
			}
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("GitHub check-run request interrupted", interrupted);
		} catch (IllegalStateException error) {
			throw error;
		} catch (Exception error) {
			throw new IllegalStateException("GitHub check-run request failed", error);
		}
	}
}
