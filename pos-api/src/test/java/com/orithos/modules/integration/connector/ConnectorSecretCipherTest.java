package com.orithos.modules.integration.connector;

import com.orithos.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConnectorSecretCipherTest {
    private static final String KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Test
    void roundTripsWithoutExposingPlaintext() {
        ConnectorSecretCipher cipher = new ConnectorSecretCipher(KEY);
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
        assertThrows(IllegalStateException.class, () -> new ConnectorSecretCipher("YQ=="));

        ConnectorSecretCipher unconfigured = new ConnectorSecretCipher("");

        assertFalse(unconfigured.configured());
        assertThrows(BusinessException.class, () -> unconfigured.encrypt("x"));
    }
}
