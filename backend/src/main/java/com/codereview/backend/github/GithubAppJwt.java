package com.codereview.backend.github;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;

/** Creates the short-lived signed tokens with which a GitHub App identifies itself. */
class GithubAppJwt {

    /** DER for "version 0, algorithm rsaEncryption", which turns GitHub's PKCS#1 keys into the PKCS#8 Java needs. */
    private static final byte[] PKCS8_HEADER = {
        0x02, 0x01, 0x00, 0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d,
        0x01, 0x01, 0x01, 0x05, 0x00};

    private final String appId;
    private final PrivateKey key;

    GithubAppJwt(String appId, String pem) {
        if (!appId.matches("[A-Za-z0-9.]+")) {
            throw new IllegalArgumentException("Invalid GitHub App ID");
        }
        this.appId = appId;
        this.key = parse(pem);
    }

    String create() {
        // Backdated by a minute to tolerate clock drift. GitHub allows a lifetime of at most ten minutes.
        long now = Instant.now().getEpochSecond();
        String unsigned = encode("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8)) + "."
            + encode("{\"iat\":%d,\"exp\":%d,\"iss\":\"%s\"}".formatted(now - 60, now + 480, appId)
                .getBytes(StandardCharsets.UTF_8));
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(key);
            signature.update(unsigned.getBytes(StandardCharsets.UTF_8));
            return unsigned + "." + encode(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not sign the GitHub App token", e);
        }
    }

    private static PrivateKey parse(String pem) {
        try {
            byte[] der = Base64.getMimeDecoder().decode(pem.replaceAll("-----[A-Z ]+-----", ""));
            if (pem.contains("BEGIN RSA PRIVATE KEY")) {
                der = tagged(0x30, concat(PKCS8_HEADER, tagged(0x04, der)));
            }
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // The cause is left out so that no key material can reach the logs.
            throw new IllegalStateException("The GitHub App private key is not a valid RSA key in PEM format");
        }
    }

    private static byte[] tagged(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        if (content.length < 0x80) {
            out.write(content.length);
        } else {
            int bytes = (Integer.SIZE - Integer.numberOfLeadingZeros(content.length) + 7) / 8;
            out.write(0x80 | bytes);
            for (int i = bytes - 1; i >= 0; i--) {
                out.write(content.length >> (8 * i));
            }
        }
        out.writeBytes(content);
        return out.toByteArray();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(a);
        out.writeBytes(b);
        return out.toByteArray();
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
