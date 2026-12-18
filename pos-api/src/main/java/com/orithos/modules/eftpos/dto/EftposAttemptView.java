package com.orithos.modules.eftpos.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record EftposAttemptView(
        @Schema(description = "Payment attempt identifier.", example = "501")
        Long attemptId,
        @Schema(description = "Order UUID linked to the attempt.")
        String orderUuid,
        @Schema(description = "Attempt amount in cents.", example = "2499")
        int amountCents,
        @Schema(description = "Currency code.", example = "AUD")
        String currency,
        @Schema(description = "Attempt status.", example = "PENDING")
        String status,
        @Schema(description = "Processor reference.")
        String providerReference,
        @Schema(description = "Challenge token from the connector.")
        String connectorChallenge,
        @Schema(description = "Base URL of the EFTPOS connector.")
        String connectorBaseUrl,
        @Schema(description = "Whether EFTPOS payments are enabled for the register.", example = "true")
        boolean paymentsEnabled
) {
}
