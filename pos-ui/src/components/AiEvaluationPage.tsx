"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { AlertTriangle, RefreshCw } from "lucide-react";
import { api, apiFailureMessage } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { parseEvaluationBundle, type EvaluationBundle, type BundleModuleKey } from "@/lib/ai-evaluation-bundle";
import { evaluationGateStatus, evaluationStatusFromEvidence, evaluationStatusLabel, type EvaluationGateStatus } from "@/lib/ai-evaluation-gates";

type DecisionType = "REPLENISHMENT" | "PRICING";
type ModuleKey = "DATA_QUALITY" | "FORECAST" | "REPLENISHMENT" | "PRICING";
type FeedbackAction = "ACCEPTED" | "ADJUSTED" | "REJECTED";
type Snapshot = {
  id: string;
  type: DecisionType;
  source?: string;
  sourceVersion?: string;
  dataAsOf: string;
  computedAt: string;
  shadowBusinessDate?: string | null;
  configVersion: string;
  status: string;
  decision: unknown;
  dataQuality: unknown;
  feedbackAudit: unknown;
};

const decisionLabels: Record<DecisionType, string> = {
  REPLENISHMENT: "补货",
  PRICING: "定价",
};

const moduleLabels: Record<ModuleKey, string> = {
  DATA_QUALITY: "数据质量",
  FORECAST: "销量预测",
  REPLENISHMENT: "补货回放",
  PRICING: "定价复核",
};

const bundleModuleLabels: Record<BundleModuleKey, string> = {
  dataQuality: "数据质量",
  forecast: "销量预测",
  replenishment: "补货回放",
  pricing: "定价复核",
};

