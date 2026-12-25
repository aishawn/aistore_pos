/**
 * Black-box cases for one user message that asks several business questions.
 *
 * `parts` describes the independently routed answers expected inside the compound response.
 * `single: true` / `guard: true` cases prove that comparisons, enumerations and already-complete
 * reports are not over-decomposed. Periods are resolved against the live store date by the runner.
 */
export const ASSISTANT_MULTI_QUESTION_CASES = [
  {
    id: "multi-zh-spoken-sales-and-best-seller",
    group: "spoken",
    locale: "zh-CN",
    question: "嗯昨天销量整体如何，卖的最好的是哪一个",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天销量整体如何", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "卖的最好的是哪一个", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "multi-zh-two-question-marks",
    group: "sentence-boundary",
    locale: "zh-CN",
    question: "昨天营业额多少？客单价多少？",
    maxMs: 8000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "multi-zh-three-commas",
    group: "spoken",
    locale: "zh-CN",
    question: "昨天卖了多少件，营业额多少，客单价多少？",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "昨天卖了多少件", intent: "report_qty", period: "yesterday", qtyRowsPresent: true },
        { question: "营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "multi-zh-additive-beer-ranking",
    group: "spoken",
    locale: "zh-CN",
    question: "昨天整体销量怎么样，另外哪款啤酒卖得最好？",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "昨天整体销量怎么样", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "哪款啤酒卖得最好", intent: "report_top_product", period: "yesterday", limit: 1, category: ["beer", "啤酒"], rowsPresent: true },
      ],
    },
  },
  {
    id: "multi-zh-period-coordination-and-ranking",
    group: "coordinated-frame",
    locale: "zh-CN",
    question: "昨天和前天的营业额分别是多少？昨天卖得最好的商品是什么？",
    maxMs: 12000,
    expected: {
      parts: [
        { question: "昨天的营业额是多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "前天的营业额是多少", intent: "report_sales", period: "day_before", native: "sales" },
        { question: "昨天卖得最好的商品是什么", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "multi-zh-period-switch-with-ranking",
    group: "period-switch",
    locale: "zh-CN",
    question: "昨天销量前三是谁，今天的营业额多少？",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "昨天销量前三是谁", intent: "report_top_product", period: "yesterday", limit: 3, rowsPresent: true },
        { question: "今天的营业额多少", intent: "report_sales", period: "today", native: "sales" },
      ],
    },
  },
  {
    id: "multi-zh-sales-then-live-stock",
    group: "period-switch",
    locale: "zh-CN",
    question: "昨天生意怎么样？现在库存一共有多少件？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天生意怎么样", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "现在库存一共有多少件", intent: "report_stock_summary", stockSummary: true },
      ],
    },
  },
  {
    id: "multi-en-sales-and-best-seller",
    group: "english",
    locale: "en-AU",
    question: "How did sales go yesterday, and what was the best-selling product?",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "How did sales go yesterday", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "what was the best-selling product", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "multi-en-revenue-and-aov",
    group: "english",
    locale: "en-AU",
    question: "What was yesterday's revenue? What was the average order value?",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "What was yesterday's revenue", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "What was the average order value", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "multi-en-two-days",
    group: "english",
    locale: "en-AU",
    question: "How much did we make yesterday and the day before?",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "How much did we make yesterday", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "How much did we make the day before yesterday", intent: "report_sales", period: "day_before", native: "sales" },
      ],
    },
  },
  {
    id: "multi-en-without-comma",
    group: "english",
    locale: "en-AU",
    question: "How did sales go yesterday and what was the best-selling product?",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "How did sales go yesterday", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "what was the best-selling product", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "multi-zh-metric-coordination",
    group: "coordinated-frame",
    locale: "zh-CN",
    question: "昨天营业额和客单价分别是多少？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额是多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "昨天客单价是多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "multi-zh-mixed-unit-metrics",
    group: "coordinated-frame",
    locale: "zh-CN",
    question: "昨天销量和营业额分别是多少？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天销量是多少", intent: "report_qty", period: "yesterday", qtyRowsPresent: true },
        { question: "昨天营业额是多少", intent: "report_sales", period: "yesterday", native: "sales" },
      ],
    },
  },
  {
    id: "multi-zh-same-family-stays-single",
    group: "minimum-decomposition",
    locale: "zh-CN",
    question: "昨天营业额和毛利分别是多少？",
    maxMs: 5000,
    expected: {
      single: true,
      intent: "report_sales",
      period: "yesterday",
      native: "sales",
    },
  },
  {
    id: "multi-zh-context-category-followup",
    group: "context-followup",
    locale: "zh-CN",
    question: "昨天销量前五有哪些？那只看啤酒呢？",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "昨天销量前五有哪些", intent: "report_top_product", period: "yesterday", limit: 5, rowsPresent: true },
        { question: "那只看啤酒呢", intent: "report_top_product", period: "yesterday", limit: 5, category: ["beer", "啤酒"], rowsPresent: true },
      ],
    },
  },
  {
    id: "multi-zh-context-period-followup",
    group: "context-followup",
    locale: "zh-CN",
    question: "昨天营业额多少？那前天呢？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "那前天呢", intent: "report_sales", period: "day_before", native: "sales" },
      ],
    },
  },
  {
    id: "multi-zh-context-limit-followup",
    group: "context-followup",
    locale: "zh-CN",
    question: "昨天销量前五有哪些？给我看前三名就行",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "昨天销量前五有哪些", intent: "report_top_product", period: "yesterday", limit: 5, rowsPresent: true },
        { question: "给我看前三名就行", intent: "report_top_product", period: "yesterday", limit: 3, rowsPresent: true },
      ],
    },
  },
  {
    id: "multi-zh-partial-unsupported",
    group: "partial",
    locale: "zh-CN",
    question: "昨天营业额多少，另外昨天利润最高的商品是什么？",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "昨天利润最高的商品是什么", forbiddenIntents: ["report_sales", "report_top_product", "report_qty", "report_top_product_revenue", "report_aov"], rowsAbsent: true },
      ],
    },
  },
  {
    id: "multi-guard-mixed-unit-comparison",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天销量和营业额哪个更高？",
    maxMs: 3000,
    expected: {
      forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product"],
      fastPathId: "comparison_clarification",
    },
  },
  {
    id: "multi-guard-category-comparison",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天红酒和啤酒哪个卖得更好？",
    maxMs: 3000,
    expected: {
      forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product", "navigate"],
      fastPathId: "comparison_clarification",
    },
  },
  {
    id: "multi-guard-does-not-split-mixed-action",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天销量怎么样，顺便帮我找一下Amstel",
    maxMs: 6000,
    expected: {
      noParts: true,
    },
  },
  {
    id: "multi-guard-does-not-split-product-enumeration",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天销量前五的商品有啤酒、红酒和白酒吗？",
    maxMs: 5000,
    expected: {
      noParts: true,
    },
  },
];
