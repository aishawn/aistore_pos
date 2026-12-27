"use client";

import { useCallback, useEffect, useRef, useState } from "react";

export interface BuildIdentity {
  service: string;
  commit: string | null;
  builtAt: string | null;
}

interface PublicVersion {
  frontend?: BuildIdentity | null;
  backend?: BuildIdentity | null;
}

/**
 * /api/public/version returns the build report directly, not the usual
 * { code, data } API envelope, so it cannot go through useApi/api.get.
 */
export function usePublicVersion(enabled: boolean) {
  const [data, setData] = useState<PublicVersion | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const requestSequence = useRef(0);

  const run = useCallback(() => {
    const sequence = ++requestSequence.current;
    if (!enabled) {
      setData(null);
      setError(null);
      setLoading(false);
      return;
    }
    setLoading(true);
    setError(null);
    fetch("/api/public/version", { cache: "no-store", credentials: "same-origin" })
      .then((response) => {
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        return response.json() as Promise<PublicVersion>;
      })
      .then((report) => {
        if (sequence === requestSequence.current) setData(report);
      })
      .catch(() => {
        if (sequence === requestSequence.current) {
          setData(null);
          setError("The build report could not be loaded.");
        }
      })
      .finally(() => {
        if (sequence === requestSequence.current) setLoading(false);
      });
  }, [enabled]);

  useEffect(() => {
    run();
    return () => { requestSequence.current += 1; };
  }, [run]);

  return { data, loading, error, reload: run };
}
