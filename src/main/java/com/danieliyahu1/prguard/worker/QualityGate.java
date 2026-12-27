package com.danieliyahu1.prguard.worker;

import java.nio.file.Path;

/**
 * Runs the deterministic quality gate against a checked-out PR.
 */
public interface QualityGate {

	GateResult run(Path repoRoot, Path noteFile, String baseRef);
}
