export const ENABLED_SITES_KEY = "orithos.enabledSites.v1";
export const SITE_SCRIPT_ID = "orithos-pos-launcher";

const SUPPORTED_PROTOCOLS = new Set(["http:", "https:"]);

/** Chrome match patterns do not include ports. */
export function permissionPatternForUrl(urlString) {
  let url;
  try {
    url = new URL(urlString);
  } catch {
    return null;
  }
  if (!SUPPORTED_PROTOCOLS.has(url.protocol) || !url.hostname || url.hostname.includes("*")) return null;
  return `${url.protocol}//${url.hostname}/*`;
}

export function hostFromPattern(pattern) {
  try {
    const url = new URL(pattern.replace(/\*$/, ""));
    return url.host || url.hostname;
  } catch {
    return pattern;
  }
}

export function isOrithosOwnedHost(hostname) {
  const host = String(hostname || "").toLowerCase();
  return host === "orithos.com.au" || host.endsWith(".orithos.com.au");
}

export function canOfferOverlayOnUrl(urlString) {
  if (!urlString) return false;
  let url;
  try {
    url = new URL(urlString);
  } catch {
    return false;
  }
  if (!SUPPORTED_PROTOCOLS.has(url.protocol)) return false;
  if (isOrithosOwnedHost(url.hostname)) return false;
  if (url.hostname === "chromewebstore.google.com" || url.hostname === "chrome.google.com") return false;
  return true;
}

export function cleanEnabledSites(value) {
  if (!Array.isArray(value)) return [];
  const valid = value.filter((item) => typeof item === "string"
    && /^(https?):\/\/[^/*\s]+\/\*$/.test(item));
  return [...new Set(valid)];
}
