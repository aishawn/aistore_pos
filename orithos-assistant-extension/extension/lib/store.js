export const TENANT_DOMAIN = "orithos.com.au";

const RESERVED_STORES = new Set([
  "www",
  "app",
  "api",
  "ai",
  "admin",
  "platform",
  "support",
  "status",
  "mail",
  "cdn",
  "odoo",
  "docs",
  "help",
  "blog",
  "assets",
  "www2",
  "staging",
]);

const STORE_LABEL = /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/;

export class StoreAddressError extends Error {
  constructor(reason) {
    super(`Invalid Orithos store address (${reason})`);
    this.name = "StoreAddressError";
    this.reason = reason;
  }
}

/**
 * Accepts "skr", "skr.orithos.com.au", "https://skr.orithos.com.au/assistant"
 * and returns the single tenant label: "skr".
 */
export function normalizeStoreAddress(value) {
  if (typeof value !== "string" || !value.trim()) throw new StoreAddressError("empty");
  let candidate = value.trim().toLowerCase();

  if (candidate.includes("://")) {
    let parsed;
    try {
      parsed = new URL(candidate);
    } catch {
      throw new StoreAddressError("invalid");
    }
    if (parsed.protocol !== "https:" && parsed.protocol !== "http:") {
      throw new StoreAddressError("invalid");
    }
    return storeFromHostname(parsed.hostname);
  }

  // Allow a pasted store URL without a scheme and an optional path.
  candidate = candidate.split(/[/?#]/, 1)[0];
  if (candidate.endsWith(`.${TENANT_DOMAIN}`)) {
    return storeFromHostname(candidate);
  }
  if (!STORE_LABEL.test(candidate)) throw new StoreAddressError("invalid");
  if (RESERVED_STORES.has(candidate)) throw new StoreAddressError("reserved");
  return candidate;
}

function labelFromHostname(hostname) {
  const host = hostname.replace(/\.$/, "");
  if (!host.endsWith(`.${TENANT_DOMAIN}`)) throw new StoreAddressError("invalid");
  const label = host.slice(0, -`.${TENANT_DOMAIN}`.length);
  if (!label || label.includes(".") || !STORE_LABEL.test(label)) {
    throw new StoreAddressError("invalid");
  }
  return label;
}

function storeFromHostname(hostname) {
  const label = labelFromHostname(hostname);
  if (RESERVED_STORES.has(label)) throw new StoreAddressError("reserved");
  return label;
}

/**
 * Turns what lands in the store field into the label the user should see.
 * A plain label stays as typed (trimmed and lowercased). A pasted Orithos
 * link, with or without its scheme or a path, collapses to its label so the
 * field only ever shows the editable part. Anything else is returned as-is
 * so validation can explain what is wrong instead of silently rewriting it.
 */
export function storeLabelFromInput(value) {
  if (typeof value !== "string") return "";
  const raw = value.trim().toLowerCase();
  if (!raw) return "";

  let host = "";
  if (raw.includes("://")) {
    try {
      const url = new URL(raw);
      if (url.protocol === "https:" || url.protocol === "http:") host = url.hostname;
    } catch {
      return raw;
    }
  } else {
    host = raw.split(/[/?#]/, 1)[0];
  }

  if (!host.endsWith(`.${TENANT_DOMAIN}`)) return raw;
  try {
    return labelFromHostname(host);
  } catch {
    return raw;
  }
}

export function storeOrigin(store) {
  const slug = normalizeStoreAddress(store);
  return `https://${slug}.${TENANT_DOMAIN}`;
}

export function storeAssistantUrl(store, path = "/assistant") {
  const safePath = typeof path === "string" && path.startsWith("/") && !path.startsWith("//")
    ? path
    : "/assistant";
  return `${storeOrigin(store)}${safePath}`;
}

export function storeLandingUrl(store) {
  return `https://${TENANT_DOMAIN}/assistant?store=${encodeURIComponent(store)}`;
}
