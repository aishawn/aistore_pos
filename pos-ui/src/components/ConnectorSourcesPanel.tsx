"use client";

import { useCallback, useEffect, useState } from "react";
import { api, apiFailureMessage } from "@/lib/api";

type CredentialField = {
  key: string;
  label: string;
  type?: string;
  required?: boolean;
};

type AdapterField = {
  path: string;
  label: string;
  type: string;
  required?: boolean;
  section?: string;
  hint?: string;
  placeholder?: string;
  options?: string[];
  default?: string;
  strategies?: string[];
  dataset?: string;
};

type AdapterStrategy = { key: string; label: string; description?: string };
type AdapterDataset = { key: string; label: string };

type AdapterManifest = {
  key: string;
  version: number;
  name: string;
  description?: string;
  strategies: AdapterStrategy[];
  datasets: AdapterDataset[];
  credentialFields: CredentialField[];
  configFields: AdapterField[];
};

type Timestamp = string | number | null | undefined;

type RunView = {
  id: number;
  trigger: string;
  status: string;
  attempt: number;
  errorCode?: string | null;
  errorMessage?: string | null;
  summary?: unknown;
  createdAt?: Timestamp;
  startedAt?: Timestamp;
  finishedAt?: Timestamp;
  nextAttemptAt?: Timestamp;
};

type ConnectorSource = {
  id: number;
  name: string;
  adapterKey: string;
  adapterVersion: number;
  strategy: string;
  baseUrl: string;
  config: Record<string, unknown>;
  datasets: string[];
  intervalMinutes: number;
  status: string;
  credentialConfigured: boolean;
  testPassedAt?: Timestamp;
  lastTestStatus?: string | null;
  nextRunAt?: Timestamp;
  lastSuccessAt?: Timestamp;
  lastStatus?: string | null;
  lastErrorCode?: string | null;
  lastRun?: RunView | null;
};

type FormState = {
  id: number | null;
  name: string;
  adapterKey: string;
  strategy: string;
  baseUrl: string;
  intervalMinutes: string;
  datasets: string[];
  configValues: Record<string, string>;
  credentialValues: Record<string, string>;
};

const INPUT =
  "min-h-10 w-full rounded-md border border-[var(--oh-border)] bg-white px-3 py-2 text-sm text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]";
const PRIMARY =
  "inline-flex min-h-10 items-center justify-center rounded-md bg-[var(--oh-primary)] px-3 py-2 text-sm font-semibold text-white disabled:cursor-not-allowed disabled:opacity-50";
const SECONDARY =
  "inline-flex min-h-10 items-center justify-center rounded-md border border-[var(--oh-border)] bg-white px-3 py-2 text-sm font-semibold text-[var(--oh-text)] disabled:cursor-not-allowed disabled:opacity-50";
const DANGER =
  "inline-flex min-h-10 items-center justify-center rounded-md border border-red-300 bg-white px-3 py-2 text-sm font-semibold text-red-700 disabled:cursor-not-allowed disabled:opacity-50";

function formatTime(value: Timestamp): string {
  if (value === null || value === undefined || value === "") return "—";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString();
}

function fieldApplies(field: AdapterField, strategy: string, datasets: string[]): boolean {
  if (field.strategies && !field.strategies.includes(strategy)) return false;
  if (field.dataset && !datasets.includes(field.dataset)) return false;
  return true;
}

function getNested(root: unknown, path: string): unknown {
  let current = root;
  for (const part of path.split(".")) {
    if (!current || typeof current !== "object" || Array.isArray(current)) return undefined;
    current = (current as Record<string, unknown>)[part];
  }
  return current;
}

function setNested(root: Record<string, unknown>, path: string, value: unknown): void {
  const parts = path.split(".");
  let current = root;
  for (const part of parts.slice(0, -1)) {
    const next = current[part];
    if (!next || typeof next !== "object" || Array.isArray(next)) {
      current[part] = {};
    }
    current = current[part] as Record<string, unknown>;
  }
  current[parts[parts.length - 1]] = value;
}

