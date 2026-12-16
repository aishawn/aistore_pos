package com.orithos.modules.integration.connector;

import com.orithos.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConnectorConfigSecretsTest {
    @Test
    void declaredPasswordPlaceholderFieldsAreAllowed() {
        assertDoesNotThrow(() -> ConnectorService.rejectSecretKeys(
                Map.of("login", Map.of("passwordField", "password")),
                "",
                Set.of("login.passwordField")));
    }

    @Test
    void undeclaredSecretValueIsRejected() {
        assertThrows(BusinessException.class, () -> ConnectorService.rejectSecretKeys(
                Map.of("login", Map.of("password", "secret")),
                "",
                Set.of("login.passwordField")));
    }
}
