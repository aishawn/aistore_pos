import test from "node:test";
import assert from "node:assert/strict";

import { adoptWebSession } from "../extension/lib/api.js";
import {
  WEB_ACCESS_COOKIE,
  WEB_REFRESH_COOKIE,
  adoptFromWebsite,
  candidateWebStores,
  storeFromWebUrl,
} from "../extension/lib/web-session.js";

function jsonResponse(body, { status = 200 } = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

function adoptedEnvelope(overrides = {}) {
  return {
    code: 0,
    message: "ok",
    data: {
      accessToken: "adopt-access-1",
      refreshToken: "adopt-refresh-1",
      expiresIn: 86_400,
      user: {
        id: 7,
        name: "Sam Owner",
        username: "sam",
        roleCode: "ADMIN",
        workspaceMode: "AI_ONLY",
        email: "sam@example.com",
        permissions: ["ai.assistant"],
      },
      ...overrides,
    },
  };
}

function fakeChrome({ cookies = {}, scriptable = true } = {}) {
  const state = { cookies: { ...cookies }, executeCalls: [], tabQueries: [] };
  return {
    state,
    chrome: {
      cookies: {
        async get({ url, name }) {
          const origin = new URL(url).origin;
          const value = state.cookies[`${origin}|${name}`];
          return value === undefined ? null : { name, value };
        },
      },
      tabs: {
        async query(query) {
          state.tabQueries.push(query);
          if (query?.url) {
            const prefix = query.url.replace(/\*$/, "");
            return Object.keys(state.cookies)
              .map((key) => key.split("|")[0])
              .filter((origin, index, all) => all.indexOf(origin) === index)
              .filter((origin) => `${origin}/`.startsWith(prefix.replace(/\/$/, "")))
              .map((origin, index) => ({ id: 40 + index, url: `${origin}/connections` }));
          }
          return [];
        },
      },
      scripting: {
        async executeScript(details) {
          state.executeCalls.push(details);
          if (!scriptable) throw new Error("not scriptable");
          for (const key of Object.keys(state.cookies)) {
            if (key.endsWith(`|${WEB_ACCESS_COOKIE}`)) {
              const [origin] = key.split("|");
              state.cookies[`${origin}|${WEB_ACCESS_COOKIE}`] = "rotated-web-access";
            }
          }
          return [{ result: true }];
        },
      },
    },
  };
}

test("storeFromWebUrl accepts only https tenant hosts on the default port", () => {
  assert.equal(storeFromWebUrl("https://hollis.orithos.com.au/connections"), "hollis");
  assert.equal(storeFromWebUrl("https://SKR.orithos.com.au/ai"), "skr");
  assert.equal(storeFromWebUrl("https://orithos.com.au/assistant"), null);
  assert.equal(storeFromWebUrl("https://www.orithos.com.au/"), null);
  assert.equal(storeFromWebUrl("http://hollis.orithos.com.au/"), null);
  assert.equal(storeFromWebUrl("https://hollis.orithos.com.au:8443/"), null);
  assert.equal(storeFromWebUrl("https://evil.example/orithos"), null);
  assert.equal(storeFromWebUrl("not a url"), null);
  assert.equal(storeFromWebUrl(undefined), null);
});

test("candidateWebStores orders preferred store, active tab, last store, then open tabs", () => {
  assert.deepEqual(candidateWebStores({
    preferredStore: "hollis",
    activeUrl: "https://web.orithos.com.au/connections",
    lastStore: "skr",
    openUrls: [
      "https://demo.orithos.com.au/ai",
      "https://web.orithos.com.au/settings",
      "https://orithos.com.au/",
      "https://example.com/",
    ],
  }), ["hollis", "web", "skr", "demo"]);

  assert.deepEqual(candidateWebStores({
    activeUrl: "https://shopfront.example/orders",
    lastStore: "skr",
    openUrls: [],
  }), ["skr"]);

  assert.deepEqual(candidateWebStores({
    preferredStore: "app",
    lastStore: "https://demo.orithos.com.au/ai",
  }), ["demo"]);
});

test("adoptWebSession exchanges the web bearer for an independent extension session", async () => {
  const calls = [];
  const session = await adoptWebSession(
    { store: "Demo", accessToken: "web-access" },
    {
      fetchImpl: async (url, init) => {
        calls.push({ url, init });
        return jsonResponse(adoptedEnvelope());
      },
    },
  );
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, "https://demo.orithos.com.au/api/auth/token/adopt");
  assert.equal(calls[0].init.method, "POST");
  assert.equal(calls[0].init.headers.Authorization, "Bearer web-access");
  assert.equal(calls[0].init.credentials, "omit");
  assert.equal(calls[0].init.body, undefined);
  assert.equal(session.store, "demo");
  assert.equal(session.accessToken, "adopt-access-1");
  assert.equal(session.refreshToken, "adopt-refresh-1");
  assert.deepEqual(session.user, {
    id: 7,
    name: "Sam Owner",
    username: "sam",
    roleCode: "ADMIN",
    workspaceMode: "AI_ONLY",
  });
  assert.equal(JSON.stringify(session).includes("web-access"), false);
  assert.equal(JSON.stringify(session).includes("permissions"), false);
});

