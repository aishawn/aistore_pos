package com.orithos.modules.ai.chat;

import java.time.LocalDateTime;

/**
 * Aggregate-only delivery health for compound assistant answers. No user
 * content, question text, or identifiers are exposed here.
 *
 * <p>Percentages are 0-100 and rounded to two decimals. "Rendered" is reported
 * by the client only after a reply has entered the message list, so a clause
 * that was answered on the server but lost before display pulls the render rate
 * down without changing the answer rate.</p>
 */
public record AiCompoundMetricsResponse(
        int hours,
        LocalDateTime since,
        LocalDateTime generatedAt,
        long assistantTurns,
        long compoundTurns,
        long decomposedParts,
        long answeredParts,
        long renderedParts,
        double compoundTurnSharePercent,
        double partAnswerRatePercent,
        double partRenderRatePercent
) {
}
