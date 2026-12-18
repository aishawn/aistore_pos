package com.orithos.modules.apikey;

import com.orithos.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ApiTokenServiceValidationTest {

    private final ApiTokenService service = new ApiTokenService(
            mock(JdbcTemplate.class), new ApiTokenProperties(), mock(ApiTokenAuditService.class));

    @Test
    void rejectsBlankNameBeforeTouchingTheDatabase() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(1L, 2L, 3L, "  ", Set.of("catalog:read"), 30, null, null));
        assertEquals(40001, error.getCode());
    }

    @Test
    void rejectsUnknownScopeBeforeTouchingTheDatabase() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(1L, 2L, 3L, "Integration", Set.of("catalog:admin"), 30, null, null));
        assertEquals(40001, error.getCode());
        assertTrue(error.getMessage().contains("catalog:admin"));
    }

    @Test
    void rejectsExpiryOutsideTheAllowedRange() {
        assertThrows(BusinessException.class,
                () -> service.create(1L, 2L, 3L, "Integration", Set.of("catalog:read"), -1, null, null));
        assertThrows(BusinessException.class,
                () -> service.create(1L, 2L, 3L, "Integration", Set.of("catalog:read"), 3651, null, null));
        assertThrows(BusinessException.class,
                () -> service.create(1L, 2L, 3L, "Integration", Set.of("catalog:read"), 30, 0, null));
        assertThrows(BusinessException.class,
                () -> service.create(1L, 2L, 3L, "Integration", Set.of("catalog:read"), 30, null, 0));
    }

    @Test
    void tokenScopeChecksAreModuleAndMethodAware() {
        ApiToken token = new ApiToken(1L, 5L, 7L, 9L, "owner", "Integration", "prefix",
                Set.of("catalog:read"), null, null, null, LocalDateTime.now(), null, null);

        assertTrue(token.allows("catalog", false));
        org.junit.jupiter.api.Assertions.assertFalse(token.allows("catalog", true));
        org.junit.jupiter.api.Assertions.assertFalse(token.allows("sales", false));
        assertTrue(token.isUsable(LocalDateTime.now()));
        assertEquals("active", token.status(LocalDateTime.now()));
    }

    @Test
    void expiredAndRevokedTokensAreNotUsable() {
        LocalDateTime now = LocalDateTime.now();
        ApiToken expired = new ApiToken(1L, 5L, 7L, 9L, "owner", "Integration", "prefix",
                Set.of("catalog:read"), now.minusMinutes(1), null, null, now, null, null);
        ApiToken revoked = new ApiToken(1L, 5L, 7L, 9L, "owner", "Integration", "prefix",
                Set.of("catalog:read"), null, now.minusMinutes(1), null, now, null, null);

        org.junit.jupiter.api.Assertions.assertFalse(expired.isUsable(now));
        assertEquals("expired", expired.status(now));
        org.junit.jupiter.api.Assertions.assertFalse(revoked.isUsable(now));
        assertEquals("revoked", revoked.status(now));
    }
}
