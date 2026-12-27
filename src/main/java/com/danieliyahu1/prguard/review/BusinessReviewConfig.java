package com.danieliyahu1.prguard.review;

/**
 * Parsed business-review.yaml. Advisory-only prompt configuration.
 */
public record BusinessReviewConfig(String model, String agent, int timeoutMinutes, String prompt) {

	public BusinessReviewConfig withBase(String baseRef) {
		return new BusinessReviewConfig(model, agent, timeoutMinutes,
				prompt.replace("<base>", "origin/" + baseRef));
	}
}
