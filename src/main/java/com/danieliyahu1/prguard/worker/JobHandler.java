package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.webhook.PullRequestJob;

/**
 * Processes one pull request job at a time.
 */
public interface JobHandler {

	void handle(PullRequestJob job);
}
