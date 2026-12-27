package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.webhook.PullRequestJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Placeholder worker: PRGD-9 fills in clone, quality gate and posting.
 */
@Component
public class LoggingJobHandler implements JobHandler {

	private static final Logger log = LoggerFactory.getLogger(LoggingJobHandler.class);

	@Override
	public void handle(PullRequestJob job) {
		log.info("accepted job {} {} @ {}", job.key(), job.action(), job.headSha());
	}
}
