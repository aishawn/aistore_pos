"use client";

import {
  assistantRequestTimeoutMs,
  assistantThinkingProgressHint,
  assistantTimeoutMessage,
  operationsPreviewIntent,
  prefetchOperationsPreviewSnapshots,
  readOperationsPreview,
} from "@/lib/assistant-operations-preview";
import { clearOperationsPreviewSnapshots } from "@/lib/assistant-operations-snapshot-cache";
import { fallbackHrefForQuickAction, questionForQuickAction, shortcutForQuickAction, WORKSPACE_HERO_SHORTCUTS } from "@/lib/assistant-shortcuts";
import {
  aiOnlyAttentionCardIdFromSearch,
  aiOnlyDailyBriefVisible,
  aiOnlyDraftFromSearch,
} from "@/lib/ai-only-dashboard";
import { EXPIRY_REVIEW_HREF, expiryReviewDateTypeForQuestion, expiryReviewStatusForQuestion, looksLikeAssistantWriteCommand } from "@/lib/assistant-command-routing";

import { useCallback, useEffect, useEffectEvent, useRef, useState } from "react";
import { AssistantComposer } from "@/components/AssistantComposer";
import { AiCommandPreviewCard } from "@/components/ai/AiCommandPreviewCard";
import { AssistantDailyBriefCard } from "@/components/ai/AssistantDailyBriefCard";
import { AssistantSettingsDialog } from "@/components/ai/AssistantSettingsDialog";
import { ReplenishmentBriefCard, type ReplenishmentSecondaryAction } from "@/components/ai/ReplenishmentBriefCard";
import { PricingBriefCard, ProductCountCard, RankingBriefCard, RecommendationBriefCard, SalesSummaryCard } from "@/components/ai/AssistantBriefCards";
import { RichAssistantText } from "@/components/ai/RichAssistantText";
import { OrithosLogo } from "@/components/OrithosLogo";
import { createPortal } from "react-dom";
import Link from "next/link";
import { NEGATIVE_STOCK_REVIEW_HREF } from "@/lib/replenishment-safety";
import { usePathname, useRouter } from "next/navigation";
import { ArrowUpRight, BarChart3, Boxes, ChevronDown, ClipboardList, Clock3, Eraser, ExternalLink, History, Lightbulb, MessageCircle, PackageSearch, Plus, RefreshCw, Settings2, ShoppingCart, Sparkles, Tag, TrendingUp, Users, Wine, X } from "lucide-react";
import { cn, formatReportColumnHeader } from "@/lib/utils";
import {
  acknowledgeAiAssistantPartsRendered,
  api,
  askAssistant,
  fetchAiChatThread,
  fetchAiChatThreads,
  fetchAiClientConfig,
  parseAiCommand,
  confirmAiCommand,
  ApiError,
  type AssistantCard,
  type AiChatThreadSummary,
  type AssistantResponse,
  type AiCommandResponse,
} from "@/lib/api";
import {
  resolveEntityAction,
} from "@/lib/ai-entity-actions";
import { entityActionPage, isReadOnlyEntityOperation } from "@/lib/ai-entity-routing";
import { assistantCardCtaLabel, assistantCardTitle, assistantSaleActionHref, normalizeAssistantHref, resolveAssistantCardCta } from "@/lib/assistant-card-cta";
import { assistantCardMetadataValue, messageMetadataAppliesToCards, restoredAssistantCardFields, retryQuestionForAssistantCards } from "@/lib/assistant-chat-history";
import { countRenderedCompoundParts, expandAssistantAnswerParts } from "@/lib/assistant-compound";
import { assistantAbortOutcome, type AssistantAbortReason } from "@/lib/assistant-request-state";
import { assistantCardDisplayStatus, assistantDataTimestampLabel, assistantDisplayDataSource, assistantProvenanceFields, assistantReportDataStatus, assistantReportDateRange, assistantReturnedSalesDateSummary, assistantStoreScopeLabel, formatAssistantReportTableCell, requestedSalesDateRange } from "@/lib/assistant-provenance";
import { parseReplenishmentBrief, replenishmentTimeZoneLabel } from "@/lib/assistant-replenishment";
import { parsePricingBrief, parseProductCountBrief, parseRankingBrief, parseRecommendationBrief, parseSalesBrief, parseSalesReportBrief } from "@/lib/assistant-briefs";
import { isVerifiedCustomerLookup } from "@/lib/assistant-lookup-routing";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { AiFabIcon } from "@/components/AiFabIcon";
import { useOptionalAiAssistant } from "@/lib/ai-assistant";
import { useOptionalSellScreen, type LeftView } from "@/lib/sell-screen";
import { loadAssistantPreferences, persistAssistantPreferences, type AssistantPreferences } from "@/lib/assistant-preferences";
import { firstLookWaitEstimateLabel, shopfrontStage } from "@/lib/shopfront-sync-status";
import { useShopfrontSyncStatus } from "@/lib/use-shopfront-sync-status";


const FLOAT_SHADOW =
  "0 4px 24px rgba(37, 99, 235, 0.10), 0 1px 4px rgba(15, 23, 42, 0.06)";
const FLOAT_POS_KEY = "orithos-ai-float-anchor";
const DRAG_THRESHOLD_PX = 6;
const FIRST_LOOK_REMINDER_KEY = "orithos.firstLookReminder.v1";
/**
 * Provenance metadata is already shown once underneath the answer. Keep these
 * machine-oriented columns out of every assistant result table, not only sales:
 * repeating a raw `dataAsOf` in each row duplicates the formatted footer time.
 */
const REPORT_TABLE_METADATA_COLUMNS = new Set(["reportDataStatus", "costAvailable", "dataAsOf", "dataSource"]);

type FloatAnchor = { x: number; y: number };

function defaultAnchor(bottomInset = 88): FloatAnchor {
  if (typeof window === "undefined") return { x: 88, y: 88 };
  const mobileInset = window.matchMedia("(max-width: 767px)").matches ? bottomInset : 24;
  return { x: window.innerWidth - 24, y: window.innerHeight - mobileInset };
}

function mobileFloatBottomInset(pathname: string, compactRegister: boolean): number {
  if (pathname === "/invoices/new" || pathname === "/close") return 176;
  return compactRegister ? 108 : 88;
}

function loadAnchor(): FloatAnchor | null {
  const stores: Storage[] = [];
  try { stores.push(window.localStorage); } catch { /* unavailable */ }
  try { stores.push(window.sessionStorage); } catch { /* unavailable */ }
  for (const storage of stores) {
    try {
      const raw = storage.getItem(FLOAT_POS_KEY);
      if (!raw) continue;
      const parsed = JSON.parse(raw) as FloatAnchor;
      if (Number.isFinite(parsed?.x) && Number.isFinite(parsed?.y)) return parsed;
    } catch {
      /* Try the next storage; unavailable storage must not break the launcher. */
    }
  }
  return null;
}

function saveAnchor(anchor: FloatAnchor) {
  try {
    window.localStorage.setItem(FLOAT_POS_KEY, JSON.stringify(anchor));
  } catch {
    /* Position remains usable for this mount without browser storage. */
  }
}

function clearSavedAnchor() {
  try { window.localStorage.removeItem(FLOAT_POS_KEY); } catch { /* unavailable */ }
  try { window.sessionStorage.removeItem(FLOAT_POS_KEY); } catch { /* unavailable */ }
}

function clampAnchor(anchor: FloatAnchor, width: number, height: number, bottomInset = 8): FloatAnchor {
  const margin = 8;
  const minX = width + margin;
  const minY = height + margin;
  const mobile = window.matchMedia("(max-width: 767px)").matches;
  const maxX = Math.max(minX, window.innerWidth - (mobile ? 0 : margin));
  const maxY = Math.max(minY, window.innerHeight - bottomInset);
  return {
    x: Math.min(Math.max(minX, anchor.x), maxX),
    y: Math.min(Math.max(minY, anchor.y), maxY),
  };
}

function findClearAnchor(anchor: FloatAnchor, width: number, height: number, bottomInset = 8): FloatAnchor {
  const preferred = clampAnchor(anchor, width, height, bottomInset);
  const mobile = window.matchMedia("(max-width: 767px)").matches;

  const margin = 8;
  const minX = width + margin;
  const maxX = Math.max(minX, window.innerWidth - (mobile ? 0 : margin));
  const minY = height + (mobile ? 64 : margin);
  const maxY = Math.max(minY, window.innerHeight - bottomInset);
  const obstacles = Array.from(document.querySelectorAll<HTMLElement>(
    "button, a, input, select, textarea, [role='button'], h1, h2, h3, p, label, dt, dd, span",
  )).flatMap((element) => {
    if (element.closest("[data-ai-fab]") || element.getClientRects().length === 0) return [];
    const style = window.getComputedStyle(element);
    if (style.visibility === "hidden" || style.display === "none") return [];
    const rect = element.getBoundingClientRect();
    if (rect.width === 0 || rect.height === 0 || rect.right <= 0 || rect.bottom <= 0 || rect.left >= window.innerWidth || rect.top >= window.innerHeight) return [];
    const interactive = element.matches("button, a, input, select, textarea, [role='button']");
    const text = element.textContent?.trim();
    const compactText = element.matches("span")
      && (style.display === "inline-flex" || style.display === "inline-block")
      && rect.width <= 180
      && rect.height <= 64
      && Boolean(text)
      && (text?.length ?? 0) <= 60;
    if (!interactive && !element.matches("h1, h2, h3, p, label, dt, dd") && !compactText) return [];
    return [{ rect, weight: interactive ? 8 : 3 }];
  });

  const score = (candidate: FloatAnchor) => {
    const left = candidate.x - width;
    const top = candidate.y - height;
    return obstacles.reduce((total, obstacle) => {
      const overlapWidth = Math.max(0, Math.min(candidate.x, obstacle.rect.right + 6) - Math.max(left, obstacle.rect.left - 6));
      const overlapHeight = Math.max(0, Math.min(candidate.y, obstacle.rect.bottom + 6) - Math.max(top, obstacle.rect.top - 6));
      return total + overlapWidth * overlapHeight * obstacle.weight;
    }, 0);
  };

  if (score(preferred) === 0) return preferred;
  // Keep the mobile launcher out of the top bar. The header gap can look empty
  // to the obstacle scanner while still colliding with the brand and menu.
  // A lower anchor is predictable and leaves navigation permanently usable.
  if (mobile) {
    const lowerBottomInset = Math.max(bottomInset, 88);
    const lowerAnchor = { x: window.innerWidth - margin, y: window.innerHeight - lowerBottomInset };
    // Only use the predictable lower position when it is genuinely clear.
    // Otherwise continue the grid search so the launcher does not cover
    // async empty states or explanatory copy near the bottom of a page.
    if (score(lowerAnchor) === 0) return clampAnchor(lowerAnchor, width, height, lowerBottomInset);
  }

  let best = preferred;
  let bestScore = score(preferred);
  let bestDistance = Number.POSITIVE_INFINITY;
  const consider = (candidate: FloatAnchor) => {
    const candidateScore = score(candidate);
    const distance = (candidate.x - preferred.x) ** 2 + (candidate.y - preferred.y) ** 2;
    if (candidateScore < bestScore || (candidateScore === bestScore && distance < bestDistance)) {
      best = candidate;
      bestScore = candidateScore;
      bestDistance = distance;
    }
  };
  for (let y = minY; y <= maxY; y += 32) {
    for (let x = minX; x <= maxX; x += 32) consider({ x, y });
  }
  // The stepped scan can miss the exact viewport edge, which is often the
  // only clear strip beside a full-width mobile card.
  for (const y of [minY, preferred.y, maxY]) consider({ x: maxX, y });
  return clampAnchor(best, width, height, bottomInset);
}

interface ChatCta {
  label: string;
  href: string;
}

interface ChatMessage {
  role: "user" | "assistant";
  text: string;
  question?: string;
  table?: { columns: string[]; rows: Record<string, unknown>[] } | null;
  reportId?: number | null;
  cards?: AssistantCard[] | null;
  /** Independently answered clauses of one compound reply. */
  parts?: AssistantResponse["parts"];
  /** Display-only clause number when a compound reply is expanded into separate blocks. */
  compoundPartIndex?: number | null;
  /** Persisted assistant message id shared by all displayed clauses of a compound reply. */
  assistantMessageId?: number | null;
  /** Preferred: one or more in-chat action buttons (navigate only on tap). */
  links?: ChatCta[] | null;
  /** @deprecated prefer links — kept for single-CTA call sites */
  cta?: ChatCta | null;
  retryQuestion?: string | null;
  source?: string | null;
  dataSource?: string | null;
  storeScope?: string | null;
  dataAsOf?: string | null;
  reportPeriodFrom?: string | null;
  reportPeriodTo?: string | null;
  reportPeriodRange?: string | null;
  reportTimeZone?: string | null;
  reportDataStatus?: string | null;
  requestedDateRange?: string | null;
  suggestedFollowUps?: string[] | null;
  clarificationRequired?: boolean;
  clarifyingQuestion?: string | null;
  requiresConfirmation?: boolean;
  diagnostics?: {
    intent: string;
    latencyMs: number;
    status: "ok" | "error";
  };
  command?: AiCommandResponse | null;
  /** A first-look wait is a capability gate, not a failed answer or a retryable error. */
  capabilityWait?: {
    stage: string | null;
    minutesMin: number | null;
    minutesMax: number | null;
    nextRetryAt: string | null;
  } | null;
}

function messageLinks(msg: ChatMessage): ChatCta[] {
  const links = msg.links && msg.links.length > 0 ? msg.links : msg.cta ? [msg.cta] : [];
  return links.flatMap((link) => {
    const href = normalizeAssistantHref(link.href);
    return href ? [{ ...link, href }] : [];
  });
}

/** Compact chip label: "Open stock list" → "Stock list". */
function shortChatLinkLabel(label: string): string {
  return label.replace(/^Open\s+/i, "").trim() || label;
}

/** Quiet text-link CTA — secondary to the answer; click when interested. */
const chatNavLinkClassName =
  "inline-flex min-h-9 cursor-pointer items-center gap-1 rounded-md px-0.5 py-1 text-[12px] font-medium text-[var(--oh-muted)] underline decoration-[var(--oh-border)] underline-offset-2 transition-colors hover:text-[var(--oh-primary)] hover:decoration-[var(--oh-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] focus-visible:ring-offset-2";

/**
 * In-chat navigation actions as quiet text links so the answer stays primary.
 */
function ChatActionLinks({
  links,
  onOpenLink,
  className,
}: {
  links: ChatCta[];
  onOpenLink: (href: string) => void;
  className?: string;
}) {
  if (links.length === 0) return null;

  return (
    <div
      role="group"
      aria-label={links.length > 1 ? "Related pages" : undefined}
      className={cn(
        "mt-2 flex flex-wrap items-center gap-x-3 gap-y-1",
        className,
      )}
    >
      {links.map((link) => (
    <button
          key={`${link.href}-${link.label}`}
          type="button"
          aria-label={link.label}
          onClick={() => onOpenLink(link.href)}
          className={chatNavLinkClassName}
        >
          {links.length === 1 ? link.label : shortChatLinkLabel(link.label)}
          <ExternalLink className="h-3 w-3 shrink-0 opacity-70" aria-hidden />
        </button>
      ))}
    </div>
  );
}

function AssistantReportLink({ reportId, chinese }: { reportId: number; chinese: boolean }) {
  return (
    <a
      href={`/reports/ai/${reportId}`}
      target="_blank"
      rel="noopener noreferrer"
      className="ai-report-link"
    >
      {chinese ? "查看完整报表" : "View full report"}
      <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
    </a>
  );
}

