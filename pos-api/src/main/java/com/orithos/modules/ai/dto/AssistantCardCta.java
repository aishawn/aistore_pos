package com.orithos.modules.ai.dto;

/** Optional structured navigation action; legacy label/route fields remain for older clients. */
public record AssistantCardCta(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Call-to-action label.")
        String label,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Route opened by the call-to-action.")
        String route) {}
