package com.codereview.backend.github;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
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
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(GithubWebhookController.class)
@Import({SecurityConfig.class, WebhookSignatureVerifier.class, CorrelationIdFilter.class})
@TestPropertySource(properties = "app.github.webhook-secret=test-secret")
class GithubWebhookControllerTest {

    @Autowired MockMvc mvc;
    @MockitoBean WebhookIntakeService intake;

    private String sign(String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void acceptsSignedPullRequestEvent() throws Exception {
        String body = "{\"action\":\"opened\"}";
        when(intake.receive(eq("d-1"), eq("pull_request"), any())).thenReturn(WebhookResult.ACCEPTED);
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
        verifyNoInteractions(intake);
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

    @Test
    void rejectsOversizedPayloadWithoutContentLength() throws Exception {
        byte[] oversized = new byte[GithubWebhookController.MAX_BODY_SIZE + 10];
        mvc.perform(post("/api/v1/webhooks/github")
                .with(request -> new MockHttpServletRequestWithoutLength(request, oversized)))
            .andExpect(status().isPayloadTooLarge());
        verifyNoInteractions(intake);
    }

    @Test
    void reportsDuplicateDeliveryAsOk() throws Exception {
        when(intake.receive(any(), any(), any())).thenReturn(WebhookResult.DUPLICATE);
        mvc.perform(signedPullRequest("d-1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("duplicate"));
    }

    @Test
    void rejectsUnusablePayload() throws Exception {
        when(intake.receive(any(), any(), any())).thenThrow(new InvalidWebhookPayloadException("Payload is missing action"));
        mvc.perform(signedPullRequest("d-1"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("Payload is missing action"));
    }

    @Test
    void rejectsInvalidDeliveryId() throws Exception {
        mvc.perform(signedPullRequest("x".repeat(65))).andExpect(status().isBadRequest());
        mvc.perform(signedPullRequest("")).andExpect(status().isBadRequest());
        verifyNoInteractions(intake);
    }

    private MockHttpServletRequestBuilder signedPullRequest(String deliveryId) throws Exception {
        return post("/api/v1/webhooks/github")
            .contentType(MediaType.APPLICATION_JSON)
            .header("X-Hub-Signature-256", sign("{}"))
            .header("X-GitHub-Event", "pull_request")
            .header("X-GitHub-Delivery", deliveryId)
            .content("{}");
    }

    /** Behaves like a chunked upload, which does not announce its size. */
    private static class MockHttpServletRequestWithoutLength extends MockHttpServletRequest {
        MockHttpServletRequestWithoutLength(MockHttpServletRequest original, byte[] body) {
            super(original.getServletContext(), original.getMethod(), original.getRequestURI());
            setPathInfo(original.getPathInfo());
            setContent(body);
        }

        @Override
        public long getContentLengthLong() {
            return -1;
        }

        @Override
        public int getContentLength() {
            return -1;
        }
    }
}