/** Friendly labels for deferred navigation CTAs inside the chat. */
function labelForHref(href: string): string {
  const path = href.split("?")[0].split("#")[0] || "/";
  const known: Record<string, string> = {
    "/": "Open sell screen",
    "/products": "Open products",
    "/customers": "Open customers",
    "/promotions": "Open promotions",
    "/stock/list": "Open stock list",
    "/stock/replenishment": "Open replenishment",
    "/stock/capped-pricing": "Open price review",
    "/stock/bulk-price-edit": "Open bulk price edit",
    "/stock/buying-periods": "Open buying periods",
    "/sommelier": "Open wine recommendations",
    "/recommend": "Open recommendations",
    "/recommend/grocery": "Open grocery recommendations",
    "/invoices": "Open supplier invoices",
    "/invoices/scan": "Open supplier invoices",
    "/invoices/new": "Scan supplier invoice",
    "/history": "Open sales history",
    "/purchases": "Open purchases",
    "/suppliers": "Open suppliers",
    "/orders": "Open orders",
    "/stocktake": "Open stocktake",
    "/classifications": "Open classifications",
    "/customer-groups": "Open customer groups",
    "/pricelists": "Open pricelists",
    "/giftcards": "Open gift cards",
    "/customers/balances": "Open customer balances",
    "/reports/ai": "Open AI reports",
  };
  if (known[path]) return known[path];
  if (path.startsWith("/products/")) return "Open product";
  if (path.startsWith("/customers/")) return "Open customer";
  if (path.startsWith("/reports/ai/")) return "Open report";
  if (path.startsWith("/sommelier/")) return "Open wine recommendations";
  if (path.startsWith("/recommend/")) return "Open recommendations";
  if (path.startsWith("/invoices")) return "Open supplier invoices";
  if (path.startsWith("/stock/")) return "Open stock page";
  return "Open page";
}

function isPlaceholderNavigateAnswer(text: string): boolean {
  const t = text.trim();
  return (
    !t ||
    /^Opening(\u2026|\.\.\.|…)?$/i.test(t) ||
    /^Opening the requested workflow\.?$/i.test(t)
  );
}

function navigatePromptText(href: string, answer?: string | null): string {
  if (answer && !isPlaceholderNavigateAnswer(answer) && !isTechnicalIntentLabel(answer)) {
    return answer;
  }
  const label = labelForHref(href).replace(/^Open\s+/i, "");
  return `I found that in ${label}. Tap below when you are ready — I will not leave this chat until you do.`;
}

/** Intent display names / stubs that should never be shown as the chat answer. */
function isTechnicalIntentLabel(text: string): boolean {
  const t = text.trim();
  return /^(Entity CRUD|Report ad-hoc|Report adhoc|Navigate|Sale action|Opening…|Opening\.\.\.|OK)$/i.test(t);
}

function polishAssistantAnswer(
  text: string,
  intent?: string,
  responseLanguage: AssistantPreferences["responseLanguage"] = "auto",
  question = "",
): string {
  const raw = (text || "").trim();
  if (!raw || isTechnicalIntentLabel(raw)) {
    const chinese = prefersChinese(responseLanguage, question);
    if (chinese) {
      if (intent === "entity_action") {
        return "我可以帮你打开正确的库存或客户页面，但需要更明确的要求，例如“查询商品啤酒”或“打开补货”。";
      }
      if (intent === "report_adhoc") {
        return "暂不支持这项自定义报表。可以改问今日销售额、库存或其他受支持的报表。";
      }
      return "我可以查询销售、库存、商品、补货、定价或推荐。请换一种更具体的问法，或使用下方快捷操作。";
    }
    if (intent === "entity_action") {
      return "I can help you find the right Inventory or Customer page, but I need a clearer request — for example “search product beer” or “open replenishment”.";
    }
    if (intent === "report_adhoc") {
      return "That custom report is not available yet. Try Today's sales, Check stock, or open Products.";
    }
    return "I can help with sales, stock, products, replenishment, pricing, or wine. Try a Quick action below.";
  }
  return raw;
}

/** Map current route to a coarse surface hint for the assistant (never a tenant key). */
function surfaceFromPath(pathname: string | null | undefined): string {
  const path = (pathname || "/").toLowerCase();
  if (path.startsWith("/products")) return "products";
  if (path.startsWith("/stock")) return "stock";
  if (path.startsWith("/customers")) return "customers";
  if (path.startsWith("/reports") || path.startsWith("/ai/reports")) return "reports";
  if (path.startsWith("/sommelier")) return "sommelier";
  if (path.startsWith("/recommend")) return "recommend";
  if (path.startsWith("/invoices")) return "invoices";
  if (path === "/" || path.startsWith("/sell")) return "sell";
  return "";
}

const ENABLED_GREETING =
  "Hi, I'm the Orithos AI assistant. Ask about sales or stock, or try restock suggestions, price reviews, or product recommendations.";
const DISABLED_GREETING =
  "AI chat is off for this store. The shortcuts below still open the right page.";

function greetingText(enabled: boolean | null): string {
  return enabled === false ? DISABLED_GREETING : ENABLED_GREETING;
}

function isStockGreeting(text: string): boolean {
  return text === ENABLED_GREETING || text === DISABLED_GREETING;
}

function isStockCatalogueMiss(intent?: string, answer?: string): boolean {
  return intent === "report_stock"
    && /no matching stock found|没有找到匹配库存/i.test(answer ?? "");
}

const STOCK_MISS_RECOVERY_LINKS: ChatCta[] = [
  { label: "Open products", href: "/products" },
  { label: "Open stock list", href: "/stock/list" },
  { label: "Open replenishment", href: "/stock/replenishment" },
];

/** Whether a UI-generated bubble should use Chinese for the selected preference. */
function prefersChinese(preference: AssistantPreferences["responseLanguage"], question = ""): boolean {
  // A Chinese question always receives Chinese, even if an older saved
  // preference says English. English preference still governs English turns.
  if (/[\u3400-\u9fff]/u.test(question)) return true;
  return preference === "zh";
}

function aiFailureMessage(
  error: unknown,
  mode: "chat" | "voice",
  responseLanguage: AssistantPreferences["responseLanguage"] = "auto",
): string {
  const chinese = prefersChinese(responseLanguage);
  if (chinese) {
    if (error instanceof ApiError && error.status === 401) {
      return "登录已过期，请重新登录后使用 AI 助手。";
    }
    if (error instanceof ApiError && error.code === 50301) {
      return mode === "voice"
        ? "本店尚未启用 AI 语音转写，请直接输入问题。"
        : "本店尚未启用 AI 助手，请联系管理员；商品搜索和收银仍可使用。";
    }
    if (error instanceof ApiError && error.code === 50210) {
      return mode === "voice"
        ? "没有识别到清晰语音，请说话片刻后稍停再试。"
        : "AI 服务暂时无法完成请求，请重试，或打开销售报表、补货页面核对业务数据。";
    }
    if (error instanceof ApiError && error.code === 42901) {
      return mode === "voice"
        ? "本店本小时的 AI 使用额度已用完，请直接输入问题或稍后重试。"
        : "本店本小时的 AI 使用额度已用完，请稍后重试。";
    }
    return mode === "voice"
      ? "语音转写暂时无法连接 AI 助手，请检查网络或直接输入问题。"
      : "AI 助手暂时无法连接，请检查网络后重试。";
  }
  if (error instanceof ApiError && error.status === 401) {
    return "Your session has expired. Sign in again to use the assistant.";
  }
  if (
    error instanceof ApiError &&
    error.code === 50301
  ) {
    return mode === "voice"
      ? "AI voice transcription is not enabled for this store. Type your request instead."
      : "The AI assistant is not enabled for this store. Contact your administrator. Product search and checkout are still available.";
  }
  if (error instanceof ApiError && error.code === 50210) {
    return mode === "voice"
      ? "No clear speech was detected. Speak for a moment, then pause briefly and try again."
      : "The AI service could not complete this request. Retry, or open the sales dashboard or replenishment page to check business data.";
  }
  if (error instanceof ApiError && error.code === 42901) {
    return mode === "voice"
      ? "The store's hourly AI usage limit has been reached. Type your request or try again later."
      : "The store's hourly AI usage limit has been reached. Try again later, or open the recommendation page for wine and grocery picks.";
  }
  return mode === "voice"
    ? "Voice transcription could not reach the assistant. Check your connection or type your request instead."
    : "The assistant could not connect. Check your connection and try again.";
}

const QUICK_ACTIONS = [
  "Today's sales",
  "What should I restock?",
  "Which prices should I review?",
  "Recommend a red wine under $30",
  "Something in stock for a BBQ under $20",
  "Products",
  "Check stock",
];

/** User-facing provenance only. Routing internals stay out of the conversation. */
function messageProvenanceParts(msg: ChatMessage, chinese: boolean, storeHost?: string | null): string[] {
  const parts: string[] = [];
  const colon = chinese ? "：" : ": ";
  const dataSource = assistantDisplayDataSource(msg.dataSource, chinese) ?? msg.dataSource;
  if (dataSource) parts.push(`${chinese ? "数据来源" : "Data source"}${colon}${dataSource}`);
  if (msg.requestedDateRange) parts.push(`${chinese ? "查询范围" : "Requested"}${colon}${msg.requestedDateRange}`);
  if (msg.reportPeriodRange) parts.push(`${chinese ? "报表期间" : "Report period"}${colon}${msg.reportPeriodRange}`);
  const storeScope = assistantStoreScopeLabel(msg.storeScope, chinese, storeHost);
  if (storeScope) parts.push(`${chinese ? "门店" : "Store"}${colon}${storeScope}`);
  if (msg.diagnostics?.intent === "report_sales" && msg.table?.rows?.length) {
    parts.push(assistantReturnedSalesDateSummary(msg.table.rows, chinese, msg.requestedDateRange));
  }
  if (msg.dataAsOf) {
    parts.push(`${chinese ? "数据时间" : "Data timestamp"}${colon}${assistantDataTimestampLabel(msg.dataAsOf, chinese, msg.reportTimeZone)}`);
  }
  if (msg.reportTimeZone) {
    parts.push(`${chinese ? "时区" : "Timezone"}${colon}${replenishmentTimeZoneLabel(msg.reportTimeZone, chinese) ?? msg.reportTimeZone}`);
  }
  const dataStatus = assistantReportDataStatus(msg.reportDataStatus, chinese);
  if (dataStatus) parts.push(`${chinese ? "数据状态" : "Data status"}${colon}${dataStatus}`);
  return parts;
}

const SELL_VIEWS = new Set<LeftView>(["keys", "parked", "customers", "promotions", "products"]);
const DISPATCHABLE_AI_INTENTS = new Set([
  "navigate",
  "sale_action",
  "search_customer",
  "search_product",
  "entity_action",
  "guided_action",
  "report_sales",
  "report_qty",
  "report_aov",
  "report_stock",
  "report_dead_stock",
  "report_adhoc",
]);

interface SellAiPanelProps {
  expanded: boolean;
  onExpandedChange: (expanded: boolean) => void;
  launcherVisible?: boolean;
  /**
   * `page` — fill the AppShell main column (Sidebar stays visible).
   * `float` — portal FAB / dock / mobile fullscreen overlay (default).
   */
  presentation?: "float" | "page";
  /** Force the expanded float panel to cover the viewport. */
  forceFullscreen?: boolean;
  /** Called after collapse when the host should leave a dedicated route. */
  onRequestClose?: () => void;
  /** Dedicated AI workspace chrome used by the /assistant route. */
  workspace?: boolean;
  /** The AI-only workspace reads imported data; it never exposes POS navigation or write shortcuts. */
  aiOnly?: boolean;
}

