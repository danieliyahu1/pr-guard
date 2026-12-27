package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;

import com.danieliyahu1.prguard.webhook.PullRequestJob;
import com.danieliyahu1.prguard.worker.GateReport;
import com.danieliyahu1.prguard.worker.GateReportFormatter;
import com.danieliyahu1.prguard.worker.GateResult;
import org.junit.jupiter.api.Test;

class GateReportFormatterTest {

	private final GateReportFormatter formatter = new GateReportFormatter();
	private final PullRequestJob job = PullRequestJob.of("owner/repo#7", "owner/repo", 7,
			"opened", "deadbeef", "master", "https://github.com/owner/repo.git", 42L);

	@Test
	void passedGatePostsSuccessCheckAndPassedCommentWithReport() {
		String output = "dryer: noise\nCRAP gate: every changed function must stay under 10.\n  PASS\n"
				+ "Duplication gate: changed code must stay under similarity 0.8.\n  PASS";
		GateReport report = formatter.format(job, new GateResult(0, output, null));
		assertThat(report.checkRun().name()).isEqualTo("quality-gate");
		assertThat(report.checkRun().headSha()).isEqualTo("deadbeef");
		assertThat(report.checkRun().conclusion()).isEqualTo("success");
		assertThat(report.comment())
				.startsWith("## Quality gate passed\n\n```\nCRAP gate:")
				.doesNotContain("dryer: noise")
				.contains("Duplication gate:")
				.endsWith("The CRAP and duplication thresholds are met for this pull request.\n");
	}

	@Test
	void failedGatePostsFailureCheckAndFailedComment() {
		GateReport report = formatter.format(job, new GateResult(1,
				"CRAP gate: every changed function must stay under 10.\n  FAIL foo\n", null));
		assertThat(report.checkRun().conclusion()).isEqualTo("failure");
		assertThat(report.checkRun().title()).isEqualTo("Quality gate failed");
		assertThat(report.comment()).startsWith("## Quality gate failed\n\n```\nCRAP gate:")
				.endsWith("The CRAP and duplication thresholds are not met for this pull request. "
						+ "Fix the findings above, then push again.\n");
	}

	@Test
	void couldNotRunPostsNeutralCheckAndDidNotRunCommentWithReason() {
		GateReport report = formatter.format(job, new GateResult(3, "ignored", "maven missing"));
		assertThat(report.checkRun().conclusion()).isEqualTo("neutral");
		assertThat(report.checkRun().title()).isEqualTo("Quality gate did not run");
		assertThat(report.checkRun().summary()).isEqualTo("maven missing");
		assertThat(report.comment()).isEqualTo("## Quality gate did not run\n\nmaven missing\n\n"
				+ "The CRAP and duplication thresholds were **not fully** checked for this pull request. "
				+ "Fix what the message above names, then push again.\n");
	}
}
