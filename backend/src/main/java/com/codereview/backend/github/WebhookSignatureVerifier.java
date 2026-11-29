package com.codereview.backend.github;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Validates GitHub's X-Hub-Signature-256 header (HMAC-SHA256 over the raw request body). */
@Component
public class WebhookSignatureVerifier {

    private static final String PREFIX = "sha256=";
    private final byte[] secret;

    public WebhookSignatureVerifier(@Value("${app.github.webhook-secret:}") String secret) {
        this.secret = (secret != null && !secret.isBlank())
            ? secret.getBytes(StandardCharsets.UTF_8)
            : new byte[0];
    }

    public boolean verify(byte[] payload, String signatureHeader) {
        if (secret.length == 0 || signatureHeader == null || !signatureHeader.startsWith(PREFIX)) {
            return false; // fail closed when no secret is configured
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            String expected = PREFIX + HexFormat.of().formatHex(mac.doFinal(payload));
            return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signatureHeader.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            return false;
        }
    }
}
