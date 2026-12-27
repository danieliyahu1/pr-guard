package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.queue.SerialJobQueue;
import com.danieliyahu1.prguard.webhook.PullRequestJob;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Default worker: clean workspace, clone PR head, run the quality gate, clean up.
 * Writing check runs / PR comments from the result is PRGD-11.
 */
@Component
public class WorkerJobHandler implements JobHandler {

	private static final Logger log = LoggerFactory.getLogger(WorkerJobHandler.class);

	public enum GateStatus {
		PASSED, FAILED, COULD_NOT_RUN, TOOL_ERROR
	}

	private final RepositoryCloner cloner;
	private final QualityGate gate;
	private final SerialJobQueue queue;
	private final PrGuardProperties properties;

	public WorkerJobHandler(RepositoryCloner cloner, QualityGate gate, SerialJobQueue queue,
			PrGuardProperties properties) {
		this.cloner = cloner;
		this.gate = gate;
		this.queue = queue;
		this.properties = properties;
	}

	public static GateStatus statusFor(int exitCode) {
		return switch (exitCode) {
			case 0 -> GateStatus.PASSED;
			case 1 -> GateStatus.FAILED;
			case 3 -> GateStatus.COULD_NOT_RUN;
			default -> GateStatus.TOOL_ERROR;
		};
	}

	@Override
	public void handle(PullRequestJob job) {
		Path workspace = Path.of(properties.workspaceRoot(),
				safeName(job.repo()) + "-pr-" + job.prNumber());
		deleteRecursively(workspace);
		try {
			Files.createDirectories(workspace);
			Path repo = cloner.clonePullRequest(job, workspace);
			if (queue.isCancelled(job)) {
				log.info("job superseded before gate: {}", job.key());
				return;
			}
			GateResult result = gate.run(repo, workspace.resolve("gate-note.md"), job.baseRef());
			log.info("job {} gate={} exit={}", job.key(), statusFor(result.exitCode()), result.exitCode());
		} catch (IOException error) {
			throw new IllegalStateException("workspace setup failed for " + job.key(), error);
		} finally {
			deleteRecursively(workspace);
		}
	}

	private static String safeName(String repo) {
		return repo.replaceAll("[^A-Za-z0-9._-]", "_");
	}

	private static void deleteRecursively(Path root) {
		if (!Files.exists(root)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(root)) {
			walk.sorted(Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				} catch (IOException ignored) {
					log.warn("could not delete {}", path);
				}
			});
		} catch (IOException error) {
			log.warn("could not clean workspace {}", root, error);
		}
	}
}