test("adoptFromWebsite reads the tenant cookie and adopts without exposing it", async () => {
  const { chrome, state } = fakeChrome({
    cookies: { [`https://hollis.orithos.com.au|${WEB_ACCESS_COOKIE}`]: "web-access" },
  });
  const calls = [];
  const session = await adoptFromWebsite({
    lastStore: "skr",
    activeUrl: "https://hollis.orithos.com.au/connections",
    openUrls: [],
    chromeApi: chrome,
    fetchImpl: async (url, init) => {
      calls.push({ url, init });
      assert.equal(init.headers.Authorization, "Bearer web-access");
      return jsonResponse(adoptedEnvelope());
    },
  });
  assert.equal(session.store, "hollis");
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, "https://hollis.orithos.com.au/api/auth/token/adopt");
  assert.equal(JSON.stringify(session).includes("web-access"), false);
  assert.equal(state.executeCalls.length, 0);
});

test("adoptFromWebsite rotates an expired web access cookie inside an open store tab", async () => {
  const { chrome, state } = fakeChrome({
    cookies: {
      [`https://hollis.orithos.com.au|${WEB_ACCESS_COOKIE}`]: "stale-web-access",
      [`https://hollis.orithos.com.au|${WEB_REFRESH_COOKIE}`]: "web-refresh-secret",
    },
  });
  const calls = [];
  const session = await adoptFromWebsite({
    activeUrl: "https://hollis.orithos.com.au/connections",
    openUrls: [],
    chromeApi: chrome,
    fetchImpl: async (url, init) => {
      calls.push({ url, init });
      if (init.headers.Authorization === "Bearer stale-web-access") {
        return jsonResponse({ code: 40100, message: "Unauthorized", data: null }, { status: 401 });
      }
      return jsonResponse(adoptedEnvelope());
    },
  });
  assert.equal(session.store, "hollis");
  assert.equal(state.executeCalls.length, 1);
  assert.equal(state.executeCalls[0].world, "MAIN");
  assert.equal(state.executeCalls[0].target.tabId, 40);
  assert.equal(calls.length, 2);
  assert.equal(calls[1].init.headers.Authorization, "Bearer rotated-web-access");
  assert.equal(JSON.stringify(session).includes("web-refresh-secret"), false);
});

test("adoptFromWebsite returns null when the website has no session", async () => {
  const { chrome, state } = fakeChrome();
  let fetched = false;
  const session = await adoptFromWebsite({
    activeUrl: "https://hollis.orithos.com.au/connections",
    openUrls: [],
    chromeApi: chrome,
    fetchImpl: async () => {
      fetched = true;
      return jsonResponse(adoptedEnvelope());
    },
  });
  assert.equal(session, null);
  assert.equal(fetched, false);
  assert.equal(state.executeCalls.length, 0);
});

test("adoptFromWebsite does not loop forever when rotation cannot run", async () => {
  const { chrome, state } = fakeChrome({
    cookies: {
      [`https://hollis.orithos.com.au|${WEB_ACCESS_COOKIE}`]: "stale-web-access",
      [`https://hollis.orithos.com.au|${WEB_REFRESH_COOKIE}`]: "web-refresh-secret",
    },
    scriptable: false,
  });
  let calls = 0;
  const session = await adoptFromWebsite({
    preferredStore: "hollis",
    activeUrl: "https://hollis.orithos.com.au/connections",
    openUrls: [],
    chromeApi: chrome,
    fetchImpl: async () => {
      calls += 1;
      return jsonResponse({ code: 40100, message: "Unauthorized", data: null }, { status: 401 });
    },
  });
  assert.equal(session, null);
  assert.equal(calls, 1);
  assert.equal(state.executeCalls.length, 1);
});

test("adoptFromWebsite picks another candidate when the first store has no web session", async () => {
  const { chrome } = fakeChrome({
    cookies: { [`https://demo.orithos.com.au|${WEB_ACCESS_COOKIE}`]: "demo-web-access" },
  });
  const calls = [];
  const session = await adoptFromWebsite({
    lastStore: "demo",
    activeUrl: "https://hollis.orithos.com.au/login",
    openUrls: ["https://demo.orithos.com.au/ai"],
    chromeApi: chrome,
    fetchImpl: async (url) => {
      calls.push(url);
      return jsonResponse(adoptedEnvelope());
    },
  });
  assert.equal(session.store, "demo");
  assert.deepEqual(calls, ["https://demo.orithos.com.au/api/auth/token/adopt"]);
});
