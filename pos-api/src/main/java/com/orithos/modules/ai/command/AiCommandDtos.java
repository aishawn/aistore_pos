package com.orithos.modules.ai.command;

import jakarta.validation.constraints.NotBlank;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AiCommandDtos {
    private AiCommandDtos() {}

    public record ParseRequest(
            @Schema(description = "Natural-language command text.", example = "Set the price of Amstel to 24.99")
            @NotBlank String text,
            @Schema(description = "Optional conversation thread identifier.")
            String threadId,
            @Schema(description = "Optional UI surface where the command was entered.", example = "products")
            String surface) {}
    public record ConfirmRequest(
            @Schema(description = "Confirmation text entered by the user.")
            @NotBlank String confirmationText,
            @Schema(description = "Confirmation mode, such as TEXT or QUICK_REPLY.")
            String confirmationMode,
            @Schema(description = "Command version the confirmation applies to.")
            String expectedVersion) {}
    public record CommandItem(
            @Schema(description = "Item identifier.", example = "42")
            Long id,
            @Schema(description = "Item display name.")
            String name,
            @Schema(description = "Changed field name.", example = "price")
            String field,
            @Schema(description = "Value before the change.")
            Object before,
            @Schema(description = "Value after the change.")
            Object after,
            @Schema(description = "Reason for the change.")
            String reason,
            @Schema(description = "Item status.", example = "READY")
            String status) {}
    public record CommandResponse(
            @Schema(description = "Command identifier.", example = "3f2c1a4e-5b6d-4c7e-8f90-123456789abc")
            UUID commandId,
            @Schema(description = "Parsed command type.")
            AiCommandType type,
            @Schema(description = "Command status.")
            AiCommandStatus status,
            @Schema(description = "Parse confidence from 0 to 1.", example = "0.92")
            BigDecimal confidence,
            @Schema(description = "Whether the command needs explicit confirmation.", example = "true")
            boolean requiresConfirmation,
            @Schema(description = "Human-readable summary of the command.")
            String summary,
            @Schema(description = "Commands that will be applied.")
            List<CommandItem> items,
            @Schema(description = "Commands excluded from this batch.")
            List<CommandItem> excludedItems,
            @Schema(description = "Proposed changes keyed by field.")
            Map<String, Object> changes,
            @Schema(description = "Timestamp when the command expires.")
            Instant expiresAt,
            @Schema(description = "Command version used for optimistic confirmation.")
            String version,
            @Schema(description = "Write actions requested by the command.")
            List<String> writeRequests) {}
}
