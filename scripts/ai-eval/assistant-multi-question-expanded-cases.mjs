/**
 * Second-wave wording coverage for compound assistant turns.
 *
 * These cases stress ASR punctuation loss, filler words, numbered lists, Traditional Chinese,
 * richer connectors, coordinated time/metric frames, short context follow-ups, compressed
 * English noun questions, ticket counts and stock value. Guards prove that ambiguous
 * comparisons still receive one clarification rather than two guessed reports.
 */
export const ASSISTANT_MULTI_QUESTION_EXPANDED_CASES = [
  {
    id: "expanded-zh-asr-metrics-without-punctuation",
    group: "asr-and-fillers",
    locale: "zh-CN",
    question: "昨天营业额多少客单价多少",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-asr-ranking-without-punctuation",
    group: "asr-and-fillers",
    locale: "zh-CN",
    question: "昨天销量整体如何卖的最好的是哪一个",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天销量整体如何", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "卖的最好的是哪一个", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "expanded-zh-numbered-list",
    group: "asr-and-fillers",
    locale: "zh-CN",
    question: "1. 昨天营业额多少？2. 客单价多少？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-politeness-and-connector",
    group: "asr-and-fillers",
    locale: "zh-CN",
    question: "麻烦帮我查一下昨天营业额多少还有客单价多少",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-emoji-separator",
    group: "asr-and-fillers",
    locale: "zh-CN",
    question: "昨天营业额多少？😊 客单价多少？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-additive-sales-then-stock",
    group: "additional-connectors",
    locale: "zh-CN",
    question: "昨天生意如何然后再看看库存一共有多少件",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "昨天生意如何", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "库存一共有多少件", intent: "report_stock_summary", stockSummary: true },
      ],
    },
  },
  {
    id: "expanded-zh-connector-stock-live",
    group: "additional-connectors",
    locale: "zh-CN",
    question: "昨天营业额多少？另外库存现在有多少件？",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "库存现在有多少件", intent: "report_stock_summary", stockSummary: true },
      ],
    },
  },
  {
    id: "expanded-zh-traditional-metrics",
    group: "traditional-and-mixed",
    locale: "zh-TW",
    question: "昨天營業額多少？客單價多少？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-traditional-three-metrics",
    group: "traditional-and-mixed",
    locale: "zh-TW",
    question: "昨天賣了多少件、營業額多少、客單價多少？",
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
    id: "expanded-zh-traditional-filler",
    group: "traditional-and-mixed",
    locale: "zh-TW",
    question: "那個昨天營業額多少，客單價多少？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-time-list-three-aov",
    group: "coordinated-frames",
    locale: "zh-CN",
    question: "昨天、今天和前天客单价分别是多少？",
    maxMs: 12000,
    expected: {
      parts: [
        { question: "昨天客单价是多少", intent: "report_aov", period: "yesterday", native: "aov" },
        { question: "今天客单价是多少", intent: "report_aov", period: "today", native: "aov" },
        { question: "前天客单价是多少", intent: "report_aov", period: "day_before", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-time-list-three-with-connectors",
    group: "coordinated-frames",
    locale: "zh-CN",
    question: "昨天与前天以及大前天的营业额是多少？",
    maxMs: 12000,
    expected: {
      parts: [
        { question: "昨天的营业额是多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "前天的营业额是多少", intent: "report_sales", period: "day_before", native: "sales" },
        { question: "大前天的营业额是多少", intent: "report_sales", period: "day_before_3", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-zh-three-metrics-with-synonym",
    group: "coordinated-frames",
    locale: "zh-CN",
    question: "昨天营业额、客单价还有平均每单多少钱？",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "昨天营业额多少钱", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "昨天客单价多少钱", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-four-metrics-including-stock-value",
    group: "coordinated-frames",
    locale: "zh-CN",
    question: "昨天销量、营业额、客单价、库存值分别是多少？",
    maxMs: 14000,
    expected: {
      parts: [
        { question: "昨天销量是多少", intent: "report_qty", period: "yesterday", qtyRowsPresent: true },
        { question: "昨天营业额是多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "昨天客单价是多少", intent: "report_aov", period: "yesterday", native: "aov" },
        { question: "昨天库存值是多少", intent: "report_stock_value", stockValue: true },
      ],
    },
  },
  {
    id: "expanded-zh-ticket-count-in-list",
    group: "ticket-counts",
    locale: "zh-CN",
    question: "昨天收入多少，客单价多少，一共多少单？",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "昨天收入多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
        { question: "一共多少单", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-ticket-count-first",
    group: "ticket-counts",
    locale: "zh-CN",
    question: "昨天几单，营业额多少？",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "昨天几单", intent: "report_aov", period: "yesterday", native: "aov" },
        { question: "营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-zh-spoken-three-types",
    group: "asr-and-fillers",
    locale: "zh-CN",
    question: "昨天卖了多少件营业额多少库存值多少钱",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "昨天卖了多少件", intent: "report_qty", period: "yesterday", qtyRowsPresent: true },
        { question: "营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "库存值多少钱", intent: "report_stock_value", stockValue: true },
      ],
    },
  },
  {
    id: "expanded-zh-three-types-after-connector",
    group: "additional-connectors",
    locale: "zh-CN",
    question: "昨天营业额多少然后客单价多少库存值多少钱",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价多少", intent: "report_aov", period: "yesterday", native: "aov" },
        { question: "库存值多少钱", intent: "report_stock_value", stockValue: true },
      ],
    },
  },
  {
    id: "expanded-zh-spoken-ranking-with-tail-particle",
    group: "asr-and-fillers",
    locale: "zh-CN",
    question: "昨天销量整体如何来着卖得最好的是哪个",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "昨天销量整体如何", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "卖得最好的是哪个", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "expanded-zh-followup-short-day",
    group: "context-followups",
    locale: "zh-CN",
    question: "昨天营业额多少，前天多少？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "前天多少", intent: "report_sales", period: "day_before", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-zh-followup-today-de",
    group: "context-followups",
    locale: "zh-CN",
    question: "昨天营业额多少，今天的呢？",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "今天的呢", intent: "report_sales", period: "today", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-zh-followup-bare-category",
    group: "context-followups",
    locale: "zh-CN",
    question: "昨天销量前五有哪些，啤酒呢？",
    maxMs: 12000,
    expected: {
      parts: [
        { question: "昨天销量前五有哪些", intent: "report_top_product", period: "yesterday", limit: 5, rowsPresent: true },
        { question: "啤酒呢", intent: "report_top_product", period: "yesterday", limit: 5, category: ["beer", "beer2", "啤酒"], rowsPresent: true },
      ],
    },
  },
  {
    id: "expanded-zh-three-questions-with-context",
    group: "context-followups",
    locale: "zh-CN",
    question: "昨天营业额多少？另外，客单价呢？还有一个，库存值多少钱？",
    maxMs: 13000,
    expected: {
      parts: [
        { question: "昨天营业额多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价呢", intent: "report_aov", period: "yesterday", native: "aov" },
        { question: "库存值多少钱", intent: "report_stock_value", stockValue: true },
      ],
    },
  },
  {
    id: "expanded-zh-four-mixed-questions",
    group: "multi-intent",
    locale: "zh-CN",
    question: "昨天和前天的营业额分别是多少，昨天最畅销的商品是什么，现在库存值多少钱？",
    maxMs: 14000,
    expected: {
      parts: [
        { question: "昨天的营业额是多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "前天的营业额是多少", intent: "report_sales", period: "day_before", native: "sales" },
        { question: "昨天最畅销的商品是什么", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
        { question: "现在库存值多少钱", intent: "report_stock_value", stockValue: true },
      ],
    },
  },
  {
    id: "expanded-zh-sentence-three-metrics",
    group: "coordinated-frames",
    locale: "zh-CN",
    question: "昨天卖了多少件，营业额和客单价分别是多少？",
    maxMs: 12000,
    expected: {
      parts: [
        { question: "昨天卖了多少件", intent: "report_qty", period: "yesterday", qtyRowsPresent: true },
        { question: "营业额是多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "客单价是多少", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-zh-category-revenue-qty-mix",
    group: "multi-intent",
    locale: "zh-CN",
    question: "昨天哪个品类卖得最好，销售额最高的商品是什么，卖了多少件？",
    maxMs: 13000,
    expected: {
      parts: [
        { question: "昨天哪个品类卖得最好", intent: "report_top_category", period: "yesterday", rowsPresent: true },
        { question: "销售额最高的商品是什么", intent: "report_top_product_revenue", period: "yesterday", limit: 1, rowsPresent: true },
        { question: "卖了多少件", intent: "report_qty", period: "yesterday", qtyRowsPresent: true },
      ],
    },
  },
  {
    id: "expanded-zh-and-question-conjunction",
    group: "additional-connectors",
    locale: "zh-CN",
    question: "昨天和前天的营业额分别是多少以及昨天最畅销的是什么",
    maxMs: 13000,
    expected: {
      parts: [
        { question: "昨天的营业额是多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "前天的营业额是多少", intent: "report_sales", period: "day_before", native: "sales" },
        { question: "昨天最畅销的是什么", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "expanded-zh-spoken-two-periods",
    group: "asr-and-fillers",
    locale: "zh-CN",
    question: "昨天和前天的营业额分别是多少今天营业额多少",
    maxMs: 13000,
    expected: {
      parts: [
        { question: "昨天的营业额是多少", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "前天的营业额是多少", intent: "report_sales", period: "day_before", native: "sales" },
        { question: "今天营业额多少", intent: "report_sales", period: "today", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-en-plus-elliptical-aov",
    group: "english-expanded",
    locale: "en-AU",
    question: "Yesterday's revenue, plus the average order value?",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "Yesterday's revenue", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "the average order value", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-en-courtesy-and-also",
    group: "english-expanded",
    locale: "en-AU",
    question: "Could you tell me yesterday's revenue and also the average order value?",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "yesterday's revenue", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "the average order value", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-en-best-seller-noun",
    group: "english-expanded",
    locale: "en-AU",
    question: "Tell me yesterday's sales and the best seller.",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "yesterday's sales", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "the best seller", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "expanded-en-best-selling-noun",
    group: "english-expanded",
    locale: "en-AU",
    question: "What was yesterday's revenue and the best-selling product?",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "What was yesterday's revenue", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "the best-selling product", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "expanded-en-lowercase-revenue-aov",
    group: "english-expanded",
    locale: "en-AU",
    question: "yesterday revenue and aov?",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "yesterday revenue", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "yesterday aov", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-en-different-days-different-metrics",
    group: "english-expanded",
    locale: "en-AU",
    question: "Could you tell me yesterday's sales and today's revenue?",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "yesterday's sales", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "today's revenue", intent: "report_sales", period: "today", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-en-two-days-revenue",
    group: "english-expanded",
    locale: "en-AU",
    question: "Yesterday's revenue and today's revenue, please.",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "Yesterday's revenue", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "today's revenue", intent: "report_sales", period: "today", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-en-what-about-today",
    group: "english-expanded",
    locale: "en-AU",
    question: "What was yesterday's revenue? What about today?",
    maxMs: 9000,
    expected: {
      parts: [
        { question: "What was yesterday's revenue", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "today", intent: "report_sales", period: "today", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-en-top-three-plus-revenue",
    group: "english-expanded",
    locale: "en-AU",
    question: "Yesterday's top three products and today's revenue?",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "Yesterday's top three products", intent: "report_top_product", period: "yesterday", limit: 3, rowsPresent: true },
        { question: "today's revenue", intent: "report_sales", period: "today", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-en-conversation-plus-ticket-count",
    group: "english-expanded",
    locale: "en-AU",
    question: "How much did we make yesterday, plus how many transactions?",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "How much did we make yesterday", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "how many transactions", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-en-three-mixed-questions",
    group: "english-expanded",
    locale: "en-AU",
    question: "How did sales go yesterday, what was the top product, and how many transactions?",
    maxMs: 13000,
    expected: {
      parts: [
        { question: "How did sales go yesterday", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "what was the top product", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
        { question: "how many transactions", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-en-today-revenue-yesterday-ticket",
    group: "english-expanded",
    locale: "en-AU",
    question: "Today's revenue? And yesterday's average ticket?",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "Today's revenue", intent: "report_sales", period: "today", native: "sales" },
        { question: "yesterday's average ticket", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-en-units-and-aov",
    group: "english-expanded",
    locale: "en-AU",
    question: "How many units did we sell yesterday and what was the average order value?",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "How many units did we sell yesterday", intent: "report_qty", period: "yesterday", qtyRowsPresent: true },
        { question: "what was the average order value", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-en-which-product-sold-best",
    group: "english-expanded",
    locale: "en-AU",
    question: "What was yesterday's revenue and which product sold best?",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "What was yesterday's revenue", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "which product sold best", intent: "report_top_product", period: "yesterday", limit: 1, rowsPresent: true },
      ],
    },
  },
  {
    id: "expanded-en-take-two-days",
    group: "english-expanded",
    locale: "en-AU",
    question: "How much did we take yesterday and the day before yesterday?",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "How much did we take yesterday", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "How much did we take the day before yesterday", intent: "report_sales", period: "day_before", native: "sales" },
      ],
    },
  },
  {
    id: "expanded-en-sales-profit-and-aov",
    group: "english-expanded",
    locale: "en-AU",
    question: "Yesterday sales, gross profit and average order value?",
    maxMs: 10000,
    expected: {
      parts: [
        { question: "Yesterday sales", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "Yesterday average order value", intent: "report_aov", period: "yesterday", native: "aov" },
      ],
    },
  },
  {
    id: "expanded-en-revenue-then-live-inventory-value",
    group: "english-expanded",
    locale: "en-AU",
    question: "What was our revenue yesterday? Also tell me the inventory value.",
    maxMs: 11000,
    expected: {
      parts: [
        { question: "What was our revenue yesterday", intent: "report_sales", period: "yesterday", native: "sales" },
        { question: "the inventory value", intent: "report_stock_value", stockValue: true },
      ],
    },
  },
  {
    id: "expanded-guard-choice-plain-high",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天销量和营业额哪个高？",
    maxMs: 4000,
    expected: { forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product"], fastPathId: "comparison_clarification" },
  },
  {
    id: "expanded-guard-two-days-choice",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天和今天营业额哪个高？",
    maxMs: 4000,
    expected: { forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product"], fastPathId: "comparison_clarification" },
  },
  {
    id: "expanded-guard-difference",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天销量比前天多了多少？",
    maxMs: 4000,
    expected: { forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product"], fastPathId: "comparison_clarification" },
  },
  {
    id: "expanded-guard-compared-periods",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天营业额和今天营业额相比怎么样？",
    maxMs: 4000,
    expected: { forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product"], fastPathId: "comparison_clarification" },
  },
  {
    id: "expanded-guard-units-versus-profit",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天销量和利润哪个高？",
    maxMs: 4000,
    expected: { forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product"], fastPathId: "comparison_clarification" },
  },
  {
    id: "expanded-guard-two-prior-days-choice",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天和前天的营业额哪个高？",
    maxMs: 4000,
    expected: { forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product"], fastPathId: "comparison_clarification" },
  },
  {
    id: "expanded-guard-pronoun-products",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天销量前五是谁，它们的销售额分别是多少？",
    maxMs: 4000,
    expected: { forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product", "report_top_product_revenue"], fastPathId: "reference_clarification" },
  },
  {
    id: "expanded-guard-pronoun-category",
    group: "guard",
    kind: "guard",
    locale: "zh-CN",
    question: "昨天哪个品类卖得最好，该品类最畅销的商品是什么？",
    maxMs: 4000,
    expected: { forbiddenIntents: ["report_sales", "report_qty", "report_aov", "report_top_product", "report_top_product_revenue"], fastPathId: "reference_clarification" },
  },
];
