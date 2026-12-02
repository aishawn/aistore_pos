export type BundleGateStatus = "PASS" | "FAIL" | "DATA_INSUFFICIENT";
export type BundleModuleKey = "dataQuality" | "forecast" | "replenishment" | "pricing";

export type EvaluationBundle = {
  bundleVersion: "retail_evaluation_bundle_v1";
  status: "RESEARCH_ONLY";
  generatedAt: string;
  sourceSha: string;
  dataset: {
    store: string;
    datasetVersion: string;
    writeRequests: unknown[];
    [key: string]: unknown;
  };
  inputs: Record<string, { fileName: string; sha256: string }>;
  modules: Record<BundleModuleKey, {
    status: BundleGateStatus;
    reasonCodes: string[];
    [key: string]: unknown;
  }>;
  businessOutcomeValidated: false;
  [key: string]: unknown;
};

const moduleKeys: BundleModuleKey[] = ["dataQuality", "forecast", "replenishment", "pricing"];
const gateStatuses = new Set<BundleGateStatus>(["PASS", "FAIL", "DATA_INSUFFICIENT"]);

export function parseEvaluationBundle(value: unknown): EvaluationBundle {
  const root = asRecord(value);
  if (!root || root.bundleVersion !== "retail_evaluation_bundle_v1") {
    throw new Error("unsupported evaluation bundle version");
  }
  if (root.status !== "RESEARCH_ONLY" || containsBusinessOutcomeClaim(root)) {
    throw new Error("evaluation bundle must remain research-only");
  }
  if (typeof root.generatedAt !== "string" || Number.isNaN(Date.parse(root.generatedAt))
    || typeof root.sourceSha !== "string" || !/^(?:[a-f\d]{40}|[a-f\d]{64})$/i.test(root.sourceSha)) {
    throw new Error("evaluation bundle is missing generation time or source version");
  }

  const dataset = asRecord(root.dataset);
  if (!dataset || typeof dataset.store !== "string" || typeof dataset.datasetVersion !== "string"
    || !Array.isArray(dataset.writeRequests) || dataset.writeRequests.length !== 0) {
    throw new Error("evaluation bundle dataset scope is invalid or contains write requests");
  }

  const modules = asRecord(root.modules);
  if (!modules || moduleKeys.some((key) => !asRecord(modules[key]))) {
    throw new Error("evaluation bundle must contain all four evaluation modules");
  }
  for (const key of moduleKeys) {
    const moduleEvidence = asRecord(modules[key])!;
    if (!gateStatuses.has(moduleEvidence.status as BundleGateStatus)) {
      throw new Error(`unsupported gate status for ${key}`);
    }
    if (moduleEvidence.reasonCodes !== undefined && (!Array.isArray(moduleEvidence.reasonCodes)
      || moduleEvidence.reasonCodes.some((reason) => typeof reason !== "string"))) {
      throw new Error(`invalid reason codes for ${key}`);
    }
    const reasonCodes = (moduleEvidence.reasonCodes as string[] | undefined) ?? [];
    if (moduleEvidence.status === "DATA_INSUFFICIENT" && reasonCodes.length === 0) {
      throw new Error(`missing blocker reason codes for ${key}`);
    }
    if (moduleEvidence.status === "FAIL" && reasonCodes.length === 0) {
      throw new Error(`missing failure reason codes for ${key}`);
    }
    if (moduleEvidence.status === "PASS" && reasonCodes.length > 0) {
      throw new Error(`gate status conflicts with blocker reason codes for ${key}`);
    }
    const derivedStatus = deriveModuleStatus(key, moduleEvidence, reasonCodes);
    if (moduleEvidence.status !== derivedStatus) {
      throw new Error(`inconsistent gate status and evidence for ${key}`);
    }
  }

  const inputs = asRecord(root.inputs);
  if (!inputs || Object.keys(inputs).length === 0 || Object.entries(inputs).some(([, value]) => {
    const input = asRecord(value);
    return !input || typeof input.fileName !== "string" || !input.fileName.trim()
      || typeof input.sha256 !== "string" || !/^[a-f\d]{64}$/i.test(input.sha256);
  })) {
    throw new Error("evaluation bundle is missing valid input file hashes");
  }

  return {
    ...root,
    bundleVersion: "retail_evaluation_bundle_v1",
    status: "RESEARCH_ONLY",
    generatedAt: root.generatedAt,
    sourceSha: root.sourceSha,
    dataset: { ...dataset, store: dataset.store, datasetVersion: dataset.datasetVersion, writeRequests: dataset.writeRequests },
    inputs: inputs as EvaluationBundle["inputs"],
    modules: Object.fromEntries(moduleKeys.map((key) => {
      const moduleEvidence = asRecord(modules[key])!;
      return [key, { ...moduleEvidence, status: moduleEvidence.status as BundleGateStatus, reasonCodes: (moduleEvidence.reasonCodes as string[] | undefined) ?? [] }];
    })) as EvaluationBundle["modules"],
    businessOutcomeValidated: false,
  };
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === "object" && !Array.isArray(value)
    ? value as Record<string, unknown> : null;
}

function containsBusinessOutcomeClaim(value: unknown): boolean {
  if (Array.isArray(value)) return value.some(containsBusinessOutcomeClaim);
  const record = asRecord(value);
  if (!record) return false;
  return Object.entries(record).some(([key, item]) =>
    (key === "businessOutcomeValidated" && item !== false && item !== undefined)
      || containsBusinessOutcomeClaim(item),
  );
}

function deriveModuleStatus(
  key: BundleModuleKey,
  evidence: Record<string, unknown>,
  reasonCodes: string[],
): BundleGateStatus {
  if (key === "dataQuality") {
    if (reasonCodes.length > 0 || evidence.acceptance === "BLOCKED") return "DATA_INSUFFICIENT";
    if (["PASS", "READY_FOR_RESEARCH_REVIEW"].includes(String(evidence.acceptance))) return "PASS";
    return "DATA_INSUFFICIENT";
  }
  if (key === "forecast") {
    const horizons = Array.isArray(evidence.horizons) ? evidence.horizons.map(asRecord) : [];
    if (horizons.length === 0 || horizons.some((item) => !item)) return "DATA_INSUFFICIENT";
    const statuses = horizons.map((item) => item!.status);
    if (statuses.some((status) => status === "FAIL")) return "FAIL";
    if (statuses.every((status) => status === "PASS")) return "PASS";
    return "DATA_INSUFFICIENT";
  }
  const audit = asRecord(evidence.evidence);
  if (!audit || !gateStatuses.has(audit.status as BundleGateStatus)) return "DATA_INSUFFICIENT";
  if (reasonCodes.length > 0) return "DATA_INSUFFICIENT";
  return audit.status as BundleGateStatus;
}
