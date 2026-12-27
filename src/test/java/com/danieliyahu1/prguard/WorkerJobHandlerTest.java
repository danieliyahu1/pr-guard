package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.queue.SerialJobQueue;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import com.danieliyahu1.prguard.worker.GateResult;
import com.danieliyahu1.prguard.worker.RepositoryCloner;
import com.danieliyahu1.prguard.worker.WorkerJobHandler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkerJobHandlerTest {

	private static PullRequestJob job() {
		return PullRequestJob.of("owner/repo#7", "owner/repo", 7, "synchronize", "abc123",
				"master", "https://github.com/owner/repo.git", 42L);
	}

	private static PrGuardProperties props(Path tempDir) {
		return new PrGuardProperties("s", "1", "k", "o", true,
				"/app/scripts/quality_gate.py", "/opt/quality-gate/bin/python", tempDir.toString(),
				"/app/business-review.yaml", "opencode");
	}

	@Test
	void clonesRunsGatePublishesAndCleansWorkspaceEvenOnFailure(@TempDir Path tempDir) {
		List<String> calls = new ArrayList<>();
		Path[] seen = new Path[2];
		RepositoryCloner cloner = (job, workspace) -> {
			calls.add("clone");
			seen[0] = workspace;
			try {
				Path repo = workspace.resolve("repo");
				Files.createDirectories(repo);
				Files.writeString(repo.resolve("marker.txt"), "x");
				return repo;
			} catch (Exception error) {
				throw new RuntimeException(error);
			}
		};
		com.danieliyahu1.prguard.worker.QualityGate gate = (repoRoot, noteFile, baseRef) -> {
			calls.add("gate:" + baseRef);
			seen[1] = repoRoot;
			return new GateResult(1, "FAIL", "note");
		};
		WorkerJobHandler handler = new WorkerJobHandler(cloner, gate,
				(job, result) -> calls.add("publish:" + result.exitCode()),
				(repo, baseRef) -> "No issues found.",
				(job, body) -> calls.add("comment:" + body),
				new SerialJobQueue(), props(tempDir));

		handler.handle(job());

		assertThat(calls).containsExactly("clone", "gate:master", "publish:1", "comment:No issues found.");
		assertThat(seen[0]).isEqualTo(tempDir.resolve("owner_repo-pr-7"));
		assertThat(seen[1]).isEqualTo(tempDir.resolve("owner_repo-pr-7").resolve("repo"));
		assertThat(Files.exists(seen[0])).isFalse();
	}

	@Test
	void businessReviewIsAdvisoryAndNeverFailsTheJob(@TempDir Path tempDir) {
		List<String> calls = new ArrayList<>();
		RepositoryCloner cloner = (job, workspace) -> workspace;
		com.danieliyahu1.prguard.worker.QualityGate gate = (repoRoot, noteFile, baseRef) -> {
			calls.add("gate");
			return new GateResult(0, "PASS", null);
		};
		WorkerJobHandler handler = new WorkerJobHandler(cloner, gate,
				(job, result) -> calls.add("publish"),
				(repo, baseRef) -> {
					throw new IllegalStateException("agent offline");
				},
				(job, body) -> calls.add("comment"),
				new SerialJobQueue(), props(tempDir));

		handler.handle(job());

		assertThat(calls).containsExactly("gate", "publish");
	}

	@Test
	void skipsGateWhenJobWasSupersededDuringClone(@TempDir Path tempDir) {
		SerialJobQueue queue = new SerialJobQueue();
		PullRequestJob running = job();
		queue.enqueue(running);
		try {
			queue.take(10);
		} catch (InterruptedException error) {
			throw new RuntimeException(error);
		}
		RepositoryCloner cloner = (job, workspace) -> {
			queue.enqueue(PullRequestJob.of(job.key(), job.repo(), job.prNumber(), "synchronize", "new",
					job.baseRef(), job.cloneUrl(), job.installationId()));
			return workspace;
		};
		List<String> gateCalls = new ArrayList<>();
		com.danieliyahu1.prguard.worker.QualityGate gate = (repoRoot, noteFile, baseRef) -> {
			gateCalls.add(baseRef);
			return new GateResult(0, "", null);
		};
		new WorkerJobHandler(cloner, gate, (job, result) -> gateCalls.add("publish"),
				(repo, baseRef) -> {
					gateCalls.add("review");
					return "should not run";
				}, (j, body) -> gateCalls.add("comment"), queue, props(tempDir)).handle(running);
		assertThat(gateCalls).isEmpty();
	}

	@Test
	void mapsExitCodesToGateStatus() {
		assertThat(WorkerJobHandler.statusFor(0)).isEqualTo(WorkerJobHandler.GateStatus.PASSED);
		assertThat(WorkerJobHandler.statusFor(1)).isEqualTo(WorkerJobHandler.GateStatus.FAILED);
		assertThat(WorkerJobHandler.statusFor(3)).isEqualTo(WorkerJobHandler.GateStatus.COULD_NOT_RUN);
		assertThat(WorkerJobHandler.statusFor(2)).isEqualTo(WorkerJobHandler.GateStatus.TOOL_ERROR);
	}
}
