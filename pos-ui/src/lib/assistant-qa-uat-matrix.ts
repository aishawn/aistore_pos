/** Online/manual UAT matrix for /assistant — consumed by scripts and unit tests. */

export type AssistantQaCategory =
  | "operations_preview"
  | "model_report"
  | "navigation"
  | "ui_shell"
  | "resilience";

export type AssistantQaCase = {
  id: string;
  category: AssistantQaCategory;
  label: string;
  /** Click a landing/workflow control instead of typing. */
  heroButton?: string;
  question?: string;
  expectPatterns: RegExp[];
  forbidPatterns: RegExp[];
  /** Max wall time before treating the turn as failed. */
  budgetMs: number;
  /** Optional accessible name for a result card/region. */
  resultRegion?: string;
  /** One UI-level retry if the first attempt matches a transient failure copy. */
  allowRetry?: boolean;
};

export const ASSISTANT_QA_FAIL_COPY = [
  /timed out/i,
  /超时/,
  /took too long/i,
  /could not connect/i,
  /temporarily unavailable/i,
] as const;

export const ASSISTANT_QA_UAT_CASES: AssistantQaCase[] = [
  {
    id: "hero_sales_week",
    category: "operations_preview",
    label: "Hero — analyse sales (week)",
    heroButton: "Analyse sales",
    expectPatterns: [/net sales|This week|week's sales|A\$[\d,.]+/i, /\$|AUD/],
    forbidPatterns: [...ASSISTANT_QA_FAIL_COPY],
    budgetMs: 60_000,
    resultRegion: "This week's sales",
    allowRetry: true,
  },
  {
    id: "hero_restock",
    category: "operations_preview",
    label: "Hero — check stock / replenishment",
    heroButton: "Check stock levels",
    expectPatterns: [/Top restock|Store-wide scan|Suggested order|Products to reorder|suggested \d+ units/i],
    forbidPatterns: [...ASSISTANT_QA_FAIL_COPY],
    budgetMs: 120_000,
    resultRegion: "Replenishment suggestions",
  },
  {
    id: "hero_opportunities",
    category: "operations_preview",
    label: "Hero — store opportunities",
    heroButton: "Find opportunities",
    expectPatterns: [/Based on this week|net sales|replenishment suggestions/i],
    forbidPatterns: [...ASSISTANT_QA_FAIL_COPY],
    budgetMs: 120_000,
    resultRegion: "Store growth opportunities",
  },
  {
    id: "text_restock_canonical",
    category: "operations_preview",
    label: "Typed — What should I restock?",
    question: "What should I restock?",
    expectPatterns: [/Replenishment|suggested/i],
    forbidPatterns: [...ASSISTANT_QA_FAIL_COPY],
    budgetMs: 120_000,
    resultRegion: "Replenishment suggestions",
  },
  {
    id: "text_today_sales",
    category: "model_report",
    label: "Typed — Today's sales",
    question: "Today's sales",
    expectPatterns: [/Sales snapshot|Sales for|Gross sales|net sales|A\$[\d,.]+|\$|AUD/],
    forbidPatterns: [/timed out/i, /超时/, /took too long/i],
    budgetMs: 95_000,
    allowRetry: true,
  },
  {
    id: "text_yesterday_sales",
    category: "model_report",
    label: "Typed — yesterday sales phrasing",
    question: "What were yesterday's sales?",
    expectPatterns: [/Sales snapshot|Sales for \d{4}-\d{2}-\d{2}|Gross sales|A\$[\d,.]+|were AUD|Transactions/i],
    forbidPatterns: [/timed out/i, /超时/],
    budgetMs: 95_000,
    allowRetry: true,
  },
  {
    id: "text_stock_sku",
    category: "model_report",
    label: "Typed — stock lookup (clarification or route)",
    question: "How much stock of C/DRY CAN 375ML do we have?",
    expectPatterns: [/on hand|units|inventory|barcode|C\/DRY|No matching stock|Stock list|couldn't find/i],
    forbidPatterns: [/timed out/i, /超时/],
    budgetMs: 95_000,
    allowRetry: true,
  },
  {
    id: "model_wine_recommend",
    category: "navigation",
    label: "Typed — wine recommendation route",
    question: "Recommend a red wine under $30",
    expectPatterns: [/Wine recommendations|sommelier|under \$30|\$\d+(\.\d{2})?/i],
    forbidPatterns: [...ASSISTANT_QA_FAIL_COPY],
    budgetMs: 90_000,
    allowRetry: true,
  },
];

export const ASSISTANT_QA_UI_CHECK_IDS = [
  "landing_hero",
  "workflows_expanded",
  "composer_visible",
  "no_horizontal_overflow",
  "new_chat_resets_hero",
] as const;

export function assistantQaBudgetMs(question: string): number {
  const lower = question.trim().toLowerCase();
  if (["what should i restock?", "哪些商品需要补货", "低库存补货建议"].some((q) => lower === q)) return 120_000;
  if (lower.includes("this week") || lower.includes("本周")) return 60_000;
  return 90_000;
}