import type { EvaluationGateStatus } from "@/lib/ai-evaluation-gates";

export type ShadowPromotionCheck = {
  id: string;
  label: string;
  status: EvaluationGateStatus;
};

export function shadowPromotionChecks(input: {
  dataQuality: EvaluationGateStatus;
  forecast: EvaluationGateStatus;
  replenishment: EvaluationGateStatus;
  pricing: EvaluationGateStatus;
}): ShadowPromotionCheck[] {
  return [
    {
      id: "data-quality",
      label: "数据质量快照就绪（SHADOW + READY_FOR_SHADOW_REVIEW，无 BLOCKED）",
      status: input.dataQuality,
    },
    {
      id: "forecast-backtest",
      label: "门店销量预测 7/28 天回测 PASS（优于纯规则基线）",
      status: input.forecast,
    },
    {
      id: "replenishment-replay",
      label: "补货影子策略历史回放 PASS（非仅实时预览）",
      status: input.replenishment,
    },
    {
      id: "pricing-audit",
      label: "定价影子建议独立公式复核 PASS",
      status: input.pricing,
    },
  ];
}

export function shadowPromotionReady(checks: readonly ShadowPromotionCheck[]): boolean {
  return checks.length > 0 && checks.every((item) => item.status === "PASS");
}