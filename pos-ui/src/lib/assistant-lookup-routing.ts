import type { AssistantResponse } from "@/lib/api";

type CustomerLookupResult = Pick<AssistantResponse, "intent" | "fastPathId" | "source">;

/**
 * Only the backend's deterministic lookup grammar may open a customer search.
 *
 * A semantic classifier can label an unrelated analytics question
 * `search_customer`; acting on that turns the whole sentence into a search query
 * and hides the real answer behind "Showing customers for …". The backend now
 * rejects that route before it reaches the browser. This check is the fail-closed
 * client boundary for an older or unexpectedly routed response: without the
 * deterministic provenance, keep the sentence in chat and show the answer.
 */
export function isVerifiedCustomerLookup(result: CustomerLookupResult): boolean {
  return result.intent === "search_customer"
    && result.fastPathId === "search_customer"
    && result.source === "deterministic";
}
