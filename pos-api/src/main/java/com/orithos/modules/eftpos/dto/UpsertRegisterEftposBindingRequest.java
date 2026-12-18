package com.orithos.modules.eftpos.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record UpsertRegisterEftposBindingRequest(
        @Schema(description = "Whether EFTPOS is enabled for the register.", example = "true")
        boolean enabled,
        @Schema(description = "Whether EFTPOS payments are enabled.", example = "true")
        boolean paymentsEnabled,
        @Schema(description = "EFTPOS integration mode.", example = "local_connector")
        String integrationMode,
        @Schema(description = "Base URL of the EFTPOS connector.", example = "http://127.0.0.1:8787")
        String connectorBaseUrl,
        @Schema(description = "Terminal display label.", example = "Front counter")
        String terminalLabel,
        @Schema(description = "Terminal model.", example = "Ingenico Move 5000")
        String terminalModel,
        @Schema(description = "Acquiring bank or processor.", example = "CBA")
        String acquirer,
        @Schema(description = "Whether to rotate the stored connector token.", example = "false")
        boolean rotateConnectorToken
) {
}
