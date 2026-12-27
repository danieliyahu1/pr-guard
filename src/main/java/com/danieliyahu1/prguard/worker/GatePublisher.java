package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.webhook.PullRequestJob;

/**
 * Posts the quality-gate check run and comment to GitHub.
 */
public interface GatePublisher {

	void publish(PullRequestJob job, GateResult result);
}