function defaultForm(adapter: AdapterManifest): FormState {
  const configValues: Record<string, string> = {};
  for (const field of adapter.configFields) {
    configValues[field.path] = field.type === "json" ? "" : (field.default ?? "");
  }
  const credentialValues: Record<string, string> = {};
  for (const field of adapter.credentialFields) credentialValues[field.key] = "";
  return {
    id: null,
    name: "",
    adapterKey: adapter.key,
    strategy: adapter.strategies[0]?.key ?? "",
    baseUrl: "",
    intervalMinutes: "60",
    datasets: adapter.datasets.length ? [adapter.datasets[0].key] : [],
    configValues,
    credentialValues,
  };
}

function editForm(source: ConnectorSource, adapter: AdapterManifest): FormState {
  const configValues: Record<string, string> = {};
  for (const field of adapter.configFields) {
    const raw = getNested(source.config, field.path);
    if (field.type === "json") {
      configValues[field.path] = raw === undefined || raw === null ? "" : JSON.stringify(raw, null, 2);
    } else {
      configValues[field.path] =
        raw === undefined || raw === null ? (field.default ?? "") : String(raw);
    }
  }
  const credentialValues: Record<string, string> = {};
  for (const field of adapter.credentialFields) credentialValues[field.key] = "";
  return {
    id: source.id,
    name: source.name,
    adapterKey: source.adapterKey,
    strategy: source.strategy,
    baseUrl: source.baseUrl,
    intervalMinutes: String(source.intervalMinutes),
    datasets: [...source.datasets],
    configValues,
    credentialValues,
  };
}

function summaryText(summary: unknown): string {
  if (!summary || typeof summary !== "object" || Array.isArray(summary)) return "";
  const parts: string[] = [];
  for (const [key, value] of Object.entries(summary as Record<string, unknown>)) {
    if (key === "test") continue;
    if (value && typeof value === "object" && !Array.isArray(value)) {
      const records = (value as Record<string, unknown>).records;
      parts.push(typeof records === "number" ? `${key}: ${records}` : key);
    } else {
      parts.push(key);
    }
  }
  return parts.join(" · ");
}

