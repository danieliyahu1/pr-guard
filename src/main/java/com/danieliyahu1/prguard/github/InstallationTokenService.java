package com.danieliyahu1.prguard.github;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Mints installation tokens from the configured App id + private key.
 */
@Service
public class InstallationTokenService {

	private final PrGuardProperties properties;
	private final GitHubApi api;
	private final Clock clock;

	@Autowired
	public InstallationTokenService(PrGuardProperties properties, GitHubApi api) {
		this(properties, api, Clock.systemUTC());
	}

	public InstallationTokenService(PrGuardProperties properties, GitHubApi api, Clock clock) {
		this.properties = properties;
		this.api = api;
		this.clock = clock;
	}

	public InstallationToken tokenFor(long installationId) {
		String jwt = GitHubAppJwt.create(
				properties.githubAppId(),
				properties.githubAppPrivateKey(),
				Instant.now(clock));
		return api.createInstallationToken(jwt, installationId);
	}
}
