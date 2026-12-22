package com.orithos.modules.ai.forecast;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

/**
 * Evidence-grounded explanation of a store-sales forecast point or horizon.
 *
 * <p>The numerical {@code evidence} list is always produced by the Java
 * forecast service, never by a language model. When an LLM narrative is
 * available it may only reference these evidence ids in plain, digit-free
 * prose. Otherwise the response falls back to verified evidence only.</p>
 */
public final class StoreSalesForecastExplanationDtos {
    private StoreSalesForecastExplanationDtos() { }

    public record Response(
            @Schema(description = "LLM_GENERATED when the narrative passed grounding checks; otherwise RULE_BASED or EVIDENCE_ONLY.")
            String source,
            @Schema(description = "HORIZON for the selected overall outlook, or DAY for one clicked forecast date.")
            String scope,
            @Schema(description = "Selected forecast date for DAY scope; null for HORIZON.")
            LocalDate forecastDate,
            @Schema(description = "Forecast model identifier; never authored by the LLM.")
            String model,
            @Schema(description = "Forecast model revision.")
            String modelVersion,
            @Schema(description = "Forecast horizon in days.")
            int horizonDays,
            @Schema(description = "Last completed store business day used by the forecast.")
            LocalDate completeThrough,
            @Schema(description = "Whether this response reused an identical recent LLM explanation from the short-lived process cache.")
            boolean cached,
            @Schema(description = "Grounded narrative; null when only evidence and a fallback notice are available.")
            Explanation explanation,
            @Schema(description = "Authoritative server-built facts that ground every narrative.")
            List<Evidence> evidence,
            @Schema(description = "Fixed boundary text explaining the scope of the explanation.")
            String disclaimer
    ) { }

    public record Explanation(
            @Schema(description = "Short plain-text headline.")
            String headline,
            @Schema(description = "Two-sentence plain-language synthesis of the supplied evidence.")
            String summary,
            @Schema(description = "Two to four reasons, each linked to one or more verified evidence ids.")
            List<Driver> drivers
    ) { }

    public record Driver(
            @Schema(description = "Short factor label.")
            String title,
            @Schema(description = "What the model gives weight to, without causal overclaiming.")
            String detail,
            @Schema(description = "Ids of the server facts supporting this statement.")
            List<String> evidenceIds
    ) { }

    public record Evidence(
            @Schema(description = "Stable id inside this response, for example e1.")
            String id,
            @Schema(description = "Short evidence label.")
            String label,
            @Schema(description = "Authoritative quantitative or categorical fact for display.")
            String value,
            @Schema(description = "Scope, period and interpretation boundary for the fact.")
            String context
    ) { }
}
