package com.danieliyahu1.prguard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Runtime settings bound from the environment / ConfigMap / Secret.
 */
@ConfigurationProperties(prefix = "pr-guard")
public record PrGuardProperties(
		String webhookSecret,
		String githubAppId,
		String githubAppPrivateKey,
		String opencodeApiKey,
		boolean workerEnabled,
		String qualityGateScript,
		String qualityGatePython,
		String workspaceRoot,
		String businessReviewConfig,
		String opencodeCommand) {
}
