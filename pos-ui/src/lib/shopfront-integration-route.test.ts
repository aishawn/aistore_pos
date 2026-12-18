import assert from "node:assert/strict";
import { afterEach, test } from "node:test";
import {
  readShopfrontOverview,
  saveShopfrontCredentials,
  testShopfrontConnection,
  triggerShopfrontSync,
} from "./shopfront-integration-route.ts";

const ACCESS_COOKIE = "orithos_access_token";
const originalFetch = globalThis.fetch;
const originalEnv = {
  BACKEND_URL: process.env.BACKEND_URL,
  SHOPFRONT_CRAWLER_BASE_URL: process.env.SHOPFRONT_CRAWLER_BASE_URL,
  SHOPFRONT_INTEGRATION_TOKEN: process.env.SHOPFRONT_INTEGRATION_TOKEN,
};

afterEach(() => {
  globalThis.fetch = originalFetch;
  for (const [key, value] of Object.entries(originalEnv)) {
    if (value === undefined) delete process.env[key];
    else process.env[key] = value;
  }
});

function setupEnv() {
  process.env.BACKEND_URL = "https://backend.test";
  process.env.SHOPFRONT_CRAWLER_BASE_URL = "https://crawler.test";
  process.env.SHOPFRONT_INTEGRATION_TOKEN = "server-only-token";
}

