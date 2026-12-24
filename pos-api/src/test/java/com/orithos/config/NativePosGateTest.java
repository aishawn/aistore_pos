package com.orithos.config;

import com.orithos.common.BusinessException;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.mockito.Mockito.*;

import static org.junit.jupiter.api.Assertions.*;

class NativePosGateTest {
    @AfterEach
    void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test
    void onlyExplicitlyEnabledVendorMayUseNativeWrites() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("select current_database()", String.class)).thenReturn("pos_demo_uat");
        NativePosGate gate = new NativePosGate("1", "pos_demo_uat", "pos_demo_uat", "uat", false, jdbc);
        authenticate(1L);
        assertDoesNotThrow(gate::requireEnabled);

        authenticate(55L);
        assertEquals(40300, assertThrows(BusinessException.class, gate::requireEnabled).getCode());

        authenticate(2L);
        BusinessException denied = assertThrows(BusinessException.class, gate::requireEnabled);
        assertEquals(40300, denied.getCode());
    }

    @Test
    void acceptanceAllowsOnlyExplicitlyEnabledTenantsOnItsIsolatedDatabase() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("select current_database()", String.class)).thenReturn("orithos_acceptance");
        NativePosGate gate = new NativePosGate(
                "1,2", "orithos_acceptance", "orithos_acceptance", "acceptance", false, jdbc);

        authenticate(1L);
        assertDoesNotThrow(gate::requireEnabled);
        authenticate(2L);
        assertDoesNotThrow(gate::requireEnabled);
        authenticate(3L);
        assertEquals(40300, assertThrows(BusinessException.class, gate::requireEnabled).getCode());
    }

    @Test
    void acceptanceRequiresItsConfiguredIsolationDatabaseToMatchTheExpectedDatabase() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("select current_database()", String.class)).thenReturn("orithos_acceptance");
        NativePosGate gate = new NativePosGate(
                "1,2", "orithos_acceptance", "another_database", "acceptance", false, jdbc);
        authenticate(1L);

        assertEquals(40300, assertThrows(BusinessException.class, gate::requireEnabled).getCode());
    }

    @Test
    void databaseIdentityMustMatchAndUatMustUseItsExplicitIsolationDatabase() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("select current_database()", String.class)).thenReturn("production");
        NativePosGate wrongRuntimeDatabase = new NativePosGate(
                "1", "postgres", "postgres", "uat", false, jdbc);
        authenticate(1L);
        assertEquals(40300, assertThrows(BusinessException.class, wrongRuntimeDatabase::requireEnabled).getCode());

        NativePosGate wrongConfiguredIsolation = new NativePosGate(
                "1", "postgres", "production", "uat", false, jdbc);
        assertEquals(40300, assertThrows(BusinessException.class, wrongConfiguredIsolation::requireEnabled).getCode());

        NativePosGate productionWithoutExpectedDatabase = new NativePosGate(
                "1", "", "", "production", false, jdbc);
        assertEquals(40300, assertThrows(BusinessException.class, productionWithoutExpectedDatabase::requireEnabled).getCode());

        NativePosGate sharedPostgresDatabaseForAllowlistedTenant = new NativePosGate(
                "1", "postgres", "postgres", "uat", false, jdbc);
        when(jdbc.queryForObject("select current_database()", String.class)).thenReturn("postgres");
        assertEquals(40300, assertThrows(BusinessException.class,
                sharedPostgresDatabaseForAllowlistedTenant::requireEnabled).getCode());
    }

    @Test
    void ownerAuthorizedSharedDatabaseAllowsExactNameMatchForAllowlistedVendors() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("select current_database()", String.class)).thenReturn("postgres");
        NativePosGate cutover = new NativePosGate("1,55", "postgres", "", "production", true, jdbc);
        authenticate(1L);
        assertDoesNotThrow(cutover::requireEnabled);
        authenticate(55L);
        assertDoesNotThrow(cutover::requireEnabled);
        authenticate(2L);
        assertEquals(40300, assertThrows(BusinessException.class, cutover::requireEnabled).getCode());
        assertTrue(cutover.allowSharedDatabase());
    }

    @Test
    void databaseNamesAreTrimmedButSharedDefaultsAreNeverAuthorized() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("select current_database()", String.class)).thenReturn(" pos_demo_uat ");
        NativePosGate isolated = new NativePosGate("1", " pos_demo_uat ", "pos_demo_uat", "uat", false, jdbc);
        authenticate(1L);
        assertDoesNotThrow(isolated::requireEnabled);

        for (String sharedName : new String[]{"postgres", "aipos", "orithos", "production", "prod"}) {
            when(jdbc.queryForObject("select current_database()", String.class)).thenReturn(sharedName.toUpperCase());
            String configuredName = sharedName.toUpperCase();
            NativePosGate shared = new NativePosGate("1", configuredName, configuredName, "uat", false, jdbc);
            assertEquals(40300, assertThrows(BusinessException.class, shared::requireEnabled).getCode());
        }
    }

    @Test
    void selfServeSignupFlagEnablesNativePosWithoutEditingTheLegacyAllowlist() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("select current_database()", String.class)).thenReturn("postgres");
        when(jdbc.queryForObject(contains("native_pos_enabled"), eq(Boolean.class), eq(165L))).thenReturn(true);
        NativePosGate gate = new NativePosGate("1", "postgres", "", "production", true, jdbc);

        authenticate(165L);
        assertDoesNotThrow(gate::requireEnabled);
        authenticate(166L);
        assertEquals(40300, assertThrows(BusinessException.class, gate::requireEnabled).getCode());
    }

    @Test
    void emptyAllowlistFailsClosedAndUnauthenticatedRequestsAreRejected() {
        NativePosGate gate = new NativePosGate("", "postgres", "postgres", "uat", true, mock(JdbcTemplate.class));
        authenticate(1L);
        assertEquals(40300, assertThrows(BusinessException.class, gate::requireEnabled).getCode());

        SecurityContextHolder.clearContext();
        assertEquals(40100, assertThrows(BusinessException.class, gate::requireEnabled).getCode());
    }

    private static void authenticate(Long vendorId) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(7L, "cashier", false, 12L, vendorId), null));
    }
}
