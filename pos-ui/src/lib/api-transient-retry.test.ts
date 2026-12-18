import assert from "node:assert/strict";
import test from "node:test";
import { api, ApiError } from "./api.ts";

function withFetch<T>(fetchImpl: typeof fetch, run: () => Promise<T>): Promise<T> {
  const original = globalThis.fetch;
  globalThis.fetch = fetchImpl;
  return run().finally(() => {
    globalThis.fetch = original;
  });
}

function okEnvelope(data: unknown) {
  return Response.json({ code: 0, message: "ok", data });
}

test("GET retries a gateway failure from a redeploy and returns the data", async () => {
  let calls = 0;
  await withFetch(async () => {
    calls += 1;
    return calls === 1
      ? new Response("Bad gateway Error code 502", { status: 502 })
      : okEnvelope({ items: [{ id: 15, name: "Loyalty Customer Group" }], total: 1 });
  }, async () => {
    const page = await api.get<{ items: Array<{ id: number; name: string }>; total: number }>(
      "/api/customers/groups",
      { page: 1, size: 500 },
    );
    assert.equal(page.items[0].name, "Loyalty Customer Group");
    assert.equal(calls, 2);
  });
});

test("GET retries a dropped connection and then succeeds", async () => {
  let calls = 0;
  await withFetch(async () => {
    calls += 1;
    if (calls === 1) throw new TypeError("Failed to fetch");
    return okEnvelope({ items: [], total: 0 });
  }, async () => {
    const page = await api.get<{ items: unknown[]; total: number }>("/api/price-lists", { page: 1, size: 500 });
    assert.deepEqual(page, { items: [], total: 0 });
    assert.equal(calls, 2);
  });
});

test("GET still surfaces a real 404 without replaying it", async () => {
  let calls = 0;
  await withFetch(async () => {
    calls += 1;
    return Response.json({ code: 40400, message: "Not found.", data: null }, { status: 404 });
  }, async () => {
    await assert.rejects(
      api.get("/api/customers/999999"),
      (error: unknown) => error instanceof ApiError && error.status === 404,
    );
    assert.equal(calls, 1);
  });
});

test("POST writes are never replayed after a gateway failure", async () => {
  let calls = 0;
  await withFetch(async () => {
    calls += 1;
    return Response.json({ code: 50200, message: "Backend service is unavailable", data: null }, { status: 502 });
  }, async () => {
    await assert.rejects(
      api.post("/api/customers", { name: "Test" }),
      (error: unknown) => error instanceof ApiError && error.status === 502,
    );
    assert.equal(calls, 1);
  });
});

test("the auth/me route keeps replaying a transient 404", async () => {
  let calls = 0;
  await withFetch(async () => {
    calls += 1;
    return calls === 1
      ? Response.json({ code: 40400, message: "Not found.", data: null }, { status: 404 })
      : okEnvelope({ id: 1, username: "admin" });
  }, async () => {
    const me = await api.get<{ id: number; username: string }>("/api/auth/me");
    assert.equal(me.username, "admin");
    assert.equal(calls, 2);
  });
});
