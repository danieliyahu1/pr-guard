package com.danieliyahu1.prguard.worker;

/**
 * Outcome of a quality-gate run, preserving the script's exit code contract:
 * 0 pass, 1 threshold failure, 3 tools could not run.
 */
public record GateResult(int exitCode, String output, String note) {
}
