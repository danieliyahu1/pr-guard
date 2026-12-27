package com.danieliyahu1.prguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.danieliyahu1.prguard.config.PrGuardProperties;
import com.danieliyahu1.prguard.github.GitHubApi;
import com.danieliyahu1.prguard.github.GitHubAppJwt;
import com.danieliyahu1.prguard.github.InstallationToken;
import com.danieliyahu1.prguard.github.InstallationTokenService;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class GitHubAppAuthTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static KeyPair rsaKeyPair() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		return generator.generateKeyPair();
	}

	private static String pem(KeyPair pair, String label, byte[] encoded) {
		String body = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(encoded);
		return "-----BEGIN " + label + "-----\n" + body + "\n-----END " + label + "-----\n";
	}

	private static byte[] pkcs8ToPkcs1(KeyPair pair) throws Exception {
		byte[] pkcs8 = pair.getPrivate().getEncoded();
		// PKCS#8: SEQUENCE { version, algorithm, OCTET STRING pkcs1 }
		int start = derContentStart(pkcs8, 0); // outer SEQUENCE content
		int pos = skipTlv(pkcs8, start); // skip version INTEGER
		pos = skipTlv(pkcs8, pos); // skip algorithm SEQUENCE
		int length = derLength(pkcs8, pos + 1);
		int contentStart = derContentStart(pkcs8, pos);
		byte[] pkcs1 = new byte[length];
		System.arraycopy(pkcs8, contentStart, pkcs1, 0, length);
		return pkcs1;
	}

	private static int skipTlv(byte[] der, int tagOffset) {
		return derContentStart(der, tagOffset) + derLength(der, tagOffset + 1);
	}

	private static int derContentStart(byte[] der, int tagOffset) {
		return tagOffset + 1 + derLengthBytes(der, tagOffset + 1);
	}

	private static int derLengthBytes(byte[] der, int lengthOffset) {
		int first = der[lengthOffset] & 0xff;
		return first < 0x80 ? 1 : 1 + (first & 0x7f);
	}

	private static int derLength(byte[] der, int lengthOffset) {
		int first = der[lengthOffset] & 0xff;
		if (first < 0x80) {
			return first;
		}
		int count = first & 0x7f;
		int value = 0;
		for (int i = 0; i < count; i++) {
			value = (value << 8) | (der[lengthOffset + 1 + i] & 0xff);
		}
		return value;
	}

	@Test
	void jwtIsRs256SignedAndCarriesGitHubClaims() throws Exception {
		KeyPair pair = rsaKeyPair();
		Instant now = Instant.parse("2026-12-27T12:00:00Z");
		String jwt = GitHubAppJwt.create("12345", pem(pair, "PRIVATE KEY", pair.getPrivate().getEncoded()), now);
		String[] parts = jwt.split("\\.");
		assertThat(parts).hasSize(3);

		byte[] headerBytes = Base64.getUrlDecoder().decode(parts[0]);
		byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[1]);
		byte[] signatureBytes = Base64.getUrlDecoder().decode(parts[2]);
		JsonNode header = MAPPER.readTree(headerBytes);
		JsonNode payload = MAPPER.readTree(payloadBytes);
		assertThat(header.path("alg").asText()).isEqualTo("RS256");
		assertThat(payload.path("iss").asLong()).isEqualTo(12345L);
		assertThat(payload.path("iat").asLong()).isEqualTo(now.getEpochSecond() - 60);
		assertThat(payload.path("exp").asLong()).isEqualTo(now.getEpochSecond() + 480);

		Signature verifier = Signature.getInstance("SHA256withRSA");
		verifier.initVerify(pair.getPublic());
		verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
		assertThat(verifier.verify(signatureBytes)).isTrue();
	}

	@Test
	void jwtAcceptsPkcs1PrivateKeyPemFromGitHub() throws Exception {
		KeyPair pair = rsaKeyPair();
		String pkcs1Pem = pem(pair, "RSA PRIVATE KEY", pkcs8ToPkcs1(pair));
		String jwt = GitHubAppJwt.create("12345", pkcs1Pem, Instant.parse("2026-12-27T12:00:00Z"));
		String[] parts = jwt.split("\\.");
		Signature verifier = Signature.getInstance("SHA256withRSA");
		verifier.initVerify(pair.getPublic());
		verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
		assertThat(verifier.verify(Base64.getUrlDecoder().decode(parts[2]))).isTrue();
	}

	@Test
	void serviceSendsSignedJwtAndReturnsInstallationToken() throws Exception {
		KeyPair pair = rsaKeyPair();
		String key = pem(pair, "PRIVATE KEY", pair.getPrivate().getEncoded());
		PrGuardProperties props = new PrGuardProperties("secret", "999", key, "opencode", true,
				"/app/scripts/quality_gate.py", "/opt/quality-gate/bin/python", "/data/workspaces",
				"/app/business-review.yaml", "opencode");
		AtomicReference<String> seenJwt = new AtomicReference<>();
		AtomicLong seenInstallation = new AtomicLong();
		GitHubApi fakeApi = new GitHubApi() {
			@Override
			public InstallationToken createInstallationToken(String jwt, long installationId) {
				seenJwt.set(jwt);
				seenInstallation.set(installationId);
				return new InstallationToken("ghs_token", Instant.parse("2026-12-27T13:00:00Z"));
			}

			@Override
			public void postPullRequestComment(String token, String repo, int prNumber, String body) {
				throw new UnsupportedOperationException();
			}

			@Override
			public void postCheckRun(String token, String repo, com.danieliyahu1.prguard.github.CheckRun run) {
				throw new UnsupportedOperationException();
			}
		};
		Clock fixed = Clock.fixed(Instant.parse("2026-12-27T12:00:00Z"), ZoneOffset.UTC);
		InstallationTokenService service = new InstallationTokenService(props, fakeApi, fixed);

		InstallationToken token = service.tokenFor(42L);

		assertThat(token.token()).isEqualTo("ghs_token");
		assertThat(token.expiresAt()).isEqualTo(Instant.parse("2026-12-27T13:00:00Z"));
		assertThat(seenInstallation.get()).isEqualTo(42L);
		String[] parts = seenJwt.get().split("\\.");
		JsonNode payload = MAPPER.readTree(Base64.getUrlDecoder().decode(parts[1]));
		assertThat(payload.path("iss").asLong()).isEqualTo(999L);
		assertThat(payload.path("iat").asLong()).isEqualTo(Instant.parse("2026-12-27T12:00:00Z").getEpochSecond() - 60);
	}

	@Test
	void serviceFailsClearlyWhenAppIdOrKeyMissing() {
		PrGuardProperties missing = new PrGuardProperties("secret", "", "", "", true,
				"/app/scripts/quality_gate.py", "/opt/quality-gate/bin/python", "/data/workspaces",
				"/app/business-review.yaml", "opencode");
		GitHubApi fakeApi = new GitHubApi() {
			@Override
			public InstallationToken createInstallationToken(String jwt, long installationId) {
				return new InstallationToken("t", Instant.now());
			}

			@Override
			public void postPullRequestComment(String token, String repo, int prNumber, String body) {
				throw new UnsupportedOperationException();
			}

			@Override
			public void postCheckRun(String token, String repo, com.danieliyahu1.prguard.github.CheckRun run) {
				throw new UnsupportedOperationException();
			}
		};
		InstallationTokenService service = new InstallationTokenService(missing, fakeApi);
		assertThatThrownBy(() -> service.tokenFor(1L))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("GITHUB_APP_ID");
	}
}
