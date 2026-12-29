import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

import { OrithosApiError } from "../extension/lib/api.js";
import {
  SESSION_REFRESH_LOCK,
  createSessionRefresher,
  reconcileSessionChange,
} from "../extension/lib/session-sync.js";

const HOUR = 60 * 60_000;

function isStale(session) {
  return !session?.accessToken || !Number.isFinite(session?.expiresAt)
    || session.expiresAt <= Date.now() + 30_000;
}

function session(overrides = {}) {
  return {
    store: "skr",
    accessToken: "access-1",
    refreshToken: "refresh-1",
    expiresAt: Date.now() + 23 * HOUR,
    user: { id: 7, name: "Sam Owner", username: "sam", roleCode: "ADMIN", workspaceMode: "AI_ONLY" },
    ...overrides,
  };
}

function expired(overrides = {}) {
  return session({ expiresAt: Date.now() - 1_000, ...overrides });
}

function authError() {
  return new OrithosApiError("Your Orithos session has expired", { kind: "auth", authReason: "expired" });
}

function fakeLocks() {
  let tail = Promise.resolve();
  const names = [];
  return {
    names,
    request(name, callback) {
      names.push(name);
      const run = tail.then(() => callback());
      tail = run.then(() => {}, () => {});
      return run;
    },
  };
}

// storage + network fakes shared by two refresher instances, mimicking the side
// panel and the background worker talking through chrome.storage.session.
function makeWorld({ initial = expired(), locks = fakeLocks(), refreshImpl } = {}) {
  const world = {
    stored: initial,
    writes: 0,
    discards: 0,
    network: [],
    locks,
  };
  const base = {
    readSession: async () => world.stored,
    writeSession: async (next) => { world.stored = next; world.writes += 1; },
    discardSession: async () => { world.stored = null; world.discards += 1; },
    needsRefresh: isStale,
    refresh: async (current) => {
      world.network.push(current.refreshToken);
      if (refreshImpl) return refreshImpl(current, world);
      return session({
        accessToken: `access-${world.network.length + 1}`,
        refreshToken: `refresh-${world.network.length + 1}`,
        expiresAt: Date.now() + 23 * HOUR,
      });
    },
  };
  world.refresher = (extra = {}) => createSessionRefresher({ ...base, locks, ...extra });
  return world;
}

test("concurrent refresh() calls in one context share a single rotation", async () => {
  let release;
  const gate = new Promise((resolve) => { release = resolve; });
  let rotations = 0;
  const world = makeWorld({
    refreshImpl: async () => {
      rotations += 1;
      if (rotations === 1) await gate;
      return session({ accessToken: `access-${rotations + 1}`, refreshToken: `refresh-${rotations + 1}` });
    },
  });
  const refresher = world.refresher();

  const first = refresher.refresh(world.stored);
  const second = refresher.refresh(world.stored);
  assert.equal(first, second, "the same in-flight promise is handed to every caller");
  release();
  const [a, b] = await Promise.all([first, second]);
  assert.equal(world.network.length, 1);
  assert.equal(world.writes, 1);
  assert.equal(a.accessToken, "access-2");
  assert.equal(b.accessToken, "access-2");
  assert.equal(world.stored.accessToken, "access-2");

  // Once settled, a later expiry refresh starts a new rotation.
  world.stored = expired({ accessToken: "access-2", refreshToken: "refresh-2" });
  const third = await refresher.refresh(world.stored);
  assert.equal(world.network.length, 2);
  assert.equal(world.network[1], "refresh-2");
  assert.equal(third.accessToken, "access-3");
});

test("two contexts sharing a lock rotate the same refresh token only once", async () => {
  const world = makeWorld();
  const locks = world.locks;
  const panel = world.refresher();
  const worker = world.refresher();
  const current = world.stored;

  const [fromPanel, fromWorker] = await Promise.all([panel.refresh(current), worker.refresh(current)]);

  assert.equal(world.network.length, 1, "the second context adopts instead of rotating again");
  assert.equal(world.writes, 1);
  assert.equal(fromPanel.accessToken, "access-2");
  assert.equal(fromWorker.accessToken, "access-2");
  assert.equal(fromWorker.refreshToken, "refresh-2");
  assert.deepEqual(locks.names, [SESSION_REFRESH_LOCK, SESSION_REFRESH_LOCK]);
});

test("refreshing without a lock API still adopts tokens saved before the call", async () => {
  const world = makeWorld({ locks: undefined });
  const stored = world.stored;
  const refresher = world.refresher({ locks: undefined });
  // Simulate the background worker having already rotated while this panel was idle.
  world.stored = session({ accessToken: "access-9", refreshToken: "refresh-9" });
  const next = await refresher.refresh(stored);
  assert.equal(world.network.length, 0);
  assert.equal(next.accessToken, "access-9");
});

test("a missing stored session is treated as signed out and never refreshed", async () => {
  const world = makeWorld({ initial: null });
  const refresher = world.refresher();
  await assert.rejects(
    () => refresher.refresh(expired()),
    (error) => error instanceof OrithosApiError && error.kind === "auth",
  );
  assert.equal(world.network.length, 0);
  assert.equal(world.writes, 0);
});

