import assert from "node:assert/strict";
import test from "node:test";
import { NextRequest } from "next/server";
import { ACCESS_COOKIE, REFRESH_COOKIE, bearerAuthorization } from "./server-auth.ts";
import { POST as postWorkContext } from "../../app/api/auth/work-context/route.ts";
import { POST as postChangePassword } from "../../app/api/auth/change-password/route.ts";
import { POST as postLogout } from "../../app/api/auth/logout/route.ts";

const originalFetch = globalThis.fetch;

type CapturedCall = { url: string; authorization: string | null; body: string | null; tenant: string | null };

function mockBackend(payload: unknown = {
  code: 0,
  message: "ok",
  data: { accessToken: "next-access", refreshToken: "next-refresh", expiresIn: 3600 },
}) {
  const calls: CapturedCall[] = [];
  globalThis.fetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const headers = new Headers(init?.headers);
    calls.push({
      url: String(input),
      authorization: headers.get("authorization"),
      body: typeof init?.body === "string" ? init.body : null,
      tenant: headers.get("x-orithos-tenant-slug"),
    });
    return new Response(JSON.stringify(payload), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  }) as typeof fetch;
  return calls;
}

function bearerRequest(path: string, body: unknown, extraHeaders: Record<string, string> = {}) {
  return new NextRequest(`https://sca.orithos.com.au${path}`, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      authorization: "Bearer mobile-access-token",
      host: "sca.orithos.com.au",
      // A mini app calls from its own WebView origin, not the store origin.
      origin: "https://mini-app.example",
      ...extraHeaders,
    },
    body: JSON.stringify(body),
  });
}

test.afterEach(() => {
  globalThis.fetch = originalFetch;
});

test("bearerAuthorization only accepts a well-formed Bearer header", () => {
  const withBearer = new NextRequest("https://sca.orithos.com.au/api/auth/me", {
    headers: { authorization: "bearer abc.def" },
  });
  assert.equal(bearerAuthorization(withBearer), "Bearer abc.def");
  const without = new NextRequest("https://sca.orithos.com.au/api/auth/me");
  assert.equal(bearerAuthorization(without), null);
  const notBearer = new NextRequest("https://sca.orithos.com.au/api/auth/me", {
    headers: { authorization: "Basic abc" },
  });
  assert.equal(bearerAuthorization(notBearer), null);
});

test("work-context forwards a cross-origin Bearer token and keeps the JSON token pair", async () => {
  const calls = mockBackend();
  const response = await postWorkContext(bearerRequest("/api/auth/work-context", {
    outletId: 1,
    registerId: 2,
    globalMode: false,
  }));

  assert.equal(response.status, 200);
  assert.equal(calls.length, 1);
  assert.match(calls[0].url, /\/api\/auth\/work-context$/);
  assert.equal(calls[0].authorization, "Bearer mobile-access-token");
  assert.equal(calls[0].tenant, "sca", "the store tenant is forwarded for the API-token filter");
  assert.deepEqual(JSON.parse(calls[0].body ?? "{}"), { outletId: 1, registerId: 2, globalMode: false });

  const payload = await response.json() as { data?: { accessToken?: string; refreshToken?: string } };
  assert.equal(payload.data?.accessToken, "next-access");
  assert.equal(payload.data?.refreshToken, "next-refresh");
  assert.equal(response.headers.getSetCookie().length, 0, "API client response must not set cookies");
});

test("work-context still rejects cross-origin cookie-style calls without a Bearer token", async () => {
  const calls = mockBackend();
  const request = new NextRequest("https://sca.orithos.com.au/api/auth/work-context", {
    method: "POST",
    headers: { "content-type": "application/json", origin: "https://mini-app.example" },
    body: JSON.stringify({ outletId: 1, registerId: 2, globalMode: false }),
  });

  const response = await postWorkContext(request);

  assert.equal(response.status, 403);
  assert.equal(calls.length, 0);
});

test("work-context keeps the browser cookie flow and moves tokens into HttpOnly cookies", async () => {
  const calls = mockBackend();
  const request = new NextRequest("https://sca.orithos.com.au/api/auth/work-context", {
    method: "POST",
    headers: {
      "content-type": "application/json",
      origin: "https://sca.orithos.com.au",
      cookie: `${ACCESS_COOKIE}=cookie-access`,
    },
    body: JSON.stringify({ outletId: 1, registerId: 2, globalMode: false }),
  });

  const response = await postWorkContext(request);

  assert.equal(response.status, 200);
  assert.equal(calls[0].authorization, "Bearer cookie-access");
  const payload = await response.json() as { data?: { accessToken?: string } };
  assert.equal(payload.data?.accessToken, undefined, "browser flow keeps tokens out of the JSON body");
  const cookies = response.headers.getSetCookie().join("\n");
  assert.match(cookies, new RegExp(`${ACCESS_COOKIE}=next-access`));
  assert.match(cookies, new RegExp(`${REFRESH_COOKIE}=next-refresh`));
});

test("change-password forwards a Bearer token and passes the backend envelope through", async () => {
  const calls = mockBackend();
  const response = await postChangePassword(bearerRequest("/api/auth/change-password", {
    currentPassword: "old",
    newPassword: "new-password",
  }));

  assert.equal(response.status, 200);
  assert.equal(calls[0].authorization, "Bearer mobile-access-token");
  assert.equal(calls[0].tenant, "sca", "the store tenant is forwarded for the API-token filter");
  assert.match(calls[0].url, /\/api\/auth\/change-password$/);
  const payload = await response.json() as { data?: { accessToken?: string } };
  assert.equal(payload.data?.accessToken, "next-access");
  assert.equal(response.headers.getSetCookie().length, 0);
});

test("logout forwards a Bearer token so the backend can revoke that session", async () => {
  const calls = mockBackend({ code: 0, message: "ok", data: null });
  const response = await postLogout(bearerRequest("/api/auth/logout", undefined));

  assert.equal(response.status, 200);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].authorization, "Bearer mobile-access-token");
  assert.equal(calls[0].tenant, "sca", "the store tenant is forwarded for the API-token filter");
  assert.match(calls[0].url, /\/api\/auth\/logout$/);
  const payload = await response.json() as { code?: number };
  assert.equal(payload.code, 0);
  assert.equal(response.headers.getSetCookie().length, 0, "Bearer logout has no cookie jar to clear");
});

test("logout keeps the browser cookie flow when no Authorization header is sent", async () => {
  const calls = mockBackend({ code: 0, message: "ok", data: null });
  const request = new NextRequest("https://sca.orithos.com.au/api/auth/logout", {
    method: "POST",
    headers: {
      origin: "https://sca.orithos.com.au",
      cookie: `${ACCESS_COOKIE}=cookie-access; ${REFRESH_COOKIE}=cookie-refresh`,
    },
  });

  const response = await postLogout(request);

  assert.equal(response.status, 200);
  assert.equal(calls[0].authorization, "Bearer cookie-access");
  const cookies = response.headers.getSetCookie().join("\n");
  assert.match(cookies, new RegExp(`${ACCESS_COOKIE}=;`));
});
