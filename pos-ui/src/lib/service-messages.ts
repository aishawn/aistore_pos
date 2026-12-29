/**
 * User-facing message for transient failures caused by a deploy, container
 * restart or short outage. Shown instead of raw gateway/network text such as
 * "Shopfront crawler returned HTTP 502." or "Backend service is unavailable".
 */
export const SERVICE_UPDATING_MESSAGE =
  "Orithos is updating or temporarily unavailable. Please wait a moment and try again.";

const TECHNICAL_TRANSIENT_MESSAGE =
  /returned HTTP\s*\d{3}|return 5\d\d|\bHTTP\s*5\d\d\b|bad gateway|backend service is unavailable|service is (?:temporarily )?unavailable|failed to fetch|networkerror|load failed|gateway time-?out|upstream (?:connect|request)/i;

/** True for raw technical text that must never be shown to store staff. */
export function isTechnicalGatewayMessage(message: string | null | undefined): boolean {
  return typeof message === "string" && TECHNICAL_TRANSIENT_MESSAGE.test(message);
}

/**
 * Pick the message shown to the user for a failed HTTP response.
 * 502/504 and unlabelled 503 always mean "service updating / try again";
 * an explicit 503 explanation (e.g. missing configuration) is kept.
 */
export function resolveServiceFailureMessage(
  status: number,
  message: string | null | undefined,
  fallback: string,
): string {
  const text = typeof message === "string" ? message.trim() : "";
  if (status === 502 || status === 504) return SERVICE_UPDATING_MESSAGE;
  if (status === 503 && (!text || isTechnicalGatewayMessage(text))) return SERVICE_UPDATING_MESSAGE;
  if (text && isTechnicalGatewayMessage(text)) return SERVICE_UPDATING_MESSAGE;
  return text || fallback;
}
