package com.orithos.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.ApiResult;
import com.orithos.modules.workspace.WorkspaceMode;
import com.orithos.modules.workspace.WorkspaceService;
import com.orithos.modules.workspace.WorkspaceWritePolicy;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Hard workspace boundary: after JWT/API-token authentication, an AI-only
 * outlet may not perform POS-ledger writes, regardless of the caller's role.
 * Runs inside the Security filter chain (see SecurityConfig), not as a second
 * auto-registered servlet filter.
 */
@Component
public class WorkspaceWriteGuardFilter extends OncePerRequestFilter {
    private final WorkspaceService workspace;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public WorkspaceWriteGuardFilter(WorkspaceService workspace) {
        this.workspace = workspace;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        AuthUser user = CurrentUser.get();
        if (user == null || user.vendorId() == null || user.outletId() == null) {
            chain.doFilter(request, response);
            return;
        }
        WorkspaceMode mode = workspace.modeForOutlet(user.outletId(), user.vendorId());
        if (!WorkspaceWritePolicy.allows(mode, request.getMethod(), request.getRequestURI())) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write(objectMapper.writeValueAsString(ApiResult.fail(
                    40930,
                    "This action needs Orithos POS. Your store is currently AI-only and its existing POS remains the system of record."
            )));
            return;
        }
        chain.doFilter(request, response);
    }
}
