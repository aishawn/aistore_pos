package com.orithos.modules.workspace;

import com.orithos.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only workspace contract used by the store UI to choose its default page
 * and navigation. Commercial entitlements are added on top of this later.
 */
@RestController
@RequestMapping("/api/workspace")
public class WorkspaceController {
    private final WorkspaceService workspace;

    public WorkspaceController(WorkspaceService workspace) {
        this.workspace = workspace;
    }

    @GetMapping("/state")
    public ApiResult<WorkspaceState> state() {
        WorkspaceMode mode = workspace.currentMode();
        boolean aiOnly = mode == WorkspaceMode.AI_ONLY;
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
                )
        ));
    }

    public record WorkspaceState(String mode, String defaultPath, Capabilities capabilities) {}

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
