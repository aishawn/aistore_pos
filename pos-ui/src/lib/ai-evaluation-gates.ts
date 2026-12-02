export type EvaluationGateStatus = "PASS" | "FAIL" | "DATA_INSUFFICIENT";

export function evaluationGateStatus(input: {
  evidenceAvailable: boolean;
  blockers: readonly string[];
  passed: boolean;
}): EvaluationGateStatus {
  if (!input.evidenceAvailable || input.blockers.length > 0) return "DATA_INSUFFICIENT";
  return input.passed ? "PASS" : "FAIL";
}

export function evaluationStatusFromEvidence(statuses: readonly string[], blockers: readonly string[]): EvaluationGateStatus {
  if (statuses.length === 0 || blockers.length > 0) return "DATA_INSUFFICIENT";
  if (statuses.some((status) => status === "FAIL")) return "FAIL";
  if (statuses.every((status) => status === "PASS")) return "PASS";
  return "DATA_INSUFFICIENT";
}

export function evaluationStatusLabel(status: EvaluationGateStatus): string {
  switch (status) {
    case "PASS": return "通过";
    case "FAIL": return "未通过";
    case "DATA_INSUFFICIENT": return "数据不足";
  }
}
