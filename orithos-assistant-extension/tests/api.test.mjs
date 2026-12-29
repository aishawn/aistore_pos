import test from "node:test";
import assert from "node:assert/strict";

import {
  ASSISTANT_SURFACE,
  OrithosApiError,
  askAssistant,
  fetchAiClientConfig,
  isSessionExpiredError,
  login,
  logoutSession,
  refreshSession,
  sessionNeedsRefresh,
  transcribeAudio,
} from "../extension/lib/api.js";

function jsonResponse(body, { status = 200 } = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

function loginEnvelope(overrides = {}) {
  return {
    code: 0,
    message: "ok",
    data: {
      accessToken: "access-1",
      refreshToken: "refresh-1",
      expiresIn: 86_400,
      user: {
        id: 7,
        name: "Sam Owner",
        username: "sam",
        roleCode: "ADMIN",
        workspaceMode: "AI_ONLY",
        permissions: ["ai.assistant"],
        email: "sam@example.com",
      },
      ...overrides,
    },
  };
}

test("login posts only to the tenant token endpoint and returns a minimal session", async () => {
  const calls = [];
  const now = Date.now();
  const session = await login(
    { store: "SKR", username: " sam ", password: "secret" },
    {
      fetchImpl: async (url, init) => {
        calls.push({ url, init });
        return jsonResponse(loginEnvelope());
      },
    },
  );
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, "https://skr.orithos.com.au/api/auth/token");
  assert.equal(calls[0].init.method, "POST");
  assert.equal(calls[0].init.headers.Authorization, undefined);
  assert.deepEqual(JSON.parse(calls[0].init.body), { username: "sam", password: "secret" });
  assert.equal(calls[0].init.credentials, "omit");

  assert.equal(session.store, "skr");
  assert.equal(session.accessToken, "access-1");
  assert.equal(session.refreshToken, "refresh-1");
  assert.ok(session.expiresAt >= now + 86_400_000);
  assert.deepEqual(session.user, {
    id: 7,
    name: "Sam Owner",
    username: "sam",
    roleCode: "ADMIN",
    workspaceMode: "AI_ONLY",
  });
  assert.equal(JSON.stringify(session).includes("secret"), false);
  assert.equal(JSON.stringify(session).includes("permissions"), false);
});

test("login validates required local fields before making a request", async () => {
  let called = false;
  const fetchImpl = async () => { called = true; return jsonResponse(loginEnvelope()); };
  await assert.rejects(() => login({ store: "skr", username: "", password: "x" }, { fetchImpl }),
    (error) => error instanceof OrithosApiError && error.kind === "invalid");
  await assert.rejects(() => login({ store: "skr", username: "x", password: "" }, { fetchImpl }),
    (error) => error instanceof OrithosApiError && error.kind === "invalid");
  assert.equal(called, false);
});

test("maps invalid credentials to a recoverable auth error", async () => {
  await assert.rejects(
    () => login({ store: "skr", username: "sam", password: "bad" }, {
      fetchImpl: async () => jsonResponse({ code: 40101, message: "Invalid username or password", data: null }),
    }),
    (error) => error instanceof OrithosApiError
      && error.kind === "auth"
      && error.authReason === "invalid_credentials"
      && error.code === 40101
      && error.message === "Invalid username or password",
  );
});

test("classifies network, gateway and incomplete sign-in failures", async () => {
  await assert.rejects(
    () => login({ store: "skr", username: "sam", password: "x" }, {
      retryDelayMs: 0,
      fetchImpl: async () => { throw new TypeError("fetch failed"); },
    }),
    (error) => error instanceof OrithosApiError && error.kind === "network" && error.retryable === true,
  );
  await assert.rejects(
    () => login({ store: "skr", username: "sam", password: "x" }, {
      retryDelayMs: 0,
      fetchImpl: async () => jsonResponse({ code: 50200, message: "Backend unavailable", data: null }, { status: 502 }),
    }),
    (error) => error instanceof OrithosApiError && error.kind === "server" && error.retryable === true,
  );
  await assert.rejects(
    () => login({ store: "skr", username: "sam", password: "x" }, {
      fetchImpl: async () => jsonResponse(loginEnvelope({ accessToken: "" })),
    }),
    (error) => error instanceof OrithosApiError && error.kind === "server",
  );
});

