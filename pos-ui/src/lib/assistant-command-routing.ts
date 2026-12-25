/*
 * This is only a route hint before /api/ai/commands/parse.  It used to test
 * for any occurrence of “update/change/修改” or “customer + phone/email”, so
 * read-only questions such as “列出最近购买的客户手机号和邮箱” hit the write
 * preview endpoint and surfaced its schema error.  Require an imperative
 * mutation form instead of a topic word.
 */
const englishEditorialStart = /^\s*(?:(?:please|kindly)\s+|(?:can|could|would|will)\s+you\s+(?:please\s+)?)?(?:change|update|edit|modify|set|rename|increase|raise|decrease|lower|reduce|adjust)\b/i;
const englishEditTarget = /\b(?:price|prices|phone|mobile|email|name|address|stock|quantity|product|customer|supplier|order|item)\b/i;
const chineseEditorialStart = /^\s*(?:(?:请|麻烦|请帮我|帮我|帮忙)\s*)?(?:修改|更新|更改|调整|重命名|改名|设置|设为|改价|调价)(?!了|过|的)/;
const chineseEditTarget = /(?:商品|产品|客户|顾客|库存|价格|售价|电话|手机|邮箱|名称|名字|地址|条码|分类|供应商|订单|数量)/;
const chineseChangeValue = /^\s*(?:(?:请|麻烦|请帮我|帮我|帮忙)\s*)?(?:把|将|给)[\s\S]{0,100}(?:改成|改为|设置为|设为|调整为|调成|调到|更新为|修改为|重命名为|改名为|换成|提高到|降低到|减少到|增加到|加价到|减价到|改到|补货到|补到|加到|改了|改掉)/;
const quantifiedReplenishmentWrite = /\b(?:replenish|restock)\s+(?:the\s+)?[\p{L}\p{N}-]+\s+(?:to|by|with)\s+\d+|(?:把|将)?[^，。！？\n]{1,24}补货(?:到|至)\s*\d+/iu;

export function looksLikeAssistantWriteCommand(text: string): boolean {
  return (englishEditorialStart.test(text) && englishEditTarget.test(text))
    || (chineseEditorialStart.test(text) && chineseEditTarget.test(text))
    || chineseChangeValue.test(text)
    || quantifiedReplenishmentWrite.test(text);
}

export const EXPIRY_REVIEW_HREF = "/purchases?tab=expiry-review";
export type ExpiryReviewDateType = "USE_BY" | "BEST_BEFORE";

const expiryReviewNavigation = /^(?:(?:open|show(?: me)?|view) (?:the )?expiry review|(?:查看|打开|显示)临期复核)$/iu;
const expiryReviewStockQuestion = /^(?:(?:which|what|any) (?:(?:batches|products|stock|items) )?(?:are |is )?(?:expiring soon|expires soon|near expiry|expired)|show(?: me)? (?:expired|near-expiry) (?:batches|products|stock|items))$/iu;
const expiryDateQuestion = /^(?:which|what|any) (?:batches|products|stock|items) (?:have|with)\b.*\b(?:use[- ]by|best[- ]before|expiry|expiration)(?: date)?\b.*\b(?:within|next|coming)\b.*\d+ days?$/iu;
const expiryReviewChineseQuestion = /^(?:(?:查看|打开|显示)(?:临期商品|临期批次|临期复核)|(?:临期商品|临期批次|过期商品)(?:有哪些)?|哪些(?:商品|批次)(?:快到期|即将到期|已过期|临期)|(?:快到期|即将到期)的(?:商品|批次))$/u;

export type ExpiryReviewStatus = "all" | "upcoming" | "expired";

export function expiryReviewStatusForQuestion(text: string): ExpiryReviewStatus | null {
  const question = text.trim().replace(/[?？。.!！]+$/u, "").trim();
  if (expiryReviewNavigation.test(question)) return "all";
  if (!expiryReviewStockQuestion.test(question) && !expiryDateQuestion.test(question) && !expiryReviewChineseQuestion.test(question)) return null;
  return /\bexpired\b|过期/iu.test(question) ? "expired" : "upcoming";
}

export function expiryReviewDateTypeForQuestion(text: string): ExpiryReviewDateType | null {
  const question = text.trim().replace(/[?？。.!！]+$/u, "").trim();
  if (!expiryDateQuestion.test(question)) return null;
  return /\bbest[- ]before\b/iu.test(question) ? "BEST_BEFORE" : "USE_BY";
}
