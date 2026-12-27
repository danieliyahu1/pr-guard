package com.danieliyahu1.prguard.webhook;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public webhook entry point; GitHub delivers pull_request events here.
 */
@RestController
public class WebhookController {

	private final WebhookService service;

	public WebhookController(WebhookService service) {
		this.service = service;
	}

	@PostMapping("/webhook")
	public ResponseEntity<Object> webhook(
			@RequestBody(required = false) byte[] body,
			@RequestHeader(value = "X-GitHub-Event", required = false) String eventName,
			@RequestHeader(value = "X-Hub-Signature-256", required = false) String signature) {
		var result = service.handle(body, eventName, signature);
		return ResponseEntity.status(result.status()).body(result.body());
	}
}
