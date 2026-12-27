import type { AssistantAnswerPart, AssistantCard, AssistantReportTable, QueryAgentEvidence } from "@/lib/api";
import { assistantProvenanceFields, requestedSalesDateRange } from "@/lib/assistant-provenance";

/**
 * One compound-answer clause shaped like a standalone assistant message.
 *
 * The backend deliberately keeps the top-level compound response free of a
 * single table/card (they would belong to only one clause). Flatten each clause
 * here so the existing chat renderers can show the sales summary, ranking and
 * replenishment advice as separate structured blocks.
 */
export interface AssistantAnswerPartView {
  compoundPartIndex: number;
  question: string;
  answer: string;
  intent: string;
  intentSummary: string | null;
  slots: Record<string, string>;
  cards: AssistantCard[];
  table: AssistantReportTable | null;
  reportId: number | null;
  fastPathId: string | null;
  source: string | null;
  llmFallback: boolean;
  retryQuestion: string | null;
  dataAsOf: string | null;
  dataSource: string | null;
  storeScope: string | null;
  reportPeriodFrom: string | null;
  reportPeriodTo: string | null;
  reportPeriodRange: string | null;
  reportTimeZone: string | null;
  reportDataStatus: string | null;
  requestedDateRange: string | null;
  evidence: QueryAgentEvidence | null;
}

export function expandAssistantAnswerParts(
  parts: AssistantAnswerPart[] | null | undefined,
): AssistantAnswerPartView[] {
  if (!parts?.length) return [];
  return parts.map((part, position) => {
    const cards = part.cards ?? [];
    const retryable = part.failed === true
      || cards.some((card) => card.status === "unavailable" && card.retryable !== false);
    return {
      compoundPartIndex: part.index > 0 ? part.index : position + 1,
      question: part.question ?? "",
      answer: part.answer ?? "",
      intent: part.intent || "unavailable",
      intentSummary: part.intentSummary ?? null,
      slots: part.slots ?? {},
      cards,
      table: part.table ?? null,
      reportId: part.reportId ?? null,
      fastPathId: part.fastPathId ?? null,
      llmFallback: part.llmFallback === true,
      retryQuestion: retryable ? part.question ?? null : null,
      ...assistantProvenanceFields(part),
      requestedDateRange: requestedSalesDateRange(part.intent, part.slots),
      evidence: part.evidence ?? null,
    };
  });
}

/** Minimal shape of a message already expanded for display in the chat list. */
export interface RenderedCompoundClause {
  assistantMessageId?: number | null;
  compoundPartIndex?: number | null;
}

/**
 * Count clauses that actually entered the rendered list, grouped by their
 * persisted assistant message id. A persisted id without a rendered clause is
 * the key distinction from generation-side metrics: it means the answer was
 * computed but never reached this client's chat list.
 */
export function countRenderedCompoundParts(
  messages: readonly RenderedCompoundClause[],
): Map<number, number> {
  const renderedByMessage = new Map<number, number>();
  for (const message of messages) {
    if (message.assistantMessageId == null || message.compoundPartIndex == null) continue;
    renderedByMessage.set(
      message.assistantMessageId,
      (renderedByMessage.get(message.assistantMessageId) ?? 0) + 1,
    );
  }
  return renderedByMessage;
}