const baseSession = {
  store: "skr",
  accessToken: "access-1",
  refreshToken: "refresh-1",
  expiresAt: Date.now() + 3_600_000,
  user: { id: 7, name: "Sam Owner", username: "sam", roleCode: "ADMIN", workspaceMode: "AI_ONLY" },
};

test("askAssistant sends the same scoped request shape as the POS assistant", async () => {
  const calls = [];
  const data = await askAssistant(baseSession, {
    question: "  What were today's sales?  ",
    threadId: null,
    clientTurnId: "turn-test-0001",
    responseLanguage: "zh",
    responseLength: "concise",
  }, {
    readiness: "deep",
    requestIdFactory: () => "req-test-0001",
    extensionVersion: "0.5.4",
    fetchImpl: async (url, init) => {
      calls.push({ url, init });
      return jsonResponse({ code: 0, message: "ok", data: { answer: "今天的销售额是…", threadId: "77" } });
    },
  });
  assert.equal(data.answer, "今天的销售额是…");
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, "https://skr.orithos.com.au/api/ai/assistant");
  assert.equal(calls[0].init.headers.Authorization, "Bearer access-1");
  assert.equal(calls[0].init.headers["X-Request-Id"], "req-test-0001");
  assert.equal(calls[0].init.headers["X-Orithos-Extension-Version"], "0.5.4");
  assert.equal(calls[0].init.headers["X-Orithos-Readiness"], "deep");
  const body = JSON.parse(calls[0].init.body);
  assert.deepEqual(body, {
    question: "What were today's sales?",
    surface: ASSISTANT_SURFACE,
    clientTurnId: "turn-test-0001",
    responseLanguage: "zh",
    responseLength: "concise",
  });
  assert.equal("threadId" in body, false);
});

test("askAssistant forwards a thread id for follow-ups and never trusts an unknown length", async () => {
  let body;
  await askAssistant(baseSession, {
    question: "And last week?",
    threadId: "77",
    responseLanguage: "fr",
    responseLength: "huge",
  }, {
    fetchImpl: async (url, init) => {
      body = JSON.parse(init.body);
      return jsonResponse({ code: 0, data: { answer: "ok", threadId: "77" } });
    },
  });
  assert.equal(body.threadId, "77");
  assert.equal(body.responseLanguage, "auto");
  assert.equal(body.responseLength, "standard");
});

test("askAssistant validates question length locally", async () => {
  let called = false;
  const fetchImpl = async () => { called = true; return jsonResponse({ code: 0, data: { answer: "ok" } }); };
  await assert.rejects(() => askAssistant(baseSession, { question: "   " }, { fetchImpl }),
    (error) => error instanceof OrithosApiError && error.kind === "invalid");
  await assert.rejects(() => askAssistant(baseSession, { question: "x".repeat(4001) }, { fetchImpl }),
    (error) => error instanceof OrithosApiError && error.kind === "invalid");
  assert.equal(called, false);
});

test("askAssistant retries a transient transport failure once", async () => {
  let calls = 0;
  const data = await askAssistant(baseSession, { question: "Today's sales?" }, {
    retryDelayMs: 0,
    fetchImpl: async () => {
      calls += 1;
      if (calls === 1) throw new TypeError("fetch failed");
      return jsonResponse({ code: 0, data: { answer: "Recovered" } });
    },
  });
  assert.equal(calls, 2);
  assert.equal(data.answer, "Recovered");
});

