package com.codereview.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codereview.backend.CodeReviewBackendApplication;
import com.codereview.backend.testutil.MockRepositories;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/** Uses a real server, because MockMvc creates sessions of its own. */
class AnonymousSessionTest {

    @Test
    void onlyStartingToSignInCreatesASession() throws Exception {
        try (ConfigurableApplicationContext app = new SpringApplicationBuilder(CodeReviewBackendApplication.class)
                .initializers(new MockRepositories())
                .profiles("test")
                .properties(
                    "server.port=0",
                    "GITHUB_APP_CLIENT_ID=id",
                    "GITHUB_APP_CLIENT_SECRET=secret",
                    "spring.autoconfigure.exclude="
                        + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                        + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                        + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
                    "management.endpoint.health.validate-group-membership=false")
                .run()) {
            String url = "http://localhost:" + app.getEnvironment().getProperty("local.server.port") + "/api/v1";
            assertEquals(List.of(), sessionCookies(url + "/repositories", 401));
            assertEquals(List.of(), sessionCookies(url + "/auth/session", 200));

            List<String> cookies = sessionCookies(url + "/auth/login/github", 302);
            assertEquals(1, cookies.size());
            assertTrue(cookies.get(0).contains("HttpOnly") && cookies.get(0).contains("SameSite=Lax"));
        }
    }

    private static List<String> sessionCookies(String url, int expectedStatus) throws Exception {
        HttpResponse<Void> response = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.discarding());
        assertEquals(expectedStatus, response.statusCode());
        return response.headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith("JSESSIONID")).toList();
    }
}
