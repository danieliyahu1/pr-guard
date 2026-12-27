package com.danieliyahu1.prguard.github;

/**
 * Payload for GitHub's check-runs API.
 */
public record CheckRun(String name, String headSha, String conclusion, String title, String summary) {
}
