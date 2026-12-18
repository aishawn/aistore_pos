package com.orithos.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.ApiResult;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Fail closed for legacy Classic POS routes while Orithos-native APIs are live.
 * This prevents unscoped reference controllers from becoming a second writable tenant store.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public final class LegacyApiWriteProtectionFilter extends OncePerRequestFilter {
    private final boolean enabled;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public LegacyApiWriteProtectionFilter(@Value("${app.native-pos-only-mode:true}") boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        if (enabled && LegacyApiPolicy.isRetired(request.getRequestURI(), request.getMethod())) {
            response.setStatus(HttpServletResponse.SC_GONE);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            String message = request.getRequestURI().startsWith("/api/pos/v1")
                    ? "The Odoo-backed POS API is retired. Use the Orithos store APIs."
                    : "This Classic POS API route is retired.";
            response.getWriter().write(objectMapper.writeValueAsString(
                    ApiResult.fail(41001, message)));
            return;
        }
        chain.doFilter(request, response);
    }

}