/** Sell page AI chat panel — intent → frontend dispatcher. */
export function SellAiPanel({
  expanded,
  onExpandedChange,
  launcherVisible = true,
  presentation = "float",
  forceFullscreen = false,
  onRequestClose,
  workspace = false,
  aiOnly = false,
}: SellAiPanelProps) {
  const pagePresentation = presentation === "page";
  const sell = useOptionalSellScreen();
  const ai = useOptionalAiAssistant();
  const router = useRouter();
  const pathname = usePathname();
  const [input, setInput] = useState("");
  const [messages, setMessages] = useState<ChatMessage[]>([
    { role: "assistant", text: ENABLED_GREETING },
  ]);
  const [busy, setBusy] = useState(false);
  const [requestCancelable, setRequestCancelable] = useState(false);
  const [orbCompleted, setOrbCompleted] = useState(false);
  const previousBusyRef = useRef(false);
  const [thinkingHint, setThinkingHint] = useState<string | null>(null);
  const [threadId, setThreadId] = useState<string | null>(null);
  const [historyOpen, setHistoryOpen] = useState(false);
  const [historyLoading, setHistoryLoading] = useState(false);
  const historyRequestRef = useRef(false);
  const [historyThreads, setHistoryThreads] = useState<AiChatThreadSummary[]>([]);
  const [historyError, setHistoryError] = useState<string | null>(null);
  const [quickActionsOpen, setQuickActionsOpen] = useState(true);
  // An explicit "remind me" choice only. There is no default completion
  // notification, and a retained question is never sent automatically.
  const [firstLookReminder, setFirstLookReminder] = useState<string | null>(null);
  const [firstLookReminderReady, setFirstLookReminderReady] = useState<string | null>(null);
  const reminderSync = useShopfrontSyncStatus(Boolean(firstLookReminder));
  const [aiEnabled, setAiEnabled] = useState<boolean | null>(null);
  const [clientConfigReady, setClientConfigReady] = useState(false);
  const [transcriptionAvailable, setTranscriptionAvailable] = useState<boolean | null>(null);
  // AI-only shows the POS daily-brief entry only with active AI access. The brief GET can
  // generate content, so it must not fire for a store that has not started its trial.
  const [aiOnlyDailyBriefAvailable, setAiOnlyDailyBriefAvailable] = useState(false);
  const [pendingAction, setPendingAction] = useState<string | null>(null);
  const [compactViewport, setCompactViewport] = useState(false);
  // Workflows are the assistant's fastest entry point; showing them collapsed hid the only
  // in-panel routing list behind a click.
  const [workflowsOpen, setWorkflowsOpen] = useState(true);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [assistantPreferences, setAssistantPreferences] = useState<AssistantPreferences>(loadAssistantPreferences);
  const threadLoadRef = useRef(0);
  const scrollRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const busyRef = useRef(false);
  const autoAskRef = useRef<string | null>(null);
  const attentionRetryRef = useRef<Record<string, string>>({});
  const requestControllerRef = useRef<AbortController | null>(null);
  const requestAbortReasonRef = useRef<AssistantAbortReason | null>(null);
  const floatRef = useRef<HTMLDivElement>(null);
  const dragRef = useRef<{
    pointerId: number;
    startX: number;
    startY: number;
    origX: number;
    origY: number;
    moved: boolean;
  } | null>(null);
  const suppressClickRef = useRef(false);
  const [mounted, setMounted] = useState(false);
  const storeHost = mounted && typeof window !== "undefined" ? window.location.hostname : null;
  const [anchor, setAnchor] = useState<FloatAnchor>(defaultAnchor);
  const [mobileViewport, setMobileViewport] = useState(false);
  const [dragging, setDragging] = useState(false);
  const restoreFocusRef = useRef<HTMLElement | null>(null);
  const restoreFabRef = useRef(false);
  useEffect(() => {
    try {
      const raw = window.localStorage.getItem(FIRST_LOOK_REMINDER_KEY);
      const parsed = raw ? (JSON.parse(raw) as { question?: unknown }) : null;
      if (typeof parsed?.question === "string" && parsed.question.trim()) {
        setFirstLookReminder(parsed.question);
      }
    } catch { /* A private browser may block storage; the chat still works. */ }
  }, []);
  useEffect(() => {
    if (!firstLookReminder) return;
    const stage = reminderSync.sync ? shopfrontStage(reminderSync.sync, "sales90d") : null;
    if (stage?.state !== "ready") return;
    try { window.localStorage.removeItem(FIRST_LOOK_REMINDER_KEY); } catch { /* best effort */ }
    setFirstLookReminder(null);
    setFirstLookReminderReady(firstLookReminder);
    // Only an explicit opt-in reaches this point. One reminder per saved
    // question; the question is still sent only when the owner chooses.
    try {
      if (typeof window.Notification !== "undefined" && window.Notification.permission === "granted") {
        new window.Notification("Your 90-day sales history is ready", {
          body: "Your question is still saved. Open Orithos to continue when you're ready.",
          tag: "orithos-first-look-reminder",
        });
      }
    } catch { /* In-app notice remains available when system notifications are blocked. */ }
  }, [firstLookReminder, reminderSync.sync]);

  function optInFirstLookReminder(question: string) {
    const trimmed = question.trim();
    if (!trimmed) return;
    try {
      window.localStorage.setItem(FIRST_LOOK_REMINDER_KEY, JSON.stringify({ question: trimmed }));
      setFirstLookReminder(trimmed);
      if (typeof window.Notification !== "undefined" && window.Notification.permission === "default") {
        void window.Notification.requestPermission();
      }
    } catch { /* best effort; never lose the editable question in the input box */ }
  }

  useEffect(() => {
    if (busy) {
      previousBusyRef.current = true;
      return;
    }
    if (!previousBusyRef.current) return;

    previousBusyRef.current = false;
    setOrbCompleted(true);
    const timeout = window.setTimeout(() => setOrbCompleted(false), 760);
    return () => window.clearTimeout(timeout);
  }, [busy]);

  // Phone browsers on the WEB shell still need a true fullscreen assistant.
  // Page presentation uses the same full-bleed chat chrome inside <main>.
  const fullscreenPanel =
    pagePresentation || forceFullscreen || compactViewport;

  const dismissPanel = useCallback(() => {
    if (!document.activeElement?.closest('[role="dialog"]')) {
      restoreFocusRef.current = null;
      restoreFabRef.current = false;
    }
    onExpandedChange(false);
    onRequestClose?.();
  }, [onExpandedChange, onRequestClose]);
  // Page mode keeps Sidebar interactive — Escape closes, but no focus trap.
  useDialogFocus(
    expanded && !pagePresentation,
    dismissPanel,
    "assistant",
    inputRef,
  );

  useEffect(() => {
    if (!pagePresentation || !expanded) return;
    function onKeyDown(event: KeyboardEvent) {
      if (event.key !== "Escape") return;
      if (document.activeElement?.closest('[role="dialog"], [role="alertdialog"]')) return;
      event.preventDefault();
      if (historyOpen) {
        setHistoryOpen(false);
        return;
      }
      dismissPanel();
    }
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [pagePresentation, expanded, dismissPanel, historyOpen]);

  useEffect(() => {
    if (typeof window === "undefined" || typeof window.matchMedia !== "function") return;
    const mq = window.matchMedia("(max-width: 767px)");
    const sync = () => setCompactViewport(mq.matches);
    sync();
    mq.addEventListener("change", sync);
    return () => mq.removeEventListener("change", sync);
  }, []);

  // Floating fullscreen assistant is a modal workspace. Keep the page underneath
  // from scrolling while it is open. Page presentation lives inside <main>.
  useEffect(() => {
    if (pagePresentation || !expanded || !fullscreenPanel) return;
    const previousOverflow = document.body.style.overflow;
    const previousOverscroll = document.body.style.overscrollBehavior;
    document.body.style.overflow = "hidden";
    document.body.style.overscrollBehavior = "none";
    return () => {
      document.body.style.overflow = previousOverflow;
      document.body.style.overscrollBehavior = previousOverscroll;
    };
  }, [pagePresentation, expanded, fullscreenPanel]);

  useEffect(() => {
    if (expanded) {
      if (restoreFabRef.current || restoreFocusRef.current) return;
      const activeElement = document.activeElement;
      restoreFocusRef.current = activeElement instanceof HTMLElement ? activeElement : null;
      return;
    }
    const trigger = restoreFocusRef.current;
    const restoreFab = restoreFabRef.current;
    restoreFocusRef.current = null;
    restoreFabRef.current = false;
    if (!trigger && !restoreFab) return;
    const frame = window.requestAnimationFrame(() => {
      if (trigger?.isConnected) {
        trigger.focus();
      } else if (restoreFab) {
        document.querySelector<HTMLElement>('[aria-label="Open Orithos AI assistant"]')?.focus();
      }
    });
    return () => window.cancelAnimationFrame(frame);
  }, [expanded]);

  function followChatLink(href: string) {
    const safeHref = normalizeAssistantHref(href);
    if (!safeHref) {
      pushAssistantNote("This assistant link is unavailable. Ask for the page again.");
      return;
    }
    collapsePanel({ skipRouteExit: true });
    router.push(safeHref);
  }

  /** Offer a page link inside chat. Only jump immediately when AI chat is off (shortcut mode). */
  function openWorkspace(href: string, note: string, options?: { immediate?: boolean; label?: string }) {
    const jumpNow = options?.immediate === true || aiEnabled === false;
    if (jumpNow) {
      pushAssistantNote(note);
      collapsePanel({ skipRouteExit: true });
      router.push(href);
      return;
    }
    const link = { label: options?.label ?? labelForHref(href), href };
    setMessages((prev) => [
      ...prev,
      {
        role: "assistant",
        text: navigatePromptText(href, note),
        cta: link,
        links: [link],
      },
    ]);
  }

  function applySellView(view: LeftView) {
    if (sell) {
      sell.setView(view);
      return;
    }
    if (view === "customers") openWorkspace("/customers", "Open the customers list when you are ready.");
    else if (view === "products") openWorkspace("/products", "Open products when you are ready.");
    else if (view === "promotions") openWorkspace("/promotions", "Open promotions when you are ready.");
    else openWorkspace("/", "Open the sell screen when you are ready.");
  }

  function tryLocalWorkspaceIntent(text: string): boolean {
    const t = text.trim();
    const expiryStatus = expiryReviewStatusForQuestion(t);
    const expiryDateType = expiryReviewDateTypeForQuestion(t);
    if (expiryStatus) {
      const chinese = /[\u3400-\u9fff]/u.test(t);
      const params = new URLSearchParams();
      if (expiryStatus !== "all") params.set("expiryStatus", expiryStatus);
      if (expiryDateType) params.set("dateType", expiryDateType);
      const query = params.toString();
      const href = EXPIRY_REVIEW_HREF + (query ? `&${query}` : "");
      openWorkspace(href, chinese
        ? "打开临期复核，查看对应的收货批次，并到货架核对剩余数量。"
        : "Open expiry review to see the matching received batches, then check remaining quantities on the shelf.",
      { label: chinese ? "打开临期复核" : "Open expiry review" });
      return true;
    }
    const productWithQuery = t.match(/^(?:查询产品|查找产品|产品查询)\s+(.+)$/);
    if (productWithQuery) {
      openProductLookup(productWithQuery[1]);
      return true;
    }
    const stockWithQuery = t.match(/^(?:查询库存|查看库存|库存查询)\s+(.+)$/);
    if (stockWithQuery) {
      openStockLookup(stockWithQuery[1]);
      return true;
    }
    if (
      /^(进入收银界面|进入收银|打开收银|收银界面|open\s*(the\s*)?(sell|cashier|register)(\s*screen)?|open\s*sell)$/i.test(
        t,
      )
    ) {
      openWorkspace("/", "Open the sell screen when you are ready.");
      return true;
    }
    if (/^(查询产品|查找产品|产品查询|look\s*up\s*products?|search\s*products?)$/i.test(t)) {
      openWorkspace("/products", "Open products when you are ready.");
      return true;
    }
    if (
      /^(查询库存|查看库存|库存查询|check\s*(stock|inventory)|stock\s*list|check\s*stock)$/i.test(
        t,
      )
    ) {
      openStockLookup("");
      return true;
    }
    return false;
  }

  useEffect(() => {
    setMounted(true);
    const mobile = window.matchMedia("(max-width: 767px)").matches;
    setMobileViewport(mobile);
    const compactRegister = pathname === "/register/classic" && mobile;
    const size = mobile ? 44 : 64;
    const bottomInset = mobile ? mobileFloatBottomInset(pathname, compactRegister) : 8;
    if (mobile) {
      // Phones render the launcher in the header slot, never over page
      // content. Drop previous overlay coordinates (including coordinates
      // written when the old obstacle scan landed on the top bar) so a later
      // desktop visit starts from a clean bottom-right anchor too.
      clearSavedAnchor();
      setAnchor(defaultAnchor(bottomInset));
      return;
    }
    const savedAnchor = loadAnchor();
    const preferredAnchor = savedAnchor ?? defaultAnchor(bottomInset);
    // Only auto-place when there is no remembered position. A position the user
    // chose (or saw on a previous page) must not be moved by obstacle scanning.
    const safeAnchor = savedAnchor
      ? clampAnchor(preferredAnchor, size, size, bottomInset)
      : findClearAnchor(preferredAnchor, size, size, bottomInset);
    setAnchor(safeAnchor);
    if (!savedAnchor || safeAnchor.x !== savedAnchor.x || safeAnchor.y !== savedAnchor.y) {
      saveAnchor(safeAnchor);
    }
  }, [pathname]);

  useEffect(() => {
    // The expanded panel fills the viewport edge; its size must never move the orb.
    if (!mounted || expanded || pagePresentation || workspace || !launcherVisible || mobileViewport) return;
    function reclamp() {
      const el = floatRef.current;
      if (!el || dragRef.current) return;
      const mobile = window.matchMedia("(max-width: 767px)").matches;
      setMobileViewport(mobile);
      setAnchor((prev) => {
        const compactRegister = pathname === "/register/classic" && mobile;
        const size = mobile ? 44 : 64;
        const bottomInset = mobile ? mobileFloatBottomInset(pathname, compactRegister) : 8;
        const next = clampAnchor(prev, size, size, bottomInset);
        if (next.x === prev.x && next.y === prev.y) return prev;
        saveAnchor(next);
        return next;
      });
    }
    let scrollFrame = 0;
    function scheduleReposition() {
      cancelAnimationFrame(scrollFrame);
      scrollFrame = requestAnimationFrame(reclamp);
    }
    reclamp();
    window.addEventListener("resize", reclamp);
    document.addEventListener("scroll", scheduleReposition, true);
    const contentObserver = new MutationObserver(scheduleReposition);
    contentObserver.observe(document.body, { childList: true, subtree: true });
    return () => {
      window.removeEventListener("resize", reclamp);
      document.removeEventListener("scroll", scheduleReposition, true);
      contentObserver.disconnect();
      cancelAnimationFrame(scrollFrame);
    };
  }, [mounted, expanded, pagePresentation, workspace, launcherVisible, mobileViewport, pathname]);

  function beginDrag(e: React.PointerEvent) {
    if (e.button !== 0 || !e.isPrimary || dragRef.current) return;
    // A canceled drag may not generate a click. Each new press starts cleanly.
    suppressClickRef.current = false;
    const target = e.currentTarget as HTMLElement;
    target.setPointerCapture(e.pointerId);
    dragRef.current = {
      pointerId: e.pointerId,
      startX: e.clientX,
      startY: e.clientY,
      origX: anchor.x,
      origY: anchor.y,
      moved: false,
    };
  }

  function onDragMove(e: React.PointerEvent) {
    const drag = dragRef.current;
    if (!drag || e.pointerId !== drag.pointerId) return;
    const dx = e.clientX - drag.startX;
    const dy = e.clientY - drag.startY;
    if (!drag.moved && dx * dx + dy * dy < DRAG_THRESHOLD_PX * DRAG_THRESHOLD_PX) return;
    drag.moved = true;
    e.preventDefault();
    suppressClickRef.current = true;
    setDragging(true);
    const el = floatRef.current;
    const w = el?.offsetWidth ?? 72;
    const h = el?.offsetHeight ?? 72;
    const mobile = window.matchMedia("(max-width: 767px)").matches;
    const compactRegister = pathname === "/register/classic" && mobile;
    const bottomInset = mobile ? mobileFloatBottomInset(pathname, compactRegister) : 8;
    setAnchor(clampAnchor({ x: drag.origX + dx, y: drag.origY + dy }, w, h, bottomInset));
  }

  function endDrag(e: React.PointerEvent) {
    const drag = dragRef.current;
    if (!drag || e.pointerId !== drag.pointerId) return;
    const moved = drag.moved;
    dragRef.current = null;
    setDragging(false);
    try {
      (e.currentTarget as HTMLElement).releasePointerCapture(e.pointerId);
    } catch {
      /* already released */
    }
    if (moved) {
      setAnchor((prev) => {
        const el = floatRef.current;
        const mobile = window.matchMedia("(max-width: 767px)").matches;
        const compactRegister = pathname === "/register/classic" && mobile;
        const bottomInset = mobile ? mobileFloatBottomInset(pathname, compactRegister) : 8;
        // Honour the release point. Only clamp it when it is outside the viewport;
        // never run the obstacle scan and jump away from the user's position.
        const next = clampAnchor(prev, el?.offsetWidth ?? (mobile ? 44 : 64), el?.offsetHeight ?? (mobile ? 44 : 64), bottomInset);
        saveAnchor(next);
        return next;
      });
    }
    return moved;
  }

  function onFabClick(e: React.MouseEvent<HTMLButtonElement>) {
    if (suppressClickRef.current && e.detail !== 0) {
      suppressClickRef.current = false;
      return;
    }
    suppressClickRef.current = false;
    restoreFabRef.current = true;
    restoreFocusRef.current = null;
    openPanel();
  }

  useEffect(() => {
    const scroller = scrollRef.current;
    if (!scroller || (messages.length <= 1 && !busy)) return;
    const last = messages[messages.length - 1];
    // A finished answer should open with its heading/decision at the top of the reading area.
    // While busy we still follow the latest user message at the bottom.
    if (!busy && last?.role === "assistant") {
      const frame = window.requestAnimationFrame(() => {
        const message = scroller.querySelector<HTMLElement>(`[data-assistant-message-index="${messages.length - 1}"]`);
        if (!message) {
          scroller.scrollTop = scroller.scrollHeight;
          return;
        }
        const target = scroller.scrollTop + message.getBoundingClientRect().top - scroller.getBoundingClientRect().top - 16;
        scroller.scrollTop = Math.max(0, Math.min(target, scroller.scrollHeight - scroller.clientHeight));
      });
      return () => window.cancelAnimationFrame(frame);
    }
    scroller.scrollTop = scroller.scrollHeight;
  }, [messages, busy]);

  useEffect(() => {
    if (expanded && aiEnabled !== false) {
      requestAnimationFrame(() => inputRef.current?.focus());
    }
  }, [expanded, aiEnabled]);

  useEffect(() => {
    let cancelled = false;
    void fetchAiClientConfig()
      .then((config) => {
        if (cancelled) return;
        // Chat needs the graph bean, not only AI_ENABLED. Older backends omit assistantAvailable.
        const chatOn = config.assistantAvailable ?? config.enabled;
        setAiEnabled(chatOn);
        // Voice has its own provider capability. Do not expose a microphone when chat works
        // but transcription is unavailable or misconfigured.
        setTranscriptionAvailable(config.transcriptionAvailable === true);
        setMessages((prev) => {
          if (prev.length !== 1 || prev[0]?.role !== "assistant" || !isStockGreeting(prev[0].text)) {
            return prev;
          }
          const next = greetingText(chatOn);
          if (prev[0].text === next) return prev;
          return [{ role: "assistant", text: next }];
        });
      })
      .catch(() => {
        // Config failed: do not leave voice in an ambiguous loading state that
        // still looks clickable. Chat errors surface on the first message send.
        if (!cancelled) {
          setTranscriptionAvailable(false);
        }
      }).finally(() => { if (!cancelled) setClientConfigReady(true); });
    return () => { cancelled = true; };
  }, []);

  useEffect(() => {
    if (!aiOnly || !workspace || !pagePresentation) return;
    let cancelled = false;
    void api.get<{ trial?: { status?: string | null } | null }>("/api/workspace/state")
      .then((state) => { if (!cancelled) setAiOnlyDailyBriefAvailable(aiOnlyDailyBriefVisible(state)); })
      .catch(() => { if (!cancelled) setAiOnlyDailyBriefAvailable(false); });
    return () => { cancelled = true; };
  }, [aiOnly, workspace, pagePresentation]);

  useEffect(() => {
    if (!expanded || !ai?.launchMode) return;
    ai.clearLaunchMode();
  }, [expanded, ai]);

  function openPanel() {
    onExpandedChange(true);
  }

  function collapsePanel(options?: { skipRouteExit?: boolean }) {
    // The panel can lose activeElement during Escape dispatch or portal teardown.
    // Restore the actual launcher that opened it, including the desktop header entry.
    if (!document.activeElement?.closest('[role="dialog"]')) {
      restoreFocusRef.current = null;
      restoreFabRef.current = false;
    }
    onExpandedChange(false);
    // In-chat navigations already push a new route; do not also exit /assistant.
    if (!options?.skipRouteExit) {
      onRequestClose?.();
    }
  }

  function pushAssistantNote(text: string) {
    setMessages((prev) => [...prev, { role: "assistant", text }]);
  }

  function runSellAction(action: string) {
    if (sell) {
      sell.runAction(action);
      return;
    }
    pushAssistantNote(`Open the Sell screen to run "${action}".`);
    router.push("/");
  }

  function updateChatUrl(id: number | string | null, replace = false) {
    if (!workspace || !pagePresentation) return;
    const url = id == null ? "/assistant" : `/assistant?chat=${encodeURIComponent(String(id))}`;
    if (window.location.pathname + window.location.search !== url) {
      window.history[replace ? "replaceState" : "pushState"](null, "", url);
    }
  }

  function clearChat() {
    if (busy || busyRef.current) return;
    threadLoadRef.current += 1;
    setHistoryLoading(false);
    setHistoryError(null);
    clearOperationsPreviewSnapshots();
    updateChatUrl(null);
    setMessages([{ role: "assistant", text: greetingText(aiEnabled) }]);
    setThreadId(null);
    setInput("");
    setHistoryOpen(false);
    setQuickActionsOpen(true);
  }

  async function openHistory() {
    if (busy || busyRef.current || historyRequestRef.current) return;
    historyRequestRef.current = true;
    setHistoryOpen(true);
    setHistoryLoading(true);
    setHistoryError(null);
    try {
      setHistoryThreads(await fetchAiChatThreads());
    } catch (e) {
      setHistoryError(aiFailureMessage(e, "chat", assistantPreferences.responseLanguage));
      setHistoryThreads([]);
    } finally {
      historyRequestRef.current = false;
      setHistoryLoading(false);
    }
  }

  async function loadHistoryThread(id: number | string, syncUrl = true) {
    const request = ++threadLoadRef.current;
    setHistoryLoading(true);
    setHistoryError(null);
    try {
      const detail = await fetchAiChatThread(id);
      if (request !== threadLoadRef.current) return;
      let previousQuestion: string | undefined;
      const restored: ChatMessage[] = detail.messages
        .filter((m) => m.role === "user" || m.role === "assistant")
        .map((m) => {
          const message: ChatMessage = {
            role: m.role as "user" | "assistant",
            text: m.text || "",
            ...(m.role === "assistant" ? { reportId: m.reportId ?? null, table: m.table ?? null } : {}),
            ...(m.role === "assistant" ? restoredAssistantCardFields(m.cards, previousQuestion, m) : {}),
            ...(m.role === "assistant" ? {
              parts: m.parts ?? null,
              assistantMessageId: m.id,
              ...assistantProvenanceFields(m),
              suggestedFollowUps: m.suggestedFollowUps ?? null,
              clarificationRequired: m.clarificationRequired === true,
              clarifyingQuestion: m.clarifyingQuestion ?? null,
              requiresConfirmation: m.requiresConfirmation === true,
            } : {}),
            ...(m.role === "assistant" && previousQuestion ? { question: previousQuestion } : {}),
            diagnostics: m.role === "assistant" && m.intent
              ? { intent: m.intent, latencyMs: 0, status: "ok" as const }
              : undefined,
          };
          previousQuestion = m.role === "user" ? m.text || "" : undefined;
          return message;
        });
      if (!restored.length) {
        setMessages([]);
        setThreadId(null);
        setHistoryError("This saved conversation has no recoverable messages. Start a new chat or open another conversation.");
        if (syncUrl) updateChatUrl(id);
        setHistoryOpen(false);
        return;
      }
      setMessages(restored);
      setThreadId(detail.sessionKey);
      setInput("");
      if (syncUrl) updateChatUrl(id);
      setQuickActionsOpen(false);
      setHistoryOpen(false);
    } catch (e) {
      if (request === threadLoadRef.current) {
        setHistoryError(aiFailureMessage(e, "chat", assistantPreferences.responseLanguage));
        setMessages([]);
        setThreadId(null);
      }
    } finally {
      if (request === threadLoadRef.current) setHistoryLoading(false);
    }
  }

  const restoreUrlChat = useEffectEvent(() => {
    const id = new URLSearchParams(window.location.search).get("chat");
    // Session keys include the backend tenant:user:UUID prefix.
    if (id && /^[a-zA-Z0-9_:-]{1,200}$/.test(id)) {
      void loadHistoryThread(id, false);
    } else if (id) {
      setHistoryError("Invalid chat link. Start a new chat or select one from History.");
      setMessages([]);
      setThreadId(null);
    } else {
      clearChat();
    }
  });
  useEffect(() => {
    if (!workspace || !pagePresentation || !clientConfigReady) return;
    if (new URLSearchParams(window.location.search).has("chat")) restoreUrlChat();
    const onPopState = () => restoreUrlChat();
    window.addEventListener("popstate", onPopState);
    return () => {
      threadLoadRef.current += 1;
      window.removeEventListener("popstate", onPopState);
    };
  }, [workspace, pagePresentation, clientConfigReady]);

  // "Ask why" and "Ask Orithos" links from the AI-only Today page carry a queued
  // question. Keep it visible in the composer while config loads, or as an editable
  // draft when AI is off. POS keeps its existing workspace behaviour; ?ask= is opt-in.
  useEffect(() => {
    if (!aiOnly || !workspace || !pagePresentation || !clientConfigReady) return;
    const question = aiOnlyDraftFromSearch(window.location.search);
    if (!question) return;
    // One-time sync from a trusted same-origin link into the composer.
    // eslint-disable-next-line react-hooks/set-state-in-effect -- URL entry is the external source for this draft
    setInput(question);
    setQuickActionsOpen(false);
    requestAnimationFrame(() => inputRef.current?.focus());
  }, [aiOnly, workspace, pagePresentation, clientConfigReady]);

  useEffect(() => {
    if (!workspace || !pagePresentation || !clientConfigReady || aiEnabled !== true) return;
    const controller = new AbortController();
    prefetchOperationsPreviewSnapshots(controller.signal);
    return () => controller.abort();
  }, [workspace, pagePresentation, clientConfigReady, aiEnabled]);

  // Once the assistant is ready, an explicit Ask link sends its question without a
  // second click. The key guard makes React's development effect replay idempotent.
  // runIntent is a hoisted function declaration; it keeps the same busy guard, abort
  // handling and thread continuation as pressing Send, so this adds no second path.
  useEffect(() => {
    if (!aiOnly || !workspace || !pagePresentation || !clientConfigReady || aiEnabled !== true) return;
    const question = aiOnlyDraftFromSearch(window.location.search);
    if (!question) return;
    const attentionCardId = aiOnlyAttentionCardIdFromSearch(window.location.search);
    const key = `${attentionCardId ?? ""}\n${question}`;
    if (autoAskRef.current === key) return;
    autoAskRef.current = key;
    // eslint-disable-next-line react-hooks/immutability -- runIntent is a hoisted declaration; one-shot action queued by a same-origin link
    void runIntent(question, false, attentionCardId);
  }, [aiOnly, workspace, pagePresentation, clientConfigReady, aiEnabled]);

  function lockAndClearInput() {
    setInput("");
    if (inputRef.current) {
      inputRef.current.value = "";
      inputRef.current.blur();
    }
  }

  async function runIntent(text: string, retryExistingMessage = false, attentionCardId?: string | null) {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusy(true);
    setThinkingHint(null);
    lockAndClearInput();
    if (!retryExistingMessage) {
      setMessages((prev) => [...prev, { role: "user", text }]);
    }
    const appendReply = (message: ChatMessage) => setMessages((prev) => {
      if (!retryExistingMessage) return [...prev, message];
      let retryIndex = -1;
      for (let index = prev.length - 1; index >= 0; index -= 1) {
        if (prev[index].role === "assistant" && prev[index].retryQuestion === text) {
          retryIndex = index;
          break;
        }
      }
      if (retryIndex < 0) return [...prev, message];
      const next = [...prev];
      next[retryIndex] = message;
      return next;
    });
    // The structured card id survives a retry of the same queued question. It never
    // replaces the evidence itself: the backend reloads the tenant's stored card.
    const requestedAttentionCardId = attentionCardId?.trim().slice(0, 160) || null;
    if (requestedAttentionCardId) attentionRetryRef.current[text] = requestedAttentionCardId;
    const attentionContext = requestedAttentionCardId
      ?? (retryExistingMessage ? attentionRetryRef.current[text] ?? null : null);
    const pendingCommand = [...messages].reverse().find((message) => message.command?.status === "PREVIEWED")?.command;
    const isConfirmation = /^(?:确认|确认修改|确认执行|confirm|confirmed|execute)$/i.test(text.trim());
    if (!attentionContext && pendingCommand && isConfirmation) {
      try {
        const command = await confirmAiCommand(pendingCommand.commandId, text.trim(), "VOICE", pendingCommand.version);
        updateCommandMessage(command);
        busyRef.current = false;
        setBusy(false);
        return;
      } catch (e) {
        appendReply({
          role: "assistant",
          question: text,
          text: e instanceof Error ? e.message : "The change could not be confirmed.",
          diagnostics: { intent: "ai_command", latencyMs: 0, status: "error" },
        });
        busyRef.current = false;
        setBusy(false);
        return;
      }
    }
    const looksLikeCommand = looksLikeAssistantWriteCommand(text);
    if (!attentionContext && looksLikeCommand && !operationsPreviewIntent(text)) {
      try {
        const command = await parseAiCommand(text, threadId, surfaceFromPath(pathname));
        appendCommandReply(command, text, retryExistingMessage);
        busyRef.current = false;
        setBusy(false);
        return;
      } catch (e) {
        appendReply({
          role: "assistant",
          question: text,
          text: prefersChinese(assistantPreferences.responseLanguage, text)
            ? (e instanceof ApiError && e.code === 42220
                ? "这句话不能作为受支持的修改指令。请明确写出要修改的对象、字段和新值；只读查询请直接用提问方式告诉我。"
                : e instanceof ApiError && e.code === 50320
                  ? "AI 修改指令服务暂时不可用，请稍后重试；我没有执行任何更改。"
                  : e instanceof Error && e.message
                    ? e.message
                    : "无法准备这项修改请求，我没有执行任何更改。")
            : e instanceof Error ? e.message : "The change request could not be prepared.",
          diagnostics: { intent: "command", latencyMs: 0, status: "error" },
        });
        busyRef.current = false;
        setBusy(false);
        return;
      }
    }
    if (!attentionContext && tryLocalWorkspaceIntent(text)) {
      busyRef.current = false;
      setBusy(false);
      setThinkingHint(null);
      return;
    }
    // This function runs only from user event handlers; the compiler rule cannot infer that boundary.
    // eslint-disable-next-line react-hooks/purity
    const startedAt = performance.now();
    const hintTimers: number[] = [
      window.setTimeout(() => {
        const hint = assistantThinkingProgressHint(text, 3000);
        if (hint) setThinkingHint(hint);
      }, 3000),
      window.setTimeout(() => {
        const hint = assistantThinkingProgressHint(text, 8000);
        if (hint) setThinkingHint(hint);
      }, 8000),
    ];
    const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
    requestControllerRef.current = controller;
    requestAbortReasonRef.current = null;
    setRequestCancelable(controller !== null);
    const hardTimeout = window.setTimeout(() => {
      if (!controller) return;
      requestAbortReasonRef.current = "timeout";
      controller.abort();
    }, assistantRequestTimeoutMs(text));
    try {
      const result = (attentionContext ? null : await readOperationsPreview(text, threadId, controller?.signal))
        ?? await askAssistant(text, threadId, controller?.signal, surfaceFromPath(pathname), assistantPreferences, attentionContext);
      if (controller?.signal.aborted && requestAbortReasonRef.current === "user") return;
      if (result.threadId) {
        setThreadId(result.threadId);
        if (!new URLSearchParams(window.location.search).has("chat")) {
          updateChatUrl(result.threadId, true);
        }
      }
      const outcome = await dispatchIntent(result);
      if (controller?.signal.aborted && requestAbortReasonRef.current === "user") return;
      if (result.intent === "first_look_wait") {
        const positive = (value: string | undefined) => {
          const parsed = Number(value);
          return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
        };
        // Hand the editable question back, but never auto-send it when the
        // 90-day history becomes ready. A draft the owner has already typed wins.
        setInput((current) => current.trim() ? current : text);
        appendReply({
          role: "assistant",
          question: text,
          text: result.answer,
          capabilityWait: {
            stage: result.slots?.waitStage ?? null,
            minutesMin: positive(result.slots?.waitMinutesMin),
            minutesMax: positive(result.slots?.waitMinutesMax),
            nextRetryAt: result.slots?.waitNextRetryAt ?? null,
          },
          diagnostics: {
            intent: "first_look_wait",
            // eslint-disable-next-line react-hooks/purity
            latencyMs: Math.max(0, Math.round(performance.now() - startedAt)),
            status: "ok",
          },
        });
        return;
      }
      if (outcome.kind !== "messaged") {
        const deferredHref = outcome.kind === "deferred" ? outcome.href : null;
        const polished = polishAssistantAnswer(
          result.answer || "", result.intent, assistantPreferences.responseLanguage, text);
        const hasBody = Boolean(
          polished || result.table || result.reportId || deferredHref,
        );
        if (hasBody) {
          const answerText = deferredHref
            ? navigatePromptText(deferredHref, polished)
            : polished;
          const cta = deferredHref
            ? { label: labelForHref(deferredHref), href: deferredHref }
            : null;
          // Dead-end ad-hoc / empty entity answers get soft recovery chips (not 3 primary CTAs).
          const stockMiss = isStockCatalogueMiss(result.intent, result.answer);
          const recoveryLinks: ChatCta[] = !deferredHref && (
            result.intent === "report_adhoc"
            || isTechnicalIntentLabel(result.answer || "")
            || stockMiss
          )
            ? stockMiss
              ? STOCK_MISS_RECOVERY_LINKS
              : [
                  { label: "Open products", href: "/products" },
                  { label: "Open stock list", href: "/stock/list" },
                  { label: "Open replenishment", href: "/stock/replenishment" },
                ]
            : [];
          appendReply({
              role: "assistant",
              text: result.clarificationRequired && result.clarifyingQuestion
                ? result.clarifyingQuestion
                : answerText,
              question: text,
              table: result.table ?? null,
              reportId: result.reportId ?? null,
              cards: result.cards ?? null,
              parts: result.parts ?? null,
              assistantMessageId: result.assistantMessageId ?? null,
              retryQuestion: retryQuestionForAssistantCards(result.cards, text)
                ?? (stockMiss ? text : null),
              ...assistantProvenanceFields(result),
              requestedDateRange: requestedSalesDateRange(result.intent, result.slots),
              suggestedFollowUps: result.suggestedFollowUps
                ?? (stockMiss ? ["What should I restock?", "Today's sales"] : null),
              clarificationRequired: result.clarificationRequired === true,
              clarifyingQuestion: result.clarifyingQuestion ?? null,
              requiresConfirmation: result.requiresConfirmation === true,
              cta,
              links: cta ? [cta] : recoveryLinks.length ? recoveryLinks : null,
              diagnostics: {
                intent: result.intent || "unknown",
                // eslint-disable-next-line react-hooks/purity
                latencyMs: Math.max(0, Math.round(performance.now() - startedAt)),
                status: result.cards?.some((card) => card.status === "unavailable") ? "error" : "ok",
              },
            });
        }
      }
    } catch (e) {
      if (e instanceof ApiError && (e.code === 50301 || e.status === 503)) {
        // A transient 503 is not evidence that the store disabled AI.
        if (e.code === 50301) setAiEnabled(false);
      }
      const aborted =
        (typeof DOMException !== "undefined" && e instanceof DOMException && e.name === "AbortError") ||
        (e instanceof Error && e.name === "AbortError");
      if (aborted && assistantAbortOutcome(requestAbortReasonRef.current ?? "timeout") === "cancelled") return;
      appendReply({
          role: "assistant",
          question: text,
          text: aborted
            ? assistantTimeoutMessage(text)
            : aiFailureMessage(e, "chat", assistantPreferences.responseLanguage),
          retryQuestion: e instanceof ApiError && (e.code === 50301 || e.status === 503) ? null : text,
          links: operationsPreviewIntent(text) === "replenishment"
            ? [{ href: "/stock/replenishment", label: "Open replenishment" }] : null,
          diagnostics: {
            intent: "unavailable",
            // eslint-disable-next-line react-hooks/purity
            latencyMs: Math.max(0, Math.round(performance.now() - startedAt)),
            status: "error",
          },
        });
    } finally {
      window.clearTimeout(hardTimeout);
      for (const id of hintTimers) window.clearTimeout(id);
      if (requestControllerRef.current === controller) {
        requestControllerRef.current = null;
        requestAbortReasonRef.current = null;
        setRequestCancelable(false);
      }
      busyRef.current = false;
      setBusy(false);
      setThinkingHint(null);
      // Phone: keep the keyboard down after a reply so the answer stays readable.
      // Desktop can keep focus for the next typed follow-up.
      if (!fullscreenPanel) {
        requestAnimationFrame(() => inputRef.current?.focus());
      } else {
        inputRef.current?.blur();
      }
    }
  }

  function cancelAssistantRequest() {
    const controller = requestControllerRef.current;
    if (!controller || controller.signal.aborted) return;
    requestAbortReasonRef.current = "user";
    controller.abort();
  }

  function appendCommandReply(command: AiCommandResponse, text: string, retryExistingMessage: boolean) {
    const message: ChatMessage = {
      role: "assistant",
      text: command.summary,
      question: text,
      command,
      requiresConfirmation: command.requiresConfirmation,
      diagnostics: { intent: "ai_command", latencyMs: 0, status: "ok" },
    };
    setMessages((prev) => {
      if (!retryExistingMessage) return [...prev, message];
      const index = [...prev].reverse().findIndex((item) => item.role === "assistant" && item.retryQuestion === text);
      if (index < 0) return [...prev, message];
      const target = prev.length - 1 - index;
      const next = [...prev];
      next[target] = message;
      return next;
    });
  }

  function updateCommandMessage(command: AiCommandResponse) {
    setMessages((prev) => prev.map((message) =>
      message.command?.commandId === command.commandId ? { ...message, command, text: command.summary } : message,
    ));
  }

  function openCustomerLookup(query: string) {
    const q = query.trim();
    const chinese = prefersChinese(assistantPreferences.responseLanguage, q);
    if (sell) {
      sell.setCustomerSearchQuery(q);
      sell.setView("customers");
      pushAssistantNote(q
        ? chinese ? `正在显示“${q}”相关客户。` : `Showing customers for “${q}”.`
        : chinese ? "正在显示客户列表。" : "Showing customers.");
      return;
    }
    openWorkspace(
      q ? `/customers?q=${encodeURIComponent(q)}` : "/customers",
      q
        ? chinese ? `准备好后打开“${q}”相关客户。` : `Open customers for “${q}” when you are ready.`
        : chinese ? "准备好后打开客户列表。" : "Open customers when you are ready.",
    );
  }

  function openProductLookup(query: string) {
    const q = query.trim();
    const chinese = prefersChinese(assistantPreferences.responseLanguage, q);
    if (sell) {
      sell.setProductSearchQuery(q);
      sell.setView("products");
      pushAssistantNote(q
        ? chinese ? `正在显示“${q}”相关商品。` : `Showing products for “${q}”.`
        : chinese ? "正在显示商品列表。" : "Showing products.");
      return;
    }
    openWorkspace(
      q ? `/products?q=${encodeURIComponent(q)}` : "/products",
      q
        ? chinese ? `准备好后打开“${q}”相关商品。` : `Open products for “${q}” when you are ready.`
        : chinese ? "准备好后打开商品列表。" : "Open products when you are ready.",
    );
  }

  function openStockLookup(query: string) {
    const q = query.trim();
    const chinese = prefersChinese(assistantPreferences.responseLanguage, q);
    openWorkspace(
      q ? `/stock/list?q=${encodeURIComponent(q)}` : "/stock/list",
      q
        ? chinese ? `准备好后打开“${q}”的库存列表。` : `Open stock list for “${q}” when you are ready.`
        : chinese ? "准备好后打开库存列表。" : "Open stock list when you are ready.",
    );
  }

  type IntentDispatch =
    | { kind: "none" }
    | { kind: "deferred"; href: string }
    | { kind: "messaged" };

  /** Deferred page link keeps the user in chat until they tap the CTA. */
  async function dispatchIntent(result: AssistantResponse): Promise<IntentDispatch> {
    const ui = result.ui ?? {};
    const slots = result.slots ?? {};
    const intent = result.intent;

    if (!DISPATCHABLE_AI_INTENTS.has(intent)) return { kind: "none" };

    if (intent === "search_customer") {
      // Fail closed: the intent name alone is not permission to navigate. A
      // model-labelled analytics question must remain a normal chat answer
      // instead of becoming "Showing customers for <whole question>".
      if (!isVerifiedCustomerLookup(result)) return { kind: "none" };
      openCustomerLookup(slots.query ?? "");
      onExpandedChange(true);
      return { kind: "messaged" };
    }

    if (intent === "sale_action") {
      return { kind: "deferred", href: assistantSaleActionHref(ui.action) };
    }

    if (intent === "search_product") {
      openProductLookup(slots.query ?? "");
      return { kind: "messaged" };
    }

    if (intent === "entity_action") {
      if (!isReadOnlyEntityOperation(slots.op)) {
        const entityRoute = entityActionPage(slots.entity);
        const suggestedRoute = typeof ui.route === "string"
          && ui.route.startsWith("/")
          && !ui.route.startsWith("//")
          ? normalizeAssistantHref(ui.route)
          : null;
        const href = entityRoute ?? suggestedRoute;
        return href ? { kind: "deferred", href } : { kind: "messaged" };
      }
      await handleEntityAction(slots.entity, slots.op, slots.query);
      return { kind: "messaged" };
    }

    if (typeof intent === "string" && intent.startsWith("report_")) {
      onExpandedChange(true);
      return { kind: "none" };
    }

    if (ui.view && SELL_VIEWS.has(ui.view as LeftView)) {
      applySellView(ui.view as LeftView);
    }

    let deferred: IntentDispatch = { kind: "none" };
    const assistantRoute = normalizeAssistantHref(ui.route);
    if (assistantRoute) {
      deferred = { kind: "deferred", href: assistantRoute };
    }

    return deferred;
  }

  async function handleEntityAction(entity?: string, op?: string, query?: string) {
    try {
      const result = await resolveEntityAction(entity, op, query);
      if (result.kind === "search_panel") {
        if (result.scope === "customer") openCustomerLookup(result.query);
        else openProductLookup(result.query);
        onExpandedChange(true);
        return;
      }
      if (result.kind === "navigate" || result.kind === "pick_list") {
        openWorkspace(
          result.href,
          result.note ?? navigatePromptText(result.href),
        );
        return;
      }
      if (result.kind === "message") {
        pushAssistantNote(result.text);
      }
    } catch (e) {
      const msg = e instanceof Error ? e.message : "Entity action failed";
      pushAssistantNote(msg);
    }
  }

  function confirmPendingAction() {
    if (!pendingAction) return;
    const action = pendingAction;
    setPendingAction(null);
    runSellAction(action);
  }

  function runQuickAction(action: string) {
    if (busy || busyRef.current) return;
    setHistoryOpen(false);
    setQuickActionsOpen(false);
    if (action === "Products") {
      openWorkspace("/products", "Open products when you are ready.");
      return;
    }
    if (action === "Check stock" && !workspace) {
      openStockLookup("");
      return;
    }
    const shortcut = shortcutForQuickAction(action)
      ?? WORKSPACE_HERO_SHORTCUTS.find((item) => item.quickActionKey === action)
      ?? null;
    const fallbackHref = shortcut?.fallbackHref ?? fallbackHrefForQuickAction(action);
    const question = questionForQuickAction(action, workspace);
    if (question) {
      if (aiEnabled === false) {
        if (fallbackHref) {
          openWorkspace(fallbackHref, "Open the report when you are ready.", { immediate: true });
        }
        return;
      }
      void runIntent(question);
      return;
    }
    runSellAction(action);
  }

  function navigateSidebarItem(label: string) {
    const destinations: Record<string, { href: string; note: string }> = {
      "Low stock analysis": { href: "/stock/replenishment", note: "Opened replenishment." },
      "Create purchase order": { href: "/orders/new", note: "Opened a new purchase order." },
      "Sales performance": { href: "/reports/last-week-sales", note: "Opened sales performance." },
      "Top selling products": { href: "/reports/sales", note: "Opened top selling products." },
      "Customer insights": { href: "/customers", note: "Opened customer insights." },
      "Stock recommendations": { href: "/stock/replenishment", note: "Opened stock recommendations." },
      "Price optimisation": { href: "/stock/price-suggestions", note: "Opened price suggestions." },
      "Find a wine": { href: "/recommend?kind=wine", note: "Opened wine recommendations." },
    };
    const destination = destinations[label];
    if (!destination || busy || busyRef.current) return;
    openWorkspace(destination.href, destination.note, { immediate: true });
  }

  const chatOff = aiEnabled === false;
  const submitPendingQuestion = useEffectEvent(() => {
    if (!pagePresentation || !clientConfigReady) return;
    const question = ai?.takePendingQuestion();
    if (!question) return;
    if (aiEnabled === false) { setInput(question); return; }
    setQuickActionsOpen(false);
    void runIntent(question);
  });
  useEffect(() => { submitPendingQuestion(); }, [pagePresentation, clientConfigReady]);

  const composer = (
    <AssistantComposer variant={workspace ? "workspace" : "default"} value={input} onChange={setInput} inputRef={inputRef} disabled={busy || historyLoading || (workspace && !!historyError) || chatOff || !expanded} cancelable={requestCancelable} onCancel={cancelAssistantRequest} voiceAvailable={transcriptionAvailable} placeholder={chatOff ? "AI chat is off for this store" : busy ? "Waiting for reply…" : "Ask Orithos AI…"} onSend={async question => {
      if (busyRef.current || chatOff) return;
      setQuickActionsOpen(false);
      await runIntent(question);
    }} />
  );

  const workspaceHeroUi = {
    hero_stock: { icon: PackageSearch, tone: "orange" as const, kicker: "Inventory" },
    hero_sales: { icon: BarChart3, tone: "blue" as const, kicker: "Performance" },
    hero_restock: { icon: ClipboardList, tone: "green" as const, kicker: "Purchasing" },
    hero_opportunities: { icon: Lightbulb, tone: "plum" as const, kicker: "Growth" },
  };
  const sidebarWorkflows = [
    { label: "Low stock analysis", icon: PackageSearch, tone: "orange" },
    { label: "Create purchase order", icon: ShoppingCart, tone: "gold" },
    { label: "Sales performance", icon: TrendingUp, tone: "blue" },
    { label: "Top selling products", icon: Boxes, tone: "green" },
    { label: "Customer insights", icon: Users, tone: "plum" },
    { label: "Stock recommendations", icon: ClipboardList, tone: "teal" },
    { label: "Price optimisation", icon: Tag, tone: "violet" },
    { label: "Find a wine", icon: Wine, tone: "rose" },
  ] as const;
  const aiOnlyStarterCopy = {
    hero_stock: { title: "What needs a closer look?", description: "Check low stock and reorder signals" },
    hero_sales: { title: "Why did takings change?", description: "Compare this week with the week before" },
    hero_restock: { title: "What should I reorder?", description: "Review suggestions from your imported data" },
    hero_opportunities: { title: "Where is the opportunity?", description: "Find signals worth investigating" },
  } as const;
  const workspaceShortcuts = WORKSPACE_HERO_SHORTCUTS.map((item) =>
    aiOnly && item.id in aiOnlyStarterCopy
      ? { ...item, ...aiOnlyStarterCopy[item.id as keyof typeof aiOnlyStarterCopy] }
      : item,
  );
  const aiOnlySidebarWorkflows = [
    { label: "What should I reorder?", icon: ClipboardList, tone: "green", quickActionKey: "What should I restock?" },
    { label: "How did this week go?", icon: TrendingUp, tone: "blue", quickActionKey: "Today's sales" },
    { label: "What needs a closer look?", icon: PackageSearch, tone: "orange", quickActionKey: "Check stock" },
    { label: "Which prices should I review?", icon: Tag, tone: "violet", quickActionKey: "Which prices should I review?" },
    { label: "Where is the opportunity?", icon: Lightbulb, tone: "plum", quickActionKey: "Find opportunities" },
  ] as const;

  const workspaceUi = (
    <div className="ai-assistant-shell pointer-events-auto relative z-10 flex h-full w-full overflow-hidden">
      <div className="ai-assistant-backdrop pointer-events-none absolute inset-0 z-0" aria-hidden="true" />
      <aside className="ai-assistant-sidebar relative z-20 hidden shrink-0 flex-col overflow-y-auto md:flex">
        {/* Full-bleed brand row: the hover/focus surface spans the whole sidebar width. */}
        <Link
          href={aiOnly ? "/ai" : "/dashboard"}
          aria-label={aiOnly ? "Orithos — Open AI Today" : "Orithos — Open Dashboard"}
          title={aiOnly ? "AI Today" : "Dashboard"}
          className="ai-sidebar-brand"
        >
          <OrithosLogo />
        </Link>
        <nav className="ai-sidebar-nav" aria-label="AI assistant navigation">
          {aiOnly ? (
            <Link href="/ai" className="ai-nav-link">
              <Sparkles size={17} aria-hidden="true" />
              <span>AI Today</span>
            </Link>
          ) : (
            <Link href="/" className="ai-nav-link">
              <ShoppingCart size={17} aria-hidden="true" />
              <span>Sell</span>
            </Link>
          )}
          <button type="button" onClick={clearChat} disabled={busy || historyLoading} className="ai-nav-link ai-new-chat">
            <span className="flex items-center gap-3">
              <span className="ai-new-chat-icon" aria-hidden="true"><Plus size={17} strokeWidth={2.1} /></span>
              <span>New chat</span>
            </span>
            <MessageCircle size={17} className="ai-new-chat-tail" aria-hidden="true" />
          </button>
          <button type="button" onClick={() => void openHistory()} disabled={busy || historyLoading} aria-current={historyOpen ? "page" : undefined} className={cn("ai-nav-link", historyOpen && "ai-nav-current")}>
            <History size={17} aria-hidden="true" />
            <span>History</span>
          </button>
        </nav>
        <div className="ai-sidebar-workflows">
          <button type="button" onClick={() => setWorkflowsOpen((open) => !open)} aria-expanded={workflowsOpen} aria-controls="assistant-workflows" className="ai-sidebar-section-toggle">
            <span>{aiOnly ? "Things to ask" : "Suggested workflows"}</span>
            <ChevronDown size={15} aria-hidden="true" className={cn("transition-transform", workflowsOpen && "rotate-180")} />
          </button>
          <div id="assistant-workflows" hidden={!workflowsOpen} className="ai-workflows-list">
            {(aiOnly ? aiOnlySidebarWorkflows : sidebarWorkflows).map((item) => {
              const Icon = item.icon;
              return (
                <button
                  key={item.label}
                  type="button"
                  onClick={() => aiOnly ? runQuickAction((item as (typeof aiOnlySidebarWorkflows)[number]).quickActionKey) : navigateSidebarItem(item.label)}
                  disabled={busy || (aiOnly && chatOff)}
                  className={`ai-workflow-link ai-workflow-${item.tone}`}
                >
                  <span className="ai-workflow-icon" aria-hidden="true"><Icon size={15} strokeWidth={1.85} /></span>
                  <span>{item.label}</span>
                </button>
              );
            })}
          </div>
        </div>
        <div className="ai-sidebar-footer">
          <button type="button" onClick={() => setSettingsOpen(true)} aria-label="Assistant settings" title="Assistant settings" className="ai-nav-link">
            <Settings2 size={17} aria-hidden="true" />
            <span>Settings</span>
          </button>
        </div>
      </aside>
      <section className="relative z-10 flex min-w-0 flex-1 flex-col overflow-hidden bg-transparent">
        <header className="ai-workspace-header">
          <div className="flex min-w-0 items-center gap-2 md:hidden"><Link href={aiOnly ? "/ai" : "/dashboard"} aria-label={aiOnly ? "Orithos — Open AI Today" : "Orithos — Open Dashboard"} title={aiOnly ? "AI Today" : "Dashboard"} className="inline-flex min-h-11 items-center rounded-xl focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--ai-focus)] focus-visible:ring-offset-2"><OrithosLogo /></Link></div>
          <div className="ai-workspace-label" aria-hidden="true">
            <span className="ai-workspace-label-icon"><Sparkles size={15} strokeWidth={1.8} /></span>
            <span><strong>Assistant</strong><span className="ai-workspace-label-sep">/</span><span>Workspace</span></span>
          </div>
          <div className="relative ml-auto flex min-w-0 items-center gap-2 sm:gap-2.5">
            {workspace && pagePresentation && (!aiOnly || aiOnlyDailyBriefAvailable) && <AssistantDailyBriefCard responseLanguage={assistantPreferences.responseLanguage} />}
            <button type="button" onClick={() => void openHistory()} disabled={busy || historyLoading} aria-label="Chat history" title="Chat history" className="ai-header-icon md:hidden"><History size={18} aria-hidden="true" /></button>
            <button type="button" onClick={() => setSettingsOpen(true)} aria-label="Assistant settings" title="Assistant settings" className="ai-header-icon md:hidden"><Settings2 size={18} aria-hidden="true" /></button>
          </div>
        </header>
        {historyError && <p role="alert" className="relative z-10 px-5 py-2 text-sm text-[var(--oh-danger)]">{historyError}</p>}
        {historyLoading && <p role="status" className="relative z-10 px-5 py-2 text-sm text-[var(--ai-ink-soft)]">Loading chat…</p>}
        <div ref={scrollRef} aria-live="polite" aria-atomic="false" className="ai-workspace-scroll relative z-10 flex min-h-0 flex-1 flex-col overflow-y-auto">
          {historyOpen ? (
            <div className="ai-history-wrap mx-auto w-full max-w-[820px] px-4 py-4 sm:px-8 sm:py-6">
              <HistoryView loading={historyLoading || busy} error={historyError} threads={historyThreads} onBack={() => setHistoryOpen(false)} onSelect={(id) => void loadHistoryThread(id)} onRefresh={() => void openHistory()} />
            </div>
          ) : (
            <div className={cn("ai-landing flex w-full flex-col", messages.length > 1 && "ai-landing--chat")}>
              {/* Auto margins centre the landing when there is room and collapse to 0 when the
                  content is taller than the viewport. The composer sits in normal flow below,
                  so it can never cover the last starter or a focused control. */}
              {messages.length <= 1 && (
                <>
                  <div className="ai-hero">
                    <p className="ai-hero-eyebrow">Orithos Intelligence</p>
                    <h1 className="ai-hero-title" aria-label="Hello, I’m Orithos AI.">
                      <span className="ai-hero-greeting">Hello, I’m</span>{" "}
                      <span className="ai-hero-name">Orithos <em>AI</em><span className="ai-hero-dot">.</span></span>
                    </h1>
                    <p className="ai-hero-lead">
                      {aiOnly
                        ? "Ask about your imported sales and stock, or what deserves a closer look. Your existing POS stays the register."
                        : "Your store’s numbers, in plain English. Ask about stock, sales, or what deserves your attention next."}
                    </p>
                  </div>
                  <div className="ai-starters">
                    <div className="ai-starters-head">
                      <p className="ai-starters-label">Start with a question</p>
                      <span className="ai-starters-hint">Or ask in your own words below</span>
                    </div>
                    <div className="ai-starters-grid">
                      {workspaceShortcuts.map((item, index) => {
                        const ui = workspaceHeroUi[item.id as keyof typeof workspaceHeroUi];
                        const Icon = ui.icon;
                        return (
                          <button key={item.id} type="button" onClick={() => runQuickAction(item.quickActionKey)} disabled={busy || (aiOnly && chatOff)} className="ai-starter">
                            <span className={cn("ai-starter-icon", `ai-tone-${ui.tone}`)} aria-hidden="true"><Icon size={22} strokeWidth={1.7} /></span>
                            <span className="ai-starter-copy">
                              <span className="ai-starter-meta" aria-hidden="true">{String(index + 1).padStart(2, "0")} · {ui.kicker}</span>
                              <span className="ai-starter-title">{item.title}</span>
                              <span className="ai-starter-desc">{item.description}</span>
                            </span>
                            <span className="ai-starter-arrow" aria-hidden="true"><ArrowUpRight size={18} strokeWidth={1.8} /></span>
                          </button>
                        );
                      })}
                    </div>
                  </div>
                </>
              )}
              {messages.length > 1 && <div className="ai-dialogue-wrap"><DialogueView variant="workspace" messages={messages} onOpenLink={followChatLink} onRetry={(question) => void runIntent(question, true)} onClear={clearChat} onCommandChange={updateCommandMessage} busy={busy} thinkingHint={thinkingHint} compact={false} storeHost={storeHost} firstLookReminder={firstLookReminder} firstLookReminderReady={firstLookReminderReady} onOptInReminder={optInFirstLookReminder} onContinueReminder={(question) => { setFirstLookReminderReady(null); void runIntent(question); }} onDismissReminder={() => setFirstLookReminderReady(null)} /></div>}
            </div>
          )}
        </div>
        <div className="ai-composer-dock">
          <div className="ai-composer-inner">
            {composer}
          </div>
        </div>
      </section>
    </div>
  );

  const panelDialogs = (
    <>
      <AssistantSettingsDialog
        open={settingsOpen}
        preferences={assistantPreferences}
        onChange={(next) => {
          setAssistantPreferences(next);
          persistAssistantPreferences(next);
        }}
        onClose={() => setSettingsOpen(false)}
      />
      <ConfirmDialog
        open={!!pendingAction}
        title="Confirm Action"
        message={pendingAction ? `Run "${pendingAction}"?` : ""}
        confirmLabel="Run"
        cancelLabel="Cancel"
        variant="default"
        onConfirm={confirmPendingAction}
        onCancel={() => setPendingAction(null)}
      />

    </>
  );

  // On phones the collapsed launcher belongs in the header's reserved 44px
  // slot. A floating overlay cannot stay clear of every dense POS page (and
  // the old localStorage anchor let a stale floating position cover the
  // hamburger and location). The expanded sheet still renders through the
  // normal fullscreen portal below.
  const mobileHeaderSlot = mounted && mobileViewport && launcherVisible
    && !expanded && !pagePresentation && !workspace
    ? document.getElementById("orithos-mobile-ai-slot")
    : null;

  const floatUi = workspace ? (
    <div className="pointer-events-none absolute inset-0 z-10 h-full w-full">
      {expanded ? workspaceUi : null}
    </div>
  ) : (
    <div
      ref={floatRef}
      className={cn(
        "pointer-events-none flex flex-col",
        pagePresentation
          ? "absolute inset-0 z-10 h-full w-full"
          : "fixed z-[80]",
        !pagePresentation && expanded && fullscreenPanel && "inset-0 h-dvh w-full",
        !pagePresentation && expanded && !fullscreenPanel && "inset-y-0 right-0 h-dvh w-[min(100vw,420px)]",
        !pagePresentation && !expanded && "items-end",
        dragging && "select-none",
      )}
      style={
        pagePresentation
          ? undefined
          : expanded
            ? { left: fullscreenPanel ? 0 : undefined, top: 0, right: fullscreenPanel ? 0 : 0, transform: "none" }
            : { left: anchor.x, top: anchor.y, transform: "translate(-100%, -100%)" }
      }
    >
      {expanded && fullscreenPanel && !pagePresentation && (
        <button
          type="button"
          aria-label="Close assistant"
          className="pointer-events-auto fixed inset-0 z-0 cursor-default bg-slate-950/40"
          onClick={dismissPanel}
        />
      )}
      {expanded && (
        <div
          role="dialog"
          aria-labelledby="orithos-ai-assistant-title"
          aria-modal={pagePresentation ? undefined : true}
          className={cn(
            "pointer-events-auto relative z-10 flex h-full w-full flex-col",
            !fullscreenPanel && "border-l border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]",
          )}
          style={{ boxShadow: fullscreenPanel ? "none" : FLOAT_SHADOW }}
        >
          <div
            className={cn(
              "flex h-full w-full flex-col overflow-hidden bg-[var(--oh-surface-elevated)]",
              fullscreenPanel ? "rounded-none border-0" : "rounded-none",
            )}
          >
            <div
              className={cn(
                "flex shrink-0 touch-none items-center gap-2.5 border-b border-[var(--oh-border)] bg-[var(--oh-orange-light)] px-3.5 py-3",
                fullscreenPanel && !pagePresentation && "pt-[max(0.75rem,env(safe-area-inset-top))]",
                "cursor-default",
              )}
            >
              <AiFabIcon
                size={40}
                className="pointer-events-none shadow-sm"
                state={busy ? "thinking" : orbCompleted ? "success" : "idle"}
              />
              <div className="min-w-0 flex-1">
                <span id="orithos-ai-assistant-title" className="sr-only">
                  Orithos AI assistant
                </span>
                <p aria-hidden="true" className="truncate text-[15px] font-semibold text-[var(--oh-text)]">
                  Orithos AI
                </p>
                <p className="truncate text-[13px] text-[var(--oh-muted)]">
                  {aiEnabled === false
                    ? "AI chat is off"
                    : "Ask anything about sales"}
                </p>
              </div>
              <div className="flex items-center gap-0.5">
                <button
                  type="button"
                  onClick={() => {
                    if (historyOpen) setHistoryOpen(false);
                    else void openHistory();
                  }}
                  title="Chat history"
                  aria-label="Chat history"
                  disabled={busy || chatOff}
                  className="flex h-11 w-11 cursor-pointer items-center justify-center rounded-lg text-[var(--oh-muted)] outline-none transition-colors hover:bg-[var(--oh-surface-elevated)]/80 hover:text-[var(--oh-text)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-40"
                >
                  <History size={16} />
                </button>
                <button
                  type="button"
                  onClick={dismissPanel}
                  title="Close"
                  aria-label="Close assistant"
                  className="flex h-11 w-11 cursor-pointer items-center justify-center rounded-lg text-[var(--oh-muted)] outline-none transition-colors hover:bg-[var(--oh-surface-elevated)]/80 hover:text-[var(--oh-text)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
                >
                  <X size={16} />
                </button>
              </div>
            </div>

            <div
              ref={scrollRef}
              aria-live="polite"
              aria-atomic="false"
              className="min-h-0 flex-1 overflow-y-auto bg-[var(--oh-surface)]"
            >
              {historyOpen ? (
                <HistoryView
                  loading={historyLoading || busy}
                  error={historyError}
                  threads={historyThreads}
                  onBack={() => setHistoryOpen(false)}
                  onSelect={(id) => void loadHistoryThread(id)}
                  onRefresh={() => void openHistory()}
                />
              ) : (
                <DialogueView
                  messages={messages}
                  onOpenLink={followChatLink}
                  onRetry={(question) => void runIntent(question, true)}
                  onClear={clearChat}
                  onCommandChange={updateCommandMessage}
                  busy={busy}
                  thinkingHint={thinkingHint}
                  compact={fullscreenPanel}
                  storeHost={storeHost}
                  firstLookReminder={firstLookReminder}
                  firstLookReminderReady={firstLookReminderReady}
                  onOptInReminder={optInFirstLookReminder}
                  onContinueReminder={(question) => { setFirstLookReminderReady(null); void runIntent(question); }}
                  onDismissReminder={() => setFirstLookReminderReady(null)}
                />
              )}
            </div>

            {quickActionsOpen ? (
              <div
                id="orithos-ai-quick-actions"
                className="shrink-0 border-t border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3.5 py-2.5"
              >
                <div className="mb-2 flex items-center justify-between gap-2">
                  <p className="text-[13px] font-bold uppercase tracking-wider text-[var(--oh-muted)]">
                    Quick actions
                  </p>
                  <button
                    type="button"
                    onClick={() => setQuickActionsOpen(false)}
                    aria-expanded={true}
                    aria-controls="orithos-ai-quick-actions"
                    className="inline-flex min-h-10 items-center rounded-lg px-2 text-[13px] font-medium text-[var(--oh-primary)] hover:bg-[var(--oh-orange-light)]"
                  >
                    Hide
                  </button>
                </div>
                <div className="max-h-[min(36vh,280px)] overflow-y-auto overscroll-contain">
                  <QuickActions onAction={runQuickAction} />
                </div>
              </div>
            ) : (
              <div className="shrink-0 border-t border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3.5 py-2">
                <div className="flex min-h-11 items-center justify-between gap-2">
                  <button
                    type="button"
                    onClick={() => setQuickActionsOpen(true)}
                    aria-expanded={false}
                    aria-controls="orithos-ai-quick-actions"
                    className="inline-flex min-h-11 shrink-0 items-center gap-1.5 rounded-lg px-2 text-[13px] font-medium text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)]"
                  >
                    <Plus size={15} />
                    Quick actions
                  </button>
                  {aiEnabled === false ? (
                    <p className="min-w-0 truncate text-right text-[12px] text-[var(--oh-muted)]">
                      Shortcuts still work
                    </p>
                  ) : (
                    <p className="min-w-0 truncate text-right text-[12px] text-[var(--oh-muted)]">
                      {fullscreenPanel ? "Tap send" : "Enter to send"}
                    </p>
                  )}
                </div>
              </div>
            )}

            <div
              className="shrink-0 border-t border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3.5 py-2"
              style={{ paddingBottom: "max(0.5rem, env(safe-area-inset-bottom))" }}
            >
              {composer}
            </div>
          </div>
        </div>
      )}

      {!expanded && launcherVisible && !pagePresentation && (
        <button
          data-ai-fab
          type="button"
          onClick={onFabClick}
          onPointerDown={beginDrag}
          onPointerMove={onDragMove}
          onPointerUp={endDrag}
          onPointerCancel={endDrag}
          onLostPointerCapture={endDrag}
          onDragStart={(e) => e.preventDefault()}
          aria-label="Open Orithos AI assistant"
          className={cn(
            "group pointer-events-auto shrink-0 touch-none select-none border-0 bg-transparent p-0 leading-none outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] focus-visible:ring-offset-2",
            dragging ? "cursor-grabbing" : "cursor-grab hover:-translate-y-0.5 hover:scale-105",
            !dragging && "active:scale-95",
          )}
          style={{ boxShadow: FLOAT_SHADOW, borderRadius: "9999px" }}
        >
          <AiFabIcon size={mobileViewport ? 44 : 64} state={busy ? "thinking" : orbCompleted ? "success" : "idle"} />
        </button>
      )}
    </div>
  );

  const mobileHeaderLauncher = mobileHeaderSlot ? createPortal(
    <button
      data-ai-fab
      type="button"
      onClick={onFabClick}
      aria-label="Open Orithos AI assistant"
      title="Open Orithos AI assistant"
      className="pointer-events-auto inline-flex h-11 w-11 shrink-0 touch-manipulation items-center justify-center rounded-full border-0 bg-transparent p-0 leading-none outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] focus-visible:ring-offset-2 active:scale-95"
    >
      <AiFabIcon size={44} state={busy ? "thinking" : orbCompleted ? "success" : "idle"} />
    </button>,
    mobileHeaderSlot,
  ) : null;

  return (
    <>
      {mobileHeaderLauncher ?? (pagePresentation
        ? floatUi
        : mounted
          ? createPortal(floatUi, document.body)
          : null)}
      {panelDialogs}
    </>
  );
}

function HistoryView({
  loading,
  error,
  threads,
  onBack,
  onSelect,
  onRefresh,
}: {
  loading: boolean;
  error: string | null;
  threads: AiChatThreadSummary[];
  onBack: () => void;
  onSelect: (id: number | string) => void;
  onRefresh: () => void;
}) {
  const [query, setQuery] = useState("");
  const [now] = useState(() => Date.now());
  const normalizedQuery = query.trim().toLowerCase();
  const visibleThreads = normalizedQuery
    ? threads.filter((thread) => `${thread.title} ${thread.sessionKey}`.toLowerCase().includes(normalizedQuery))
    : threads;
  const groupedThreads = visibleThreads.reduce<Record<string, AiChatThreadSummary[]>>((groups, thread) => {
    const date = thread.updatedAt || thread.createdAt;
    const age = date ? Math.floor((now - new Date(date).getTime()) / 86_400_000) : 999;
    const group = age < 1 ? "Today" : age < 7 ? "Last 7 days" : "Earlier";
    (groups[group] ??= []).push(thread);
    return groups;
  }, {});
  const groupOrder = ["Today", "Last 7 days", "Earlier"];
  return (
    <div className="ai-history">
      <header className="ai-history-head">
        <div>
          <p className="ai-history-eyebrow">Conversation archive</p>
          <h2 className="ai-history-title">History</h2>
        </div>
        <div className="ai-history-actions">
          <button
            type="button"
            onClick={onRefresh}
            disabled={loading}
            className="ai-history-action"
          >
            <RefreshCw size={14} aria-hidden="true" className={loading ? "animate-spin" : ""} />
            Refresh
          </button>
          <button
            type="button"
            onClick={onBack}
            className="ai-history-action ai-history-action--primary"
          >
            Back
          </button>
        </div>
      </header>
      <p className="ai-history-note">
        Your chats on this store only. Opening a thread continues that conversation.
      </p>
      <div className="ai-history-toolbar">
        {threads.length > 0 ? (
          <input
            type="search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Search chats"
            aria-label="Search chats"
            className="ai-history-search"
          />
        ) : <span />}
        {!loading && threads.length > 0 ? <span className="ai-history-count">{visibleThreads.length} {visibleThreads.length === 1 ? "conversation" : "conversations"}</span> : null}
      </div>
      {error ? (
        <p role="alert" className="ai-history-error">
          {error}
        </p>
      ) : null}
      {loading ? (
        <p role="status" className="ai-history-state">Loading your chats…</p>
      ) : threads.length === 0 ? (
        <div className="ai-history-empty">
          <span className="ai-history-empty-mark" aria-hidden="true"><History size={22} strokeWidth={1.6} /></span>
          <p className="ai-history-empty-title">No saved chats yet</p>
          <p className="ai-history-state">Ask a question to start one.</p>
        </div>
      ) : visibleThreads.length === 0 ? (
        <p className="ai-history-state">No chats match that search.</p>
      ) : (
        <div className="ai-history-scroll">
          {groupOrder.filter((group) => groupedThreads[group]?.length).map((group) => (
            <section key={group} aria-labelledby={`history-${group.replaceAll(" ", "-").toLowerCase()}`} className="ai-history-group">
              <h3 id={`history-${group.replaceAll(" ", "-").toLowerCase()}`} className="ai-history-group-label">{group}</h3>
              <ul className="ai-history-list">
                {groupedThreads[group].map((thread) => (
                  <li key={thread.id}>
                    <button type="button" onClick={() => onSelect(thread.id)} className="ai-history-thread">
                      <span className="ai-history-thread-copy">
                        <span className="ai-history-thread-title">{thread.title || "Chat"}</span>
                        <span className="ai-history-thread-meta">
                          {thread.updatedAt ? new Date(thread.updatedAt).toLocaleString("en-AU", { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" }) : ""}
                        </span>
                      </span>
                      <span className="ai-history-thread-arrow" aria-hidden="true"><ArrowUpRight size={17} strokeWidth={1.8} /></span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          ))}
        </div>
      )}
    </div>
  );
}

/**
 * Compound replies carry tables/cards per clause instead of at the top level.
 * Shape every clause like a normal assistant message so existing structured
 * renderers (sales summary, ranking, replenishment card) still apply.
 */
function displayAssistantMessages(messages: ChatMessage[]): ChatMessage[] {
  return messages.flatMap((message) => {
    if (message.role !== "assistant" || !message.parts?.length) return [message];
    const lastIndex = message.parts.length - 1;
    return expandAssistantAnswerParts(message.parts).map((part, index) => ({
      role: "assistant" as const,
      text: part.answer,
      question: part.question,
      table: part.table,
      reportId: part.reportId,
      cards: part.cards,
      retryQuestion: part.retryQuestion,
      source: part.source,
      dataSource: part.dataSource,
      dataAsOf: part.dataAsOf,
      storeScope: part.storeScope,
      reportPeriodFrom: part.reportPeriodFrom,
      reportPeriodTo: part.reportPeriodTo,
      reportPeriodRange: part.reportPeriodRange,
      reportTimeZone: part.reportTimeZone,
      reportDataStatus: part.reportDataStatus,
      requestedDateRange: part.requestedDateRange,
      suggestedFollowUps: index === lastIndex ? message.suggestedFollowUps ?? null : null,
      diagnostics: {
        intent: part.intent,
        latencyMs: 0,
        status: part.retryQuestion ? "error" as const : "ok" as const,
      },
      compoundPartIndex: part.compoundPartIndex,
      assistantMessageId: message.assistantMessageId ?? null,
    }));
  });
}

function DialogueView({
  messages,
  onOpenLink,
  onRetry,
  onClear,
  onCommandChange,
  busy,
  thinkingHint,
  compact = false,
  storeHost,
  variant = "default",
  firstLookReminder = null,
  firstLookReminderReady = null,
  onOptInReminder,
  onContinueReminder,
  onDismissReminder,
}: {
  messages: ChatMessage[];
  onOpenLink: (href: string) => void;
  onRetry: (question: string) => void;
  onClear: () => void;
  onCommandChange: (command: AiCommandResponse) => void;
  busy?: boolean;
  thinkingHint?: string | null;
  compact?: boolean;
  storeHost?: string | null;
  variant?: "default" | "workspace";
  firstLookReminder?: string | null;
  firstLookReminderReady?: string | null;
  onOptInReminder?: (question: string) => void;
  onContinueReminder?: (question: string) => void;
  onDismissReminder?: () => void;
}) {
  const isWorkspace = variant === "workspace";
  const canClear = !busy && messages.length > 1;
  const diagnosticMessages = messages.filter((message) => message.role === "assistant" && message.diagnostics);
  const successfulResponses = diagnosticMessages.filter((message) => message.diagnostics?.status === "ok").length;
  const averageLatency = diagnosticMessages.length
    ? Math.round(
        diagnosticMessages.reduce((total, message) => total + (message.diagnostics?.latencyMs ?? 0), 0)
          / diagnosticMessages.length,
      )
    : 0;
  const successRate = diagnosticMessages.length
    ? Math.round((successfulResponses / diagnosticMessages.length) * 100)
    : 0;
  const displayMessages = displayAssistantMessages(messages);
  const acknowledgedPartsRef = useRef<Set<number>>(new Set());
  // Telemetry is recorded after React commits the clause list to the DOM, not
  // when the backend merely generated (or restored) a parts array.
  useEffect(() => {
    for (const [messageId, renderedParts] of countRenderedCompoundParts(displayMessages)) {
      if (renderedParts < 2 || acknowledgedPartsRef.current.has(messageId)) continue;
      acknowledgedPartsRef.current.add(messageId);
      void acknowledgeAiAssistantPartsRendered(messageId, renderedParts).catch(() => {
        // Best-effort telemetry: allow a later render to retry the monotonic ack.
        acknowledgedPartsRef.current.delete(messageId);
      });
    }
  }, [displayMessages]);
  return (
    <div className={cn("flex min-h-full flex-col p-3.5", isWorkspace && "ai-dialogue")}>
      <div className="mb-2 flex shrink-0 items-center justify-between gap-2">
        <p className="ai-dialogue-label text-[13px] font-semibold uppercase tracking-wider text-[var(--oh-muted)]">
          Chat
        </p>
        <button
          type="button"
          onClick={onClear}
          disabled={!canClear}
          title="Clear chat"
          aria-label="Clear chat"
          className="ai-dialogue-clear inline-flex cursor-pointer items-center gap-1 rounded-md px-2 py-1 text-[13px] font-medium text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] disabled:cursor-not-allowed disabled:opacity-40 disabled:hover:bg-transparent disabled:hover:text-[var(--oh-muted)]"
        >
          <Eraser size={13} />
          Clear
        </button>
      </div>
      {diagnosticMessages.length > 0 && !compact && !isWorkspace ? (
        <p
          aria-label="AI session diagnostics"
          className="ai-dialogue-session mb-2.5 shrink-0 rounded-md bg-[var(--oh-surface-elevated)] px-2.5 py-1.5 text-[11px] tabular-nums text-[var(--oh-muted)]"
        >
          AI session · {diagnosticMessages.length} {diagnosticMessages.length === 1 ? "response" : "responses"}
          {" · "}{successRate}% success · {averageLatency}ms avg
        </p>
      ) : null}
      <div className={cn("space-y-2.5 pb-1", isWorkspace && "ai-dialogue-messages")}>
        {firstLookReminderReady ? (
          <div role="status" className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-950">
            <span><span className="font-semibold">Your 90-day sales history is ready.</span> Your question is still saved — nothing was sent automatically.</span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={busy}
                onClick={() => onContinueReminder?.(firstLookReminderReady)}
                className="rounded-md bg-emerald-800 px-3 py-1.5 text-xs font-semibold text-white disabled:opacity-50"
              >
                Continue with my question
              </button>
              <button type="button" aria-label="Dismiss reminder" onClick={() => onDismissReminder?.()} className="rounded p-1 text-emerald-900" title="Dismiss">
                <X size={14} aria-hidden="true" />
              </button>
            </div>
          </div>
        ) : null}
        {displayMessages.map((msg, i) => {
          const links = messageLinks(msg);
          const cards = msg.cards ?? [];
          const tableColumns = msg.table?.columns.filter((col) => !REPORT_TABLE_METADATA_COLUMNS.has(col)) ?? [];
          const cardCtas = cards.map(resolveAssistantCardCta);
          const cardRoutes = new Set(cardCtas.flatMap((cta) => cta ? [cta.href] : []));
          const fallbackLinks = links.filter((link) => !cardRoutes.has(link.href));
          const hasStructuredCards = msg.role === "assistant" && cards.length > 0;
          const chineseMessage = /[\u3400-\u9fff]/.test(msg.question ?? msg.text);
          const requestedRangeParts = msg.requestedDateRange?.split(/\s+to\s+/i) ?? [];
          const salesReportBrief = msg.role === "assistant" && cards.length === 0 && !msg.command && !msg.capabilityWait
            ? parseSalesReportBrief({
                chinese: chineseMessage,
                intent: msg.diagnostics?.intent ?? null,
                answer: msg.text,
                table: msg.table ?? null,
                periodFrom: msg.reportPeriodFrom ?? requestedRangeParts[0] ?? null,
                periodTo: msg.reportPeriodTo ?? requestedRangeParts[1] ?? null,
                timeZone: msg.reportTimeZone ?? null,
                dataAsOf: msg.dataAsOf ?? null,
                dataSourceLabel: assistantDisplayDataSource(msg.dataSource, chineseMessage) ?? msg.dataSource ?? null,
                storeLabel: assistantStoreScopeLabel(msg.storeScope, chineseMessage, storeHost) ?? msg.storeScope ?? null,
              })
            : null;
          const salesReportStatus = assistantCardDisplayStatus(msg.reportDataStatus, "ready", chineseMessage);
          const rankingBrief = msg.role === "assistant" && cards.length === 0 && !msg.command && !salesReportBrief && !msg.capabilityWait
            ? parseRankingBrief({
                chinese: chineseMessage,
                intent: msg.diagnostics?.intent ?? null,
                table: msg.table ?? null,
                periodFrom: msg.reportPeriodFrom ?? requestedRangeParts[0] ?? null,
                periodTo: msg.reportPeriodTo ?? requestedRangeParts[1] ?? null,
                timeZone: msg.reportTimeZone ?? null,
                dataAsOf: msg.dataAsOf ?? null,
                dataSourceLabel: assistantDisplayDataSource(msg.dataSource, chineseMessage) ?? msg.dataSource ?? null,
                storeLabel: assistantStoreScopeLabel(msg.storeScope, chineseMessage, storeHost) ?? msg.storeScope ?? null,
              })
            : null;
          const messageProvenance = msg.role === "assistant" && cards.length === 0 && !salesReportBrief && !rankingBrief && !msg.capabilityWait
            ? messageProvenanceParts(msg, chineseMessage, storeHost)
            : [];
          const hasStructuredAnswer = hasStructuredCards || Boolean(salesReportBrief) || Boolean(rankingBrief);
          return (
          <div
            key={i}
            data-assistant-message-index={i}
            className={cn(
              "w-full max-w-[96%] text-[14px] leading-relaxed sm:max-w-[92%]",
              msg.role === "user"
                ? isWorkspace
                  ? "ai-message ai-message-user ml-auto"
                  : "ml-auto rounded-[var(--oh-radius)] border border-[var(--oh-tile-blue-border)] bg-[var(--oh-orange-light)] px-3.5 py-2.5 text-[var(--oh-text)]"
                : hasStructuredAnswer
                  ? cn("mr-auto text-[var(--oh-text)]", isWorkspace && "ai-message-structured")
                  : isWorkspace
                    ? "ai-message ai-message-assistant mr-auto"
                    : "mr-auto rounded-[var(--oh-radius)] border border-[var(--oh-tile-blue-border)] bg-[var(--oh-surface-elevated)] px-3.5 py-2.5 text-[var(--oh-text)] shadow-sm",
            )}
          >
            {msg.role === "assistant" && msg.compoundPartIndex ? (
              <p className="mb-1.5 text-[12px] font-semibold leading-5 text-[var(--oh-muted)]">
                {msg.compoundPartIndex}. {msg.question}
              </p>
            ) : null}
            {msg.role === "assistant" && rankingBrief ? (
              <>
                <RankingBriefCard
                  view={rankingBrief}
                  status={salesReportStatus}
                  cta={null}
                  busy={busy}
                  onOpenLink={onOpenLink}
                />
                {msg.reportId ? <AssistantReportLink reportId={msg.reportId} chinese={chineseMessage} /> : null}
              </>
            ) : msg.role === "assistant" && msg.reportId && cards.length === 0 && !salesReportBrief ? (
              <span className="block">
                <a
                  href={`/reports/ai/${msg.reportId}`}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex items-start gap-1.5 text-inherit no-underline hover:text-[var(--oh-primary)]"
                >
                  <span className="underline decoration-[var(--oh-primary)] underline-offset-2">
                    {msg.text || (/[\u4e00-\u9fff]/.test(msg.text) ? "查看报表" : "View report")}
                  </span>
                  <ExternalLink className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                </a>
                <span className="mt-1 block text-[13px] text-[var(--oh-muted)]">
                  {/[\u4e00-\u9fff]/.test(msg.text)
                    ? "点击在新页面查看完整报表数据"
                    : "Click to open the full report in a new page"}
                </span>
              </span>
            ) : msg.command ? (
              <div className="space-y-2">
                <AiCommandPreviewCard command={msg.command} onChange={onCommandChange} />
              </div>
            ) : cards.length > 0 ? (
              <div className="space-y-2">
                {cards.map((card, cardIndex) => {
                  const cardCta = cardCtas[cardIndex];
                  const chineseCard = /[\u3400-\u9fff]/.test(`${msg.question ?? ""} ${card.summary ?? ""}`);
                  const title = assistantCardTitle(card.type, card.title, chineseCard);
                  const metadata = messageMetadataAppliesToCards(cards) ? msg : {};
                  const cardStoreScope = assistantCardMetadataValue(metadata, card, "storeScope");
                  const cardDataSource = assistantCardMetadataValue(metadata, card, "dataSource");
                  const cardPeriod = assistantCardMetadataValue(metadata, card, "reportPeriodFrom");
                  const cardPeriodTo = assistantCardMetadataValue(metadata, card, "reportPeriodTo");
                  const cardTimeZone = assistantCardMetadataValue(metadata, card, "reportTimeZone");
                  const cardDataStatus = assistantCardMetadataValue(metadata, card, "reportDataStatus");
                  const cardDataAsOf = assistantCardMetadataValue(metadata, card, "dataAsOf");
                  const displayStatus = assistantCardDisplayStatus(cardDataStatus, card.status, chineseCard);
                  const periodLabel = cardPeriod
                    ? assistantReportDateRange(cardPeriod, cardPeriodTo) ?? cardPeriod
                    : null;
                  const cardProvenance = [
                    cardStoreScope ? `${chineseCard ? "门店" : "Store"}: ${assistantStoreScopeLabel(cardStoreScope, chineseCard, storeHost)}` : null,
                    cardDataSource ? `${chineseCard ? "数据来源" : "Source"}: ${assistantDisplayDataSource(cardDataSource, chineseCard) ?? cardDataSource}` : null,
                    periodLabel ? `${chineseCard ? "期间" : "Period"}: ${periodLabel}` : null,
                    cardTimeZone ? `${chineseCard ? "时区" : "Timezone"}: ${cardTimeZone}` : null,
                    cardDataStatus ? `${chineseCard ? "数据状态" : "Data status"}: ${assistantReportDataStatus(cardDataStatus, chineseCard)}` : null,
                    cardDataSource || periodLabel || cardTimeZone || cardDataStatus || cardDataAsOf
                      ? `${chineseCard ? "数据时间" : "Data as of"}: ${assistantDataTimestampLabel(cardDataAsOf, chineseCard, cardTimeZone)}`
                      : null,
                  ].filter((part): part is string => Boolean(part));
                  const replenishmentBrief = card.type === "replenishment"
                    ? parseReplenishmentBrief({
                        chinese: chineseCard,
                        title,
                        summary: card.summary ?? null,
                        itemLabels: (card.items ?? []).flatMap((item) => {
                          const label = item.label ?? item.name ?? item.title;
                          return typeof label === "string" && label.trim() ? [label] : [];
                        }),
                        dataSourceLabel: assistantDisplayDataSource(cardDataSource, chineseCard) ?? cardDataSource ?? null,
                        storeLabel: assistantStoreScopeLabel(cardStoreScope, chineseCard, storeHost) ?? cardStoreScope ?? null,
                        dataAsOf: cardDataAsOf ?? null,
                        reportPeriodFrom: cardPeriod ?? null,
                        reportPeriodTo: cardPeriodTo ?? null,
                        reportTimeZone: cardTimeZone ?? null,
                        reportDataStatus: cardDataStatus ?? null,
                        cardStatus: card.status ?? null,
                        inventoryGapCount: card.inventoryGapCount ?? null,
                        supplierGapCount: card.supplierGapCount ?? null,
                      })
                    : null;
                  if (replenishmentBrief) {
                    const secondaryActions: ReplenishmentSecondaryAction[] = [];
                    if ((card.inventoryGapCount ?? 0) > 0) {
                      secondaryActions.push({
                        label: chineseCard ? "查看负库存复核" : "Open negative stock review",
                        href: NEGATIVE_STOCK_REVIEW_HREF,
                      });
                    }
                    if ((displayStatus.tone === "partial" || card.status === "partial") && (card.supplierGapCount ?? 0) > 0) {
                      secondaryActions.push({
                        label: chineseCard ? "完善供应商资料" : "Fix supplier data",
                        href: "/suppliers",
                      });
                    }
                    return (
                      <ReplenishmentBriefCard
                        key={`${card.type}-${cardIndex}`}
                        view={replenishmentBrief}
                        status={displayStatus}
                        cta={cardCta}
                        secondaryActions={secondaryActions}
                        busy={busy}
                        onOpenLink={onOpenLink}
                      />
                    );
                  }
                  const briefMetaInput = {
                    chinese: chineseCard,
                    dataSourceLabel: assistantDisplayDataSource(cardDataSource, chineseCard) ?? cardDataSource ?? null,
                    storeLabel: assistantStoreScopeLabel(cardStoreScope, chineseCard, storeHost) ?? cardStoreScope ?? null,
                    periodFrom: cardPeriod ?? null,
                    periodTo: cardPeriodTo ?? null,
                    timeZone: cardTimeZone ?? null,
                    dataAsOf: cardDataAsOf ?? null,
                  };
                  const salesBrief = card.type === "sales"
                    ? parseSalesBrief({ ...briefMetaInput, title, summary: card.summary ?? null })
                    : null;
                  if (salesBrief) {
                    const salesCta = cardCta && chineseCard && cardCta.href.split(/[?#]/, 1)[0] === "/reports/dashboard"
                      ? { ...cardCta, label: "打开销售报表" }
                      : cardCta;
                    return (
                      <SalesSummaryCard
                        key={`${card.type}-${cardIndex}`}
                        view={salesBrief}
                        status={displayStatus}
                        cta={salesCta}
                        busy={busy}
                        onOpenLink={onOpenLink}
                      />
                    );
                  }
                  const pricingBrief = card.type === "pricing"
                    ? parsePricingBrief({
                        ...briefMetaInput,
                        title,
                        summary: card.summary ?? null,
                        itemLabels: (card.items ?? []).flatMap((item) => {
                          const label = item.label ?? item.name ?? item.title;
                          return typeof label === "string" && label.trim() ? [label] : [];
                        }),
                      })
                    : null;
                  if (pricingBrief) {
                    return (
                      <PricingBriefCard
                        key={`${card.type}-${cardIndex}`}
                        view={pricingBrief}
                        status={displayStatus}
                        cta={cardCta}
                        busy={busy}
                        onOpenLink={onOpenLink}
                      />
                    );
                  }
                  const recommendationBrief = card.type === "sommelier" || card.type === "recommend"
                    ? parseRecommendationBrief({
                        ...briefMetaInput,
                        title,
                        summary: card.summary ?? null,
                        cardType: card.type,
                        items: card.items ?? [],
                      })
                    : null;
                  if (recommendationBrief) {
                    return (
                      <RecommendationBriefCard
                        key={`${card.type}-${cardIndex}`}
                        view={recommendationBrief}
                        status={displayStatus}
                        cta={cardCta}
                        busy={busy}
                        onOpenLink={onOpenLink}
                      />
                    );
                  }
                  const productCountBrief = card.type === "product_count"
                    ? parseProductCountBrief({ ...briefMetaInput, title, summary: card.summary ?? null })
                    : null;
                  if (productCountBrief) {
                    return (
                      <ProductCountCard
                        key={`${card.type}-${cardIndex}`}
                        view={productCountBrief}
                        status={displayStatus}
                        cta={cardCta}
                        busy={busy}
                        onOpenLink={onOpenLink}
                      />
                    );
                  }
                  return (
                  <section
                    key={`${card.type}-${cardIndex}`}
                    aria-label={title}
                    className="ai-answer-card rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-sm"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <strong className="text-[13px] text-[var(--oh-text)]">{title}</strong>
                      <span className={cn(
                        "shrink-0 rounded-full px-2 py-0.5 text-[11px] font-semibold uppercase tracking-wide",
                        displayStatus.tone === "unavailable"
                          ? "bg-rose-50 text-rose-700"
                          : (displayStatus.tone === "empty" || displayStatus.tone === "partial")
                            ? "bg-amber-50 text-amber-700"
                            : "bg-emerald-50 text-emerald-700",
                      )}>
                        {displayStatus.label}
                      </span>
                    </div>
                    {card.summary ? (
                      <RichAssistantText
                        text={card.summary}
                        chinese={chineseCard}
                        timeZone={cardTimeZone}
                        className="mt-2 text-[13px] leading-[1.65] text-[var(--ai-ink-soft,var(--oh-text-secondary))]"
                      />
                    ) : null}
                    {cardProvenance.length ? (
                      <p className="mt-1 text-[11px] text-[var(--oh-muted)]">
                        {cardProvenance.join(" · ")}
                      </p>
                    ) : null}
                    {card.items && card.items.length > 0 ? (
                      <ul className="mt-2 space-y-1.5">
                        {card.items.slice(0, 3).map((item, itemIndex) => (
                          <li key={itemIndex} className="flex items-start gap-2">
                            <span className="mt-[0.68em] h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--ai-accent,var(--oh-primary))]" aria-hidden="true" />
                            <RichAssistantText
                              text={String(item.label ?? item.name ?? item.title ?? "")}
                              chinese={chineseCard}
                              timeZone={cardTimeZone}
                              className="min-w-0 flex-1 text-[13px] leading-[1.65] text-[var(--ai-ink-soft,var(--oh-text-secondary))]"
                            />
                          </li>
                        ))}
                      </ul>
                    ) : null}
                    {card.emptyReason && !card.summary?.toLowerCase().includes(card.emptyReason.toLowerCase()) ? (
                      <p className="mt-1 text-[12px] text-[var(--oh-muted)]">{card.emptyReason}</p>
                    ) : null}
                    {cardCta ? (
                      <button
                        type="button"
                        onClick={() => onOpenLink(cardCta.href)}
                        className={cn(chatNavLinkClassName, "mt-2 min-h-11 rounded-lg border border-[var(--oh-border)] px-3 focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]")}
                      >
                        {assistantCardCtaLabel(cardCta, chineseCard)}
                        <ExternalLink className="h-3 w-3 shrink-0 opacity-70" aria-hidden />
                      </button>
                    ) : null}
                    {card.type === "replenishment" && (card.inventoryGapCount ?? 0) > 0 ? (
                      <button
                        type="button"
                        onClick={() => onOpenLink(NEGATIVE_STOCK_REVIEW_HREF)}
                        className={cn(chatNavLinkClassName, "mt-2 min-h-11 px-3 text-[var(--oh-muted)]")}
                      >
                        {chineseCard ? "查看负库存复核" : "Open negative stock review"}
                        <ExternalLink className="h-3 w-3 shrink-0 opacity-70" aria-hidden />
                      </button>
                    ) : null}
                    {card.type === "replenishment"
                      && (displayStatus.tone === "partial" || card.status === "partial")
                      && (card.supplierGapCount ?? 0) > 0 ? (
                      <button
                        type="button"
                        onClick={() => onOpenLink("/suppliers")}
                        className={cn(chatNavLinkClassName, "mt-2 min-h-11 px-3 text-[var(--oh-muted)]")}
                        title={chineseCard
                          ? "仍有建议量，但部分 SKU 缺供应商资料"
                          : "Suggestions remain, but some SKUs are missing supplier details"}
                      >
                        {chineseCard ? "完善供应商资料" : "Fix supplier data"}
                        <ExternalLink className="h-3 w-3 shrink-0 opacity-70" aria-hidden />
                      </button>
                    ) : null}
                    {card.status === "unavailable" && msg.retryQuestion ? (
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => onRetry(msg.retryQuestion!)}
                        className={cn(chatNavLinkClassName, "mt-2 min-h-11 px-3 disabled:cursor-not-allowed disabled:opacity-50")}
                      >
                        <RefreshCw className="h-3 w-3 shrink-0" aria-hidden />
                        {chineseCard ? "重试" : "Retry"}
                      </button>
                    ) : null}
                  </section>
                  );
                })}
                {msg.reportId ? <AssistantReportLink reportId={msg.reportId} chinese={/[一-鿿]/.test(msg.text)} /> : null}
              </div>
            ) : salesReportBrief ? (
              <>
                <SalesSummaryCard
                  view={salesReportBrief}
                  status={salesReportStatus}
                  cta={null}
                  busy={busy}
                  onOpenLink={onOpenLink}
                />
                {msg.reportId ? <AssistantReportLink reportId={msg.reportId} chinese={chineseMessage} /> : null}
              </>
            ) : (
              <>
                {msg.role === "assistant" && msg.capabilityWait ? (
                  <div className="space-y-2" data-capability-wait={msg.capabilityWait.stage ?? "sales90d"}>
                    <p className="text-[14px] font-semibold leading-5 text-[var(--oh-text)]">
                      I need a little more sales history for that.
                    </p>
                    <p className="leading-6 text-[var(--oh-text-secondary)]">
                      Your snapshot report is ready. I need the 90-day sales history before I can answer accurately.
                    </p>
                    <p role="status" aria-live="polite" className="inline-flex items-center gap-1.5 text-sm font-medium text-[var(--oh-text)]">
                      <Clock3 size={15} className="shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
                      {firstLookWaitEstimateLabel(msg.capabilityWait)}
                    </p>
                    <p className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2 text-xs leading-5 text-[var(--oh-text-secondary)]">
                      Your question is back in the box so you can edit it. I won&apos;t send it automatically.
                    </p>
                    <div className="flex flex-wrap items-center gap-2">
                      <Link href="/#first-report" className="rounded-md border border-[var(--oh-border-strong)] px-3 py-1.5 text-xs font-semibold text-[var(--oh-text)] no-underline">
                        Read my snapshot report
                      </Link>
                      {firstLookReminder && msg.question?.trim() === firstLookReminder ? (
                        <span role="status" className="text-xs font-medium text-[var(--oh-text-secondary)]">
                          Saved. We&apos;ll remind you once when 90-day history is ready.
                        </span>
                      ) : (
                        <button
                          type="button"
                          disabled={!msg.question?.trim() || busy}
                          onClick={() => onOptInReminder?.(msg.question ?? "")}
                          className="rounded-md border border-[var(--oh-border-strong)] px-3 py-1.5 text-xs font-semibold text-[var(--oh-text)] disabled:opacity-50"
                        >
                          Keep my question — remind me once it&apos;s ready
                        </button>
                      )}
                    </div>
                  </div>
                ) : msg.role === "assistant" ? (
                  <RichAssistantText text={msg.text} chinese={chineseMessage} timeZone={msg.reportTimeZone} />
                ) : msg.text}
                {msg.role === "assistant" && msg.retryQuestion ? (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => onRetry(msg.retryQuestion!)}
                    className={cn(chatNavLinkClassName, "mt-2 disabled:cursor-not-allowed disabled:opacity-50")}
                  >
                    <RefreshCw className="h-3 w-3 shrink-0" aria-hidden />
                    Retry
                  </button>
                ) : null}
              </>
            )}
            {msg.role === "assistant" && !salesReportBrief && !rankingBrief && msg.table && msg.table.rows.length > 0 && tableColumns.length > 0 && (
              <div
                role="region"
                tabIndex={0}
                aria-label={chineseMessage ? "数据表格，可横向滚动" : "Data table, scroll horizontally"}
                className="mt-3 max-w-full overflow-x-auto rounded-xl border border-[var(--ai-line,var(--oh-border))] outline-none focus-visible:ring-2 focus-visible:ring-[var(--ai-focus,var(--brand-focus))]"
              >
                <table aria-label="Assistant result table" className="w-full min-w-[360px] border-collapse text-left text-[13px] leading-5">
                  <thead className="bg-[var(--ai-surface-soft,var(--oh-surface-muted))]">
                    <tr>
                      {tableColumns.map((col) => (
                        <th
                          key={col}
                          scope="col"
                          className="whitespace-nowrap border-b border-[var(--ai-line,var(--oh-border))] px-3 py-2 font-semibold text-[var(--ai-ink-strong,var(--oh-text))]"
                        >
                          {formatReportColumnHeader(col)}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {msg.table.rows.slice(0, 8).map((row, ri) => (
                      <tr key={ri} className="[&:not(:last-child)]:border-b [&:not(:last-child)]:border-[var(--ai-line,var(--oh-border))]">
                        {tableColumns.map((col) => (
                          <td key={col} className="px-3 py-2 align-top text-[var(--ai-ink,var(--oh-text))]">
                            {formatAssistantReportTableCell(row[col], chineseMessage, msg.reportTimeZone)}
                          </td>
                        ))}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            {msg.role === "assistant" && !salesReportBrief && !rankingBrief && msg.table && msg.table.rows.length > 8 && tableColumns.length > 0 && (
              <p className="mt-1 text-[12px] text-[var(--ai-ink-soft,var(--oh-muted))]">
                +{msg.table.rows.length - 8} more
              </p>
            )}
            {msg.role === "assistant" && fallbackLinks.length > 0 ? (
              <ChatActionLinks links={fallbackLinks} onOpenLink={onOpenLink} />
            ) : null}
            {msg.role === "assistant" && msg.suggestedFollowUps?.length ? (
              <div className="mt-2 flex flex-wrap gap-1.5" role="group" aria-label="Suggested follow-up questions">
                {msg.suggestedFollowUps.slice(0, 4).map((followUp) => (
                  <button
                    key={followUp}
                    type="button"
                    disabled={busy}
                    onClick={() => onRetry(followUp)}
                    className="min-h-10 rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2.5 py-1 text-[12px] font-medium text-[var(--oh-muted)] transition-colors hover:border-[var(--oh-primary)] hover:bg-[var(--oh-orange-light)] hover:text-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    {followUp}
                  </button>
                ))}
              </div>
            ) : null}
            {messageProvenance.length > 0 ? (
              <p className="mt-1.5 text-[11px] leading-5 text-[var(--oh-muted)]">
                {messageProvenance.join(" · ")}
              </p>
            ) : null}
            {msg.role === "assistant" && msg.diagnostics && !compact && !isWorkspace && !msg.compoundPartIndex ? (
              <details className="mt-2 text-[12px] text-[var(--oh-muted)]"><summary className="min-h-8 cursor-pointer">Response details</summary>
              <span className={cn(
                "mt-2 block text-[11px] tabular-nums",
                msg.diagnostics.status === "ok" ? "text-[var(--oh-muted)]" : "text-rose-600",
              )}>
                {msg.diagnostics.status === "ok" ? "AI" : "AI error"} · {msg.diagnostics.intent} · {msg.diagnostics.latencyMs}ms
              </span>
              </details>
            ) : null}
          </div>
          );
        })}
        {busy && (
          <div className="ai-thinking" role="status" aria-live="polite">
            <span className="ai-thinking-dots" aria-hidden="true"><span /><span /><span /></span>
            <span>{thinkingHint ?? "Thinking…"}</span>
          </div>
        )}
      </div>
    </div>
  );
}

function QuickActions({ onAction }: { onAction: (action: string) => void }) {
  return (
    <div className="flex flex-wrap gap-2">
      {QUICK_ACTIONS.map((action) => (
        <button
          key={action}
          type="button"
          onClick={() => onAction(action)}
          className="min-h-11 cursor-pointer rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-1.5 text-[13px] font-medium text-[var(--oh-text)] transition-colors hover:border-[var(--oh-primary)] hover:bg-[var(--oh-orange-light)] hover:text-[var(--oh-primary)]"
        >
          {action}
        </button>
      ))}
    </div>
  );
}
