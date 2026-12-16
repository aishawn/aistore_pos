package com.orithos.modules.integration.connector;

import com.orithos.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectorSecretCipherTest {
    private static final String KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Test
    void roundTripsWithoutExposingPlaintext() {
        ConnectorSecretCipher cipher = new ConnectorSecretCipher(KEY, "", "", "");
        String plaintext = "{\"username\":\"owner\",\"password\":\"secret\"}";

        String encrypted = cipher.encrypt(plaintext);

        assertNotEquals(plaintext, encrypted);
        assertFalse(encrypted.contains("owner"));
        assertFalse(encrypted.contains("secret"));
        assertEquals(plaintext, cipher.decrypt(encrypted));
        assertNotEquals(encrypted, cipher.encrypt(plaintext));
    }

    @Test
    void refusesMissingOrShortKeys() {
        assertThrows(IllegalStateException.class, () -> new ConnectorSecretCipher("YQ==", "", "", ""));

        ConnectorSecretCipher unconfigured = new ConnectorSecretCipher("", "", "", "");

        assertFalse(unconfigured.configured());
        assertThrows(BusinessException.class, () -> unconfigured.encrypt("x"));
    }

    @Test
    void reusesExistingWebhookOrTokenKeyWithoutUsingItDirectly() throws Exception {
        ConnectorSecretCipher webhook = new ConnectorSecretCipher("", "existing-webhook-key", "", "");
        ConnectorSecretCipher rawSha256 = new ConnectorSecretCipher(
                Base64.getEncoder().encodeToString(
                        java.security.MessageDigest.getInstance("SHA-256").digest(
                                "existing-webhook-key".getBytes(StandardCharsets.UTF_8))),
                "", "", "");

        assertTrue(webhook.configured());
        assertEquals("{\"password\":\"secret\"}",
                webhook.decrypt(webhook.encrypt("{\"password\":\"secret\"}")));
        // The derived key must not equal the existing webhook key derivation.
        assertThrows(Exception.class,
                () -> rawSha256.decrypt(webhook.encrypt("{\"password\":\"secret\"}")));

        ConnectorSecretCipher fallback = new ConnectorSecretCipher("", "", "token-root", "");
        assertTrue(fallback.configured());
        assertEquals("value", fallback.decrypt(fallback.encrypt("value")));

        ConnectorSecretCipher shopfrontFallback = new ConnectorSecretCipher("", "", "", "shopfront-token");
        assertTrue(shopfrontFallback.configured());
        assertEquals("value", shopfrontFallback.decrypt(shopfrontFallback.encrypt("value")));
    }
}
