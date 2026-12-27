package com.danieliyahu1.prguard.review;

import java.nio.file.Path;

/**
 * Runs the advisory business-logic review on a checked-out PR.
 */
public interface BusinessReview {

	/**
	 * @return the review comment body, or blank when the agent produced nothing
	 */
	String review(Path repoRoot, String baseRef);
}