test("askAssistant does not retry a disabled AI configuration", async () => {
  let calls = 0;
  await assert.rejects(() => askAssistant(baseSession, { question: "Today's sales?" }, {
    retryDelayMs: 0,
    fetchImpl: async () => {
      calls += 1;
      return jsonResponse({ code: 50301, message: "AI assistant is disabled", data: null });
    },
  }), (error) => error instanceof OrithosApiError && error.kind === "disabled");
  assert.equal(calls, 1);
});

test("a transport retry keeps the client turn id and gets a fresh request id", async () => {
  const bodies = [];
  const headers = [];
  let ids = 0;
  const data = await askAssistant(baseSession, {
    question: "Today's sales?",
    clientTurnId: "turn-test-0002",
  }, {
    retryDelayMs: 0,
    requestIdFactory: () => `req-test-${++ids}`,
    extensionVersion: "0.5.4",
    fetchImpl: async (url, init) => {
      bodies.push(JSON.parse(init.body));
      headers.push(init.headers);
      if (bodies.length === 1) throw new TypeError("fetch failed");
      return jsonResponse({ code: 0, data: { answer: "Recovered", threadId: "12" } });
    },
  });
  assert.equal(data.answer, "Recovered");
  assert.deepEqual(bodies.map((body) => body.clientTurnId), ["turn-test-0002", "turn-test-0002"]);
  assert.deepEqual(headers.map((h) => h["X-Request-Id"]), ["req-test-1", "req-test-2"]);
});

test("idempotency conflicts and unfinished turns are not retried", async () => {
  for (const [code, kind] of [[40911, "ai_in_progress"], [40910, "turn_conflict"]]) {
    let calls = 0;
    await assert.rejects(() => askAssistant(baseSession, { question: "Today's sales?" }, {
      retryDelayMs: 0,
      fetchImpl: async () => {
        calls += 1;
        return jsonResponse({ code, message: "rejected", data: null });
      },
    }), (error) => error instanceof OrithosApiError && error.kind === kind && error.retryable === false);
    assert.equal(calls, 1);
  }
});

test("logout revokes the bearer session without sending a refresh token", async () => {
  const calls = [];
  await logoutSession(baseSession, {
    fetchImpl: async (url, init) => {
      calls.push({ url, init });
      return jsonResponse({ code: 0, message: "ok", data: null });
    },
  });
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, "https://skr.orithos.com.au/api/auth/logout");
  assert.equal(calls[0].init.method, "POST");
  assert.equal(calls[0].init.headers.Authorization, "Bearer access-1");
  assert.equal(calls[0].init.body, undefined);
});

test("an expired access token is distinguishable from bad credentials", async () => {
  await assert.rejects(
    () => askAssistant(baseSession, { question: "Today's sales?" }, {
      retryDelayMs: 0,
      fetchImpl: async () => jsonResponse({ code: 40100, message: "Unauthorized", data: null }, { status: 401 }),
    }),
    (error) => error instanceof OrithosApiError && error.kind === "auth" && error.authReason === "expired"
      && isSessionExpiredError(error) && error.code === 40100,
  );
});

test("refreshSession uses the refresh token and preserves the authenticated user", async () => {
  const calls = [];
  const next = await refreshSession({ ...baseSession, expiresAt: Date.now() - 10 }, {
    fetchImpl: async (url, init) => {
      calls.push({ url, init });
      return jsonResponse(loginEnvelope({ accessToken: "access-2", refreshToken: "refresh-2", expiresIn: 3600 }));
    },
  });
  assert.equal(calls[0].url, "https://skr.orithos.com.au/api/auth/token/refresh");
  assert.deepEqual(JSON.parse(calls[0].init.body), { refreshToken: "refresh-1" });
  assert.equal(next.accessToken, "access-2");
  assert.equal(next.refreshToken, "refresh-2");
  assert.equal(next.user.name, "Sam Owner");
  assert.ok(next.expiresAt > Date.now());
});

test("refreshSession without a refresh token ends the session", async () => {
  await assert.rejects(
    () => refreshSession({ ...baseSession, refreshToken: "" }),
    (error) => error instanceof OrithosApiError && error.kind === "auth" && isSessionExpiredError(error),
  );
});

