import { normalizeStoreAddress, storeOrigin } from "./store.js";
import { newTurnId } from "./turns.js";

export const ASSISTANT_SURFACE = "browser_extension";
export const MAX_QUESTION_LENGTH = 4000;

const LOGIN_TIMEOUT_MS = 20_000;
const REFRESH_TIMEOUT_MS = 20_000;
export const ASSISTANT_TIMEOUT_MS = 120_000;
const RETRY_DELAY_MS = 1_200;
const AUTH_FAILURE_CODES = new Set([40100, 40101, 40102, 40103, 40323]);

function safeHeader(value, fallback, maxLength) {
  const cleaned = String(value ?? "").replace(/[^A-Za-z0-9._:-]/g, "_");
  return cleaned ? cleaned.slice(0, maxLength) : fallback;
}

function extensionVersion() {
  try {
    return safeHeader(globalThis.chrome?.runtime?.getManifest?.().version, "unknown", 32);
  } catch {
    return "unknown";
  }
}

function newRequestId() {
  const uuid = globalThis.crypto?.randomUUID?.();
  return uuid ? `req-${uuid}` : `req-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`;
}

export class OrithosApiError extends Error {
  constructor(message, { kind = "server", status = null, code = null, authReason = null, retryable = false } = {}) {
    super(message || "Orithos request failed");
    this.name = "OrithosApiError";
    this.kind = kind;
    this.status = status;
    this.code = code;
    this.authReason = authReason;
    this.retryable = retryable;
  }
}

function apiError(message, options) {
  return new OrithosApiError(message, options);
}

function abortedError() {
  return apiError("Request stopped", { kind: "aborted" });
}

function withDeadline(externalSignal, timeoutMs) {
  const controller = new AbortController();
  let timedOut = false;
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, timeoutMs);
  const onAbort = () => controller.abort();
  if (externalSignal) {
    if (externalSignal.aborted) controller.abort();
    else externalSignal.addEventListener("abort", onAbort, { once: true });
  }
  return {
    signal: controller.signal,
    isExternalAbort: () => Boolean(externalSignal?.aborted),
    isTimedOut: () => timedOut,
    cleanup() {
      clearTimeout(timer);
      externalSignal?.removeEventListener("abort", onAbort);
    },
  };
}

function classifyAuthFailure(context, payloadMessage) {
  if (context === "login") {
    return apiError(payloadMessage || "Invalid username or password", {
      kind: "auth",
      code: 40101,
      authReason: "invalid_credentials",
    });
  }
  return apiError("Your Orithos session has expired", {
    kind: "auth",
    code: 40100,
    authReason: "expired",
  });
}

