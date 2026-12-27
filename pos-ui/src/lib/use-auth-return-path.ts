import { useSyncExternalStore } from "react";
import { normalizeAuthReturnPath } from "./tenant-host.ts";

const subscribeToLocation = () => () => {};

/**
 * Reads a validated `?next=` return path after hydration.
 *
 * Uses a server snapshot instead of `useSearchParams` so client pages do not
 * need a Suspense boundary just to carry the return destination.
 */
export function useRequestedReturnPath(): string | null {
  const search = useSyncExternalStore(
    subscribeToLocation,
    () => window.location.search,
    () => "",
  );
  return normalizeAuthReturnPath(new URLSearchParams(search).get("next"));
}
