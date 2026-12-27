package com.danieliyahu1.prguard.github;

import java.time.Instant;

/**
 * A GitHub App installation access token and when GitHub expires it.
 */
public record InstallationToken(String token, Instant expiresAt) {
}
