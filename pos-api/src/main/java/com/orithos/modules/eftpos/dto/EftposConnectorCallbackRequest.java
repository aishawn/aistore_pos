package com.orithos.modules.eftpos.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record EftposConnectorCallbackRequest(
        @Schema(description = "Payment attempt identifier.", example = "501")
        Long attemptId,
        @Schema(description = "Challenge token issued by the connector.")
        String connectorChallenge,
        @Schema(description = "Attempt status reported by the connector.", example = "APPROVED")
        String status,
        @Schema(description = "Processor reference.")
        String providerReference
) {
}
