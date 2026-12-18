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

    public record ParseRequest(@NotBlank String text, String threadId, String surface) {}
    public record ConfirmRequest(@NotBlank String confirmationText, String confirmationMode,
                                 String expectedVersion) {}
    public record CommandItem(Long id, String name, String field, Object before, Object after,
                              String reason, String status) {}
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
