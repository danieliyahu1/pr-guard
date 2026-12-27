package com.danieliyahu1.prguard.worker;

import com.danieliyahu1.prguard.github.CheckRun;

/**
 * The GitHub check run and PR comment derived from one quality-gate result.
 */
public record GateReport(CheckRun checkRun, String comment) {
}