async function requestEnvelope(url, {
  method = "GET",
  body,
  headers: extraHeaders,
  accessToken,
  signal,
  timeoutMs,
  fetchImpl = fetch,
  authContext = "session",
} = {}) {
  const deadline = withDeadline(signal, timeoutMs);
  const headers = { Accept: "application/json", ...(extraHeaders || {}) };
  const isFormData = typeof FormData !== "undefined" && body instanceof FormData;
  if (body !== undefined && !isFormData) headers["Content-Type"] = "application/json";
  if (accessToken) headers.Authorization = `Bearer ${accessToken}`;

  try {
    const response = await fetchImpl(url, {
      method,
      headers,
      body: body === undefined ? undefined : isFormData ? body : JSON.stringify(body),
      cache: "no-store",
      credentials: "omit",
      signal: deadline.signal,
    });

    const raw = await response.text();
    let envelope = null;
    try {
      envelope = raw ? JSON.parse(raw) : null;
    } catch {
      // A proxy or gateway returned a non-JSON error page.
    }

    const status = response.status;
    if (!envelope || typeof envelope !== "object") {
      if (status === 401) {
        throw classifyAuthFailure(authContext);
      }
      if (status === 403) {
        throw apiError("You do not have access to this Orithos resource", {
          kind: "forbidden",
          status,
        });
      }
      throw apiError("Orithos returned an unexpected response", {
        kind: "server",
        status,
        retryable: status >= 500,
      });
    }

    const code = Number.isFinite(Number(envelope.code)) ? Number(envelope.code) : null;
    if (code === 0 && response.ok) return envelope.data;

    if (code !== null && AUTH_FAILURE_CODES.has(code)) {
      const error = classifyAuthFailure(authContext, envelope.message);
      error.status = status;
      if (authContext !== "login") error.code = code;
      throw error;
    }
    if (status === 401) {
      const error = classifyAuthFailure(authContext, envelope.message);
      error.status = status;
      throw error;
    }
    if (code === 50301) {
      throw apiError("Orithos AI is not enabled for this store", {
        kind: "disabled",
        status,
        code,
      });
    }
    if (code === 40250) {
      throw apiError(String(envelope.message || "AI questions are not ready yet"), {
        kind: "ai_not_ready",
        status,
        code,
      });
    }
    if (code === 40251) {
      throw apiError(String(envelope.message || "This deeper AI feature is not available yet"), {
        kind: "ai_trial_ended",
        status,
        code,
      });
    }
    if (code === 40252) {
      throw apiError(String(envelope.message || "Deeper AI features are not ready yet"), {
        kind: "ai_not_ready",
        status,
        code,
      });
    }
    if (code === 40911) {
      throw apiError("Orithos is still answering this question", {
        kind: "ai_in_progress",
        status,
        code,
      });
    }
    if (code === 40910) {
      throw apiError("This question could not be resumed", {
        kind: "turn_conflict",
        status,
        code,
      });
    }
    if (status === 403 || code === 40300 || code === 40301 || code === 40302 || /permission|forbidden|not allowed/i.test(String(envelope.message || ""))) {
      throw apiError(String(envelope.message || "You do not have access to this Orithos assistant"), {
        kind: "forbidden",
        status,
        code,
      });
    }
    throw apiError(String(envelope.message || "Orithos could not complete the request"), {
      kind: "server",
      status,
      code,
      retryable: status === 408 || status === 425 || status === 429 || status >= 500
        || code === 50200 || code === 50309,
    });
  } catch (error) {
    if (error instanceof OrithosApiError) throw error;
    if (deadline.isExternalAbort() || signal?.aborted) throw abortedError();
    if (deadline.isTimedOut()) {
      throw apiError("The request timed out", { kind: "timeout" });
    }
    throw apiError("Orithos could not be reached", { kind: "network", retryable: true });
  } finally {
    deadline.cleanup();
  }
}

function normalizeUser(user, fallbackName = "") {
  if (!user || typeof user !== "object") {
    return { id: null, name: fallbackName, username: "", roleCode: "", workspaceMode: "" };
  }
  return {
    id: Number.isFinite(Number(user.id)) ? Number(user.id) : null,
    name: String(user.name || user.username || fallbackName || ""),
    username: String(user.username || ""),
    roleCode: String(user.roleCode || ""),
    workspaceMode: String(user.workspaceMode || ""),
  };
}

function buildSession(store, payload, previous = null) {
  if (!payload || typeof payload !== "object") {
    throw apiError("Orithos returned an invalid sign-in response", { kind: "server" });
  }
  const accessToken = typeof payload.accessToken === "string" ? payload.accessToken : "";
  const refreshToken = typeof payload.refreshToken === "string" ? payload.refreshToken : previous?.refreshToken || "";
  if (!accessToken || !refreshToken) {
    throw apiError("Orithos returned an incomplete sign-in response", { kind: "server" });
  }
  const expiresIn = Number(payload.expiresIn);
  const ttlSeconds = Number.isFinite(expiresIn) && expiresIn > 0 ? expiresIn : 2 * 60 * 60;
  return {
    store,
    accessToken,
    refreshToken,
    expiresAt: Date.now() + ttlSeconds * 1000,
    user: normalizeUser(payload.user, previous?.user?.name || ""),
  };
}

/**
 * Builds the browser-session object from the web onboarding handoff. The page
 * only sends token fields; the store slug is revalidated here and the origin is
 * always reconstructed from that slug (never from a page-supplied URL).
 */
