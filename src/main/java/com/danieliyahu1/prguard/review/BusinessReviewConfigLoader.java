package com.danieliyahu1.prguard.review;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads business-review.yaml (simple subset: scalar keys + prompt block scalar)
 * without adding a YAML dependency.
 */
public final class BusinessReviewConfigLoader {

	private BusinessReviewConfigLoader() {
	}

	public static BusinessReviewConfig load(Path path) {
		try {
			return parse(Files.readString(path, StandardCharsets.UTF_8));
		} catch (IOException error) {
			throw new IllegalStateException("could not read business review config " + path, error);
		}
	}

	public static BusinessReviewConfig parse(String yaml) {
		String model = "opencode/big-pickle";
		String agent = "build";
		int timeoutMinutes = 30;
		List<String> promptLines = new ArrayList<>();
		boolean inPrompt = false;
		for (String line : yaml.split("\\R", -1)) {
			if (inPrompt) {
				if (line.startsWith("  ") || line.isBlank()) {
					promptLines.add(line.length() >= 2 ? line.substring(2) : "");
					continue;
				}
				inPrompt = false;
			}
			if (line.startsWith("model:")) {
				model = value(line);
			} else if (line.startsWith("agent:")) {
				agent = value(line);
			} else if (line.startsWith("timeout_minutes:")) {
				timeoutMinutes = Integer.parseInt(value(line));
			} else if (line.startsWith("prompt: |")) {
				inPrompt = true;
			}
		}
		String prompt = String.join("\n", promptLines).strip();
		if (prompt.isEmpty()) {
			throw new IllegalStateException("business review prompt is empty");
		}
		return new BusinessReviewConfig(model, agent, timeoutMinutes, prompt);
	}

	private static String value(String line) {
		return line.substring(line.indexOf(':') + 1).trim();
	}
}
