"use client";

import { useState } from "react";
import { CheckCircle2, Eye, EyeOff, KeyRound, LoaderCircle, PlugZap } from "lucide-react";
import { api, apiFailureMessage } from "@/lib/api";
import type { ShopfrontOverview } from "@/lib/shopfront-overview";
import { Modal } from "@/components/admin/Modal";
import {
  AUTH_MODE_LABELS,
  CONNECTION_LABELS,
  connectionTone,
} from "./shopfront-display";
import { ShopfrontStatusPill } from "./ShopfrontStatusPill";

const INPUT = "min-h-11 w-full rounded-md border border-[var(--oh-border)] bg-white px-3 py-2 text-sm text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]";
const PRIMARY = "inline-flex min-h-11 items-center justify-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50";
const SECONDARY = "inline-flex min-h-11 items-center justify-center rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50";

type TestResponse = {
  ok: boolean;
  authMode: string;
  outletCount: number | null;
};

export function ShopfrontConnectionDialog({
  overview,
  onClose,
  onChanged,
}: {
  overview: ShopfrontOverview;
  onClose: () => void;
  onChanged: () => void;
}) {
  const { connection } = overview;
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [busy, setBusy] = useState<"save" | "test" | null>(null);
  const [savedCredentials, setSavedCredentials] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [testResult, setTestResult] = useState<TestResponse | null>(null);

  const mode = connection.authMode;
  const configured = connection.configured || savedCredentials;
  const hasNewCredentials = username.trim().length > 0 && password.length > 0;
  const canTestSaved = connection.canTest && configured;
  const sourceName = overview.sourceLabel ? overview.sourceLabel.toUpperCase() : null;
  const targetName = overview.targetLabel.toUpperCase();
  const title = mode === "web_session" && !configured ? "Connect Shopfront" : "Shopfront connection";
  const canShowConnectionForm = (mode === "web_session" || mode === "oauth")
    && connection.state !== "not-mapped"
    && connection.state !== "unknown";

  async function testConnection(afterSave = false): Promise<void> {
    setBusy("test");
    setError(null);
    setTestResult(null);
    try {
      const result = await api.post<TestResponse>("/api/settings/integrations/shopfront/test", {});
      setTestResult(result);
      onChanged();
    } catch (cause) {
      const message = apiFailureMessage(
        cause,
        "The connection test failed. Try again in a moment.",
        "Your session expired. Sign in again.",
      );
      setError(afterSave
        ? `Sign-in details were saved, but the connection test failed. ${message}`
        : message);
    } finally {
      setBusy(null);
    }
  }

  async function saveAndTest(): Promise<void> {
    if (!hasNewCredentials || busy) return;
    setBusy("save");
    setError(null);
    setTestResult(null);
    try {
      await api.put("/api/settings/integrations/shopfront/credentials", {
        username: username.trim(),
        password,
      });
      setUsername("");
      setPassword("");
      setShowPassword(false);
      setSavedCredentials(true);
      onChanged();
      await testConnection(true);
    } catch (cause) {
      setError(apiFailureMessage(
        cause,
        "The Shopfront sign-in details couldn't be saved. Try again in a moment.",
        "Your session expired. Sign in again.",
      ));
      setBusy(null);
    }
  }

  function close() {
    if (busy) return;
    onClose();
  }

  return (
    <Modal title={title} onClose={close}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <p className="text-sm font-medium text-[var(--oh-text)]">
            Shopfront {sourceName ?? "—"} → Orithos {targetName}
          </p>
          <p className="mt-1 text-xs text-[var(--oh-muted)]">
            {AUTH_MODE_LABELS[mode] ?? "Shopfront connection"}
          </p>
        </div>
        <ShopfrontStatusPill
          label={CONNECTION_LABELS[connection.state]}
          tone={connectionTone(connection.state)}
        />
      </div>

      {connection.state === "not-mapped" ? (
        <p className="mt-5 rounded-lg border border-amber-200 bg-amber-50 px-3 py-3 text-sm leading-6 text-amber-950">
          This store isn&apos;t linked to a Shopfront source yet. An Orithos administrator needs to map it in the Shopfront crawler before you can connect or test it.
        </p>
      ) : null}

      {connection.state === "unknown" ? (
        <p className="mt-5 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-3 text-sm leading-6 text-[var(--oh-text-secondary)]">
          Connection details are unavailable right now. Close this dialog and refresh the page to try again.
        </p>
      ) : null}

      {connection.state === "authorization-needed" ? (
        <p className="mt-5 rounded-lg border border-rose-200 bg-rose-50 px-3 py-3 text-sm leading-6 text-rose-900">
          Shopfront authorisation needs renewal. An Orithos administrator must reconnect this source in the Shopfront crawler.
        </p>
      ) : null}

      {mode === "oauth" && connection.state !== "not-mapped" && connection.state !== "unknown" ? (
        <div className="mt-5 grid gap-4">
          <p className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-3 text-sm leading-6 text-[var(--oh-text-secondary)]">
            Shopfront signs this store in with its own authorisation. There&apos;s no Shopfront password to enter here.
          </p>
          {testResult ? (
            <p role="status" className="flex items-start gap-2 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2.5 text-sm leading-6 text-emerald-800">
              <CheckCircle2 size={17} className="mt-0.5 shrink-0" aria-hidden="true" />
              <span>Connection verified.</span>
            </p>
          ) : null}
          {error ? (
            <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2.5 text-sm leading-6 text-rose-900">
              {error}
            </p>
          ) : null}
          <div className="flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:justify-end">
            <button type="button" className={`${SECONDARY} w-full sm:w-auto`} disabled={busy !== null} onClick={close}>
              Close
            </button>
            {connection.state !== "authorization-needed" ? (
              <button
                type="button"
                className={`${PRIMARY} w-full sm:w-auto`}
                disabled={busy !== null}
                onClick={() => void testConnection()}
              >
                {busy === "test"
                  ? <LoaderCircle size={16} className="animate-spin" aria-hidden="true" />
                  : <PlugZap size={16} aria-hidden="true" />}
                {busy === "test" ? "Testing…" : "Test connection"}
              </button>
            ) : null}
          </div>
          <p className="text-xs leading-5 text-[var(--oh-muted)]">
            A successful test verifies Shopfront access and the store mapping. It doesn&apos;t run a sync or change your data.
          </p>
        </div>
      ) : null}

      {mode === "web_session" && connection.state !== "not-mapped" && connection.state !== "unknown" ? (
        <form
          className="mt-5 grid gap-4"
          onSubmit={(event) => {
            event.preventDefault();
            void saveAndTest();
          }}
        >
          <div className="grid gap-1">
            <p className="text-sm leading-6 text-[var(--oh-text-secondary)]">
              {connection.state === "sign-in-failed"
                ? "The saved sign-in didn't work. Test it again, or enter a new username and password."
                : connection.state === "untested"
                  ? "The sign-in details are saved. Test them to confirm Shopfront accepts them, or replace them below."
                  : configured
                    ? "Enter a new username and password only if you need to replace the saved Shopfront sign-in."
                    : "Enter the Shopfront account for this store. Orithos uses it only to read your Shopfront data."}
            </p>
            <p className="text-xs text-[var(--oh-muted)]">
              The password is stored encrypted by the Shopfront crawler and isn&apos;t shown again.
            </p>
          </div>

          <label className="grid gap-1.5 text-sm" htmlFor="shopfront-username">
            <span className="font-medium text-[var(--oh-text)]">Shopfront username</span>
            <input
              id="shopfront-username"
              className={INPUT}
              type="text"
              autoComplete="username"
              value={username}
              onChange={(event) => setUsername(event.target.value)}
              disabled={busy !== null}
            />
          </label>

          <div className="grid gap-1.5 text-sm">
            <label className="font-medium text-[var(--oh-text)]" htmlFor="shopfront-password">
              Shopfront password
            </label>
            <span className="relative block">
              <input
                id="shopfront-password"
                className={`${INPUT} pr-12`}
                type={showPassword ? "text" : "password"}
                autoComplete="current-password"
                value={password}
                onChange={(event) => setPassword(event.target.value)}
                disabled={busy !== null}
              />
              <button
                type="button"
                aria-label={showPassword ? "Hide Shopfront password" : "Show Shopfront password"}
                aria-pressed={showPassword}
                onClick={() => setShowPassword((value) => !value)}
                disabled={busy !== null}
                className="absolute inset-y-0 right-0 grid w-11 place-items-center rounded-r-md text-[var(--oh-muted)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)] disabled:opacity-50"
              >
                {showPassword
                  ? <EyeOff size={17} aria-hidden="true" />
                  : <Eye size={17} aria-hidden="true" />}
              </button>
            </span>
          </div>

          {(username.length > 0 || password.length > 0) && !hasNewCredentials ? (
            <p className="text-xs text-[var(--oh-muted)]">
              Enter both the username and password to save a new sign-in.
            </p>
          ) : null}

          {error ? (
            <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2.5 text-sm leading-6 text-rose-900">
              {error}
            </p>
          ) : null}

          {testResult ? (
            <p role="status" className="flex items-start gap-2 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2.5 text-sm leading-6 text-emerald-800">
              <CheckCircle2 size={17} className="mt-0.5 shrink-0" aria-hidden="true" />
              <span>
                Connection verified{testResult.outletCount !== null
                  ? ` · ${testResult.outletCount} ${testResult.outletCount === 1 ? "outlet" : "outlets"} available`
                  : ""}.
              </span>
            </p>
          ) : null}

          <div className="flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:justify-end">
            <button type="button" className={`${SECONDARY} w-full sm:w-auto`} disabled={busy !== null} onClick={close}>
              Close
            </button>
            {hasNewCredentials ? (
              <button type="submit" className={`${PRIMARY} w-full sm:w-auto`} disabled={busy !== null}>
                {busy !== null
                  ? <LoaderCircle size={16} className="animate-spin" aria-hidden="true" />
                  : <KeyRound size={16} aria-hidden="true" />}
                {busy === "save" ? "Saving…" : busy === "test" ? "Testing…" : "Save and test"}
              </button>
            ) : canTestSaved ? (
              <button
                type="button"
                className={`${PRIMARY} w-full sm:w-auto`}
                disabled={busy !== null}
                onClick={() => void testConnection()}
              >
                {busy === "test"
                  ? <LoaderCircle size={16} className="animate-spin" aria-hidden="true" />
                  : <PlugZap size={16} aria-hidden="true" />}
                {busy === "test" ? "Testing…" : "Test saved connection"}
              </button>
            ) : (
              <button type="submit" className={`${PRIMARY} w-full sm:w-auto`} disabled>
                <KeyRound size={16} aria-hidden="true" />
                Save and test
              </button>
            )}
          </div>
          <p className="text-xs leading-5 text-[var(--oh-muted)]">
            A successful test verifies Shopfront access and the store mapping. It doesn&apos;t run a sync or change your data.
          </p>
        </form>
      ) : null}

      {mode === "unknown" && connection.state !== "not-mapped" && connection.state !== "unknown" ? (
        <p className="mt-5 rounded-lg border border-amber-200 bg-amber-50 px-3 py-3 text-sm leading-6 text-amber-950">
          This Shopfront source uses a connection method this page can&apos;t edit. Ask an Orithos administrator to check the crawler configuration.
        </p>
      ) : null}

      {!canShowConnectionForm ? (
        <div className="mt-4 flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:justify-end">
          <button type="button" className={`${SECONDARY} w-full sm:w-auto`} disabled={busy !== null} onClick={close}>
            Close
          </button>
        </div>
      ) : null}
    </Modal>
  );
}