export function AiEvaluationPage() {
  const { ready, hasPermission } = useAuth();
  const canReplenish = hasPermission("stock.replenishment");
  const canPrice = hasPermission("ai.price_suggestions");
  const visibleTypes = useMemo(() => ([
    ...(canReplenish ? ["REPLENISHMENT" as const] : []),
    ...(canPrice ? ["PRICING" as const] : []),
  ]), [canPrice, canReplenish]);
  const [module, setModule] = useState<ModuleKey>("DATA_QUALITY");
  const [snapshots, setSnapshots] = useState<Snapshot[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [bundle, setBundle] = useState<EvaluationBundle | null>(null);
  const [bundleError, setBundleError] = useState<string | null>(null);

  async function importBundle(file?: File) {
    setBundleError(null);
    if (!file) return;
    if (file.size > 10 * 1024 * 1024) {
      setBundleError("评估包超过 10 MB，请先缩减文件。");
      return;
    }
    try {
      const parsed: unknown = JSON.parse(await file.text());
      setBundle(parseEvaluationBundle(parsed));
    } catch (cause) {
      setBundle(null);
      setBundleError(cause instanceof Error ? cause.message : "无法解析评估包。");
    }
  }

  const load = useCallback(async () => {
    if (visibleTypes.length === 0) return;
    setLoading(true);
    setError(null);
    try {
      const groups = await Promise.all(visibleTypes.map((type) =>
        api.get<Snapshot[]>("/api/ai/decisions", { type, limit: 30 }),
      ));
      setSnapshots(groups.flat().sort((left, right) => right.computedAt.localeCompare(left.computedAt)));
    } catch (cause) {
      setError(apiFailureMessage(cause, "无法加载评估记录。", "请重新登录后再试。"));
    } finally {
      setLoading(false);
    }
  }, [visibleTypes]);

  const visibleModules = useMemo(() => ([
    "DATA_QUALITY" as const,
    "FORECAST" as const,
    ...(canReplenish ? ["REPLENISHMENT" as const] : []),
    ...(canPrice ? ["PRICING" as const] : []),
  ]), [canPrice, canReplenish]);

  const selectedModule = visibleModules.includes(module) ? module : visibleModules[0] ?? "DATA_QUALITY";

  useEffect(() => {
    if (!ready || visibleTypes.length === 0) return;
    let active = true;
    Promise.all(visibleTypes.map((type) => api.get<Snapshot[]>("/api/ai/decisions", { type, limit: 30 })))
      .then((groups) => {
        if (!active) return;
        setSnapshots(groups.flat().sort((left, right) => right.computedAt.localeCompare(left.computedAt)));
        setError(null);
      })
      .catch((cause) => {
        if (active) setError(apiFailureMessage(cause, "无法加载评估记录。", "请重新登录后再试。"));
      })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [ready, visibleTypes]);

  const replenishmentRows = snapshots.filter((row) => row.type === "REPLENISHMENT");
  const pricingRows = snapshots.filter((row) => row.type === "PRICING");
  const latestRows = latestPerType(snapshots);
  const latestQuality = latestRows.map((row) => asRecord(row.dataQuality));
  const blockers = uniqueStrings(latestQuality.flatMap((quality, index) => [
    ...stringArray(quality?.reasonCodes),
    ...((latestRows[index]?.status === "BLOCKED" || quality?.status === "BLOCKED")
      && stringArray(quality?.reasonCodes).length === 0 ? ["SNAPSHOT_BLOCKED"] : []),
  ]));
  const qualityEvidenceAvailable = latestRows.length > 0 && latestQuality.every((quality, index) =>
    quality?.status === "READY_FOR_SHADOW_REVIEW" || quality?.status === "BLOCKED"
      || ["SHADOW", "BLOCKED"].includes(latestRows[index]?.status ?? ""),
  );
  const readinessStatus = evaluationGateStatus({
    evidenceAvailable: qualityEvidenceAvailable,
    blockers,
    passed: blockers.length === 0 && latestRows.every((row, index) =>
      row.status === "SHADOW" && latestQuality[index]?.status === "READY_FOR_SHADOW_REVIEW",
    ),
  });
  const forecastGate = nestedEvidenceGate(replenishmentRows, "forecastBacktest", "FORECAST_BACKTEST_MISSING");
  const replenishmentGate = nestedEvidenceGate(replenishmentRows, "historicalReplay", "HISTORICAL_REPLAY_MISSING");
  const pricingGate = nestedEvidenceGate(pricingRows, "formulaAudit", "INDEPENDENT_FORMULA_AUDIT_MISSING");

  if (!ready) return <p role="status" className="p-6 text-sm text-[var(--oh-muted)]">正在加载评估实验室…</p>;
  if (visibleTypes.length === 0) return <p className="p-6 text-sm text-[var(--oh-muted)]">当前账号没有门店评估权限。</p>;

  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] px-4 py-5 text-[var(--oh-text)] sm:px-6 sm:py-7">
      <div className="mx-auto w-full max-w-6xl">
        <header className="flex flex-wrap items-end justify-between gap-4">
          <div className="max-w-3xl">
            <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Retail AI Evaluation Lab</p>
            <h1 className="oh-type-title mt-2">建议评估与准入</h1>
            <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">
              查看数据质量、销量预测、补货回放和定价复核的证据与阻塞项。影子建议只用于人工审核，不会创建采购单或修改价格。
            </p>
          </div>
          <button type="button" onClick={() => void load()} disabled={loading}
            className="inline-flex items-center gap-2 rounded-lg border border-[var(--oh-border)] px-3 py-2 text-sm disabled:opacity-50">
            <RefreshCw size={15} aria-hidden="true" /> 刷新
          </button>
        </header>

        <div className="mt-6 flex flex-wrap gap-2" role="tablist" aria-label="评估模块">
          {visibleModules.map((key) => (
            <button key={key} role="tab" aria-selected={selectedModule === key} type="button" onClick={() => setModule(key)}
              className={`rounded-full border px-4 py-2 text-sm font-medium ${module === key ? "border-[var(--oh-primary)] bg-[var(--oh-orange-light)] text-[var(--oh-primary)]" : "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]"}`}>
              {moduleLabels[key]}
            </button>
          ))}
        </div>

        <section className="mt-5 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4" aria-labelledby="bundle-title">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 id="bundle-title" className="text-sm font-semibold">导入可复现评估包</h2>
              <p className="mt-1 text-xs text-[var(--oh-muted)]">文件只在此浏览器本地读取，不会上传。研究评估包不代表经营效果。</p>
            </div>
            <label className="cursor-pointer rounded-lg border border-[var(--oh-border)] px-3 py-2 text-sm font-medium">
              选择 JSON 文件
              <input type="file" accept="application/json,.json" className="sr-only" onChange={(event) => void importBundle(event.target.files?.[0])} />
            </label>
          </div>
          {bundleError && <p role="alert" className="mt-3 text-sm text-red-700">评估包无法显示：{bundleError}</p>}
          {bundle && <div className="mt-4 border-t border-[var(--oh-border)] pt-4">
            <p className="text-xs leading-5 text-[var(--oh-muted)]">
              范围：{bundle.dataset.store} · 数据版本：{bundle.dataset.datasetVersion} · 生成于：{formatDate(bundle.generatedAt)} · 源码：{bundle.sourceSha} · 写请求：0（只读研究）
            </p>
            <details className="mt-2 rounded-lg border border-[var(--oh-border)] p-3">
              <summary className="cursor-pointer text-xs font-semibold">输入文件哈希（评估包内声明，未在此页重新校验原文件）</summary>
              <ul className="mt-2 space-y-2 text-xs">
                {Object.entries(bundle.inputs).map(([key, input]) => <li key={key} className="break-all">
                  <span className="font-medium">{key} · {input.fileName}</span><br />SHA-256：{input.sha256}
                </li>)}
              </ul>
            </details>
            <div className="mt-3 grid gap-3 sm:grid-cols-2">
              {(Object.keys(bundleModuleLabels) as BundleModuleKey[]).map((key) => {
                const evidence = bundle.modules[key];
                const status = evidence.status;
                return <article key={key} className="rounded-lg border border-[var(--oh-border)] p-3">
                  <div className="flex items-center justify-between gap-2">
                    <h3 className="text-sm font-semibold">{bundleModuleLabels[key]}</h3>
                    <span className="text-xs font-semibold">{evaluationStatusLabel(status)}</span>
                  </div>
                  {evidence.reasonCodes.length > 0 && <ul className="mt-2 list-disc space-y-1 pl-5 text-xs">{evidence.reasonCodes.map((reason) => <li key={reason}>{reason}</li>)}</ul>}
                  <details className="mt-2">
                    <summary className="cursor-pointer text-xs">查看指标与证据</summary>
                    <pre className="mt-2 max-h-64 overflow-auto whitespace-pre-wrap break-words text-[11px] leading-4">{JSON.stringify(evidence, null, 2)}</pre>
                  </details>
                </article>;
              })}
            </div>
            <p className="mt-3 text-xs text-[var(--oh-muted)]">该文件仅用于展示离线证据；其中 PASS 只表示对应验收门槛通过，不表示利润增长或经营效果已验证。</p>
          </div>}
        </section>

        {error && <p role="alert" className="mt-4 rounded-lg border border-red-300 bg-red-50 p-3 text-sm text-red-900">{error}</p>}
        {loading ? <p role="status" className="mt-6 text-sm text-[var(--oh-muted)]">正在加载历史记录…</p> : (
          <section role="tabpanel" aria-label={moduleLabels[selectedModule]} className="mt-5 grid gap-4">
            {selectedModule === "DATA_QUALITY" && <DataQualityModule rows={latestRows} status={readinessStatus} blockers={blockers} />}
            {selectedModule === "FORECAST" && <ForecastModule rows={replenishmentRows} status={forecastGate.status} blockers={forecastGate.blockers} />}
            {selectedModule === "REPLENISHMENT" && <DecisionModule type="REPLENISHMENT" rows={replenishmentRows}
              status={replenishmentGate.status} blockers={replenishmentGate.blockers}
              evidenceLabel="历史库存策略回放" onFeedback={load} />}
            {selectedModule === "PRICING" && <DecisionModule type="PRICING" rows={pricingRows}
              status={pricingGate.status} blockers={pricingGate.blockers}
              evidenceLabel="独立定价公式复核" onFeedback={load} />}
          </section>
        )}

        <p className="mt-6 flex items-start gap-2 text-xs leading-5 text-[var(--oh-muted)]">
          <AlertTriangle size={15} className="mt-0.5 shrink-0" aria-hidden="true" />
          “通过”只表示该模块明确列出的数据或计算门槛通过，不代表利润提升、预测准确或采购策略有效；缺少证据时显示“数据不足”。
        </p>
      </div>
    </main>
  );
}

