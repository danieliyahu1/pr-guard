package com.danieliyahu1.prguard.review;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Runs `opencode run` in the PR checkout with the prompt from
 * business-review.yaml and OPENCODE_API_KEY in the process environment.
 */
@Component
public class OpenCodeBusinessReview implements BusinessReview {

	private static final Logger log = LoggerFactory.getLogger(OpenCodeBusinessReview.class);

	private final PrGuardProperties properties;

	public OpenCodeBusinessReview(PrGuardProperties properties) {
		this.properties = properties;
	}

	public List<String> command(BusinessReviewConfig config, String prompt) {
		return List.of(
				properties.opencodeCommand(), "run",
				"--standalone", "--archived", "--auto",
				"--model", config.model(),
				"--agent", config.agent(),
				prompt);
	}

	@Override
	public String review(Path repoRoot, String baseRef) {
		BusinessReviewConfig config = BusinessReviewConfigLoader.load(
				Path.of(properties.businessReviewConfig())).withBase(baseRef);
		try {
			ProcessBuilder builder = new ProcessBuilder(command(config, config.prompt()))
					.directory(repoRoot.toFile())
					.redirectErrorStream(true);
			if (properties.opencodeApiKey() != null && !properties.opencodeApiKey().isBlank()) {
				builder.environment().put("OPENCODE_API_KEY", properties.opencodeApiKey());
			}
			Process process = builder.start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (!process.waitFor(config.timeoutMinutes(), TimeUnit.MINUTES)) {
				process.destroyForcibly();
				log.warn("business review timed out after {} minutes", config.timeoutMinutes());
				return "";
			}
			if (process.exitValue() != 0) {
				log.warn("business review exited {}: {}", process.exitValue(), output);
				return "";
			}
			return output.strip();
		} catch (IOException error) {
			log.warn("business review could not run: {}", error.getMessage());
			return "";
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			return "";
		}
	}
}
