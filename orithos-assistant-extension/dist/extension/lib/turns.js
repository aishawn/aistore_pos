const TURN_ID_PATTERN = /^[A-Za-z0-9._:-]{8,128}$/;
const RESPONSE_LANGUAGES = new Set(["auto", "en", "zh"]);
const RESPONSE_LENGTHS = new Set(["concise", "standard", "detailed"]);

/** Creates the idempotency key for one logical question, not one HTTP attempt. */
export function newTurnId(cryptoImpl = globalThis.crypto) {
  const uuid = cryptoImpl?.randomUUID?.();
  if (uuid) return `turn-${uuid}`;
  const random = `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 14)}`;
  return `turn-${random}`;
}

/**
 * Returns a clean request that can safely be sent or retried, or null when a
 * stored value cannot reproduce the original request. Retries must keep the
 * same options as well as the same id: the server fingerprints both.
 */
export function sanitizeTurnRequest(raw) {
  if (!raw || typeof raw !== "object") return null;
  const question = typeof raw.question === "string" ? raw.question.trim() : "";
  if (!question || question.length > 4000) return null;
  if (typeof raw.clientTurnId !== "string" || !TURN_ID_PATTERN.test(raw.clientTurnId)) return null;
  if (raw.threadId !== null && raw.threadId !== undefined
    && (typeof raw.threadId !== "string" || !raw.threadId || raw.threadId.length > 128)) return null;
  const responseLanguage = RESPONSE_LANGUAGES.has(raw.responseLanguage) ? raw.responseLanguage : null;
  const responseLength = RESPONSE_LENGTHS.has(raw.responseLength) ? raw.responseLength : null;
  if (!responseLanguage || !responseLength) return null;
  return {
    question,
    threadId: raw.threadId || null,
    clientTurnId: raw.clientTurnId,
    responseLanguage,
    responseLength,
  };
}

/** A pending turn survives panel reloads only for the same signed-in account. */
export function sanitizePendingTurn(raw, session) {
  const request = sanitizeTurnRequest(raw);
  if (!request || !session?.store) return null;
  const userId = Number.isFinite(Number(raw.userId)) ? Number(raw.userId) : null;
  const sessionUserId = Number.isFinite(Number(session.user?.id)) ? Number(session.user.id) : null;
  if (userId !== null && sessionUserId !== null && userId !== sessionUserId) return null;
  return {
    ...request,
    userId: userId ?? sessionUserId,
    startedAt: Number.isFinite(Number(raw.startedAt)) ? Number(raw.startedAt) : Date.now(),
  };
}

/** Old saved error messages had only retryQuestion; they get a new id on retry. */
export function retryRequestForMessage(message, {
  newId = newTurnId,
  responseLanguage = "auto",
  responseLength = "standard",
} = {}) {
  const stored = sanitizeTurnRequest(message?.retryRequest);
  if (stored) return stored;
  if (typeof message?.retryQuestion !== "string" || !message.retryQuestion.trim()) return null;
  return sanitizeTurnRequest({
    question: message.retryQuestion,
    threadId: message.retryThreadId ?? null,
    clientTurnId: newId(),
    responseLanguage: message.retryResponseLanguage || responseLanguage,
    responseLength: message.retryResponseLength || responseLength,
  });
}
