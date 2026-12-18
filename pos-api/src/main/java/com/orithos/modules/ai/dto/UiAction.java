package com.orithos.modules.ai.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** UI instruction for Phase A frontend dispatcher (auto navigate / search). */
public record UiAction(
        @Schema(description = "Panel to open.")
        String panel,
        @Schema(description = "View to open.")
        String view,
        @Schema(description = "Route to navigate to.")
        String route,
        @Schema(description = "Action to perform.")
        String action
) {}