export function ConnectorSourcesPanel({ canManage }: { canManage: boolean }) {
  const [adapters, setAdapters] = useState<AdapterManifest[]>([]);
  const [sources, setSources] = useState<ConnectorSource[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);
  const [saving, setSaving] = useState(false);
  const [form, setForm] = useState<FormState | null>(null);
  const [runsSourceId, setRunsSourceId] = useState<number | null>(null);
  const [runsBySource, setRunsBySource] = useState<Record<number, RunView[]>>({});

  const refresh = useCallback(
    async (silent = false) => {
      if (!canManage) return;
      try {
        const [adapterList, sourceList] = await Promise.all([
          api.get<AdapterManifest[]>("/api/integrations/connectors/adapters"),
          api.get<ConnectorSource[]>("/api/integrations/connectors/sources"),
        ]);
        setAdapters(adapterList);
        setSources(sourceList);
        setLoadError(null);
      } catch (cause) {
        if (!silent) {
          setLoadError(
            apiFailureMessage(
              cause,
              "Data sources could not be loaded.",
              "Your session expired. Sign in again.",
            ),
          );
        }
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [canManage],
  );

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const hasPending =
    sources.some(
      (source) =>
        source.lastRun?.status === "QUEUED" || source.lastRun?.status === "RUNNING",
    ) ||
    (runsSourceId !== null && (runsBySource[runsSourceId] ?? []).some((run) => run.status === "QUEUED" || run.status === "RUNNING"));

  useEffect(() => {
    if (!hasPending) return;
    const timer = window.setInterval(() => {
      void refresh(true);
      if (runsSourceId !== null) void loadRuns(runsSourceId, true);
    }, 4000);
    return () => window.clearInterval(timer);
  }, [hasPending, refresh, runsSourceId]);

  async function loadRuns(sourceId: number, silent = false) {
    try {
      const list = await api.get<RunView[]>(
        `/api/integrations/connectors/sources/${sourceId}/runs`,
      );
      setRunsBySource((previous) => ({ ...previous, [sourceId]: list }));
    } catch (cause) {
      if (!silent) {
        setActionError(
          apiFailureMessage(
            cause,
            "Sync history could not be loaded.",
            "Your session expired. Sign in again.",
          ),
        );
      }
    }
  }

  function openCreate() {
    if (adapters.length === 0) {
      setActionError("No connector adapters are available.");
      return;
    }
    setFormError(null);
    setForm(defaultForm(adapters[0]));
  }

  function openEdit(source: ConnectorSource) {
    const adapter = adapters.find((item) => item.key === source.adapterKey);
    if (!adapter) {
      setActionError("This source uses an adapter that this page does not know about.");
      return;
    }
    setFormError(null);
    setForm(editForm(source, adapter));
  }

  function updateForm(patch: Partial<FormState>) {
    setForm((previous) => (previous ? { ...previous, ...patch } : previous));
  }

  function changeAdapter(adapterKey: string) {
    const adapter = adapters.find((item) => item.key === adapterKey);
    setForm((previous) => {
      if (!previous) return previous;
      if (!adapter) return { ...previous, adapterKey };
      const next = defaultForm(adapter);
      return { ...next, id: previous.id, name: previous.name, baseUrl: previous.baseUrl };
    });
  }

  function toggleDataset(key: string, checked: boolean) {
    setForm((previous) => {
      if (!previous) return previous;
      const next = checked
        ? Array.from(new Set([...previous.datasets, key]))
        : previous.datasets.filter((item) => item !== key);
      return { ...previous, datasets: next };
    });
  }

  async function save() {
    if (!form || saving) return;
    const adapter = adapters.find((item) => item.key === form.adapterKey);
    if (!adapter) {
      setFormError("Choose a connector adapter.");
      return;
    }
    if (form.name.trim() === "") {
      setFormError("A source name is required.");
      return;
    }
    if (form.baseUrl.trim() === "") {
      setFormError("A site URL is required.");
      return;
    }
    if (form.datasets.length === 0) {
      setFormError("Select at least one dataset.");
      return;
    }
    const interval = Number.parseInt(form.intervalMinutes, 10);
    if (!Number.isFinite(interval) || interval < 15 || interval > 10080) {
      setFormError("The sync interval must be between 15 and 10080 minutes.");
      return;
    }
    const config: Record<string, unknown> = {};
    for (const field of adapter.configFields) {
      if (!fieldApplies(field, form.strategy, form.datasets)) continue;
      const raw = (form.configValues[field.path] ?? "").trim();
      if (raw === "") continue;
      if (field.type === "json") {
        let parsed: unknown;
        try {
          parsed = JSON.parse(raw);
        } catch {
          setFormError(`${field.label} is not valid JSON.`);
          return;
        }
        setNested(config, field.path, parsed);
      } else {
        setNested(config, field.path, raw);
      }
    }
    const credential: Record<string, string> = {};
    let hasCredentialInput = false;
    for (const field of adapter.credentialFields) {
      const raw = form.credentialValues[field.key] ?? "";
      if (raw !== "") {
        credential[field.key] = raw;
        hasCredentialInput = true;
      }
    }
    if (hasCredentialInput) {
      for (const field of adapter.credentialFields) {
        if (field.required && !(credential[field.key] ?? "").trim()) {
          setFormError(`${field.label} is required when changing credentials.`);
          return;
        }
      }
    } else if (form.id === null) {
      setFormError("Enter the username and password.");
      return;
    }
    const body: Record<string, unknown> = {
      name: form.name.trim(),
      adapterKey: form.adapterKey,
      strategy: form.strategy,
      baseUrl: form.baseUrl.trim(),
      config,
      datasets: form.datasets,
      intervalMinutes: interval,
    };
    if (hasCredentialInput) body.credential = credential;
    setSaving(true);
    setFormError(null);
    try {
      if (form.id === null) {
        await api.post("/api/integrations/connectors/sources", body);
      } else {
        await api.put(`/api/integrations/connectors/sources/${form.id}`, body);
      }
      setForm(null);
      await refresh(true);
    } catch (cause) {
      setFormError(
        apiFailureMessage(
          cause,
          "The data source could not be saved.",
          "Your session expired. Sign in again.",
        ),
      );
    } finally {
      setSaving(false);
    }
  }

  async function act(source: ConnectorSource, action: "test" | "sync" | "pause" | "resume") {
    setBusyId(source.id);
    setActionError(null);
    try {
      await api.post(`/api/integrations/connectors/sources/${source.id}/${action}`);
      await refresh(true);
      if (runsSourceId === source.id) await loadRuns(source.id, true);
    } catch (cause) {
      setActionError(
        apiFailureMessage(
          cause,
          "The action could not be queued.",
          "Your session expired. Sign in again.",
        ),
      );
    } finally {
      setBusyId(null);
    }
  }

  async function remove(source: ConnectorSource) {
    if (
      !window.confirm(
        `Delete "${source.name}"? Its saved credentials and staging rows are removed. Data already imported into the ledger is not deleted.`,
      )
    ) {
      return;
    }
    setBusyId(source.id);
    setActionError(null);
    try {
      await api.del(`/api/integrations/connectors/sources/${source.id}`);
      if (runsSourceId === source.id) setRunsSourceId(null);
      await refresh(true);
    } catch (cause) {
      setActionError(
        apiFailureMessage(
          cause,
          "The data source could not be deleted.",
          "Your session expired. Sign in again.",
        ),
      );
    } finally {
      setBusyId(null);
    }
  }

  async function toggleRuns(source: ConnectorSource) {
    if (runsSourceId === source.id) {
      setRunsSourceId(null);
      return;
    }
    setRunsSourceId(source.id);
    await loadRuns(source.id);
  }

  if (!canManage) {
    return (
      <section className="mt-8">
        <h2 className="text-lg font-semibold text-[var(--oh-text)]">Data sources</h2>
        <p className="mt-2 text-sm text-[var(--oh-muted)]">
          Integrations permission is required to manage data sources.
        </p>
      </section>
    );
  }

  const currentAdapter = form
    ? adapters.find((item) => item.key === form.adapterKey)
    : undefined;
  const adapterStrategies = currentAdapter?.strategies ?? [];
  const currentStrategy = adapterStrategies.find((item) => item.key === form?.strategy);
  const currentStrategyDescription = currentStrategy?.description ?? "";
  const sections: { title: string; fields: AdapterField[] }[] = [];
  if (form && currentAdapter) {
    for (const field of currentAdapter.configFields) {
      if (!fieldApplies(field, form.strategy, form.datasets)) continue;
      const title = field.section ?? "Settings";
      let section = sections.find((item) => item.title === title);
      if (!section) {
        section = { title, fields: [] };
        sections.push(section);
      }
      section.fields.push(field);
    }
  }

  return (
    <section className="mt-8">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-lg font-semibold text-[var(--oh-text)]">Data sources</h2>
          <p className="mt-1 max-w-3xl text-sm text-[var(--oh-muted)]">
            Connect an upstream store portal with a username and password. A read-only runner
            logs in, collects the selected datasets on the configured interval, and stages them
            for review. Store pages and the ledger are not changed by a scraping run.
          </p>
        </div>
        {!form && (
          <button type="button" className={PRIMARY} onClick={openCreate} disabled={loading || adapters.length === 0}>
            Add data source
          </button>
        )}
      </div>

      {loadError && (
        <div role="alert" className="mt-3 rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-900">
          {loadError}
        </div>
      )}
      {actionError && (
        <div role="alert" className="mt-3 rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-900">
          {actionError}
        </div>
      )}

      {form && currentAdapter && (
        <form
          className="mt-4 grid max-w-3xl gap-4 rounded-xl border border-[var(--oh-border)] bg-white p-5"
          onSubmit={(event) => {
            event.preventDefault();
            void save();
          }}
        >
          <div className="flex items-center justify-between gap-3">
            <h3 className="text-base font-semibold text-[var(--oh-text)]">
              {form.id === null ? "Add data source" : "Edit data source"}
            </h3>
            <button type="button" className={SECONDARY} onClick={() => setForm(null)} disabled={saving}>
              Cancel
            </button>
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            <label className="grid gap-1 text-sm">
              <span className="font-medium text-[var(--oh-text)]">Name</span>
              <input
                className={INPUT}
                value={form.name}
                onChange={(event) => updateForm({ name: event.target.value })}
                placeholder="Portland store portal"
                maxLength={120}
                required
              />
            </label>
            <label className="grid gap-1 text-sm">
              <span className="font-medium text-[var(--oh-text)]">Sync interval (minutes)</span>
              <input
                className={INPUT}
                type="number"
                min={15}
                max={10080}
                step={1}
                value={form.intervalMinutes}
                onChange={(event) => updateForm({ intervalMinutes: event.target.value })}
                required
              />
              <span className="text-xs text-[var(--oh-muted)]">Between 15 minutes and 7 days.</span>
            </label>
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            <label className="grid gap-1 text-sm">
              <span className="font-medium text-[var(--oh-text)]">Adapter</span>
              <select
                className={INPUT}
                value={form.adapterKey}
                onChange={(event) => changeAdapter(event.target.value)}
              >
                {adapters.map((adapter) => (
                  <option key={adapter.key} value={adapter.key}>
                    {adapter.name}
                  </option>
                ))}
              </select>
            </label>
            <label className="grid gap-1 text-sm">
              <span className="font-medium text-[var(--oh-text)]">Connection method</span>
              <select
                className={INPUT}
                value={form.strategy}
                onChange={(event) => updateForm({ strategy: event.target.value })}
              >
                {adapterStrategies.map((strategy) => (
                  <option key={strategy.key} value={strategy.key}>
                    {strategy.label}
                  </option>
                ))}
              </select>
              {currentStrategyDescription && (
                <span className="text-xs text-[var(--oh-muted)]">{currentStrategyDescription}</span>
              )}
            </label>
          </div>

          <label className="grid gap-1 text-sm">
            <span className="font-medium text-[var(--oh-text)]">Site URL</span>
            <input
              className={INPUT}
              value={form.baseUrl}
              onChange={(event) => updateForm({ baseUrl: event.target.value })}
              placeholder="https://portal.example.com"
              required
            />
            <span className="text-xs text-[var(--oh-muted)]">
              Use the store-owned portal you are authorized to read. Private and local network
              addresses are rejected.
            </span>
          </label>

          <fieldset className="grid gap-2">
            <legend className="text-sm font-medium text-[var(--oh-text)]">Sign-in credentials</legend>
            <p className="text-xs text-[var(--oh-muted)]">
              {form.id === null
                ? "Stored encrypted and never shown again."
                : "Saved. Leave both fields blank to keep the current credentials."}
            </p>
            <div className="grid gap-3 sm:grid-cols-2">
              {currentAdapter.credentialFields.map((field) => (
                <label key={field.key} className="grid gap-1 text-sm">
                  <span className="font-medium text-[var(--oh-text)]">{field.label}</span>
                  <input
                    className={INPUT}
                    type={field.type === "password" ? "password" : "text"}
                    autoComplete={field.type === "password" ? "new-password" : "off"}
                    value={form.credentialValues[field.key] ?? ""}
                    onChange={(event) =>
                      updateForm({
                        credentialValues: {
                          ...form.credentialValues,
                          [field.key]: event.target.value,
                        },
                      })
                    }
                    required={form.id === null && field.required === true}
                  />
                </label>
              ))}
            </div>
          </fieldset>

          <fieldset className="grid gap-2">
            <legend className="text-sm font-medium text-[var(--oh-text)]">Datasets</legend>
            <div className="flex flex-wrap gap-4">
              {currentAdapter.datasets.map((dataset) => (
                <label key={dataset.key} className="inline-flex items-center gap-2 text-sm text-[var(--oh-text)]">
                  <input
                    type="checkbox"
                    checked={form.datasets.includes(dataset.key)}
                    onChange={(event) => toggleDataset(dataset.key, event.target.checked)}
                  />
                  {dataset.label}
                </label>
              ))}
            </div>
          </fieldset>

          {sections.map((section) => (
            <fieldset key={section.title} className="grid gap-3 border-t border-[var(--oh-border)] pt-4">
              <legend className="text-sm font-semibold text-[var(--oh-text)]">{section.title}</legend>
              {section.fields.map((field) => {
                const inputId = `connector-${field.path.replace(/[^a-zA-Z0-9]+/g, "-")}`;
                const value = form.configValues[field.path] ?? "";
                const hint = field.hint ? (
                  <span className="text-xs text-[var(--oh-muted)]">{field.hint}</span>
                ) : null;
                if (field.type === "json") {
                  return (
                    <label key={field.path} htmlFor={inputId} className="grid gap-1 text-sm">
                      <span className="font-medium text-[var(--oh-text)]">
                        {field.label}
                        {field.required ? " *" : ""}
                      </span>
                      <textarea
                        id={inputId}
                        className={`${INPUT} min-h-24 font-mono text-xs`}
                        value={value}
                        placeholder={field.placeholder}
                        onChange={(event) =>
                          updateForm({
                            configValues: {
                              ...form.configValues,
                              [field.path]: event.target.value,
                            },
                          })
                        }
                      />
                      {hint}
                    </label>
                  );
                }
                if (field.type === "select") {
                  return (
                    <label key={field.path} htmlFor={inputId} className="grid gap-1 text-sm">
                      <span className="font-medium text-[var(--oh-text)]">
                        {field.label}
                        {field.required ? " *" : ""}
                      </span>
                      <select
                        id={inputId}
                        className={INPUT}
                        value={value}
                        onChange={(event) =>
                          updateForm({
                            configValues: {
                              ...form.configValues,
                              [field.path]: event.target.value,
                            },
                          })
                        }
                      >
                        {(field.options ?? []).map((option) => (
                          <option key={option} value={option}>
                            {option}
                          </option>
                        ))}
                      </select>
                      {hint}
                    </label>
                  );
                }
                return (
                  <label key={field.path} htmlFor={inputId} className="grid gap-1 text-sm">
                    <span className="font-medium text-[var(--oh-text)]">
                      {field.label}
                      {field.required ? " *" : ""}
                    </span>
                    <input
                      id={inputId}
                      className={INPUT}
                      value={value}
                      placeholder={field.placeholder}
                      onChange={(event) =>
                        updateForm({
                          configValues: {
                            ...form.configValues,
                            [field.path]: event.target.value,
                          },
                        })
                      }
                    />
                    {hint}
                  </label>
                );
              })}
            </fieldset>
          ))}

          {formError && (
            <div role="alert" className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-900">
              {formError}
            </div>
          )}
          <div className="flex flex-wrap gap-2">
            <button type="submit" className={PRIMARY} disabled={saving}>
              {saving ? "Saving…" : form.id === null ? "Save data source" : "Save changes"}
            </button>
            <button type="button" className={SECONDARY} onClick={() => setForm(null)} disabled={saving}>
              Cancel
            </button>
          </div>
          <p className="text-xs text-[var(--oh-muted)]">
            Saving a new source starts it as a draft. Use Test connection, then Enable. Changing
            the site, method, settings or credentials requires another successful test.
          </p>
        </form>
      )}

      <div className="mt-4 grid gap-3">
        {loading && !form && (
          <p className="text-sm text-[var(--oh-muted)]">Loading data sources…</p>
        )}
        {!loading && sources.length === 0 && !form && (
          <p className="rounded-lg border border-dashed border-[var(--oh-border)] px-4 py-6 text-sm text-[var(--oh-muted)]">
            No data sources yet. Add one to sync an upstream store portal on a schedule.
          </p>
        )}
        {sources.map((source) => {
          const busy = busyId === source.id;
          const adapter = adapters.find((item) => item.key === source.adapterKey);
          const lastRun = source.lastRun;
          const summary = summaryText(lastRun?.summary);
          const runs = runsBySource[source.id] ?? [];
          return (
            <article
              key={source.id}
              className="rounded-xl border border-[var(--oh-border)] bg-white p-4"
            >
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <h3 className="text-base font-semibold text-[var(--oh-text)]">{source.name}</h3>
                    <span className="rounded-full border border-[var(--oh-border)] px-2 py-0.5 text-xs font-medium text-[var(--oh-text-secondary)]">
                      {source.status === "ACTIVE" ? "Enabled" : source.status === "PAUSED" ? "Paused" : "Draft"}
                    </span>
                    {!source.credentialConfigured && (
                      <span className="text-xs text-amber-700">Credentials missing</span>
                    )}
                  </div>
                  <p className="mt-1 break-all text-sm text-[var(--oh-text-secondary)]">
                    {source.baseUrl}
                  </p>
                  <p className="mt-1 text-xs text-[var(--oh-muted)]">
                    {adapter?.name ?? source.adapterKey} · {source.strategy} · every {source.intervalMinutes} min ·{" "}
                    {source.datasets.join(", ") || "no datasets"}
                  </p>
                  <p className="mt-1 text-xs text-[var(--oh-muted)]">
                    Last success: {formatTime(source.lastSuccessAt)} · Next run:{" "}
                    {formatTime(source.nextRunAt)} · Test:{" "}
                    {source.testPassedAt ? `passed ${formatTime(source.testPassedAt)}` : "not passed"}
                  </p>
                  {source.lastStatus && !source.lastRun && (
                    <p className="mt-1 text-xs text-[var(--oh-muted)]">
                      Last status: {source.lastStatus}
                    </p>
                  )}
                  {lastRun && (
                    <p className="mt-1 text-xs text-[var(--oh-muted)]">
                      Latest run #{lastRun.id}: {lastRun.status}
                      {summary ? ` · ${summary}` : ""}
                      {lastRun.errorCode ? ` · ${lastRun.errorCode}` : ""}
                    </p>
                  )}
                  {lastRun?.errorMessage && (
                    <p className="mt-1 text-xs text-amber-800">{lastRun.errorMessage}</p>
                  )}
                </div>
                <div className="flex flex-wrap gap-2">
                  {source.status === "ACTIVE" ? (
                    <button
                      type="button"
                      className={SECONDARY}
                      disabled={busy}
                      onClick={() => void act(source, "pause")}
                    >
                      Pause
                    </button>
                  ) : (
                    <button
                      type="button"
                      className={SECONDARY}
                      disabled={busy || !source.testPassedAt}
                      title={source.testPassedAt ? undefined : "Test the connection successfully first."}
                      onClick={() => void act(source, "resume")}
                    >
                      Enable
                    </button>
                  )}
                  <button
                    type="button"
                    className={SECONDARY}
                    disabled={busy}
                    onClick={() => void act(source, "test")}
                  >
                    Test connection
                  </button>
                  <button
                    type="button"
                    className={SECONDARY}
                    disabled={busy || source.status !== "ACTIVE" || !source.testPassedAt}
                    title={source.status === "ACTIVE" ? undefined : "Enable the source before syncing."}
                    onClick={() => void act(source, "sync")}
                  >
                    Sync now
                  </button>
                  <button
                    type="button"
                    className={SECONDARY}
                    disabled={busy || !adapter}
                    title={!adapter ? "This adapter is not available on this page." : undefined}
                    onClick={() => openEdit(source)}
                  >
                    Edit
                  </button>
                  <button
                    type="button"
                    className={SECONDARY}
                    disabled={busy}
                    onClick={() => void toggleRuns(source)}
                  >
                    {runsSourceId === source.id ? "Hide runs" : "Runs"}
                  </button>
                  <button
                    type="button"
                    className={DANGER}
                    disabled={busy}
                    onClick={() => void remove(source)}
                  >
                    Delete
                  </button>
                </div>
              </div>
              {runsSourceId === source.id && (
                <div className="mt-3 overflow-x-auto border-t border-[var(--oh-border)] pt-3">
                  {runs.length === 0 ? (
                    <p className="text-xs text-[var(--oh-muted)]">No runs recorded yet.</p>
                  ) : (
                    <table className="w-full text-left text-xs">
                      <thead className="text-[var(--oh-muted)]">
                        <tr>
                          <th className="py-1 pr-3 font-medium">Run</th>
                          <th className="py-1 pr-3 font-medium">Trigger</th>
                          <th className="py-1 pr-3 font-medium">Status</th>
                          <th className="py-1 pr-3 font-medium">Records</th>
                          <th className="py-1 pr-3 font-medium">Finished</th>
                          <th className="py-1 font-medium">Detail</th>
                        </tr>
                      </thead>
                      <tbody>
                        {runs.map((run) => (
                          <tr key={run.id} className="border-t border-[var(--oh-border)]">
                            <td className="py-1 pr-3">#{run.id}</td>
                            <td className="py-1 pr-3">{run.trigger}</td>
                            <td className="py-1 pr-3">{run.status}</td>
                            <td className="py-1 pr-3">{summaryText(run.summary) || "—"}</td>
                            <td className="py-1 pr-3">{formatTime(run.finishedAt)}</td>
                            <td className="py-1">
                              {run.errorCode ? `${run.errorCode}: ` : ""}
                              {run.errorMessage ?? ""}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  )}
                </div>
              )}
            </article>
          );
        })}
      </div>
    </section>
  );
}
