package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.review.BusinessReviewConfig;
import com.danieliyahu1.prguard.review.BusinessReviewConfigLoader;
import com.danieliyahu1.prguard.review.OpenCodeBusinessReview;
import org.junit.jupiter.api.Test;

class BusinessReviewConfigTest {

	@Test
	void parsesYamlScalarsAndPromptBlock() {
		String yaml = """
				# comment
				model: opencode/big-pickle
				agent: build
				timeout_minutes: 12
				prompt: |
				  Read `git diff <base>...HEAD`.

				  Rules:
				  1. Never edit files.
				""";
		BusinessReviewConfig config = BusinessReviewConfigLoader.parse(yaml);
		assertThat(config.model()).isEqualTo("opencode/big-pickle");
		assertThat(config.agent()).isEqualTo("build");
		assertThat(config.timeoutMinutes()).isEqualTo(12);
		assertThat(config.prompt()).contains("git diff <base>...HEAD").contains("Never edit files.");
		assertThat(config.withBase("master").prompt()).contains("git diff origin/master...HEAD");
	}

	@Test
	void opencodeCommandUsesConfiguredModelAgentAndPrompt() {
		PrGuardProperties props = new PrGuardProperties("s", "1", "k", "key", true,
				"/app/scripts/quality_gate.py", "/opt/quality-gate/bin/python", "/data/workspaces",
				"/app/business-review.yaml", "opencode");
		OpenCodeBusinessReview review = new OpenCodeBusinessReview(props);
		var command = review.command(new BusinessReviewConfig("opencode/big-pickle", "build", 30, "PROMPT"), "PROMPT");
		assertThat(command).containsExactly(
				"opencode", "run", "--standalone", "--archived", "--auto",
				"--model", "opencode/big-pickle", "--agent", "build", "PROMPT");
	}
}