export function sessionFromHandoff(payload) {
  if (!payload || typeof payload !== "object") {
    throw apiError("Onboarding returned an incomplete session", { kind: "server" });
  }
  const slug = normalizeStoreAddress(String(payload.store || ""));
  const session = buildSession(slug, payload);
  return session;
}

/**
 * Exchanges the website's current bearer session for an independent
 * extension session. Used when the web app is signed in (for example after
 * registration) but the side panel has no stored session or its own expired.
 * The extension never stores the website's cookie tokens: the response
 * carries a new token pair issued by the backend.
 */
export async function adoptWebSession({ store, accessToken }, {
  fetchImpl = fetch,
  signal,
  timeoutMs = LOGIN_TIMEOUT_MS,
} = {}) {
  const slug = normalizeStoreAddress(store);
  const token = String(accessToken || "");
  if (!token) {
    throw apiError("No Orithos web sign-in was found", { kind: "auth", authReason: "expired" });
  }
  const payload = await requestEnvelope(`${storeOrigin(slug)}/api/auth/token/adopt`, {
    method: "POST",
    accessToken: token,
    signal,
    timeoutMs,
    fetchImpl,
    authContext: "session",
  });
  return buildSession(slug, payload);
}

export async function login({ store, username, password }, {
  fetchImpl = fetch,
  signal,
  retryDelayMs = 800,
} = {}) {
  const slug = normalizeStoreAddress(store);
  const name = String(username || "").trim();
  if (!name) throw apiError("Enter your username", { kind: "invalid" });
  if (!password) throw apiError("Enter your password", { kind: "invalid" });
  let payload;
  for (let attempt = 0; ; attempt += 1) {
    try {
      payload = await requestEnvelope(`${storeOrigin(slug)}/api/auth/token`, {
        method: "POST",
        body: { username: name, password },
        signal,
        timeoutMs: LOGIN_TIMEOUT_MS,
        fetchImpl,
        authContext: "login",
      });
      break;
    } catch (error) {
      if (attempt >= 1 || !(error instanceof OrithosApiError) || !(error.retryable || error.kind === "network")) {
        throw error;
      }
      await abortableDelay(retryDelayMs, signal);
    }
  }
  return buildSession(slug, payload);
}

export async function refreshSession(session, { fetchImpl = fetch, signal } = {}) {
  const slug = normalizeStoreAddress(session?.store || "");
  if (!session?.refreshToken) {
    throw apiError("Your Orithos session has expired", {
      kind: "auth",
      authReason: "expired",
    });
  }
  try {
    const payload = await requestEnvelope(`${storeOrigin(slug)}/api/auth/token/refresh`, {
      method: "POST",
      body: { refreshToken: session.refreshToken },
      signal,
      timeoutMs: REFRESH_TIMEOUT_MS,
      fetchImpl,
      authContext: "session",
    });
    return buildSession(slug, payload, session);
  } catch (error) {
    if (error instanceof OrithosApiError && error.kind === "auth") {
      error.authReason = "expired";
    }
    throw error;
  }
}

export async function authorizedGet(session, path, {
  fetchImpl = fetch,
  signal,
  timeoutMs = 20_000,
} = {}) {
  const slug = normalizeStoreAddress(session?.store || "");
  if (typeof path !== "string" || !path.startsWith("/") || path.startsWith("//")) {
    throw apiError("Invalid Orithos API path", { kind: "invalid" });
  }
  return requestEnvelope(`${storeOrigin(slug)}${path}`, {
    method: "GET",
    accessToken: session?.accessToken,
    signal,
    timeoutMs,
    fetchImpl,
    authContext: "session",
  });
}

export function sessionNeedsRefresh(session, skewMs = 30_000) {
  return !session?.accessToken || !Number.isFinite(session?.expiresAt)
    || session.expiresAt <= Date.now() + skewMs;
}

function abortableDelay(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(abortedError());
      return;
    }
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(timer);
      reject(abortedError());
    };
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

function isRetryable(error) {
  return error instanceof OrithosApiError && (error.retryable || error.kind === "network");
}

/**
 * Calls the same Orithos assistant endpoint used by the in-POS assistant.
 * `surface` is a UI hint only; tenancy and permissions always come from the token.
 */
