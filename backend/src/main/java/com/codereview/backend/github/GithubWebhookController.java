package com.codereview.backend.github;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/webhooks/github")
public class GithubWebhookController {

    private static final Logger log = LoggerFactory.getLogger(GithubWebhookController.class);
    public static final int MAX_BODY_SIZE = 1024 * 1024; // 1MB limit for webhook payloads
    private static final Set<String> SUPPORTED = Set.of("pull_request", "installation");

    private final WebhookSignatureVerifier verifier;

    public GithubWebhookController(WebhookSignatureVerifier verifier) {
        this.verifier = verifier;
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> receive(
            @RequestBody(required = false) byte[] body,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestHeader(value = "X-GitHub-Event", required = false) String event,
            @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId,
            HttpServletRequest request) {

        if (body == null) {
            body = new byte[0];
        }

        if (body.length > MAX_BODY_SIZE || request.getContentLengthLong() > MAX_BODY_SIZE) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(Map.of("error", "Payload too large"));
        }

        // Must verify signature before inspecting or deserializing payload
        if (!verifier.verify(body, signature)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Unauthorized"));
        }

        if (event == null || event.isBlank()) {
            return ResponseEntity.ok(Map.of("status", "ignored"));
        }

        if ("ping".equalsIgnoreCase(event.trim())) {
            return ResponseEntity.ok(Map.of("status", "pong"));
        }

        if (!SUPPORTED.contains(event.trim())) {
            return ResponseEntity.ok(Map.of("status", "ignored"));
        }

        // Supported event: accept for processing
        log.info("Accepted GitHub webhook event={} delivery={}", event, deliveryId);
        return ResponseEntity.accepted().body(Map.of("status", "accepted"));
    }
}
