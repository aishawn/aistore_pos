"use client";

import { useEffect, useRef } from "react";
import {
  claimChunkReloadAttempt,
  errorDigest,
  isChunkLoadError,
} from "@/lib/chunk-load-error";

const ERROR_PAGE_CSS = `
html, body { margin: 0; min-height: 100%; }
body { background: #f5f1ed; color: #2b211a; font-family: system-ui, "Segoe UI", Roboto, Helvetica, Arial, sans-serif; }
.oh-error-page { box-sizing: border-box; min-height: 100vh; display: flex; align-items: center; justify-content: center; padding: 24px; }
.oh-error-card { box-sizing: border-box; width: 100%; max-width: 470px; background: #fff; border: 1px solid #e7ddd5; border-radius: 14px; padding: 30px 28px; box-shadow: 0 12px 38px rgba(80, 48, 24, 0.07); }
.oh-error-mark { display: grid; place-items: center; width: 42px; height: 42px; margin-bottom: 18px; border-radius: 11px; background: #fdf0e8; color: #c24a14; font-size: 21px; font-weight: 700; }
.oh-error-card h1 { margin: 0 0 10px; font-size: 25px; line-height: 1.25; font-weight: 650; letter-spacing: -0.01em; }
.oh-error-card p { margin: 0 0 16px; font-size: 14px; line-height: 1.6; color: #6b5a4e; }
.oh-error-actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 22px; }
.oh-error-actions button { min-height: 40px; padding: 0 16px; border-radius: 8px; font: inherit; font-size: 14px; font-weight: 600; cursor: pointer; }
.oh-error-reload { color: #fff; background: #c24a14; border: 1px solid #c24a14; }
.oh-error-retry { color: #3b2c21; background: #fff; border: 1px solid #d9ccc2; }
.oh-error-actions button:focus-visible { outline: 2px solid #c24a14; outline-offset: 2px; }
.oh-error-reference { margin: 20px 0 0; font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 12px; color: #85756a; word-break: break-all; }
@media (prefers-color-scheme: dark) {
  body { background: #16120f; color: #f4ede7; }
  .oh-error-card { background: #211b17; border-color: #3a2f28; box-shadow: none; }
  .oh-error-card p { color: #c9b9ad; }
  .oh-error-mark { background: #35261d; color: #f59a64; }
  .oh-error-reload { background: #d76127; border-color: #d76127; }
  .oh-error-retry { background: #2b231e; color: #f4ede7; border-color: #4a3b31; }
  .oh-error-reference { color: #a89688; }
}
`;

function currentSessionStorage(): Storage | null {
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}

export default function GlobalError({
  error,
  retry,
}: {
  error: unknown;
  retry: () => void;
}) {
  const checked = useRef(false);
  const chunkFailure = isChunkLoadError(error);
  const digest = errorDigest(error);

  useEffect(() => {
    console.error("Orithos page failed to load", error);
    if (checked.current) return;
    checked.current = true;
    // A deployment replaces content-hashed chunks. An old tab must reload once
    // to get the new build; a server-side failure also gets one clean retry.
    if (!isChunkLoadError(error) && !errorDigest(error)) return;
    if (claimChunkReloadAttempt(currentSessionStorage())) {
      window.location.reload();
    }
  }, [error]);

  return (
    <html lang="en-AU">
      <head>
        <title>This page couldn’t load · Orithos</title>
        <style dangerouslySetInnerHTML={{ __html: ERROR_PAGE_CSS }} />
      </head>
      <body>
        <main className="oh-error-page">
          <section className="oh-error-card" role="alert">
            <div className="oh-error-mark" aria-hidden="true">!</div>
            <h1>This page couldn’t load</h1>
            {chunkFailure ? (
              <p>
                Orithos was just updated. Reload to get the latest version and continue where you left off.
              </p>
            ) : digest ? (
              <p>
                Orithos may be updating or temporarily unavailable. Reload in a moment to try again. If it
                keeps happening, share the reference below with support.
              </p>
            ) : (
              <p>
                Something interrupted the page. Try again, or reload it. If it keeps happening, reload the
                page from a fresh tab.
              </p>
            )}
            <p>Your last action may already have completed — check its result before repeating it.</p>
            <div className="oh-error-actions">
              <button type="button" className="oh-error-reload" onClick={() => window.location.reload()}>
                Reload
              </button>
              <button type="button" className="oh-error-retry" onClick={() => retry()}>
                Try again
              </button>
            </div>
            {digest && <p className="oh-error-reference">Reference: {digest}</p>}
          </section>
        </main>
      </body>
    </html>
  );
}
