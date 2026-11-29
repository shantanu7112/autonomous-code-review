package com.codereview.backend.github;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codereview.backend.config.CorrelationIdFilter;
import com.codereview.backend.config.SecurityConfig;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(GithubWebhookController.class)
@Import({SecurityConfig.class, WebhookSignatureVerifier.class, CorrelationIdFilter.class})
@TestPropertySource(properties = "app.github.webhook-secret=test-secret")
class GithubWebhookControllerTest {

    @Autowired MockMvc mvc;

    private String sign(String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void acceptsSignedPullRequestEvent() throws Exception {
        String body = "{\"action\":\"opened\"}";
        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", sign(body))
                .header("X-GitHub-Event", "pull_request")
                .header("X-GitHub-Delivery", "d-1")
                .content(body))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("accepted"));
    }

    @Test
    void rejectsInvalidSignatureHeader() throws Exception {
        // Tampered signature
        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", "sha256=deadbeefdeadbeef")
                .header("X-GitHub-Event", "pull_request")
                .content("{}"))
            .andExpect(status().isUnauthorized());

        // Missing signature
        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-GitHub-Event", "pull_request")
                .content("{}"))
            .andExpect(status().isUnauthorized());

        // Wrong prefix
        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", "sha1=abcd")
                .header("X-GitHub-Event", "pull_request")
                .content("{}"))
            .andExpect(status().isUnauthorized());

        // Empty header
        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", "")
                .header("X-GitHub-Event", "pull_request")
                .content("{}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsUppercaseHexSignature() throws Exception {
        String body = "{\"action\":\"opened\"}";
        String validSig = sign(body);
        String upperSig = "sha256=" + validSig.substring("sha256=".length()).toUpperCase();

        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", upperSig)
                .header("X-GitHub-Event", "pull_request")
                .content(body))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsTamperedBody() throws Exception {
        String originalBody = "{\"action\":\"opened\"}";
        String sig = sign(originalBody);

        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", sig)
                .header("X-GitHub-Event", "pull_request")
                .content("{\"action\":\"tampered\"}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void handlesPingEventWithOk() throws Exception {
        String body = "{\"zen\":\"Keep it logically awesome.\"}";
        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", sign(body))
                .header("X-GitHub-Event", "ping")
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("pong"));
    }

    @Test
    void ignoresUnsupportedEventSafely() throws Exception {
        String body = "{\"action\":\"created\"}";
        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", sign(body))
                .header("X-GitHub-Event", "star")
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ignored"));
    }

    @Test
    void handlesMissingEventSafely() throws Exception {
        String body = "{}";
        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", sign(body))
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ignored"));
    }

    @Test
    void rejectsOversizedPayload() throws Exception {
        byte[] oversized = new byte[GithubWebhookController.MAX_BODY_SIZE + 10];
        mvc.perform(post("/api/v1/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", "sha256=abcdef")
                .content(oversized))
            .andExpect(status().isPayloadTooLarge());
    }
}
