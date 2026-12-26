package com.orithos.modules.workspace;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.AdminAccess;
import com.orithos.security.CurrentUser;
import org.springframework.web.bind.annotation.*;

/**
 * Read-only workspace contract used by the store UI to choose its default page
 * and navigation. Commercial entitlements are added on top of this later.
 */
@RestController
@RequestMapping("/api/workspace")
public class WorkspaceController {
    private final WorkspaceService workspace;
    private final AiTrialService aiTrial;
    private final AuthorityEpochService authority;
    private final WorkspacePreviewSwitchService previewSwitch;

    public WorkspaceController(WorkspaceService workspace, AiTrialService aiTrial,
                               AuthorityEpochService authority, WorkspacePreviewSwitchService previewSwitch) {
        this.workspace = workspace;
        this.aiTrial = aiTrial;
        this.authority = authority;
        this.previewSwitch = previewSwitch;
    }

    @GetMapping("/state")
    public ApiResult<WorkspaceState> state() {
        WorkspaceMode mode = workspace.currentMode();
        boolean aiOnly = mode == WorkspaceMode.AI_ONLY;
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        AiTrialService.TrialView trial = aiOnly && vendorId != null && outletId != null
                ? aiTrial.describe(outletId, vendorId)
                : null;
        AuthorityEpochService.EpochView active = vendorId != null && outletId != null
                ? authority.activeForOutlet(vendorId, outletId)
                : null;
        String authorityKind = active == null ? null : active.kind();
        return ApiResult.ok(new WorkspaceState(
                mode.name(),
                aiOnly ? "/ai" : "/dashboard",
                new Capabilities(
                        true,
                        true,
                        true,
                        true,
                        true,
                        !aiOnly,
                        !aiOnly,
                        !aiOnly,
                        !aiOnly,
                        !aiOnly,
                        !aiOnly,
                        !aiOnly
                ),
                trial,
                authorityKind,
                aiOnly && AuthorityEpochService.ORITHOS_NATIVE.equals(authorityKind)
        ));
    }

    /**
     * Reversible read-only AI-only preview for a native-ledger outlet. Never
     * moves the authority epoch; real AI-only -> POS_ENABLED cutovers continue
     * to use /api/pos-activation/preview + execute.
     */
    @PostMapping("/ai-only-preview")
    public ApiResult<WorkspacePreviewSwitchService.State> aiOnlyPreview(
            @RequestBody(required = false) AiOnlyPreviewRequest request) {
        AdminAccess.requireAdmin();
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) throw new BusinessException(40100, "Unauthorized");
        if (request == null || request.enabled() == null) {
            throw new BusinessException(40000, "enabled is required.");
        }
        return ApiResult.ok(previewSwitch.setAiOnlyPreview(vendorId, outletId, request.enabled(), CurrentUser.id()));
    }

    public record AiOnlyPreviewRequest(Boolean enabled) {}

    public record WorkspaceState(String mode, String defaultPath, Capabilities capabilities,
                                 AiTrialService.TrialView trial, String authorityKind, boolean aiOnlyPreview) {}

    public record Capabilities(
            boolean aiWorkspace,
            boolean aiInventoryAdvice,
            boolean aiPricingAdvice,
            boolean aiAssistant,
            boolean aiReports,
            boolean checkout,
            boolean refunds,
            boolean cashManagement,
            boolean inventoryWrite,
            boolean purchasing,
            boolean catalogWrite,
            boolean registerClose
    ) {}
}
