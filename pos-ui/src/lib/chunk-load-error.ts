const CHUNK_LOAD_ERROR_PATTERNS = [
  /ChunkLoadError/i,
  /Loading (?:CSS )?chunk [^\s]+ failed/i,
  /Failed to fetch dynamically imported module/i,
  /error loading dynamically imported module/i,
  /Importing a module script failed/i,
  /Failed to load module script/i,
  /Unable to preload CSS/i,
];

export const CHUNK_RELOAD_STORAGE_KEY = "orithos.chunk-reload-at";

type ThrownError = {
  name?: unknown;
  message?: unknown;
  digest?: unknown;
};

function describeThrownError(error: unknown): string {
  if (typeof error === "string") return error;
  if (!error || typeof error !== "object") return "";
  const value = error as ThrownError;
  return [value.name, value.message, value.digest]
    .filter((part): part is string => typeof part === "string")
    .join(" ");
}

/** True for the browser's dynamic-import failures after a deployment replaced old chunks. */
export function isChunkLoadError(error: unknown): boolean {
  const description = describeThrownError(error);
  return CHUNK_LOAD_ERROR_PATTERNS.some((pattern) => pattern.test(description));
}

export function errorDigest(error: unknown): string | null {
  if (!error || typeof error !== "object") return null;
  const digest = (error as ThrownError).digest;
  return typeof digest === "string" && digest.trim() ? digest.trim() : null;
}

type AttemptStorage = {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
};

/** Allow one automatic reload per cooldown window so a persistent error cannot loop. */
export function claimChunkReloadAttempt(
  storage: AttemptStorage | null | undefined,
  now: number = Date.now(),
  cooldownMs: number = 30_000,
): boolean {
  if (!storage) return false;
  try {
    const previous = Number(storage.getItem(CHUNK_RELOAD_STORAGE_KEY) ?? 0);
    if (Number.isFinite(previous) && previous > 0 && now - previous < cooldownMs) {
      return false;
    }
    storage.setItem(CHUNK_RELOAD_STORAGE_KEY, String(now));
    return true;
  } catch {
    return false;
  }
}
