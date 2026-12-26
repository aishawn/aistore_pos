package com.orithos.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.ApiResult;
import com.orithos.modules.workspace.WorkspaceMode;
import com.orithos.modules.workspace.WorkspaceService;
import com.orithos.modules.workspace.WorkspaceWritePolicy;
import com.orithos.modules.workspace.AiTrialAccessPolicy;
import com.orithos.modules.workspace.AiTrialService;
import com.orithos.modules.workspace.AuthorityEpochService;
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
    private final AiTrialService aiTrial;
    private final AuthorityEpochService authority;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public WorkspaceWriteGuardFilter(WorkspaceService workspace, AiTrialService aiTrial,
                                     AuthorityEpochService authority) {
        this.workspace = workspace;
        this.aiTrial = aiTrial;
        this.authority = authority;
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
        if (mode == WorkspaceMode.AI_ONLY && (
                AiTrialAccessPolicy.requiresActiveTrial(request.getMethod(), request.getRequestURI())
                        || AiTrialAccessPolicy.isConnectorRefreshOrImport(request.getMethod(), request.getRequestURI()))) {
            AiTrialService.TrialView trial = aiTrial.describe(user.outletId(), user.vendorId());
            boolean generation = AiTrialAccessPolicy.requiresActiveTrial(request.getMethod(), request.getRequestURI());
            if (generation && !trial.canUseAi()) {
                reject(response, HttpServletResponse.SC_PAYMENT_REQUIRED, 40250, "NOT_STARTED".equals(trial.status())
                        ? "AI questions start after the first stock and sales snapshot arrives. Keep the existing POS connected while Orithos syncs."
                        : "Your AI trial has ended. Your imported data remains available to view and export.");
                return;
            }
            if (generation && trial.previewActive()
                    && !AiTrialAccessPolicy.previewAllows(request.getMethod(), request.getRequestURI())) {
                reject(response, HttpServletResponse.SC_PAYMENT_REQUIRED, 40252,
                        "Your first snapshot report is ready. Follow-up answers and detailed reports start when the full sales history is ready.");
                return;
            }
            if (!generation && "EXPIRED".equals(trial.status())) {
                reject(response, HttpServletResponse.SC_PAYMENT_REQUIRED, 40251, "Your AI trial has ended, so syncing and importing are paused. Your existing data is still available.");
                return;
            }
        }
        if (mode == WorkspaceMode.POS_ENABLED
                && WorkspaceWritePolicy.requiresNativeAuthority(request.getMethod(), request.getRequestURI())) {
            AuthorityEpochService.EpochView active = authority.activeForOutlet(user.vendorId(), user.outletId());
            if (active == null || !AuthorityEpochService.ORITHOS_NATIVE.equals(active.kind())) {
                reject(response, HttpServletResponse.SC_CONFLICT, 40931,
                        "This outlet has no active Orithos native ledger authority. POS writes are blocked until activation is repaired.");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response, int status, int code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(ApiResult.fail(code, message)));
    }
}
