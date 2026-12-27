package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.github.CheckRun;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import org.springframework.stereotype.Component;

/**
 * Formats the quality-gate check run and comment, keeping keren-job's headers
 * and footers. Exit 0 = success, 1 = failure, 3/unexpected = neutral + note.
 */
@Component
public class GateReportFormatter {

	public static final String CHECK_NAME = "quality-gate";

	public GateReport format(PullRequestJob job, GateResult result) {
		WorkerJobHandler.GateStatus status = WorkerJobHandler.statusFor(result.exitCode());
		CheckRun check = switch (status) {
			case PASSED -> new CheckRun(CHECK_NAME, job.headSha(), "success",
					"Quality gate passed", "The CRAP and duplication thresholds are met.");
			case FAILED -> new CheckRun(CHECK_NAME, job.headSha(), "failure",
					"Quality gate failed", "The CRAP and duplication thresholds are not met.");
			case COULD_NOT_RUN, TOOL_ERROR -> new CheckRun(CHECK_NAME, job.headSha(), "neutral",
					"Quality gate did not run", reasonFor(result));
		};
		return new GateReport(check, commentFor(status, result));
	}

	private static String reasonFor(GateResult result) {
		if (result.note() != null && !result.note().isBlank()) {
			return result.note().strip();
		}
		String output = result.output() == null ? "" : result.output().strip();
		return output.isEmpty() ? "The quality gate could not run." : output;
	}

	private static String commentFor(WorkerJobHandler.GateStatus status, GateResult result) {
		return switch (status) {
			case PASSED -> thresholdComment("## Quality gate passed", result.output(),
					"The CRAP and duplication thresholds are met for this pull request.");
			case FAILED -> thresholdComment("## Quality gate failed", result.output(),
					"The CRAP and duplication thresholds are not met for this pull request. Fix the findings above, then push again.");
			case COULD_NOT_RUN, TOOL_ERROR -> "## Quality gate did not run\n\n"
					+ reasonFor(result) + "\n\n"
					+ "The CRAP and duplication thresholds were **not fully** checked for "
					+ "this pull request. Fix what the message above names, then push again.\n";
		};
	}

	private static String thresholdComment(String header, String output, String footer) {
		String report = reportFrom(output);
		return header + "\n\n```\n" + report + "\n```\n\n" + footer + "\n";
	}

	static String reportFrom(String output) {
		if (output == null) {
			return "";
		}
		String stripped = output.strip();
		int index = stripped.indexOf("CRAP gate:");
		return (index >= 0 ? stripped.substring(index) : stripped).strip();
	}
}
