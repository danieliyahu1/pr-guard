package com.danieliyahu1.prguard.webhook;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Checks GitHub's X-Hub-Signature-256 header against the raw request body.
 */
public final class WebhookSignature {

	private static final String PREFIX = "sha256=";

	private WebhookSignature() {
	}

	public static boolean verify(String secret, byte[] body, String signatureHeader) {
		if (secret == null || secret.isEmpty() || signatureHeader == null
				|| !signatureHeader.startsWith(PREFIX)) {
			return false;
		}
		String expected = PREFIX + hmacHex(secret, body);
		return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
				signatureHeader.getBytes(StandardCharsets.UTF_8));
	}

	private static String hmacHex(String secret, byte[] body) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			byte[] digest = mac.doFinal(body);
			StringBuilder hex = new StringBuilder(digest.length * 2);
			for (byte value : digest) {
				hex.append(String.format("%02x", value));
			}
			return hex.toString();
		} catch (Exception error) {
			throw new IllegalStateException("HmacSHA256 unavailable", error);
		}
	}
}
