package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.worker.ProcessQualityGate;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ProcessQualityGateTest {

	@Test
	void buildsGateCommandWithBaseRootAndNoteFile() {
		PrGuardProperties props = new PrGuardProperties("s", "1", "k", "o", true,
				"/app/scripts/quality_gate.py", "/opt/quality-gate/bin/python", "/data/workspaces",
				"/app/business-review.yaml", "opencode");
		ProcessQualityGate gate = new ProcessQualityGate(props);
		Path repo = Path.of("data", "repo");
		Path note = Path.of("data", "note.md");
		var command = gate.command(repo, note, "master");
		assertThat(command).containsExactly(
				"/opt/quality-gate/bin/python",
				"/app/scripts/quality_gate.py",
				"--base", "origin/master",
				"--root", repo.toString(),
				"--note-file", note.toString());
	}
}