export async function askAssistant(session, {
  question,
  threadId = null,
  clientTurnId = null,
  responseLanguage = "auto",
  responseLength = "standard",
}, {
  fetchImpl = fetch,
  signal,
  timeoutMs = ASSISTANT_TIMEOUT_MS,
  retryDelayMs = RETRY_DELAY_MS,
  extensionVersion: reportedVersion = extensionVersion(),
  readiness = "unknown",
  requestIdFactory = newRequestId,
} = {}) {
  const text = String(question || "").trim();
  if (!text) throw apiError("Type a question first", { kind: "invalid" });
  if (text.length > MAX_QUESTION_LENGTH) {
    throw apiError(`Questions can be up to ${MAX_QUESTION_LENGTH.toLocaleString("en-AU")} characters`, { kind: "invalid" });
  }
  const slug = normalizeStoreAddress(session?.store || "");
  const body = {
    question: text,
    surface: ASSISTANT_SURFACE,
    responseLanguage: ["auto", "en", "zh"].includes(responseLanguage) ? responseLanguage : "auto",
    responseLength: ["concise", "standard", "detailed"].includes(responseLength) ? responseLength : "standard",
    clientTurnId: typeof clientTurnId === "string" && clientTurnId ? clientTurnId : newTurnId(),
  };
  if (threadId) body.threadId = String(threadId);

  let attempt = 0;
  for (;;) {
    try {
      const payload = await requestEnvelope(`${storeOrigin(slug)}/api/ai/assistant`, {
        method: "POST",
        body,
        headers: {
          "X-Request-Id": safeHeader(requestIdFactory(), "req-unknown", 64),
          "X-Orithos-Extension-Version": safeHeader(reportedVersion, "unknown", 32),
          "X-Orithos-Readiness": safeHeader(readiness, "unknown", 32),
        },
        accessToken: session.accessToken,
        signal,
        timeoutMs,
        fetchImpl,
        authContext: "session",
      });
      if (!payload || typeof payload !== "object" || typeof payload.answer !== "string") {
        throw apiError("Orithos returned an incomplete answer", { kind: "server" });
      }
      return payload;
    } catch (error) {
      attempt += 1;
      if (attempt >= 2 || !isRetryable(error) || signal?.aborted) throw error;
      await abortableDelay(retryDelayMs, signal);
    }
  }
}

const COMMAND_ID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const COMMAND_TIMEOUT_MS = 60_000;
const COMMAND_CONFIRM_TIMEOUT_MS = 90_000;

function commandIdOrThrow(commandId) {
  const id = typeof commandId === "string" ? commandId.trim() : "";
  if (!COMMAND_ID_RE.test(id)) {
    throw apiError("Orithos returned an invalid command reference", { kind: "invalid" });
  }
  return id;
}

async function commandEnvelope(session, path, body, {
  fetchImpl = fetch,
  signal,
  timeoutMs = COMMAND_TIMEOUT_MS,
} = {}) {
  const slug = normalizeStoreAddress(session?.store || "");
  const payload = await requestEnvelope(`${storeOrigin(slug)}${path}`, {
    method: "POST",
    body,
    accessToken: session?.accessToken,
    signal,
    timeoutMs,
    fetchImpl,
    authContext: "session",
  });
  if (!payload || typeof payload !== "object" || typeof payload.commandId !== "string"
    || !COMMAND_ID_RE.test(payload.commandId)) {
    throw apiError("Orithos returned an incomplete command preview", { kind: "server" });
  }
  return payload;
}

/**
 * Parses a natural-language write command into a server-held preview. This
 * never executes a write; it is the same /api/ai/commands/parse endpoint the
 * web POS assistant uses.
 */
export async function parseCommand(session, {
  text,
  threadId = null,
  surface = ASSISTANT_SURFACE,
}, {
  fetchImpl = fetch,
  signal,
  timeoutMs = COMMAND_TIMEOUT_MS,
} = {}) {
  const value = String(text || "").trim();
  if (!value) throw apiError("Type a command first", { kind: "invalid" });
  if (value.length > MAX_QUESTION_LENGTH) {
    throw apiError(`Commands can be up to ${MAX_QUESTION_LENGTH.toLocaleString("en-AU")} characters`, { kind: "invalid" });
  }
  const body = {
    text: value,
    surface: /^[a-z_]{1,32}$/.test(String(surface || "")) ? String(surface) : ASSISTANT_SURFACE,
  };
  if (threadId) body.threadId = String(threadId);
  return commandEnvelope(session, "/api/ai/commands/parse", body, { fetchImpl, signal, timeoutMs });
}

