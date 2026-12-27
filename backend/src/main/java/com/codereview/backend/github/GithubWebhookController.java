package com.codereview.backend.github;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/webhooks/github")
public class GithubWebhookController {

    private static final Logger log = LoggerFactory.getLogger(GithubWebhookController.class);
    public static final int MAX_BODY_SIZE = 25 * 1024 * 1024; // GitHub's own limit for webhook payloads
    private static final Pattern DELIVERY_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private final WebhookSignatureVerifier verifier;
    private final WebhookIntakeService intake;

    public GithubWebhookController(WebhookSignatureVerifier verifier, WebhookIntakeService intake) {
        this.verifier = verifier;
        this.intake = intake;
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> receive(
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestHeader(value = "X-GitHub-Event", required = false) String eventHeader,
            @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId,
            HttpServletRequest request) throws IOException {

        if (request.getContentLengthLong() > MAX_BODY_SIZE) {
            return error(HttpStatus.PAYLOAD_TOO_LARGE, "Payload too large");
        }
        // Read directly, with a bound, so a request without a Content-Length cannot exhaust memory.
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_SIZE + 1);
        if (body.length > MAX_BODY_SIZE) {
            return error(HttpStatus.PAYLOAD_TOO_LARGE, "Payload too large");
        }

        // Must verify signature before inspecting or deserializing payload
        if (!verifier.verify(body, signature)) {
            return error(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }

        String event = eventHeader == null ? "" : eventHeader.trim();
        if ("ping".equalsIgnoreCase(event)) {
            return ResponseEntity.ok(Map.of("status", "pong"));
        }
        if (!WebhookIntakeService.SUPPORTED_EVENTS.contains(event)) {
            return ResponseEntity.ok(Map.of("status", "ignored"));
        }
        if (deliveryId == null || !DELIVERY_ID.matcher(deliveryId).matches()) {
            return error(HttpStatus.BAD_REQUEST, "Missing or invalid X-GitHub-Delivery header");
        }

        WebhookResult result = intake.receive(deliveryId, event, body);
        log.info("GitHub webhook event={} delivery={} result={}", event, deliveryId, result);
        return ResponseEntity
            .status(result == WebhookResult.ACCEPTED ? HttpStatus.ACCEPTED : HttpStatus.OK)
            .body(Map.of("status", result.name().toLowerCase(Locale.ROOT)));
    }

    @ExceptionHandler(InvalidWebhookPayloadException.class)
    ResponseEntity<Map<String, String>> invalidPayload(InvalidWebhookPayloadException e) {
        log.warn("Rejected GitHub webhook: {}", e.getMessage());
        return error(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