function request(
  path: string,
  method: "GET" | "POST" | "PUT",
  body?: unknown,
  host = "sca.orithos.com.au",
) {
  const payload = Buffer.from(JSON.stringify({ exp: Math.floor(Date.now() / 1000) + 3600 }))
    .toString("base64url");
  return new Request(`https://${host}${path}`, {
    method,
    headers: {
      cookie: `${ACCESS_COOKIE}=header.${payload}.signature`,
      origin: `https://${host}`,
      host,
      ...(body === undefined ? {} : { "content-type": "application/json" }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

function scheduleResponse() {
  return Response.json({
    timezone: "Australia/Melbourne",
    sync_scheduler_enabled: true,
    daily_times: ["02:30"],
    full_inventory_times: ["02:30"],
    interval_minutes: 30,
    store_schedules: {
      sca: { daily_times: ["02:30"], full_inventory_times: ["02:30"], interval_minutes: 60 },
    },
    jobs: [],
    pos_targets: { skr: ["skr", "demo"], sca: ["sca"] },
  });
}

function scaStores() {
  return [
    {
      store_key: "sca",
      vendor: "sca",
      auth_mode: "web_session",
      token_status: "not_applicable",
      web_session: {
        configured: true,
        last_login_at: "2026-12-18T15:30:01.736454Z",
        last_login_error: null,
      },
    },
    {
      store_key: "skr",
      vendor: "skr",
      auth_mode: "oauth",
      token_status: "active",
    },
  ];
}

function minimalStatus() {
  return {
    runtime: { runtime_sha: "test-sha" },
    sync_health: {
      sca: {
        by_type: {
          daily_sync: {
            freshness: "fresh",
            latest_terminal: {
              id: 5011,
              status: "completed",
              phase: "completed",
              finished_at: "2026-12-18T15:44:41Z",
            },
            latest_success: { id: 5011, finished_at: "2026-12-18T15:44:41Z" },
          },
        },
      },
    },
    data: [{
      id: 5011,
      type: "daily_sync",
      status: "completed",
      payload: {
        sale_total: 120,
        sales_import_audit: {
          primary: { expected: 120, imported: 120, skipped: 0, rejected: 0, unmatched_lines: 0 },
        },
        raw_secret_marker: "must-not-leave-server",
      },
    }],
  };
}

test("overview resolves the source from the tenant and never forwards raw job payloads", async () => {
  setupEnv();
  const calls: string[] = [];
  globalThis.fetch = async (input, init) => {
    const url = String(input);
    const authorization = new Headers(init?.headers).get("Authorization");
    if (url === "https://backend.test/api/auth/me") {
      calls.push("auth");
      assert.equal(authorization?.startsWith("Bearer header."), true);
      return Response.json({ code: 0, data: { isAdmin: true } });
    }
    if (url === "https://crawler.test/api/sync/schedule") {
      calls.push("schedule");
      assert.equal(authorization, "Bearer server-only-token");
      return scheduleResponse();
    }
    if (url === "https://crawler.test/api/sync/status?store=sca") {
      calls.push("status");
      return Response.json(minimalStatus());
    }
    if (url === "https://crawler.test/api/stores") {
      calls.push("stores");
      return Response.json(scaStores());
    }
    throw new Error(`unexpected request: ${url}`);
  };

  const result = await readShopfrontOverview(request(
    "/api/settings/integrations/shopfront?store=skr",
    "GET",
  ));
  const payload = await result.json();
  const serialized = JSON.stringify(payload);

  assert.equal(result.status, 200, serialized);
  assert.equal(payload.code, 0);
  assert.equal(payload.data.sourceKey, "sca");
  assert.equal(payload.data.targetKey, "sca");
  assert.equal(payload.data.connection.state, "connected");
  assert.equal(payload.data.connection.authMode, "web_session");
  assert.equal(payload.data.sync.areas.find((area: { key: string }) => area.key === "sales").metrics[0].value, "120 of 120 sales");
  assert.equal(serialized.includes("must-not-leave-server"), false);
  assert.equal(serialized.includes("server-only-token"), false);
  assert.equal(calls.includes("status"), true);
  assert.equal(calls.includes("stores"), true);
  assert.equal(calls.some((value) => value.includes("skr")), false);
});

test("a tenant with no mapped Shopfront source gets a setup state instead of an error", async () => {
  setupEnv();
  const calls: string[] = [];
  globalThis.fetch = async (input) => {
    const url = String(input);
    if (url === "https://backend.test/api/auth/me") {
      calls.push("auth");
      return Response.json({ code: 0, data: { isAdmin: true } });
    }
    if (url === "https://crawler.test/api/sync/schedule") {
      calls.push("schedule");
      return scheduleResponse();
    }
    calls.push(url);
    throw new Error(`unexpected request: ${url}`);
  };

  const result = await readShopfrontOverview(request(
    "/api/settings/integrations/shopfront",
    "GET",
    undefined,
    "other.orithos.com.au",
  ));
  const payload = await result.json();

  assert.equal(result.status, 200, JSON.stringify(payload));
  assert.equal(payload.data.sourceKey, null);
  assert.equal(payload.data.connection.state, "not-mapped");
  assert.equal(payload.data.sync.areas.length, 0);
  assert.equal(calls.includes("auth"), true);
  assert.equal(calls.includes("schedule"), true);
  assert.equal(calls.some((value) => value.includes("/api/stores") || value.includes("/api/sync/status")), false);
});

test("test connection uses the web-session probe for SCA", async () => {
  setupEnv();
  const calls: string[] = [];
  globalThis.fetch = async (input, init) => {
    const url = String(input);
    if (url === "https://backend.test/api/auth/me") {
      return Response.json({ code: 0, data: { isAdmin: true } });
    }
    if (url === "https://crawler.test/api/sync/schedule") return scheduleResponse();
    if (url === "https://crawler.test/api/stores") return Response.json(scaStores());
    if (url === "https://crawler.test/api/stores/sca/web-session/probe") {
      calls.push(`${init?.method} ${url}`);
      return Response.json({ status: "ok", store_key: "sca", outlet_count: 1 });
    }
    throw new Error(`unexpected request: ${url}`);
  };

  const result = await testShopfrontConnection(request(
    "/api/settings/integrations/shopfront/test",
    "POST",
    {},
  ));
  const payload = await result.json();

  assert.equal(result.status, 200, JSON.stringify(payload));
  assert.equal(payload.data.ok, true);
  assert.equal(payload.data.authMode, "web_session");
  assert.equal(payload.data.outletCount, 1);
  assert.deepEqual(calls, ["POST https://crawler.test/api/stores/sca/web-session/probe"]);
});

test("test connection verifies OAuth with the existing Shopfront read and does not echo source data", async () => {
  setupEnv();
  const calls: string[] = [];
  globalThis.fetch = async (input) => {
    const url = String(input);
    if (url === "https://backend.test/api/auth/me") {
      return Response.json({ code: 0, data: { isAdmin: true } });
    }
    if (url === "https://crawler.test/api/sync/schedule") return scheduleResponse();
    if (url === "https://crawler.test/api/stores") {
      return Response.json(scaStores().map((store) => store.store_key === "skr"
        ? { ...store, store_key: "skr" }
        : store));
    }
    if (url === "https://crawler.test/api/stores/skr/shopfront-settings") {
      calls.push(url);
      return Response.json({
        vendor: { name: "Shopfront store", settings: [{ name: "secret", value: "must-not-echo" }] },
        outlet: { name: "Main outlet" },
        settings: [{ name: "secret", value: "must-not-echo" }],
      });
    }
    throw new Error(`unexpected request: ${url}`);
  };

  const result = await testShopfrontConnection(request(
    "/api/settings/integrations/shopfront/test",
    "POST",
    {},
    "skr.orithos.com.au",
  ));
  const payload = await result.json();
  const serialized = JSON.stringify(payload);

  assert.equal(result.status, 200, serialized);
  assert.equal(payload.data.ok, true);
  assert.equal(payload.data.authMode, "oauth");
  assert.equal(serialized.includes("must-not-echo"), false);
  assert.deepEqual(calls, ["https://crawler.test/api/stores/skr/shopfront-settings"]);
});

test("credentials are accepted only for web-session stores and are never returned", async () => {
  setupEnv();
  let forwarded: Record<string, unknown> | null = null;
  globalThis.fetch = async (input, init) => {
    const url = String(input);
    if (url === "https://backend.test/api/auth/me") {
      return Response.json({ code: 0, data: { isAdmin: true } });
    }
    if (url === "https://crawler.test/api/sync/schedule") return scheduleResponse();
    if (url === "https://crawler.test/api/stores") return Response.json(scaStores());
    if (url === "https://crawler.test/api/stores/sca/web-session" && init?.method === "PUT") {
      forwarded = JSON.parse(String(init.body));
      return Response.json({ status: "saved", store_key: "sca", auth_mode: "web_session" });
    }
    throw new Error(`unexpected request: ${url}`);
  };

  const result = await saveShopfrontCredentials(request(
    "/api/settings/integrations/shopfront/credentials",
    "PUT",
    { username: "shop-user", password: "test-only-password" },
  ));
  const payload = await result.json();
  const serialized = JSON.stringify(payload);

  assert.equal(result.status, 200, serialized);
  assert.equal(payload.data.saved, true);
  assert.deepEqual(forwarded, { username: "shop-user", password: "test-only-password" });
  assert.equal(serialized.includes("test-only-password"), false);
  assert.equal(serialized.includes("shop-user"), false);
});

test("credentials are rejected for an OAuth store without calling the password endpoint", async () => {
  setupEnv();
  const calls: string[] = [];
  globalThis.fetch = async (input) => {
    const url = String(input);
    if (url === "https://backend.test/api/auth/me") {
      return Response.json({ code: 0, data: { isAdmin: true } });
    }
    if (url === "https://crawler.test/api/sync/schedule") return scheduleResponse();
    if (url === "https://crawler.test/api/stores") return Response.json(scaStores());
    calls.push(url);
    throw new Error(`unexpected request: ${url}`);
  };

  const result = await saveShopfrontCredentials(request(
    "/api/settings/integrations/shopfront/credentials",
    "PUT",
    { username: "shop-user", password: "test-only-password" },
    "skr.orithos.com.au",
  ));
  const payload = await result.json();

  assert.equal(result.status, 409, JSON.stringify(payload));
  assert.deepEqual(calls, []);
});

test("sync scopes are limited to store and settings, and the source comes from the tenant", async () => {
  setupEnv();
  const calls: Array<{ url: string; method: string }> = [];
  globalThis.fetch = async (input, init) => {
    const url = String(input);
    if (url === "https://backend.test/api/auth/me") {
      return Response.json({ code: 0, data: { isAdmin: true } });
    }
    if (url === "https://crawler.test/api/sync/schedule") return scheduleResponse();
    if (url === "https://crawler.test/api/stores/sca/sync") {
      calls.push({ url, method: String(init?.method) });
      return Response.json({ status: "queued", job_id: 44, store: "sca" });
    }
    throw new Error(`unexpected request: ${url}`);
  };

  const result = await triggerShopfrontSync(request(
    "/api/settings/integrations/shopfront/sync",
    "POST",
    { scope: "store" },
  ));
  const payload = await result.json();

  assert.equal(result.status, 200, JSON.stringify(payload));
  assert.equal(payload.data.jobId, 44);
  assert.deepEqual(calls, [{ url: "https://crawler.test/api/stores/sca/sync", method: "POST" }]);
});

test("a conflicting sync becomes a clear already-running message", async () => {
  setupEnv();
  globalThis.fetch = async (input) => {
    const url = String(input);
    if (url === "https://backend.test/api/auth/me") {
      return Response.json({ code: 0, data: { isAdmin: true } });
    }
    if (url === "https://crawler.test/api/sync/schedule") return scheduleResponse();
    if (url === "https://crawler.test/api/stores/sca/settings/import") {
      return Response.json({ detail: "A daily_sync job is already active for this store" }, { status: 409 });
    }
    throw new Error(`unexpected request: ${url}`);
  };

  const result = await triggerShopfrontSync(request(
    "/api/settings/integrations/shopfront/sync",
    "POST",
    { scope: "settings" },
  ));
  const payload = await result.json();

  assert.equal(result.status, 409, JSON.stringify(payload));
  assert.equal(payload.message, "A Shopfront sync is already running. Wait for it to finish.");
});

test("users without integration permission cannot read or change the connection", async () => {
  setupEnv();
  const calls: string[] = [];
  globalThis.fetch = async (input) => {
    const url = String(input);
    calls.push(url);
    assert.equal(url, "https://backend.test/api/auth/me");
    return Response.json({ code: 0, data: { isAdmin: false, permissions: ["settings.view"] } });
  };

  const result = await readShopfrontOverview(request(
    "/api/settings/integrations/shopfront",
    "GET",
  ));
  const payload = await result.json();

  assert.equal(result.status, 403);
  assert.equal(payload.code, 40300);
  assert.equal(calls.length, 1);
});
