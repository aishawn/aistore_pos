import {
  OrithosApiError,
  refreshSession as defaultRefreshSession,
  sessionNeedsRefresh as defaultSessionNeedsRefresh,
} from "./api.js";
import {
  clearSession as defaultClearSession,
  getSession as defaultGetSession,
  saveSession as defaultSaveSession,
} from "./storage.js";

// Both the side panel and the background service worker refresh the session.
// Web Locks serialize them; the lock name is shared across extension contexts.
export const SESSION_REFRESH_LOCK = "orithos.session.refresh";

function sessionExpiredError() {
  return new OrithosApiError("Your Orithos session has expired", {
    kind: "auth",
    authReason: "expired",
  });
}

/**
 * Builds a session refresher that:
 *  - single-flights concurrent refresh() calls inside one JS context;
 *  - serializes refreshes across contexts with a Web Lock;
 *  - re-reads chrome.storage.session inside the lock and adopts tokens another
 *    context already rotated, instead of spending the same refresh token twice;
 *  - drops the stored session only when an auth error proves that exact session
 *    is dead, and never overwrites a newer session saved while we were refreshing.
 */
export function createSessionRefresher({
  readSession = defaultGetSession,
  writeSession = defaultSaveSession,
  discardSession = defaultClearSession,
  refresh = defaultRefreshSession,
  needsRefresh = defaultSessionNeedsRefresh,
  locks = globalThis.navigator?.locks,
} = {}) {
  let inFlight = null;

  function serialize(task) {
    if (typeof locks?.request === "function") return locks.request(SESSION_REFRESH_LOCK, task);
    return task();
  }

  async function discardIfStillStored(stored) {
    try {
      const latest = await readSession();
      if (latest && latest.accessToken === stored.accessToken && latest.refreshToken === stored.refreshToken) {
        await discardSession();
      }
    } catch {
      // Best effort: a failed cleanup must not hide the original auth error.
    }
  }

  async function rotate(current) {
    const stored = await readSession();
    if (!stored || !stored.refreshToken) throw sessionExpiredError();
    // Another context may have rotated the tokens while we waited for the lock.
    if (stored.accessToken !== current?.accessToken && !needsRefresh(stored)) return stored;

    let next;
    try {
      next = await refresh(stored);
    } catch (error) {
      if (error instanceof OrithosApiError && error.kind === "auth") {
        await discardIfStillStored(stored);
      }
      throw error;
    }

    const latest = await readSession();
    if (!latest) throw sessionExpiredError();
    if (latest.accessToken !== stored.accessToken && !needsRefresh(latest)) {
      // A new sign-in or another context's rotation landed while we were in flight.
      return latest;
    }
    try {
      await writeSession(next);
    } catch {
      // Keep the fresh tokens in memory even if persisting them failed.
    }
    return next;
  }

  return {
    refresh(current) {
      if (!inFlight) {
        inFlight = serialize(() => rotate(current)).finally(() => {
          inFlight = null;
        });
      }
      return inFlight;
    },
  };
}

/**
 * Decides what a chrome.storage.session change for the active session means
 * for the side panel:
 *  - "enter":  first sign-in / store or account switch → reload the chat view;
 *  - "adopt":  same store and account, only the tokens rotated (usually the
 *              background alarm). Take the new credentials, keep the running chat;
 *  - "ended":  the session was removed (sign-out or confirmed expiry);
 *  - "none":   nothing to do.
 */
export function reconcileSessionChange(current, next) {
  if (!next) return { type: "ended" };
  if (!current || current.store !== next.store || current.user?.id !== next.user?.id) {
    return { type: "enter", session: next };
  }
  if (current.accessToken === next.accessToken) return { type: "none" };
  if (Number(next.expiresAt || 0) < Number(current.expiresAt || 0)) return { type: "none" };
  return {
    type: "adopt",
    session: {
      ...current,
      accessToken: next.accessToken,
      refreshToken: next.refreshToken,
      expiresAt: next.expiresAt,
      user: next.user,
    },
  };
}
