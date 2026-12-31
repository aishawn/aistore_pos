import type { Metadata } from "next";
import { headers } from "next/headers";
import { authCanonicalUrl } from "./auth-canonical";

/**
 * Metadata for the client-rendered auth pages.
 *
 * The canonical is host-aware so app/skr/docs/demo pages do not compete as
 * duplicates, and the `?next=` return path is never part of the canonical URL.
 */
export async function authRouteMetadata(path: string): Promise<Metadata> {
  const requestHeaders = await headers();
  const host = requestHeaders.get("x-forwarded-host") || requestHeaders.get("host");
  return {
    alternates: { canonical: authCanonicalUrl(host, path) },
    robots: { index: false, follow: true },
  };
}