function DataQualityModule({ rows, status, blockers }: { rows: Snapshot[]; status: EvaluationGateStatus; blockers: string[] }) {
  return <>
    <GateCard title="影子建议数据准入" status={status}
      detail={rows.length ? `最近检查 ${rows.length} 类建议记录；此检查只代表当前采集门槛。` : "尚无可用于检查的数据质量快照。"}
      blockers={blockers} />
    {rows.length === 0 ? <EmptyState text="没有可展示的数据质量记录。" /> : rows.map((row) => <EvidenceCard key={row.id} row={row} />)}
  </>;
}

function ForecastModule({ rows, status, blockers }: { rows: Snapshot[]; status: EvaluationGateStatus; blockers: string[] }) {
  const forecastRows = rows.filter((row) => asRecord(asRecord(row.decision)?.forecast));
  return <>
    <GateCard title="历史销量预测回测" status={status}
      detail={status === "PASS" ? "预测指标达到配置门槛。" : status === "FAIL"
        ? "已有回测证据，但未达到配置门槛。" : "当前接口没有可追溯的滚动回测结果；实时预测预览不能替代历史回测。"}
      blockers={blockers} />
    {forecastRows.length === 0 ? <EmptyState text="当前补货快照未包含可展示的预测模型结果或来源版本。" /> : forecastRows.map((row) => <EvidenceCard key={row.id} row={row} />)}
  </>;
}

