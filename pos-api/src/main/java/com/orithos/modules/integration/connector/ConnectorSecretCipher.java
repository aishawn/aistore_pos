package com.orithos.modules.integration.connector;

import com.orithos.common.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM encryption for connector credentials.
 *
 * An explicit CONNECTOR_SECRET_KEY (base64, 32 bytes) still wins when set.
 * Otherwise the connector reuses the already-deployed webhook / token
 * encryption secret, deriving a connector-specific subkey so the raw root key
 * is never used directly for credential encryption.
 */
@Component
public class ConnectorSecretCipher {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final byte[] key;

    public ConnectorSecretCipher(
            @Value("${CONNECTOR_SECRET_KEY:}") String configured,
            @Value("${POS_API_WEBHOOK_ENCRYPTION_KEY:}") String webhookKey,
            @Value("${TOKEN_ENCRYPTION_KEY:}") String tokenEncryptionKey,
            @Value("${SHOPFRONT_INTEGRATION_TOKEN:}") String shopfrontIntegrationToken) {
        if (configured != null && !configured.isBlank()) {
            this.key = parseKey(configured);
        } else {
            String root = webhookKey != null && !webhookKey.isBlank()
                    ? webhookKey
                    : (tokenEncryptionKey != null && !tokenEncryptionKey.isBlank()
                    ? tokenEncryptionKey
                    : (shopfrontIntegrationToken != null && !shopfrontIntegrationToken.isBlank()
                    ? shopfrontIntegrationToken : null));
            this.key = root == null ? null : deriveConnectorKey(root);
        }
    }

    public boolean configured() {
        return key != null;
    }

    public String encrypt(String plaintext) {
        if (key == null) {
            throw new BusinessException(50300,
                    "Credential encryption is not configured "
                            + "(set CONNECTOR_SECRET_KEY or an existing webhook/TOKEN_ENCRYPTION_KEY/SHOPFRONT_INTEGRATION_TOKEN).");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(iv) + "."
                    + Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception error) {
            throw new IllegalStateException("connector_credential_encryption_failed", error);
        }
    }

    public String decrypt(String value) {
        if (key == null) {
            throw new BusinessException(50300,
                    "Credential encryption is not configured "
                            + "(set CONNECTOR_SECRET_KEY or an existing webhook/TOKEN_ENCRYPTION_KEY/SHOPFRONT_INTEGRATION_TOKEN).");
        }
        try {
            String[] parts = value.split("\\.", 2);
            if (parts.length != 2) throw new IllegalArgumentException("bad ciphertext");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(TAG_BITS, Base64.getDecoder().decode(parts[0])));
            return new String(cipher.doFinal(Base64.getDecoder().decode(parts[1])), StandardCharsets.UTF_8);
        } catch (BusinessException error) {
            throw error;
        } catch (Exception error) {
            throw new BusinessException(50000, "Stored connector credential could not be decrypted.");
        }
    }

    private static byte[] parseKey(String configured) {
        if (configured == null || configured.isBlank()) return null;
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(configured.trim());
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException("CONNECTOR_SECRET_KEY must be a base64 encoded 32-byte key");
        }
        if (decoded.length != 32) {
            throw new IllegalStateException("CONNECTOR_SECRET_KEY must decode to exactly 32 bytes");
        }
        return decoded;
    }

    private static byte[] deriveConnectorKey(String root) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            digest.update("orithos:connector-credential:v1:".getBytes(StandardCharsets.UTF_8));
            return digest.digest(root.getBytes(StandardCharsets.UTF_8));
        } catch (Exception error) {
            throw new IllegalStateException("connector_credential_key_derivation_failed", error);
        }
    }
}
