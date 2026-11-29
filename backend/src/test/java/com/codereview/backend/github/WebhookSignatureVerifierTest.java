package com.codereview.backend.github;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class WebhookSignatureVerifierTest {

    private static final String SECRET = "test-secret";
    private final byte[] body = "{\"action\":\"opened\"}".getBytes(StandardCharsets.UTF_8);

    private String sign(byte[] payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload));
    }

    @Test
    void acceptsValidSignature() throws Exception {
        assertTrue(new WebhookSignatureVerifier(SECRET).verify(body, sign(body, SECRET)));
    }

    @Test
    void rejectsWrongSecret() throws Exception {
        assertFalse(new WebhookSignatureVerifier(SECRET).verify(body, sign(body, "other")));
    }

    @Test
    void rejectsTamperedBody() throws Exception {
        String sig = sign(body, SECRET);
        assertFalse(new WebhookSignatureVerifier(SECRET).verify("{}".getBytes(StandardCharsets.UTF_8), sig));
    }

    @Test
    void rejectsMissingOrMalformedHeader() {
        var v = new WebhookSignatureVerifier(SECRET);
        assertFalse(v.verify(body, null));
        assertFalse(v.verify(body, ""));
        assertFalse(v.verify(body, "   "));
        assertFalse(v.verify(body, "md5=abc"));
        assertFalse(v.verify(body, "sha1=abc"));
    }

    @Test
    void rejectsUppercaseHexSignature() throws Exception {
        String validSig = sign(body, SECRET);
        String upperSig = "sha256=" + validSig.substring("sha256=".length()).toUpperCase();
        assertFalse(new WebhookSignatureVerifier(SECRET).verify(body, upperSig));
    }

    @Test
    void failsClosedWhenSecretNotConfigured() throws Exception {
        String anySig = sign(body, "some-secret");
        assertFalse(new WebhookSignatureVerifier("").verify(body, anySig));
        assertFalse(new WebhookSignatureVerifier(null).verify(body, anySig));
        assertFalse(new WebhookSignatureVerifier("   ").verify(body, anySig));
    }
}
