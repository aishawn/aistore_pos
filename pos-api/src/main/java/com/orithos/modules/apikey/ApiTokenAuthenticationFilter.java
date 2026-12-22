package com.orithos.modules.apikey;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.ApiResult;
import com.orithos.config.CorrelationIdContext;
import com.orithos.config.PublicApiRoutes;
import com.orithos.security.AuthUser;
import com.orithos.tenant.TenantHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Authenticates scoped store API tokens, applies their rate/quota limits and
 * enforces module scopes before a controller runs.
 */
@Component
public class ApiTokenAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ApiTokenAuthenticationFilter.class);

    private final ApiTokenService tokenService;
    private final ApiTokenRateLimiter rateLimiter;
    private final ApiTokenAuditService audit;
    private final ObjectMapper objectMapper;

    public ApiTokenAuthenticationFilter(ApiTokenService tokenService,
                                        ApiTokenRateLimiter rateLimiter,
                                        ApiTokenAuditService audit,
                                        ObjectMapper objectMapper) {
        this.tokenService = tokenService;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = ApiScopeCatalog.normalizePath(request.getRequestURI());
        if (path == null || !path.startsWith("/api/")) {
            return true;
        }
        if (PublicApiRoutes.isPublic(path)) {
            return true;
        }
        if (SecurityContextHolder.getContext().getAuthentication() != null) {
            return true;
        }
        return !ApiTokenCodec.looksLikeToken(bearerToken(request));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String rawToken = bearerToken(request);
        ApiTokenService.AuthResult result;
        try {
            result = tokenService.authenticate(rawToken);
        } catch (RuntimeException e) {
            log.error("API token authentication lookup failed path={} type={}",
                    request.getRequestURI(), e.getClass().getSimpleName());
            writeError(response, 503, 50320, "API token authentication is temporarily unavailable.");
            return;
        }

        TenantHolder.ResolvedTenant tenant = TenantHolder.get();
        Long hostVendorId = tenant == null || tenant.controlPlane() ? null : tenant.vendorId();
        if (!result.authenticated()) {
            if (result.tokenId() != null) {
                audit.recordDenied(result.tokenId(), result.vendorId(), result.outletId(),
                        result.actorUserId(), "auth_failed", request.getMethod(),
                        request.getRequestURI(), 401, clientIp(request),
                        CorrelationIdContext.current(), result.failure());
            }
            writeError(response, 401, 40100, "Invalid, expired, or revoked API token.");
            return;
        }

        ApiToken token = result.token();
        if (tenant == null || tenant.controlPlane() || hostVendorId == null) {
            audit.recordDenied(token.id(), token.vendorId(), token.outletId(), token.createdBy(),
                    "auth_failed", request.getMethod(), request.getRequestURI(), 403,
                    clientIp(request), CorrelationIdContext.current(), "store_host_required");
            writeError(response, 403, 40311, "API tokens can only be used on a store domain.");
            return;
        }
        if (!Objects.equals(hostVendorId, token.vendorId())) {
            audit.recordDenied(token.id(), token.vendorId(), token.outletId(), token.createdBy(),
                    "auth_failed", request.getMethod(), request.getRequestURI(), 403,
                    clientIp(request), CorrelationIdContext.current(), "tenant_mismatch");
            writeError(response, 403, 40310, "API token does not belong to this store.");
            return;
        }

        ApiTokenRateLimiter.Decision decision = rateLimiter.check(token);
        setRateLimitHeaders(response, decision);
        if (!decision.allowed()) {
            audit.recordDenied(token.id(), token.vendorId(), token.outletId(), token.createdBy(),
                    "rate_limited", request.getMethod(), request.getRequestURI(), 429,
                    clientIp(request), CorrelationIdContext.current(), decision.limitKind());
            response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
            writeError(response, 429, 42900, decision.message());
            return;
        }

        String path = ApiScopeCatalog.normalizePath(request.getRequestURI());
        if (ApiScopeCatalog.isSessionOnlyPath(path)) {
            audit.recordDenied(token.id(), token.vendorId(), token.outletId(), token.createdBy(),
                    "scope_denied", request.getMethod(), path, 403, clientIp(request),
                    CorrelationIdContext.current(), "session_only_path");
            writeError(response, 403, 40302,
                    "API tokens cannot call this endpoint. Use a signed-in store user session.");
            return;
        }
        String module = ApiScopeCatalog.moduleForPath(path).orElse(null);
        if (module == null) {
            audit.recordDenied(token.id(), token.vendorId(), token.outletId(), token.createdBy(),
                    "scope_denied", request.getMethod(), path, 403, clientIp(request),
                    CorrelationIdContext.current(), "unmapped_path");
            writeError(response, 403, 40303, "This endpoint is not available to API tokens.");
            return;
        }
        boolean write = ApiScopeCatalog.isWriteMethod(request.getMethod());
        if (!token.allows(module, write)) {
            String required = ApiScopeCatalog.scopeName(module, write);
            audit.recordDenied(token.id(), token.vendorId(), token.outletId(), token.createdBy(),
                    "scope_denied", request.getMethod(), path, 403, clientIp(request),
                    CorrelationIdContext.current(), "missing_scope:" + required);
            writeError(response, 403, 40301,
                    "API token is missing the required scope: " + required + ".");
            return;
        }

        // The module scope is the authorization boundary for an API token. Inside
        // an allowed module the token acts for the store with administrator
        // authority (matching PermissionAccess.hasPermission), so store-role
        // gates do not silently reduce a granted write scope. It can never act
        // as a platform operator: platform/admin/token routes are session-only
        // and are rejected before a principal is created.
        AuthUser principal = new AuthUser(token.createdBy(), token.ownerUsername(), true,
                token.outletId(), token.vendorId(), null, token.id(), token.scopes());
        var authorities = token.scopes().stream()
                .map(scope -> new SimpleGrantedAuthority("SCOPE_" + scope))
                .toList();
        var authentication = new UsernamePasswordAuthenticationToken(principal, null, authorities);
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        long started = System.nanoTime();
        int status = 500;
        try {
            chain.doFilter(request, response);
            status = response.getStatus();
        } finally {
            long durationMs = (System.nanoTime() - started) / 1_000_000L;
            audit.recordRequest(token, request.getMethod(), path, status, clientIp(request),
                    CorrelationIdContext.current(), durationMs, null);
        }
    }

    private static String bearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        return header.substring(7).trim();
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private static void setRateLimitHeaders(HttpServletResponse response,
                                            ApiTokenRateLimiter.Decision decision) {
        response.setHeader("X-RateLimit-Limit", String.valueOf(decision.minuteLimit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.minuteRemaining()));
        response.setHeader("X-Daily-Quota-Limit", String.valueOf(decision.dailyLimit()));
        response.setHeader("X-Daily-Quota-Remaining", String.valueOf(decision.dailyRemaining()));
    }

    private void writeError(HttpServletResponse response, int status, int code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(ApiResult.fail(code, message)));
    }
}
