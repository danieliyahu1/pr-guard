package com.danieliyahu1.prguard.github;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;

/**
 * Builds the short-lived RS256 JWT GitHub requires as the App identity.
 */
public final class GitHubAppJwt {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final long ISSUED_AT_SKEW_SECONDS = 60;
	private static final long LIFETIME_SECONDS = 540;

	private GitHubAppJwt() {
	}

	public static String create(String appId, String privateKeyPem, Instant now) {
		if (appId == null || appId.isBlank()) {
			throw new IllegalStateException("GITHUB_APP_ID is not configured");
		}
		if (privateKeyPem == null || privateKeyPem.isBlank()) {
			throw new IllegalStateException("GITHUB_APP_PRIVATE_KEY is not configured");
		}
		try {
			String header = encode(Map.of("alg", "RS256", "typ", "JWT"));
			long issuedAt = now.getEpochSecond() - ISSUED_AT_SKEW_SECONDS;
			String payload = encode(Map.of(
					"iss", appId.matches("\\d+") ? Long.parseLong(appId) : appId,
					"iat", issuedAt,
					"exp", issuedAt + LIFETIME_SECONDS));
			String signingInput = header + "." + payload;
			Signature signature = Signature.getInstance("SHA256withRSA");
			signature.initSign(parsePrivateKey(privateKeyPem));
			signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
			return signingInput + "." + encode(signature.sign());
		} catch (Exception error) {
			throw new IllegalStateException("could not build GitHub App JWT", error);
		}
	}

	private static String encode(Object value) throws Exception {
		byte[] json = value instanceof byte[] bytes
				? bytes
				: MAPPER.writeValueAsBytes(value);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
	}

	private static PrivateKey parsePrivateKey(String pem) throws Exception {
		String normalized = pem.replace("\\n", "\n").trim();
		boolean pkcs1 = normalized.contains("BEGIN RSA PRIVATE KEY");
		String base64 = normalized
				.replace("-----BEGIN PRIVATE KEY-----", "")
				.replace("-----END PRIVATE KEY-----", "")
				.replace("-----BEGIN RSA PRIVATE KEY-----", "")
				.replace("-----END RSA PRIVATE KEY-----", "")
				.replaceAll("\\s", "");
		byte[] der = Base64.getDecoder().decode(base64);
		if (pkcs1) {
			der = wrapPkcs1InPkcs8(der);
		}
		return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
	}

	/** GitHub downloads RSA keys in PKCS#1; Java expects PKCS#8. */
	private static byte[] wrapPkcs1InPkcs8(byte[] pkcs1) {
		byte[] version = {0x02, 0x01, 0x00};
		byte[] algorithm = {
				0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86,
				(byte) 0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00};
		byte[] octet = der(0x04, pkcs1);
		byte[] body = concat(version, algorithm, octet);
		return der(0x30, body);
	}

	private static byte[] der(int tag, byte[] content) {
		byte[] length = lengthBytes(content.length);
		byte[] out = new byte[1 + length.length + content.length];
		out[0] = (byte) tag;
		System.arraycopy(length, 0, out, 1, length.length);
		System.arraycopy(content, 0, out, 1 + length.length, content.length);
		return out;
	}

	private static byte[] lengthBytes(int length) {
		if (length < 128) {
			return new byte[] {(byte) length};
		}
		int bytes = length <= 0xff ? 1 : length <= 0xffff ? 2 : 3;
		byte[] out = new byte[bytes + 1];
		out[0] = (byte) (0x80 | bytes);
		for (int i = bytes; i >= 1; i--) {
			out[i] = (byte) (length & 0xff);
			length >>= 8;
		}
		return out;
	}

	private static byte[] concat(byte[]... parts) {
		int total = 0;
		for (byte[] part : parts) {
			total += part.length;
		}
		byte[] out = new byte[total];
		int offset = 0;
		for (byte[] part : parts) {
			System.arraycopy(part, 0, out, offset, part.length);
			offset += part.length;
		}
		return out;
	}
}
