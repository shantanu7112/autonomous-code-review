package com.codereview.backend.config;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codereview.backend.testutil.TestSampleController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(controllers = TestSampleController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, CorrelationIdFilter.class})
@TestPropertySource(properties = {
    "app.cors.allowed-origins=http://localhost:3000"
})
class ErrorHandlingAndSecurityTest {

    @Autowired MockMvc mvc;

    @Test
    void malformedJsonReturns400ProblemDetailWithoutStackTrace() throws Exception {
        mvc.perform(post("/api/v1/test/echo")
                .with(user("dev")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{malformed-json: true"))
            .andExpect(status().isBadRequest())
            .andExpect(header().exists("X-Request-Id"))
            .andExpect(jsonPath("$.title").value("Bad Request"))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.detail").value("Malformed JSON request body"))
            .andExpect(jsonPath("$.stackTrace").doesNotExist())
            .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void unknownRouteReturns404ProblemDetail() throws Exception {
        mvc.perform(get("/api/v1/system/non-existent-route-999"))
            .andExpect(status().isNotFound())
            .andExpect(header().exists("X-Request-Id"))
            .andExpect(jsonPath("$.title").value("Not Found"))
            .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void wrongMethodReturns405ProblemDetail() throws Exception {
        mvc.perform(get("/api/v1/test/echo")
                .with(user("dev")))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(header().exists("X-Request-Id"))
            .andExpect(jsonPath("$.title").value("Method Not Allowed"))
            .andExpect(jsonPath("$.status").value(405));
    }

    @Test
    void wrongContentTypeReturns415ProblemDetail() throws Exception {
        mvc.perform(post("/api/v1/test/echo")
                .with(user("dev")).with(csrf())
                .contentType(MediaType.TEXT_PLAIN)
                .content("plain text"))
            .andExpect(status().isUnsupportedMediaType())
            .andExpect(header().exists("X-Request-Id"))
            .andExpect(jsonPath("$.title").value("Unsupported Media Type"))
            .andExpect(jsonPath("$.status").value(415));
    }

    @Test
    void protectedRouteWithoutCredentialsReturns401() throws Exception {
        mvc.perform(get("/api/v1/test/protected"))
            .andExpect(status().isUnauthorized())
            .andExpect(header().exists("X-Request-Id"))
            .andExpect(jsonPath("$.title").value("Unauthorized"))
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void requestIdPropagatedWhenValid() throws Exception {
        String validId = "req-custom-12345-abc_xyz";
        mvc.perform(get("/api/v1/test/echo")
                .header("X-Request-Id", validId))
            .andExpect(header().string("X-Request-Id", validId));
    }

    @Test
    void requestIdGeneratedWhenAbsent() throws Exception {
        MvcResult res = mvc.perform(get("/api/v1/test/echo"))
            .andReturn();
        String reqId = res.getResponse().getHeader("X-Request-Id");
        assertNotNull(reqId);
        assertTrue(reqId.length() >= 10);
    }

    @Test
    void requestIdReplacedWhenOverlongOrUnsafe() throws Exception {
        String overlong = "a".repeat(70);
        MvcResult res = mvc.perform(get("/api/v1/test/echo")
                .header("X-Request-Id", overlong))
            .andReturn();
        String reqId = res.getResponse().getHeader("X-Request-Id");
        assertNotNull(reqId);
        assertTrue(reqId.length() < 64);

        // Control characters or CRLF injection attempt
        MvcResult res2 = mvc.perform(get("/api/v1/test/echo")
                .header("X-Request-Id", "bad\r\nid"))
            .andReturn();
        String reqId2 = res2.getResponse().getHeader("X-Request-Id");
        assertNotNull(reqId2);
        assertTrue(!reqId2.contains("\r") && !reqId2.contains("\n"));
    }

    @Test
    void corsAllowedOriginReceivesHeadersAndHandlesPreflight() throws Exception {
        // Preflight request
        mvc.perform(options("/api/v1/test/echo")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "POST"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        // Simple request with allowed origin
        mvc.perform(get("/api/v1/test/echo")
                .header("Origin", "http://localhost:3000"))
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
    }

    @Test
    void corsDisallowedOriginDoesNotReceiveHeaders() throws Exception {
        mvc.perform(get("/api/v1/test/echo")
                .header("Origin", "http://malicious-site.example.com"))
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void changesWithoutACsrfTokenAreRejected() throws Exception {
        mvc.perform(post("/api/v1/test/echo")
                .with(user("dev"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.title").value("Forbidden"));
    }
}