test("sessionNeedsRefresh refreshes inside the safety window", () => {
  assert.equal(sessionNeedsRefresh({ ...baseSession, expiresAt: Date.now() + 10_000 }), true);
  assert.equal(sessionNeedsRefresh({ ...baseSession, expiresAt: Date.now() + 60_000 }), false);
  assert.equal(sessionNeedsRefresh({}), true);
});

test("assistant requests time out cleanly", async () => {
  await assert.rejects(
    () => askAssistant(baseSession, { question: "Today's sales?" }, {
      timeoutMs: 20,
      retryDelayMs: 0,
      fetchImpl: (url, init) => new Promise((resolve, reject) => {
        init.signal.addEventListener("abort", () => {
          const error = new Error("aborted");
          error.name = "AbortError";
          reject(error);
        });
      }),
    }),
    (error) => error instanceof OrithosApiError && error.kind === "timeout",
  );
});

test("a caller abort is reported as aborted, not as a server failure", async () => {
  const controller = new AbortController();
  const pending = askAssistant(baseSession, { question: "Today's sales?" }, {
    signal: controller.signal,
    retryDelayMs: 0,
    fetchImpl: (url, init) => new Promise((resolve, reject) => {
      init.signal.addEventListener("abort", () => {
        const error = new Error("aborted");
        error.name = "AbortError";
        reject(error);
      });
    }),
  });
  controller.abort();
  await assert.rejects(pending, (error) => error instanceof OrithosApiError && error.kind === "aborted");
});

test("voice capability lookup uses the same scoped client config endpoint", async () => {
  let call;
  const config = await fetchAiClientConfig(baseSession, {
    fetchImpl: async (url, init) => {
      call = { url, init };
      return jsonResponse({ code: 0, data: { transcriptionAvailable: true, enabled: true } });
    },
  });
  assert.equal(call.url, "https://skr.orithos.com.au/api/ai/config/client");
  assert.equal(call.init.method, "GET");
  assert.equal(call.init.headers.Authorization, "Bearer access-1");
  assert.deepEqual(config, { transcriptionAvailable: true });
});

test("voice upload posts multipart audio to the existing transcription endpoint", async () => {
  let call;
  const blob = new Blob(["voice-bytes"], { type: "audio/webm" });
  const result = await transcribeAudio(baseSession, {
    blob,
    filename: "voice.webm",
    lang: "auto",
  }, {
    fetchImpl: async (url, init) => {
      call = { url, init };
      return jsonResponse({ code: 0, data: { text: "  What should I reorder?  ", lang: "en" } });
    },
  });
  assert.equal(call.url, "https://skr.orithos.com.au/api/ai/transcribe");
  assert.equal(call.init.method, "POST");
  assert.equal(call.init.headers.Authorization, "Bearer access-1");
  assert.equal(call.init.headers["Content-Type"], undefined);
  assert.ok(call.init.body instanceof FormData);
  assert.equal(call.init.body.get("lang"), "auto");
  assert.equal(call.init.body.get("file").name, "voice.webm");
  assert.equal(call.init.body.get("file").type, "audio/webm");
  assert.equal(result.text, "What should I reorder?");
});

test("voice upload validates locally and maps disabled transcription cleanly", async () => {
  let called = false;
  const fetchImpl = async () => {
    called = true;
    return jsonResponse({ code: 50301, message: "AI transcription is disabled", data: null });
  };
  await assert.rejects(() => transcribeAudio(baseSession, { blob: new Blob([]) }, { fetchImpl }),
    (error) => error instanceof OrithosApiError && error.kind === "invalid");
  assert.equal(called, false);
  await assert.rejects(() => transcribeAudio(baseSession, { blob: new Blob(["x"]) }, { fetchImpl }),
    (error) => error instanceof OrithosApiError && error.kind === "disabled");
});
