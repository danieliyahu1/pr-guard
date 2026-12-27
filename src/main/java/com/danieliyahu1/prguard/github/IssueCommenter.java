package com.danieliyahu1.prguard.github;

import com.danieliyahu1.prguard.webhook.PullRequestJob;

/**
 * Posts a comment on a pull request as the GitHub App.
 */
public interface IssueCommenter {

	void comment(PullRequestJob job, String body);
}
