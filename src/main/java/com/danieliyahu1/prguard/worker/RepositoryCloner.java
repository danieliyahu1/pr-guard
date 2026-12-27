package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.webhook.PullRequestJob;
import java.nio.file.Path;

/**
 * Clones a PR head into a clean workspace.
 */
public interface RepositoryCloner {

	Path clonePullRequest(PullRequestJob job, Path workspace);
}