function DecisionModule({ type, rows, status, blockers, evidenceLabel, onFeedback }: {
  type: DecisionType;
  rows: Snapshot[];
  status: EvaluationGateStatus;
  blockers: string[];
  evidenceLabel: string;
  onFeedback: () => Promise<void>;
}) {
  return <>
    <GateCard title={evidenceLabel} status={status}
      detail={status === "PASS" ? "相应验收证据已达到门槛。" : status === "FAIL" ? "已有验收证据，但未达到门槛。" : type === "REPLENISHMENT"
        ? "目前保存的是影子建议，不是使用历史库存和实际收货事件进行的策略回放。"
        : "目前保存的是影子价格建议，不是独立公式复核或真实调价对照结果。"}
      blockers={blockers} />
    {rows.length === 0 ? <EmptyState text={`没有可展示的${decisionLabels[type]}影子建议。`} /> : rows.map((row) =>
      <DecisionCard key={row.id} snapshot={row} onFeedback={onFeedback} />,
    )}
  </>;
}

function GateCard({ title, status, detail, blockers }: {
  title: string;
  status: EvaluationGateStatus;
  detail: string;
  blockers: string[];
}) {
  const tone = status === "PASS" ? "border-emerald-300 bg-emerald-50 text-emerald-900"
    : status === "FAIL" ? "border-red-300 bg-red-50 text-red-900" : "border-amber-300 bg-amber-50 text-amber-950";
  return <article className={`rounded-xl border p-4 ${tone}`}>
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h2 className="text-sm font-semibold">{title}</h2>
      <span className="rounded-full border border-current px-2.5 py-1 text-xs font-semibold">{evaluationStatusLabel(status)}</span>
    </div>
    <p className="mt-2 text-sm leading-6">{detail}</p>
    {blockers.length > 0 && <ul className="mt-2 list-disc space-y-1 pl-5 text-xs">{blockers.map((item) => <li key={item}>{item}</li>)}</ul>}
  </article>;
}

function EvidenceCard({ row }: { row: Snapshot }) {
  return <article className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4">
    <SnapshotHeading row={row} />
    <div className="mt-3"><JsonBlock title="数据质量证据" value={row.dataQuality} /></div>
  </article>;
}

