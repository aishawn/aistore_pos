package com.orithos.modules.apikey;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.vendor.Vendor;
import com.orithos.security.CurrentUser;
import com.orithos.tenant.TenantHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApiTokenAuthenticationFilterTest {

    private static final String RAW_TOKEN = "orithos_sk_" + "0123456789abcdef01234567"
            + "_" + "a".repeat(64);

    private final ApiTokenService tokenService = mock(ApiTokenService.class);
    private final ApiTokenRateLimiter rateLimiter = mock(ApiTokenRateLimiter.class);
    private final ApiTokenAuditService audit = mock(ApiTokenAuditService.class);
    private final ApiTokenAuthenticationFilter filter = new ApiTokenAuthenticationFilter(
            tokenService, rateLimiter, audit, new ObjectMapper());

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TenantHolder.clear();
    }

    @Test
    void readTokenAuthenticatesAndWritesARequestAudit() throws Exception {
        ApiToken token = token(5L, Set.of("catalog:read"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        MockHttpServletRequest request = request("GET", "/api/products");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertSame(request, chain.getRequest());
        assertNotNull(CurrentUser.get());
        assertTrue(CurrentUser.get().apiToken());
        assertEquals(9L, CurrentUser.get().id());
        assertEquals(5L, CurrentUser.get().vendorId());
        assertEquals(77L, CurrentUser.get().outletId());
        assertTrue(CurrentUser.get().apiTokenScopes().contains("catalog:read"));
        verify(audit).recordRequest(eq(token), eq("GET"), eq("/api/products"), eq(200),
                eq("127.0.0.1"), isNull(), anyLong(), isNull());
        assertEquals("120", response.getHeader("X-RateLimit-Limit"));
        assertEquals("119", response.getHeader("X-RateLimit-Remaining"));
    }

    @Test
    void writeScopeCanReadBecauseWriteIncludesRead() throws Exception {
        ApiToken token = token(5L, Set.of("catalog:write"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("GET", "/api/products"), new MockHttpServletResponse(), chain);

        assertNotNull(chain.getRequest());
    }

    @Test
    void readTokenCannotWrite() throws Exception {
        ApiToken token = token(5L, Set.of("catalog:read"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("POST", "/api/products"), response, chain);

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("\"code\":40301"));
        assertTrue(response.getContentAsString().contains("catalog:write"));
        assertNull(chain.getRequest());
        verify(audit).recordDenied(eq(token.id()), eq(5L), eq(77L), eq(9L), eq("scope_denied"),
                eq("POST"), eq("/api/products"), eq(403), eq("127.0.0.1"), isNull(),
                eq("missing_scope:catalog:write"));
        verify(audit, never()).recordRequest(any(), anyString(), anyString(), anyInt(),
                anyString(), any(), anyLong(), any());
    }

    @Test
    void platformAndTokenAdministrationRejectApiTokens() throws Exception {
        ApiToken token = token(5L, Set.of("catalog:read", "settings:write", "identity:write"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        for (String path : new String[] {"/api/api-tokens", "/api/platform/metrics", "/api/admin/tenants"}) {
            MockFilterChain chain = new MockFilterChain();
            MockHttpServletResponse response = new MockHttpServletResponse();
            SecurityContextHolder.clearContext();
            filter.doFilter(request("GET", path), response, chain);

            assertEquals(403, response.getStatus(), path);
            assertTrue(response.getContentAsString().contains("\"code\":40302"), path);
            assertNull(chain.getRequest(), path);
        }
    }

    @Test
    void identityScopeReadsStaffButReadCannotWrite() throws Exception {
        ApiToken token = token(5L, Set.of("identity:read"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        MockFilterChain readChain = new MockFilterChain();
        filter.doFilter(request("GET", "/api/users"), new MockHttpServletResponse(), readChain);
        assertNotNull(readChain.getRequest());
        assertEquals(9L, CurrentUser.get().id());
        assertTrue(CurrentUser.get().apiToken());
        assertTrue(CurrentUser.get().admin(),
                "inside a granted module the API token has store-administrator authority");
        assertEquals(5L, CurrentUser.get().vendorId());
        assertEquals(77L, CurrentUser.get().outletId());

        SecurityContextHolder.clearContext();
        MockFilterChain writeChain = new MockFilterChain();
        MockHttpServletResponse writeResponse = new MockHttpServletResponse();
        filter.doFilter(request("POST", "/api/users"), writeResponse, writeChain);
        assertEquals(403, writeResponse.getStatus());
        assertTrue(writeResponse.getContentAsString().contains("\"code\":40301"));
        assertTrue(writeResponse.getContentAsString().contains("identity:write"));
        assertNull(writeChain.getRequest());
    }

    @Test
    void developerTokenWithoutIdentityScopeIsToldWhichScopeToGrant() throws Exception {
        ApiToken token = token(5L, Set.of("catalog:read", "settings:write"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("GET", "/api/auth/me"), response, chain);

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("\"code\":40301"));
        assertTrue(response.getContentAsString().contains("identity:read"));
        assertNull(chain.getRequest());
    }

    @Test
    void identityScopeReachesCurrentUserProfile() throws Exception {
        ApiToken token = token(5L, Set.of("identity:read"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("GET", "/api/auth/me"), new MockHttpServletResponse(), chain);

        assertNotNull(chain.getRequest());
        assertEquals(9L, CurrentUser.get().id());
    }

    @Test
    void signInLifecyclePathsStaySessionOnlyEvenWithIdentityWrite() throws Exception {
        ApiToken token = token(5L, Set.of("identity:write"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        for (String path : new String[] {"/api/auth/work-context", "/api/auth/change-password",
                "/api/auth/logout", "/api/auth/token/logout"}) {
            SecurityContextHolder.clearContext();
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request("POST", path), response, chain);

            assertEquals(403, response.getStatus(), path);
            assertTrue(response.getContentAsString().contains("\"code\":40302"), path);
            assertNull(chain.getRequest(), path);
        }
    }

    @Test
    void decoratedSessionOnlyPathCannotBypassTheSessionOnlyCheck() throws Exception {
        ApiToken token = token(5L, Set.of("identity:write"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("POST", "/api/auth/work-context;v=1"), response, chain);

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("\"code\":40302"));
        assertNull(chain.getRequest());
    }

    @Test
    void unknownPathIsDeniedByDefault() throws Exception {
        ApiToken token = token(5L, Set.of("catalog:read", "settings:write"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(allowed());
        setTenant(5L);

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("GET", "/api/not-a-real-module"), response, chain);

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("\"code\":40303"));
        assertNull(chain.getRequest());
    }

    @Test
    void invalidTokenReturns401AndAuditsWhenThePrefixMatched() throws Exception {
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(
                ApiTokenService.AuthResult.failure("revoked", 11L, 5L, 77L, 9L));
        setTenant(5L);

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("GET", "/api/products"), response, chain);

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("\"code\":40100"));
        assertNull(chain.getRequest());
        verify(audit).recordDenied(eq(11L), eq(5L), eq(77L), eq(9L), eq("auth_failed"),
                eq("GET"), eq("/api/products"), eq(401), eq("127.0.0.1"), isNull(), eq("revoked"));
    }

    @Test
    void crossStoreTokenIsRejected() throws Exception {
        ApiToken token = token(6L, Set.of("catalog:read"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        setTenant(5L);

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("GET", "/api/products"), response, chain);

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("\"code\":40310"));
        assertNull(chain.getRequest());
        verify(audit).recordDenied(eq(11L), eq(6L), eq(77L), eq(9L), eq("auth_failed"),
                eq("GET"), eq("/api/products"), eq(403), eq("127.0.0.1"), isNull(),
                eq("tenant_mismatch"));
    }

    @Test
    void rateLimitReturns429WithRetryAfter() throws Exception {
        ApiToken token = token(5L, Set.of("catalog:read"));
        when(tokenService.authenticate(RAW_TOKEN)).thenReturn(ApiTokenService.AuthResult.success(token));
        when(rateLimiter.check(token)).thenReturn(new ApiTokenRateLimiter.Decision(
                false, "minute", 120, 10000, 42, 0, 0,
                "API token rate limit exceeded (120 requests per minute)."));
        setTenant(5L);

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("GET", "/api/products"), response, chain);

        assertEquals(429, response.getStatus());
        assertEquals("42", response.getHeader("Retry-After"));
        assertTrue(response.getContentAsString().contains("\"code\":42900"));
        assertNull(chain.getRequest());
        verify(audit).recordDenied(eq(11L), eq(5L), eq(77L), eq(9L), eq("rate_limited"),
                eq("GET"), eq("/api/products"), eq(429), eq("127.0.0.1"), isNull(), eq("minute"));
    }

    @Test
    void publicRoutesSkipTokenAuthentication() throws Exception {
        setTenant(5L);

        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("GET", "/api/public/version"), new MockHttpServletResponse(), chain);

        assertNotNull(chain.getRequest());
        assertNull(CurrentUser.get());
        verifyNoInteractions(tokenService, rateLimiter, audit);
    }

    @Test
    void nonApiRoutesAndNonTokenBearersAreIgnored() throws Exception {
        setTenant(5L);

        MockFilterChain nonApi = new MockFilterChain();
        filter.doFilter(request("GET", "/health"), new MockHttpServletResponse(), nonApi);
        assertNotNull(nonApi.getRequest());
        assertNull(CurrentUser.get());

        MockFilterChain malformed = new MockFilterChain();
        filter.doFilter(request("GET", "/api/products", "Bearer not-a-token"),
                new MockHttpServletResponse(), malformed);
        assertNotNull(malformed.getRequest());
        assertNull(CurrentUser.get());

        verifyNoInteractions(tokenService, rateLimiter, audit);
    }

    private static ApiToken token(long vendorId, Set<String> scopes) {
        return new ApiToken(11L, vendorId, 77L, 9L, "integration-owner", "Test integration",
                "0123456789abcdef01234567", scopes,
                LocalDateTime.now().plusDays(30), null, null, LocalDateTime.now(), 120, 10000);
    }

    private static ApiTokenRateLimiter.Decision allowed() {
        return new ApiTokenRateLimiter.Decision(true, null, 120, 10000, 0, 119, 9999, null);
    }

    private static MockHttpServletRequest request(String method, String path) {
        return request(method, path, "Bearer " + RAW_TOKEN);
    }

    private static MockHttpServletRequest request(String method, String path, String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.addHeader("Authorization", authorization);
        request.setRemoteAddr("127.0.0.1");
        return request;
    }

    private static void setTenant(long vendorId) {
        Vendor vendor = new Vendor();
        vendor.setId(vendorId);
        TenantHolder.set(TenantHolder.ResolvedTenant.of("demo", vendor));
    }
}
