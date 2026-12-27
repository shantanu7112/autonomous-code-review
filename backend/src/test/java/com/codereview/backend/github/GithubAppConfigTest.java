package com.codereview.backend.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.codereview.backend.review.ReviewProcessor;
import com.codereview.backend.testutil.MockRepositories;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestClient;

class GithubAppConfigTest {

    @TempDir Path dir;

    private final ApplicationContextRunner app = new ApplicationContextRunner()
        .withInitializer(context -> new MockRepositories().initialize((GenericApplicationContext) context))
        .withBean(PullRequestFileRepository.class, () -> mock(PullRequestFileRepository.class))
        .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
        .withBean(WebhookIntakeService.class, () -> mock(WebhookIntakeService.class))
        .withBean(RestClient.Builder.class, RestClient::builder)
        .withUserConfiguration(GithubAppConfig.class);

    static KeyPair newKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    /** The format GitHub uses. For a 2048-bit key it follows a fixed 26-byte prefix inside PKCS#8. */
    static String pkcs1Pem(KeyPair key) {
        byte[] pkcs8 = key.getPrivate().getEncoded();
        return pem("RSA PRIVATE KEY", Arrays.copyOfRange(pkcs8, 26, pkcs8.length));
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der)
            + "\n-----END " + type + "-----\n";
    }

    static boolean isSignedBy(KeyPair key, String jwt) throws Exception {
        int end = jwt.lastIndexOf('.');
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initVerify(key.getPublic());
        signature.update(jwt.substring(0, end).getBytes(StandardCharsets.UTF_8));
        return signature.verify(Base64.getUrlDecoder().decode(jwt.substring(end + 1)));
    }

    @Test
    void isOffWhenNotConfigured() {
        app.withPropertyValues("app.github.app.id=", "app.github.app.private-key-path=")
            .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ReviewProcessor.class));
        app.withPropertyValues("app.github.app.id=1", "app.github.app.private-key-path= ")
            .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(GithubSync.class));
    }

    @Test
    void isOnWhenConfigured() throws Exception {
        Path key = Files.writeString(dir.resolve("key.pem"), pkcs1Pem(newKey()));
        app.withPropertyValues("app.github.app.id=1", "app.github.app.private-key-path=" + key)
            .run(context -> assertThat(context).hasSingleBean(ReviewProcessor.class).hasSingleBean(GithubSync.class));
    }

    @Test
    void failsClearlyWhenTheKeyFileIsMissing() {
        app.withPropertyValues("app.github.app.id=1", "app.github.app.private-key-path=" + dir.resolve("none.pem"))
            .run(context -> assertThat(context).getFailure().rootCause()
                .hasMessageContaining("GITHUB_APP_PRIVATE_KEY_PATH"));
    }

    @Test
    void readsBothKeyFormats() throws Exception {
        KeyPair key = newKey();
        for (String pem : new String[] {pkcs1Pem(key), pem("PRIVATE KEY", key.getPrivate().getEncoded())}) {
            String jwt = new GithubAppJwt("123", pem).create();
            assertThat(isSignedBy(key, jwt)).isTrue();
            assertThat(new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8))
                .contains("\"iss\":\"123\"");
        }
    }

    @Test
    void invalidKeyIsReportedWithoutItsContent() {
        assertThatThrownBy(() -> new GithubAppJwt("123", pem("RSA PRIVATE KEY", "secret-content".getBytes())))
            .isInstanceOf(IllegalStateException.class).hasNoCause().hasMessageContaining("not a valid RSA key");
    }
}