function DecisionCard({ snapshot, onFeedback }: { snapshot: Snapshot; onFeedback: () => Promise<void> }) {
  const isBlocked = snapshot.status === "BLOCKED";
  const [action, setAction] = useState<FeedbackAction>(isBlocked ? "REJECTED" : "ACCEPTED");
  const [note, setNote] = useState("");
  const [adjusted, setAdjusted] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submitFeedback() {
    setSaving(true);
    setError(null);
    try {
      const after = action === "ADJUSTED" ? JSON.parse(adjusted) : null;
      await api.post(`/api/ai/decisions/${snapshot.id}/feedback`, {
        action, before: snapshot.decision, after, note: note.trim() || null,
      });
      await onFeedback();
    } catch (cause) {
      setError(cause instanceof SyntaxError ? "调整结果必须是有效 JSON。" : apiFailureMessage(cause, "保存反馈失败。", "请重新登录后再试。"));
    } finally {
      setSaving(false);
    }
  }

  return <article className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[var(--oh-shadow-card)] sm:p-5">
    <SnapshotHeading row={snapshot} />
    <div className="mt-4 grid gap-3 lg:grid-cols-2">
      <JsonBlock title="建议内容" value={snapshot.decision} />
      <JsonBlock title="数据质量" value={snapshot.dataQuality} />
      <JsonBlock title="人工审核记录" value={snapshot.feedbackAudit ?? []} />
    </div>
    <div className="mt-4 grid gap-3 border-t border-[var(--oh-border)] pt-4 md:grid-cols-[180px_1fr_auto]">
      <label className="text-xs font-medium">审核结果
        <select value={action} onChange={(event) => setAction(event.target.value as FeedbackAction)} className="mt-1 block min-h-10 w-full rounded-md border border-[var(--oh-border)] bg-white px-2 text-sm">
          {!isBlocked && <><option value="ACCEPTED">认可</option><option value="ADJUSTED">调整</option></>}
          <option value="REJECTED">拒绝 / 数据阻塞</option>
        </select>
      </label>
      <label className="text-xs font-medium">原因或备注
        <input value={note} onChange={(event) => setNote(event.target.value)} maxLength={2000} className="mt-1 block min-h-10 w-full rounded-md border border-[var(--oh-border)] bg-white px-3 text-sm" placeholder="记录审核原因" />
      </label>
      <button type="button" disabled={saving} onClick={() => void submitFeedback()} className="self-end rounded-lg border border-[var(--oh-border)] px-4 py-2 text-sm font-semibold disabled:opacity-50">{saving ? "保存中…" : "保存审核"}</button>
    </div>
    {action === "ADJUSTED" && <label className="mt-3 block text-xs font-medium">调整后结果（JSON）
      <textarea value={adjusted} onChange={(event) => setAdjusted(event.target.value)} rows={3} className="mt-1 block w-full rounded-md border border-[var(--oh-border)] bg-white p-3 font-mono text-xs" placeholder='{"items": []}' />
    </label>}
    {error && <p role="alert" className="mt-3 text-sm text-red-700">{error}</p>}
  </article>;
}

function SnapshotHeading({ row }: { row: Snapshot }) {
  return <div className="flex flex-wrap justify-between gap-2">
    <div>
      <h2 className="text-sm font-semibold">{decisionLabels[row.type]} · {row.status}</h2>
      <p className="mt-1 text-xs leading-5 text-[var(--oh-muted)]">
        业务日 {row.shadowBusinessDate ?? "—"} · 数据截至 {formatDate(row.dataAsOf)} · 生成于 {formatDate(row.computedAt)} · 规则 {row.configVersion} · 来源 {row.source ?? "—"} / {row.sourceVersion ?? "—"}
      </p>
    </div>
    <code className="max-w-48 truncate text-xs text-[var(--oh-muted)]" title={row.id}>{row.id}</code>
  </div>;
}

function JsonBlock({ title, value }: { title: string; value: unknown }) {
  return <details className="min-w-0 rounded-lg border border-[var(--oh-border)] p-3" open={title === "数据质量证据"}>
    <summary className="cursor-pointer text-xs font-semibold">{title}</summary>
    <pre className="mt-2 max-h-80 overflow-auto whitespace-pre-wrap break-words text-xs leading-5">{JSON.stringify(value, null, 2)}</pre>
  </details>;
}

function EmptyState({ text }: { text: string }) {
  return <p className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 text-sm text-[var(--oh-muted)]">{text}</p>;
}

function latestPerType(rows: Snapshot[]): Snapshot[] {
  const latest = new Map<DecisionType, Snapshot>();
  for (const row of rows) if (!latest.has(row.type)) latest.set(row.type, row);
  return [...latest.values()];
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === "object" && !Array.isArray(value)
    ? value as Record<string, unknown> : null;
}

function stringArray(value: unknown): string[] {
  return Array.isArray(value) ? value.filter((item): item is string => typeof item === "string") : [];
}

function uniqueStrings(values: string[]): string[] {
  return [...new Set(values)];
}

function nestedEvidenceGate(rows: Snapshot[], evidenceKey: string, missingReason: string) {
  const evidence = rows.map((row) => asRecord(asRecord(row.decision)?.[evidenceKey])).filter((row): row is Record<string, unknown> => Boolean(row));
  if (evidence.length === 0) return { status: "DATA_INSUFFICIENT" as const, blockers: [missingReason] };
  const statuses = evidence.map((row) => typeof row.status === "string" ? row.status : "UNKNOWN");
  const blockers = uniqueStrings(evidence.flatMap((row) => stringArray(row.reasonCodes)));
  const status = evaluationStatusFromEvidence(statuses, blockers);
  return { status, blockers: blockers.length > 0 ? blockers : status === "DATA_INSUFFICIENT" ? [missingReason] : [] };
}

function formatDate(value: string) {
  const parsed = new Date(value);
  return Number.isNaN(parsed.valueOf()) ? value : parsed.toLocaleString();
}
