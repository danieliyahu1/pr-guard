package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * Runs scripts/quality_gate.py in the project's Python venv with exit 0/1/3
 * semantics kept as-is.
 */
@Component
public class ProcessQualityGate implements QualityGate {

	private static final long TIMEOUT_MINUTES = 30;

	private final PrGuardProperties properties;

	public ProcessQualityGate(PrGuardProperties properties) {
		this.properties = properties;
	}

	public List<String> command(Path repoRoot, Path noteFile, String baseRef) {
		List<String> command = new ArrayList<>();
		command.add(properties.qualityGatePython());
		command.add(properties.qualityGateScript());
		command.add("--base");
		command.add("origin/" + baseRef);
		command.add("--root");
		command.add(repoRoot.toString());
		command.add("--note-file");
		command.add(noteFile.toString());
		return command;
	}

	@Override
	public GateResult run(Path repoRoot, Path noteFile, String baseRef) {
		try {
			Process process = new ProcessBuilder(command(repoRoot, noteFile, baseRef))
					.directory(repoRoot.toFile())
					.redirectErrorStream(true)
					.start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
				process.destroyForcibly();
				return new GateResult(3, output, "quality gate timed out after " + TIMEOUT_MINUTES + " minutes");
			}
			String note = Files.isRegularFile(noteFile)
					? Files.readString(noteFile, StandardCharsets.UTF_8)
					: null;
			return new GateResult(process.exitValue(), output, note);
		} catch (IOException error) {
			return new GateResult(3, "", "could not start quality gate: " + error.getMessage());
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			return new GateResult(3, "", "quality gate interrupted");
		}
	}
}
