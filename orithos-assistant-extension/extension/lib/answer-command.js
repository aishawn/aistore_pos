/**
 * Chrome extension parity for the web POS assistant's write-command flow.
 *
 * Mirrors the routing hints from pos-ui/src/lib/assistant-command-routing.ts
 * and the preview contract of AiCommandPreviewCard. Routing is only a UI hint:
 * the backend remains the authority for permissions, previews and executes.
 */

const COMMAND_ID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export const COMMAND_MAX_ITEMS = 100;
export const COMMAND_RENDER_LIMIT = 50;
const MAX_SUMMARY = 2000;
const MAX_ITEM_TEXT = 500;
const MAX_CHANGES = 80;
const MAX_WRITE_REQUESTS = 20;

/* ---------- Routing hints (verbatim parity with the web client) ---------- */

const englishEditorialStart = /^\s*(?:(?:please|kindly)\s+|(?:can|could|would|will)\s+you\s+(?:please\s+)?)?(?:change|update|edit|modify|set|rename|increase|raise|decrease|lower|reduce|adjust)\b/i;
const englishEditTarget = /\b(?:price|prices|phone|mobile|email|name|address|stock|quantity|product|customer|supplier|order|item)\b/i;
const chineseEditorialStart = /^\s*(?:(?:请|麻烦|请帮我|帮我|帮忙)\s*)?(?:修改|更新|更改|调整|重命名|改名|设置|设为|改价|调价)(?!了|过|的)/;
const chineseEditTarget = /(?:商品|产品|客户|顾客|库存|价格|售价|电话|手机|邮箱|名称|名字|地址|条码|分类|供应商|订单|数量)/;
const chineseChangeValue = /^\s*(?:(?:请|麻烦|请帮我|帮我|帮忙)\s*)?(?:把|将|给)[\s\S]{0,100}(?:改成|改为|设置为|设为|调整为|调成|调到|更新为|修改为|重命名为|改名为|换成|提高到|降低到|减少到|增加到|加价到|减价到|改到|补货到|补到|加到|改了|改掉)/;
const quantifiedReplenishmentWrite = /\b(?:replenish|restock)\s+(?:the\s+)?[\p{L}\p{N}-]+\s+(?:to|by|with)\s+\d+|(?:把|将)?[^，。！？\n]{1,24}补货(?:到|至)\s*\d+/iu;

export function looksLikeAssistantWriteCommand(text) {
  const value = String(text || "");
  return (englishEditorialStart.test(value) && englishEditTarget.test(value))
    || (chineseEditorialStart.test(value) && chineseEditTarget.test(value))
    || chineseChangeValue.test(value)
    || quantifiedReplenishmentWrite.test(value);
}

/**
 * Canonical read-only operations questions always go to the normal assistant
 * workflow even though some (e.g. "what should I restock") contain write verbs.
 */
export function operationsPreviewIntent(question) {
  const text = String(question || "").trim().toLowerCase()
    .replace(/[?？。.!！]+$/, "")
    .replace(/\s+/g, " ");
  if (["analyse low stock items and suggest what to reorder", "analyze low stock items and suggest what to reorder",
    "what should i restock", "哪些商品需要补货", "低库存补货建议"].includes(text)) return "replenishment";
  if (["show me this week's sales performance", "show me this week’s sales performance",
    "this week's sales", "本周销售额", "查看本周销售表现"].includes(text)) return "sales_week";
  if (["suggest ways to grow my store", "how can i grow my store", "store growth opportunities",
    "怎么把店做好", "如何把店做好", "增长机会", "店铺增长建议"].includes(text)) return "opportunities";
  return null;
}

/** Typing the confirmation phrase in the composer confirms the pending preview, like the web panel. */
export function isCommandConfirmation(text) {
  return /^(?:确认|确认修改|确认执行|confirm|confirmed|execute)$/i.test(String(text || "").trim());
}

export function isCommandId(value) {
  return typeof value === "string" && COMMAND_ID_RE.test(value.trim());
}

/* ---------- Storage-safe command compaction ---------- */

function text(value, max = MAX_ITEM_TEXT) {
  if (value === null || value === undefined) return "";
  return String(value).slice(0, max);
}

function scalarOrJson(value) {
  if (value === null || value === undefined) return null;
  if (typeof value === "string") return value.slice(0, MAX_ITEM_TEXT);
  if (typeof value === "number") return Number.isFinite(value) ? value : null;
  if (typeof value === "boolean") return value;
  try {
    return JSON.stringify(value).slice(0, MAX_ITEM_TEXT);
  } catch {
    return null;
  }
}

function compactItem(item) {
  if (!item || typeof item !== "object") return null;
  const id = Number(item.id);
  return {
    id: Number.isFinite(id) ? id : null,
    name: text(item.name, 300),
    field: text(item.field, 100),
    before: scalarOrJson(item.before),
    after: scalarOrJson(item.after),
    reason: item.reason == null ? null : text(item.reason, MAX_ITEM_TEXT),
    status: item.status == null ? null : text(item.status, 50),
  };
}

