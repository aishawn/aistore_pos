import { tenantBaseDomain } from "./tenant-host";

/**
 * Build a self-referencing canonical URL for a public auth page.
 *
 * Auth pages are shared by the control-plane, store and docs hosts and may
 * carry a `?next=` return path. Only hosts under the configured Orithos base
 * domain are trusted; anything else falls back to the control-plane host.
 */
export function authCanonicalUrl(
  hostHeader: string | null | undefined,
  path: string,
  baseDomain: string = tenantBaseDomain(),
): string {
  const base = baseDomain.trim().toLowerCase();
  let host = (hostHeader || "").split(",")[0].trim().toLowerCase();
  host = host.replace(/:\d+$/, "");
  const trustedHost =
    host === base
    || host === `www.${base}`
    || host.endsWith(`.${base}`);
  const safeHost = /^[a-z0-9.-]+$/.test(host);
  const origin = trustedHost && safeHost ? `https://${host}` : `https://app.${base}`;
  return `${origin}${path}`;
}