test("an auth error drops only the exact stored session that failed", async () => {
  const world = makeWorld({ refreshImpl: async () => { throw authError(); } });
  const refresher = world.refresher();
  await assert.rejects(() => refresher.refresh(world.stored), (error) => error.kind === "auth");
  assert.equal(world.discards, 1);
  assert.equal(world.stored, null);
  assert.equal(world.writes, 0);
});

test("an auth error never discards a newer session saved while the refresh was in flight", async () => {
  const replacement = session({ accessToken: "access-new", refreshToken: "refresh-new" });
  const world = makeWorld({
    refreshImpl: async (current, w) => { w.stored = replacement; throw authError(); },
  });
  const refresher = world.refresher();
  await assert.rejects(() => refresher.refresh(world.stored), (error) => error.kind === "auth");
  assert.equal(world.discards, 0);
  assert.equal(world.stored, replacement);
});

test("a refresh in flight never overwrites a newer sign-in", async () => {
  const replacement = session({ accessToken: "access-login", refreshToken: "refresh-login" });
  const world = makeWorld({
    refreshImpl: async (current, w) => {
      w.stored = replacement;
      return session({ accessToken: "access-2", refreshToken: "refresh-2" });
    },
  });
  const refresher = world.refresher();
  const next = await refresher.refresh(expired());
  assert.equal(next.accessToken, "access-login");
  assert.equal(world.writes, 0);
  assert.equal(world.stored, replacement);
});

test("signing out mid-refresh is not undone by the late refresh result", async () => {
  const world = makeWorld({
    refreshImpl: async (current, w) => {
      w.stored = null;
      return session({ accessToken: "access-2", refreshToken: "refresh-2" });
    },
  });
  const refresher = world.refresher();
  await assert.rejects(
    () => refresher.refresh(expired()),
    (error) => error instanceof OrithosApiError && error.kind === "auth",
  );
  assert.equal(world.writes, 0);
  assert.equal(world.stored, null);
});

test("non-auth refresh failures leave the stored session in place", async () => {
  const world = makeWorld({
    refreshImpl: async () => { throw new OrithosApiError("Network down", { kind: "network" }); },
  });
  const before = world.stored;
  const refresher = world.refresher();
  await assert.rejects(() => refresher.refresh(world.stored), (error) => error.kind === "network");
  assert.equal(world.discards, 0);
  assert.equal(world.stored, before);
});

test("reconcileSessionChange enters chat on first sign-in or account switch", () => {
  const next = session();
  assert.equal(reconcileSessionChange(null, next).type, "enter");
  assert.equal(reconcileSessionChange(session({ store: "demo" }), next).type, "enter");
  assert.equal(reconcileSessionChange(session({ user: { ...session().user, id: 99 } }), next).type, "enter");
});

test("reconcileSessionChange adopts rotated tokens in place for the same account", () => {
  const current = expired();
  const next = session({
    accessToken: "access-2",
    refreshToken: "refresh-2",
    expiresAt: Date.now() + 23 * HOUR,
    user: { ...current.user, name: "Sam Owner" },
  });
  const change = reconcileSessionChange(current, next);
  assert.equal(change.type, "adopt");
  assert.equal(change.session.accessToken, "access-2");
  assert.equal(change.session.refreshToken, "refresh-2");
  assert.equal(change.session.expiresAt, next.expiresAt);
  assert.equal(change.session.store, "skr");
  assert.equal(change.session.user, next.user);
  // The caller's live session object is not mutated.
  assert.equal(current.accessToken, "access-1");
});

test("reconcileSessionChange ignores echoes and stale rotations", () => {
  const current = session();
  assert.equal(reconcileSessionChange(current, { ...current }).type, "none");
  const older = session({ accessToken: "access-old", refreshToken: "refresh-old", expiresAt: Date.now() - 5 * HOUR });
  assert.equal(reconcileSessionChange(current, older).type, "none");
  assert.equal(reconcileSessionChange(current, null).type, "ended");
});

test("side panel adopts token rotation instead of re-entering the chat view", () => {
  const source = readFileSync(new URL("../extension/sidepanel.js", import.meta.url), "utf8");
  assert.match(source, /const change = reconcileSessionChange\(state\.session, next\);/);
  assert.match(source, /change\.type === "adopt"/);
  assert.doesNotMatch(source, /state\.session\.accessToken !== next\.accessToken/);
  assert.doesNotMatch(source, /import \{[^}]*\brefreshSession\b[^}]*\} from "\.\/lib\/api\.js"/);
});

test("background and side panel both route refreshes through the shared refresher", () => {
  const background = readFileSync(new URL("../extension/background.js", import.meta.url), "utf8");
  const sidepanel = readFileSync(new URL("../extension/sidepanel.js", import.meta.url), "utf8");
  assert.match(background, /sessionRefresher\.refresh\(session\)/);
  assert.match(sidepanel, /sessionRefresher\.refresh\(state\.session\)/);
  assert.doesNotMatch(background, /\brefreshSession\(/);
});
