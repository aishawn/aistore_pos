import { adoptWebSession } from "./api.js";
import { normalizeStoreAddress, storeOrigin } from "./store.js";

export const WEB_ACCESS_COOKIE = "orithos_access_token";
export const WEB_REFRESH_COOKIE = "orithos_refresh_token";
const STORE_HOST = /^([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9]))\.orithos\.com\.au$/i;
const ADOPT_LOCK = "orithos.extension.web-session-adopt";

/**
 * Returns the tenant slug for a store web page, or null for anything that is
 * not a tenant host (the control-plane host has no store session to adopt).
 */
export function storeFromWebUrl(value) {
  if (typeof value !== "string" || !value.trim()) return null;
  let parsed;
  try {
    parsed = new URL(value);
  } catch {
    return null;
  }
  if (parsed.protocol !== "https:") return null;
  if (parsed.port) return null;
  const match = STORE_HOST.exec(parsed.hostname);
  if (!match) return null;
  try {
    return normalizeStoreAddress(match[1]);
  } catch {
    return null;
  }
}

/**
 * Ordered, de-duplicated candidate stores: an explicitly requested store, the
 * active tab when it is a store page, the last store the panel used, then any
 * other open store tab. Pure so tests can lock the precedence down.
 */
export function candidateWebStores({ preferredStore, lastStore, activeUrl, openUrls = [] } = {}) {
  const seen = new Set();
  const ordered = [];
  const add = (value) => {
    if (typeof value !== "string" || !value.trim()) return;
    let slug;
    try {
      slug = normalizeStoreAddress(value);
    } catch {
      return;
    }
    if (seen.has(slug)) return;
    seen.add(slug);
    ordered.push(slug);
  };
  add(preferredStore);
  const active = storeFromWebUrl(activeUrl);
  if (active) add(active);
  add(lastStore);
  for (const url of Array.isArray(openUrls) ? openUrls : []) {
    const slug = storeFromWebUrl(url);
    if (slug) add(slug);
  }
  return ordered;
}

async function readCookie(chromeApi, url, name) {
  try {
    const cookie = await chromeApi?.cookies?.get?.({ url, name });
    return typeof cookie?.value === "string" ? cookie.value : "";
  } catch {
    return "";
  }
}

/**
 * Rotates the web app's access cookie inside an open store tab so the current
 * HttpOnly refresh cookie is exchanged by the same-origin BFF. The extension
 * never reads or stores the web refresh token.
 */
async function refreshWebCookie(store, chromeApi) {
  const origin = storeOrigin(store);
  let tabs = [];
  try {
    tabs = await chromeApi?.tabs?.query?.({ url: `${origin}/*` }) || [];
  } catch {
    return false;
  }
  for (const tab of tabs) {
    if (typeof tab?.id !== "number") continue;
    try {
      const results = await chromeApi.scripting.executeScript({
        target: { tabId: tab.id },
        world: "MAIN",
        func: async () => {
          try {
            const response = await fetch("/api/auth/refresh", {
              method: "POST",
              credentials: "include",
              cache: "no-store",
            });
            return response.ok;
          } catch {
            return false;
          }
        },
      });
      if (Array.isArray(results) && results.some((entry) => entry?.result === true)) return true;
    } catch {
      // The tab may have navigated, closed, or not be scriptable right now.
    }
  }
  return false;
}

async function withAdoptLock(task) {
  if (typeof navigator !== "undefined" && navigator.locks?.request) {
    return navigator.locks.request(ADOPT_LOCK, task);
  }
  return task();
}

/**
 * Adopts the website's signed-in account into an independent extension
 * session. It reads the web access cookie (and rotates it in an open store tab
 * when expired), then calls /api/auth/token/adopt. Returns null when no usable
 * web session exists or the exchange cannot be completed.
 */
export async function adoptFromWebsite({
  preferredStore,
  lastStore,
  activeUrl,
  openUrls,
  chromeApi = globalThis.chrome,
  fetchImpl = fetch,
} = {}) {
  if (!chromeApi?.cookies?.get) return null;

  return withAdoptLock(async () => {
    let resolvedActiveUrl = activeUrl;
    let resolvedOpenUrls = openUrls;
    if (resolvedActiveUrl === undefined) {
      try {
        const [active] = await chromeApi.tabs.query({ active: true, lastFocusedWindow: true });
        resolvedActiveUrl = active?.url || "";
      } catch {
        resolvedActiveUrl = "";
      }
    }
    if (resolvedOpenUrls === undefined) {
      try {
        const tabs = await chromeApi.tabs.query({ url: "https://*.orithos.com.au/*" });
        resolvedOpenUrls = (tabs || []).map((tab) => tab?.url).filter(Boolean);
      } catch {
        resolvedOpenUrls = [];
      }
    }
    const stores = candidateWebStores({
      preferredStore,
      lastStore,
      activeUrl: resolvedActiveUrl,
      openUrls: resolvedOpenUrls,
    });
    for (const store of stores) {
      const url = `${storeOrigin(store)}/`;
      let accessToken = await readCookie(chromeApi, url, WEB_ACCESS_COOKIE);
      if (!accessToken) {
        const hasRefreshCookie = Boolean(await readCookie(chromeApi, url, WEB_REFRESH_COOKIE));
        if (!hasRefreshCookie || !(await refreshWebCookie(store, chromeApi))) continue;
        accessToken = await readCookie(chromeApi, url, WEB_ACCESS_COOKIE);
      }
      if (!accessToken) continue;
      try {
        return await adoptWebSession({ store, accessToken }, { fetchImpl });
      } catch (error) {
        if (error?.kind !== "auth") return null;
        // The access cookie may have expired while the refresh cookie is still
        // valid. Rotate it in an open store tab once, then try the exchange again.
        if (!(await refreshWebCookie(store, chromeApi))) continue;
        const renewed = await readCookie(chromeApi, url, WEB_ACCESS_COOKIE);
        if (!renewed) continue;
        try {
          return await adoptWebSession({ store, accessToken: renewed }, { fetchImpl });
        } catch {
          // Try the next candidate store.
        }
      }
    }
    return null;
  });
}