function compactItems(value) {
  if (!Array.isArray(value)) return [];
  return value.slice(0, COMMAND_MAX_ITEMS).map(compactItem).filter(Boolean);
}

function compactChanges(value) {
  if (!value || typeof value !== "object" || Array.isArray(value)) return {};
  const changes = {};
  for (const [key, raw] of Object.entries(value).slice(0, MAX_CHANGES)) {
    changes[text(key, 100)] = scalarOrJson(raw);
  }
  return changes;
}

/**
 * Keeps only the fields the preview card renders and bounds their size so a
 * large bulk preview cannot exhaust chrome.storage.local. Returns null when the
 * payload is not a usable command response.
 */
export function compactCommandResponse(raw) {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  if (!isCommandId(raw.commandId)) return null;
  const confidence = Number(raw.confidence);
  return {
    commandId: raw.commandId.trim(),
    type: text(raw.type, 64).trim(),
    status: text(raw.status, 32).trim() || "DRAFT",
    confidence: Number.isFinite(confidence) ? confidence : 0,
    requiresConfirmation: raw.requiresConfirmation === true,
    summary: text(raw.summary, MAX_SUMMARY),
    items: compactItems(raw.items),
    excludedItems: compactItems(raw.excludedItems),
    changes: compactChanges(raw.changes),
    expiresAt: text(raw.expiresAt, 64),
    version: text(raw.version, 128),
    writeRequests: Array.isArray(raw.writeRequests)
      ? raw.writeRequests.filter((entry) => typeof entry === "string").slice(0, MAX_WRITE_REQUESTS).map((entry) => entry.slice(0, 200))
      : [],
  };
}

/* ---------- Effective state helpers (mirror AiCommandService.effectiveStatus) ---------- */

export function effectiveCommandStatus(command, now = Date.now()) {
  const status = text(command?.status, 32).trim() || "DRAFT";
  if (status !== "PREVIEWED") return status;
  const expiresAt = Date.parse(String(command?.expiresAt || ""));
  if (Number.isFinite(expiresAt) && expiresAt <= now) return "EXPIRED";
  return status;
}

export function commandCanCancel(command, now = Date.now()) {
  return effectiveCommandStatus(command, now) === "PREVIEWED";
}

export function commandRequiresConfirmation(command, now = Date.now()) {
  return command?.requiresConfirmation === true && commandCanCancel(command, now);
}

export function commandIsReplenishment(command) {
  return String(command?.type || "").trim() === "PREVIEW_REPLENISHMENT";
}

export function isChineseCommand(command, lang = "en") {
  return lang === "zh" || /[\u3400-\u9fff]/.test(`${command?.summary || ""}${command?.type || ""}`);
}

export function commandConfirmationText(command, lang = "en") {
  return isChineseCommand(command, lang) ? "确认修改" : "confirm";
}

export function formatCommandValue(value) {
  if (value === null || value === undefined) return "";
  if (typeof value === "string") return value;
  if (typeof value === "number") return Number.isFinite(value) ? String(value) : "";
  if (typeof value === "boolean") return value ? "true" : "false";
  try {
    return JSON.stringify(value);
  } catch {
    return "";
  }
}

/** Excluded rows are summarised by reason, as on the web preview card. */
export function commandExcludedReason(command) {
  const excluded = Array.isArray(command?.excludedItems) ? command.excludedItems : [];
  return excluded.map((item) => String(item?.reason || "").trim()).filter(Boolean).join("; ");
}

/**
 * User-facing failure copy for the three command calls. Backend messages are
 * preserved when present (they explain unsupported commands / unavailable
 * service), otherwise the same defaults the web panel uses.
 */
export function commandErrorText(error, action = "parse", lang = "en") {
  const zh = lang === "zh";
  const code = Number(error?.code);
  const message = typeof error?.message === "string" ? error.message.trim() : "";
  if (action === "parse") {
    if (code === 42220) {
      return zh
        ? "这句话不能作为受支持的修改指令。请明确写出要修改的对象、字段和新值；只读查询请直接用提问方式告诉我。"
        : "This could not be prepared as a supported change command. Name the item, field and new value explicitly; ask read-only questions in the normal way.";
    }
    if (code === 50320) {
      return zh
        ? "AI 修改指令服务暂时不可用，请稍后重试；我没有执行任何更改。"
        : "The AI change service is temporarily unavailable. Try again later; no changes were made.";
    }
    if (message) return message;
    return zh ? "无法准备这项修改请求，我没有执行任何更改。" : "The change request could not be prepared.";
  }
  if (action === "cancel") {
    if (message) return message;
    return zh ? "无法取消这项预览。" : "Could not cancel this preview.";
  }
  if (message) return message;
  return zh ? "无法确认并应用这项修改。" : "The change could not be confirmed.";
}