/** Confirms a preview with the web contract (confirmation text + command version). */
export async function confirmCommand(session, {
  commandId,
  confirmationText,
  confirmationMode = "TEXT",
  expectedVersion = null,
}, {
  fetchImpl = fetch,
  signal,
  timeoutMs = COMMAND_CONFIRM_TIMEOUT_MS,
} = {}) {
  const id = commandIdOrThrow(commandId);
  const confirmation = String(confirmationText || "").trim();
  if (!confirmation) throw apiError("Confirm the change first", { kind: "invalid" });
  const body = {
    confirmationText: confirmation.slice(0, 200),
    confirmationMode: confirmationMode === "VOICE" ? "VOICE" : "TEXT",
  };
  if (expectedVersion) body.expectedVersion = String(expectedVersion);
  return commandEnvelope(session, `/api/ai/commands/${encodeURIComponent(id)}/confirm`, body, {
    fetchImpl, signal, timeoutMs,
  });
}

/** Cancels an unconfirmed preview; never touches the POS ledger. */
export async function cancelCommand(session, commandId, {
  fetchImpl = fetch,
  signal,
  timeoutMs = COMMAND_TIMEOUT_MS,
} = {}) {
  const id = commandIdOrThrow(commandId);
  return commandEnvelope(session, `/api/ai/commands/${encodeURIComponent(id)}/cancel`, {}, {
    fetchImpl, signal, timeoutMs,
  });
}

/** Revokes the current access token and refresh session on this device. */
export async function logoutSession(session, {
  fetchImpl = fetch,
  timeoutMs = 5_000,
} = {}) {
  if (!session?.store || !session.accessToken) return;
  const slug = normalizeStoreAddress(session.store);
  await requestEnvelope(`${storeOrigin(slug)}/api/auth/logout`, {
    method: "POST",
    accessToken: session.accessToken,
    timeoutMs,
    fetchImpl,
    authContext: "session",
  });
}

/** Reads the store's AI capability flags (same endpoint as the in-POS assistant). */
export async function fetchAiClientConfig(session, {
  fetchImpl = fetch,
  signal,
  timeoutMs = 10_000,
} = {}) {
  const payload = await authorizedGet(session, "/api/ai/config/client", { fetchImpl, signal, timeoutMs });
  return {
    transcriptionAvailable: payload?.transcriptionAvailable === true,
  };
}

/**
 * Uploads a short voice recording to the same cloud transcription endpoint
 * used by the in-POS assistant. The caller owns session refresh/retry.
 */
export async function transcribeAudio(session, {
  blob,
  filename = "voice.webm",
  lang = "auto",
  } = {}, {
  fetchImpl = fetch,
  signal,
  timeoutMs = 60_000,
} = {}) {
  if (!blob || typeof blob.size !== "number" || blob.size === 0) {
    throw apiError("No audio was recorded", { kind: "invalid" });
  }
  const slug = normalizeStoreAddress(session?.store || "");
  const form = new FormData();
  form.append("file", blob, filename);
  if (lang) form.append("lang", lang);
  const payload = await requestEnvelope(`${storeOrigin(slug)}/api/ai/transcribe`, {
    method: "POST",
    body: form,
    accessToken: session.accessToken,
    signal,
    timeoutMs,
    fetchImpl,
    authContext: "session",
  });
  if (!payload || typeof payload.text !== "string") {
    throw apiError("Orithos returned an incomplete voice transcript", { kind: "server" });
  }
  return { text: payload.text.trim(), lang: typeof payload.lang === "string" ? payload.lang : lang };
}

export function isSessionExpiredError(error) {
  return error instanceof OrithosApiError && error.kind === "auth" && error.authReason === "expired";
}
