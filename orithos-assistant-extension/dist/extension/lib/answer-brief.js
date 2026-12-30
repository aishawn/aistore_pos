import { formatAsOf } from "./format.js";
import { translate } from "./i18n.js";

/**
 * Turns the assistant's existing structured payload and plain-language answer
 * into a display model for the side panel. It only rearranges data that
 * Orithos already returned; it never invents a metric or an order quantity.
 * Unknown shapes return null so the generic Markdown renderer can handle them.
 */

function t(lang, key, vars) {
  return translate(lang, key, vars);
}

function normalizedKey(value) {
  return String(value || "").toLowerCase().replace(/[^a-z0-9]/g, "");
}

function rowValue(row, keys) {
  if (!row || typeof row !== "object") return undefined;
  const wanted = new Set(keys.map(normalizedKey));
  for (const [key, value] of Object.entries(row)) {
    if (wanted.has(normalizedKey(key))) return value;
  }
  return undefined;
}

function textValue(value) {
  return typeof value === "string" ? value.trim() : "";
}

function numberValue(value) {
  if (typeof value === "number") return Number.isFinite(value) ? value : null;
  if (typeof value !== "string") return null;
  const cleaned = value.trim().replace(/,/g, "").replace(/^(?:AUD|A\$|AU\$|\$)\s*/i, "");
  if (!/^-?\d+(?:\.\d+)?$/.test(cleaned)) return null;
  const parsed = Number(cleaned);
  return Number.isFinite(parsed) ? parsed : null;
}

function truthy(value) {
  if (typeof value === "boolean") return value;
  if (typeof value === "number") return value !== 0;
  if (typeof value === "string") return /^(?:true|1|yes|available)$/i.test(value.trim());
  return false;
}

function falsy(value) {
  if (value === false) return true;
  if (typeof value === "number" && value === 0) return true;
  return typeof value === "string" && /^(?:false|0|no)$/i.test(value.trim());
}

function localeFor(lang) {
  return lang === "zh" ? "zh-CN" : "en-AU";
}

export function formatAud(value, lang = "en") {
  const number = numberValue(value);
  if (number === null) return "—";
  return `A$${new Intl.NumberFormat(localeFor(lang), {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(number)}`;
}

function formatInteger(value, lang = "en") {
  const number = numberValue(value);
  if (number === null) return "—";
  return new Intl.NumberFormat(localeFor(lang), { maximumFractionDigits: 0 }).format(number);
}

function countValue(value) {
  const parsed = numberValue(value);
  return parsed === null ? null : Math.round(parsed);
}

function capitalise(value) {
  const text = String(value || "").trim();
  if (!text) return "";
  return text.charAt(0).toUpperCase() + text.slice(1);
}

function hasOwn(object, key) {
  return Boolean(object) && Object.prototype.hasOwnProperty.call(object, key);
}

function dateParts(value) {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(value || "").trim());
  if (!match) return null;
  const date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3]), 12));
  if (Number.isNaN(date.getTime())) return null;
  return { raw: value, date };
}

function formatDate(value, lang) {
  const parts = dateParts(value);
  if (!parts) return String(value || "");
  return new Intl.DateTimeFormat(localeFor(lang), {
    day: "numeric",
    month: "short",
    year: "numeric",
    timeZone: "UTC",
  }).format(parts.date);
}

function formatPeriod(from, to, lang) {
  const start = dateParts(from);
  const end = dateParts(to);
  if (!start) return null;
  if (!end || start.raw.slice(0, 10) === end.raw.slice(0, 10)) return formatDate(start.raw, lang);
  return `${formatDate(start.raw, lang)} – ${formatDate(end.raw, lang)}`;
}

const TIME_ZONE_NAMES = {
  "Australia/Melbourne": ["Melbourne time", "墨尔本时间"],
  "Australia/Sydney": ["Sydney time", "悉尼时间"],
  "Australia/Brisbane": ["Brisbane time", "布里斯班时间"],
  "Australia/Adelaide": ["Adelaide time", "阿德莱德时间"],
  "Australia/Perth": ["Perth time", "珀斯时间"],
  "Australia/Darwin": ["Darwin time", "达尔文时间"],
  "Australia/Hobart": ["Hobart time", "霍巴特时间"],
  "Australia/Canberra": ["Canberra time", "堪培拉时间"],
};

function timeZoneLabel(raw, lang) {
  const value = textValue(raw);
  if (!value) return null;
  const known = TIME_ZONE_NAMES[value];
  if (known) return known[lang === "zh" ? 1 : 0];
  const city = value.split("/").at(-1)?.replaceAll("_", " ").trim() || value;
  return t(lang, "briefTimeZone", { city });
}

function sourceLabel(raw, lang, fallbackKey) {
  const value = textValue(raw);
  if (!value) return fallbackKey ? t(lang, fallbackKey) : null;
  const lower = value.toLowerCase();
  if (lower.includes("sales and inventory ledger") || value.includes("销售与库存") || value.includes("销售和库存")) {
    return t(lang, "briefSourceInventory");
  }
  if (lower.includes("completed orithos pos sales") || value.includes("已完成")) {
    return t(lang, "briefSourceCompletedSales");
  }
  if (["orithos_ledger", "orithos ledger", "orithos pos report", "orithos pos ledger", "orithos pos 报表"].includes(lower)) {
    return t(lang, "briefSourceReport");
  }
  return value.replaceAll("_", " ");
}

function extractPeriod(answer) {
  const match = /(\d{4}-\d{2}-\d{2})\s+(?:to|至|–|-)\s+(\d{4}-\d{2}-\d{2})/i.exec(answer || "");
  return match ? { from: match[1], to: match[2] } : { from: null, to: null };
}

function buildMeta({
  lang,
  sourceRaw,
  fallbackSourceKey,
  periodFrom,
  periodTo,
  periodFromAnswer,
  timeZone,
  dataAsOfRaw,
}) {
  const period = formatPeriod(periodFrom || periodFromAnswer?.from, periodTo || periodFromAnswer?.to, lang);
  const timestamp = dataAsOfRaw ? formatAsOf(dataAsOfRaw, timeZone || undefined, lang) : null;
  return {
    source: sourceLabel(sourceRaw, lang, fallbackSourceKey),
    period,
    timestamp,
    timeZone: timeZoneLabel(timeZone, lang),
  };
}

function statusInfo(raw, lang) {
  const value = textValue(raw).toLowerCase();
  if (!value) return null;
  if (["available", "ready", "complete", "completed", "ok", "success"].includes(value)) {
    return { tone: "ready", label: t(lang, "briefStatusAvailable") };
  }
  if (value === "partial") {
    return { tone: "partial", label: t(lang, "briefStatusPartial") };
  }
  if (value === "incomplete") {
    return { tone: "partial", label: t(lang, "briefStatusIncomplete") };
  }
  if (["unavailable", "failed", "error", "disabled"].includes(value)) {
    return { tone: "unavailable", label: t(lang, "briefStatusUnavailable") };
  }
  return null;
}

function extractSalesRevenue(answer, lang) {
  if (lang === "zh") {
    const match = /销售额[^。\n]{0,80}?(?:为|是|达|到|共)?\s*(?:AUD|A\$|AU\$|\$)\s*([\d,]+(?:\.\d+)?)/i.exec(answer);
    return match ? numberValue(match[1]) : null;
  }
  const match = /(?:net\s+)?sales\b[^.\n]{0,160}?\b(?:were|was|are|is|of|reached|total(?:led)?)\s*(?:AUD|A\$|AU\$|\$)?\s*([\d,]+(?:\.\d+)?)/i.exec(answer);
  return match ? numberValue(match[1]) : null;
}

function extractTransactions(answer, lang) {
  if (lang === "zh") {
    const match = /(?:共|来自|基于)?\s*([\d,]+)\s*笔(?!退款)/.exec(answer);
    return match ? countValue(match[1]) : null;
  }
  const match = /\b(?:across|from)\s+([\d,]+)\s+(?:sales\s+)?transactions/i.exec(answer);
  return match ? countValue(match[1]) : null;
}

function extractProfitNote(answer, lang) {
  const patterns = lang === "zh"
    ? [/毛利(?:暂不可用|不可用|无法计算)[，,：:]?\s*([^。\n]+)/, /(?:因为|由于)\s*([^。\n]*?(?:成本|费用)[^。\n]*?)(?:[，,。]|$)/]
    : [/gross profit (?:is |was )?unavailable(?: because|[:,]?)\s*([^.\n]+)/i, /cost data (?:is|was) (?:incomplete|missing|unavailable)/i];
  for (const pattern of patterns) {
    const match = pattern.exec(answer);
    if (match) return capitalise(match[1] || match[0]).replace(/[.。]$/, "");
  }
  return null;
}

function buildSalesBrief(response, lang) {
  const table = response.table && Array.isArray(response.table.rows) ? response.table : null;
  const cardIntents = new Set(["report_sales", "sales_report", "sales_summary"]);
  const intent = typeof response.intent === "string" ? response.intent : "";
  if (!table || table.rows.length !== 1) return null;
  const row = table.rows[0];
  if (!row || typeof row !== "object") return null;
  const columns = new Set((table.columns || []).map(normalizedKey));
  const looksLikeSales = cardIntents.has(intent)
    || ["grosssales", "grossprofit", "costavailable"].some((key) => columns.has(key));
  const hasMetricColumn = ["sales", "grosssales", "grossprofit", "transactions", "netsales"].some((key) => [...columns].some((column) => column === key || column.endsWith(key)));
  if (!looksLikeSales && !hasMetricColumn) return null;

  const answer = textValue(response.answer);
  const rawStatus = textValue(rowValue(row, ["reportDataStatus", "dataStatus"])) || textValue(response.reportDataStatus);
  const costAvailableValue = rowValue(row, ["costAvailable", "costAvailableFlag"]);
  const costAvailable = falsy(costAvailableValue) ? false : truthy(costAvailableValue) ? true : null;
  const status = statusInfo(rawStatus, lang)
    || (costAvailable === false ? { tone: "partial", label: t(lang, "briefStatusIncomplete") } : { tone: "ready", label: t(lang, "briefStatusAvailable") });

  const rawRevenue = numberValue(rowValue(row, ["sales", "netSales", "net_sales", "revenue", "turnover"]));
  const grossSales = numberValue(rowValue(row, ["grossSales", "gross_sales"]));
  const revenue = rawRevenue ?? grossSales ?? extractSalesRevenue(answer, lang);
  if (revenue === null) return null;

  const transactions = countValue(rowValue(row, ["transactions", "transactionCount", "salesCount", "sales_count"]))
    ?? extractTransactions(answer, lang);
  const averageTicket = transactions !== null && transactions > 0 ? revenue / transactions : null;
  const refundTransactions = countValue(rowValue(row, ["refundTransactions", "refund_transactions"]));
  const refunds = numberValue(rowValue(row, ["refunds", "refundAmount", "refund_amount"]));

  const metrics = [
    { label: t(lang, "briefSales"), value: formatAud(revenue, lang) },
  ];
  if (transactions !== null) {
    metrics.push({ label: t(lang, "briefTransactions"), value: formatInteger(transactions, lang) });
  }
  if (averageTicket !== null) {
    metrics.push({ label: t(lang, "briefAvgTicket"), value: formatAud(averageTicket, lang) });
  }

  const rawProfit = numberValue(rowValue(row, ["grossProfit", "gross_profit", "profit"]));
  let profit = null;
  if (rawProfit !== null && costAvailable !== false) {
    profit = {
      tone: "available",
      label: t(lang, "briefGrossProfit"),
      value: formatAud(rawProfit, lang),
      note: t(lang, "briefProfitNote"),
    };
  } else if (rawProfit === null && (costAvailable === false || /gross profit\s+(?:is\s+|was\s+)?unavailable|毛利(?:暂不可用|不可用)/i.test(answer))) {
    profit = {
      tone: "unavailable",
      label: t(lang, "briefGrossProfit"),
      value: t(lang, "briefUnavailable"),
      note: extractProfitNote(answer, lang) || t(lang, "briefCostIncompleteNote"),
    };
  } else if (costAvailable === false) {
    profit = {
      tone: "unavailable",
      label: t(lang, "briefGrossProfit"),
      value: t(lang, "briefUnavailable"),
      note: extractProfitNote(answer, lang) || t(lang, "briefCostIncompleteNote"),
    };
  }

  const notes = [];
  if (refundTransactions !== null && refundTransactions > 0) {
    notes.push(t(lang, refundTransactions === 1 ? "briefOneRefund" : "briefManyRefunds", {
      count: formatInteger(refundTransactions, lang),
    }));
  }
  if (refunds !== null && refunds > 0) {
    notes.push(t(lang, "briefRefundAmount", { amount: formatAud(refunds, lang) }));
  }
  if (grossSales !== null && rawRevenue !== null && Math.abs(grossSales - rawRevenue) > 0.005) {
    notes.push(t(lang, "briefGrossSalesNote", { amount: formatAud(grossSales, lang) }));
  }
  if (status.tone !== "ready") {
    notes.push(t(lang, "briefIncompleteSalesNote"));
  }

  const sourceRaw = textValue(rowValue(row, ["dataSource", "source"])) || textValue(response.dataSource);
  const period = extractPeriod(answer);
  return {
    kind: "sales",
    title: t(lang, "briefSalesTitle"),
    subtitle: t(lang, "briefSalesSubtitle"),
    status,
    metrics,
    profit,
    notes,
    meta: buildMeta({
      lang,
      sourceRaw,
      fallbackSourceKey: "briefSourceReport",
      periodFrom: textValue(response.reportPeriodFrom) || extractPeriod(answer).from,
      periodTo: textValue(response.reportPeriodTo) || extractPeriod(answer).to,
      periodFromAnswer: period,
      timeZone: textValue(response.reportTimeZone),
      dataAsOfRaw: textValue(rowValue(row, ["dataAsOf", "data_as_of"])) || textValue(response.dataAsOf),
    }),
  };
}

const RANKING_INTENTS = {
  report_top_product: "product_units",
  report_top_product_revenue: "product_revenue",
  report_top_category: "category_units",
};

function buildRankingBrief(response, lang) {
  const table = response.table && Array.isArray(response.table.rows) ? response.table : null;
  if (!table || !table.rows.length) return null;
  let kind = RANKING_INTENTS[response.intent];
  if (!kind) {
    const columns = new Set((table.columns || []).map(normalizedKey));
    if (columns.has("unitssold") && (columns.has("name") || columns.has("category"))) {
      kind = columns.has("category") && !columns.has("name") ? "category_units" : "product_units";
    }
  }
  if (!kind) return null;

  const items = [];
  for (const row of table.rows) {
    if (!row || typeof row !== "object") continue;
    const name = textValue(rowValue(row, ["name", "productName", "product", "category", "title"]));
    if (!name) continue;
    items.push({
      name,
      unitsSold: numberValue(rowValue(row, ["units_sold", "unitsSold", "units", "quantity", "qty"])),
      salesAmount: numberValue(rowValue(row, ["sales_amount", "salesAmount", "sales", "revenue"])),
    });
    if (items.length >= 8) break;
  }
  if (!items.length) return null;

  const titleKey = kind === "category_units"
    ? "briefRankingCategoryTitle"
    : kind === "product_revenue" ? "briefRankingRevenueTitle" : "briefRankingUnitsTitle";
  const subtitleKey = kind === "product_revenue" ? "briefRankingRevenueSubtitle" : "briefRankingUnitsSubtitle";
  const diff = kind === "product_units"
    && items[0]?.unitsSold !== null && items[1]?.unitsSold !== null
    && items[0]?.unitsSold !== undefined && items[1]?.unitsSold !== undefined
    ? Math.round(items[0].unitsSold - items[1].unitsSold)
    : null;
  const status = statusInfo(response.reportDataStatus, lang)
    || statusInfo(rowValue(table.rows[0], ["reportDataStatus", "dataStatus"]), lang)
    || { tone: "ready", label: t(lang, "briefStatusAvailable") };
  const rawSource = textValue(response.dataSource);
  return {
    kind: "ranking",
    title: t(lang, titleKey),
    subtitle: t(lang, subtitleKey),
    status,
    items,
    unitsLabel: t(lang, "briefUnits"),
    highlight: diff !== null && diff > 0 ? t(lang, "briefAheadOfSecond", { count: formatInteger(diff, lang) }) : null,
    meta: buildMeta({
      lang,
      sourceRaw: rawSource,
      fallbackSourceKey: "briefSourceCompletedSales",
      periodFrom: textValue(response.reportPeriodFrom),
      periodTo: textValue(response.reportPeriodTo),
      timeZone: textValue(response.reportTimeZone),
      dataAsOfRaw: textValue(response.dataAsOf),
    }),
  };
}

function replenishmentCard(response) {
  if (!Array.isArray(response.cards)) return null;
  return response.cards.find((card) => card && typeof card === "object" && /replenish/i.test(String(card.type || ""))) || null;
}

function cardLabel(item) {
  if (typeof item === "string") return item.trim();
  if (!item || typeof item !== "object") return "";
  return textValue(item.label) || textValue(item.name) || textValue(item.title) || "";
}

function hasReplenishmentIncompleteSignal(response) {
  const answer = textValue(response.answer);
  const card = replenishmentCard(response);
  const summary = textValue(card?.summary);
  const combined = `${answer}\n${summary}`;
  return /(?:replenishment|restock|stock)\s+(?:data|figures?)\s+(?:is|are|was|were)\s+incomplete/i.test(combined)
    || /no (?:order |replenishment )?quantities were generated/i.test(combined)
    || /补货(?:建议)?数据(?:不完整|不齐全)|库存数据不完整|未生成建议订货量|暂不生成(?:建议)?(?:订货)?数量/.test(combined);
}

function parentheticalParts(token) {
  const outside = token.replace(/（[^（）]*）|\([^()]*\)/g, "").trim();
  if (outside || !/[（(]/.test(token)) return [token];
  return Array.from(token.matchAll(/（([^（）]*)）|\(([^()]*)\)/g), (match) => (match[1] ?? match[2] ?? "").trim()).filter(Boolean);
}

function parseRestockItem(label, lang) {
  const text = label.trim();
  if (!text) return null;
  let match = /^(.+?)\s+—\s+(?:order|suggested)\s+([\d.,]+)\s*([A-Za-z]*)/i.exec(text);
  if (!match) match = /^(.+?)\s+—\s+建议(?:订购)?\s+([\d.,]+)\s*([^\s（(·；;]*)/.exec(text);
  if (!match) {
    return { name: text, qtyLabel: null, stock: null, note: null };
  }
  const name = match[1].trim();
  const quantity = numberValue(match[2]);
  const quantityLabel = quantity !== null ? formatInteger(quantity, lang) : match[2];
  const rest = text.slice(match[0].length).trim();
  const tokens = rest.split(/\s*[·；;]\s*/).flatMap(parentheticalParts).map((token) => token.trim()).filter(Boolean);
  let stock = null;
  const notes = [];
  for (const token of tokens) {
    if (/out of stock|当前缺货/i.test(token)) {
      stock = { tone: "out", label: t(lang, "briefOutOfStock") };
      continue;
    }
    const days = /(?:≈|about)\s*([\d.]+)\s*(?:d left|days? of stock on hand)/i.exec(token);
    if (days) {
      stock = { tone: "low", label: t(lang, "briefLowStockDays", { days: days[1] }) };
      continue;
    }
    if (/stock cover unavailable|库存覆盖暂不可用/i.test(token)) {
      stock = { tone: "low", label: t(lang, "briefLowStock") };
      continue;
    }
    if (/supplier lead time not recorded|arrival timing unknown|未记录.*交货周期|到货时间未知/i.test(token)) {
      const note = t(lang, "briefLeadUnknown");
      if (!notes.includes(note)) notes.push(note);
      continue;
    }
    notes.push(capitalise(token));
  }
  return {
    name,
    qtyLabel: quantityLabel === null ? null : t(lang, "briefOrderQty", { qty: quantityLabel }),
    stock,
    note: notes.join(" · ") || null,
  };
}

function parseReplenishmentMeta(summary) {
  const text = String(summary || "");
  const marker = /(?:^|[\s。.])(Source:|数据来源[：:])/i.exec(text);
  let rawSource = "";
  if (marker) {
    const markerIndex = marker.index + marker[0].lastIndexOf(marker[1]);
    rawSource = text.slice(markerIndex).replace(/^(?:Source:|数据来源[：:])\s*/i, "").split(/\r?\n/)[0].trim();
    rawSource = rawSource
      .replace(/\.\s*(?:Items with|Products with|Manual review|Tap below|Some items|Data gaps)\b[\s\S]*$/i, "")
      .replace(/。\s*(?:库存缺失|库存为负|库存资料|需要人工复核|人工复核|请更新|部分商品|数据缺口)[\s\S]*$/, "")
      .replace(/[.。]$/, "")
      .trim();
  }
  const sourceLabelPart = rawSource.split(/[;；]/)[0].trim() || null;
  const window = /(?:sales window\s+|销售窗口[：:]\s*)(\d{4}-\d{2}-\d{2})\s+(?:to|至|–|-)\s+(\d{4}-\d{2}-\d{2})/i.exec(rawSource);
  const scope = /(?:scope:\s*|商品范围[：:]\s*)([^;；]+)/i.exec(rawSource);
  const zone = /(?:store timezone\s+|门店时区[：:]?\s*)([A-Za-z_]+(?:\/[A-Za-z_]+)?)/i.exec(rawSource);
  const rawComparison = /(?:\(([^()]*latest 28 days[^()]*)\)|（([^（）]*最近\s*28\s*天[^（）]*)）)/i.exec(rawSource);
  const comparisonRaw = rawComparison ? (rawComparison[1] || rawComparison[2] || "").trim() : null;
  const comparison = comparisonRaw ? comparisonRaw.replace(/(?:[,;，；]\s*)?(?:store timezone|门店时区)[\s\S]*$/i, "").trim() || null : null;
  const salesUpdatedAt = /(?:sales data updated\s+|销售数据更新(?:时间)?[：:]\s*)([^;；。\s]+)/i.exec(rawSource)?.[1]?.trim() || null;
  const inventoryUpdatedAt = /(?:latest inventory update\s+|库存最新更新(?:时间)?[：:]\s*)([^;；。\s]+)/i.exec(rawSource)?.[1]?.trim() || null;
  const caveat = /(?:^|\.\s*)((?:Items with|Products with)[\s\S]*?)(?:\.|$)/i.exec(summary)?.[1]?.trim()
    || /(?:^|。\s*)((?:库存缺失|库存为负|库存(?:过期|陈旧))[\s\S]*?)(?:。|$)/.exec(summary)?.[1]?.trim()
    || null;
  return {
    rawSource,
    sourceLabel: sourceLabelPart,
    periodFrom: window?.[1] || null,
    periodTo: window?.[2] || null,
    scope: scope?.[1]?.trim() || null,
    timeZone: zone?.[1]?.trim() || null,
    comparison,
    salesUpdatedAt,
    inventoryUpdatedAt,
    caveat,
  };
}

function parseQuality(summary, lang) {
  const inventoryMatch = /(?:inventory is negative, stale or missing required data for\s+|inventory (?:gaps?|issues?)[^.\n]*?\bfor\s+)([\d,]+)\s+items?/i.exec(summary)
    || /库存为负数或库存资料缺失、过期\s*([\d,]+)\s*项/.exec(summary)
    || /([\d,]+)\s*个商品的库存需核对/.exec(summary)
    || /库存(?:为负|缺失|陈旧|数据不完整|不完整)[^。\n]*?([\d,]+)\s*个(?:商品|项目|SKU)/i.exec(summary);
  const supplierMatch = /supplier details are incomplete for\s+([\d,]+)\s+items?/i.exec(summary)
    || /供应商资料不完整\s*([\d,]+)\s*项/.exec(summary)
    || /([\d,]+)\s*个商品缺少供应商资料/.exec(summary)
    || /供应商(?:资料|信息|详情)?(?:不完整|缺失)[^。\n]*?([\d,]+)\s*个/i.exec(summary);
  const costMatch = /([\d,]+)\s+product\(s\) need a positive recorded purchase cost/i.exec(summary)
    || /另有\s*([\d,]+)\s*(?:项|个商品)缺少有效采购成本/.exec(summary)
    || /([\d,]+)\s*个商品需要[^。\n]*?采购成本/i.exec(summary);
  const items = [];
  const inventory = countValue(inventoryMatch?.[1]);
  const supplier = countValue(supplierMatch?.[1]);
  const cost = countValue(costMatch?.[1]);
  if (inventory !== null) items.push(t(lang, "briefInventoryGaps", { count: formatInteger(inventory, lang) }));
  if (supplier !== null) items.push(t(lang, "briefSupplierGaps", { count: formatInteger(supplier, lang) }));
  if (cost !== null) {
    items.push(t(lang, cost === 1 ? "briefCostGapOne" : "briefCostGaps", { count: formatInteger(cost, lang) }));
  }
  let excludedText = null;
  const excluded = /(?:Some items are excluded pending data review|Excluded pending [^:]*):\s*([\s\S]*?)(?=\.\s*(?:Data gaps:|Update inventory|Manual review|Tap below|$))/i.exec(summary);
  if (excluded?.[1]) excludedText = excluded[1].trim();
  else {
    const excludedZhLine = /部分商品因数据不全暂未纳入[：:]\s*([^\n]+)/.exec(summary)?.[1];
    if (excludedZhLine) {
      const gapIndex = excludedZhLine.indexOf("数据缺口：");
      excludedText = (gapIndex >= 0 ? excludedZhLine.slice(0, gapIndex) : excludedZhLine).trim().replace(/[.。]\s*$/, "");
    } else {
      const excludedZh = /(?:因数据待复核暂未计入|部分商品暂未计入)[：:]\s*([\s\S]*?)(?=。\s*(?:数据缺口|请更新|$))/.exec(summary);
      if (excludedZh?.[1]) excludedText = excludedZh[1].trim();
    }
  }
  const manualReview = /Manual review is required\.?/i.test(summary) || /需要人工复核|已转人工审核/.test(summary);
  const updatePrompt = /Update inventory and complete supplier records, then retry\.?/i.test(summary)
    || /请更新库存[^。]*?(?:重试|再试)/.test(summary);
  if (!items.length) {
    const qualityRaw = /Data gaps:\s*([\s\S]*?)(?=\.\s*(?:Update inventory|Manual review|Tap below|$))/i.exec(summary)?.[1]?.trim();
    const qualityRawZh = /数据缺口[：:]\s*([^。\n]+)/.exec(summary)?.[1]?.trim();
    if (qualityRaw) items.push(manualiseRaw(qualityRaw));
    else if (qualityRawZh) items.push(manualiseRaw(qualityRawZh));
  }
  return { items, excludedText, manualReview, updatePrompt };
}

function manualiseRaw(value) {
  const raw = String(value || "").trim();
  return raw ? capitalise(raw.replace(/\s+/g, " ")) : raw;
}

function replenishmentDetails(meta, quality, lang, extra = {}) {
  const details = [];
  if (meta.scope) details.push(t(lang, "briefScopeLine", { scope: meta.scope }));
  if (meta.comparison) details.push(t(lang, "briefDemandBasis", { value: meta.comparison }));
  if (meta.salesUpdatedAt) details.push(t(lang, "briefSalesUpdated", { when: formatAsOf(meta.salesUpdatedAt, meta.timeZone || undefined, lang) }));
  if (meta.inventoryUpdatedAt) details.push(t(lang, "briefInventoryUpdated", { when: formatAsOf(meta.inventoryUpdatedAt, meta.timeZone || undefined, lang) }));
  if (meta.caveat) details.push(t(lang, "briefExcludedCaveat", { value: meta.caveat }));
  if (quality.excludedText) details.push(`${t(lang, "briefExcludedItems")}: ${quality.excludedText}`);
  if (extra.manualReview) details.push(t(lang, "briefManualReview"));
  return details;
}

function replenishmentCta(response, card, lang) {
  const raw = card?.cta && typeof card.cta === "object" ? card.cta : null;
  const route = raw?.route || response.ui?.route || null;
  if (!route || typeof route !== "string") return null;
  const label = textValue(raw?.label) || (card && /replenish/i.test(card.type || "") ? t(lang, "briefOpenReplenishment") : t(lang, "briefOpenInOrithos"));
  return { route, label };
}

function replenishmentMeta(response, parsed, lang) {
  return buildMeta({
    lang,
    sourceRaw: parsed.sourceLabel || textValue(response.dataSource),
    fallbackSourceKey: "briefSourceInventory",
    periodFrom: textValue(response.reportPeriodFrom) || parsed.periodFrom,
    periodTo: textValue(response.reportPeriodTo) || parsed.periodTo,
    timeZone: textValue(response.reportTimeZone) || parsed.timeZone,
    dataAsOfRaw: textValue(response.dataAsOf),
  });
}

function buildReplenishmentIssue(response, lang) {
  const answer = textValue(response.answer) || textValue(replenishmentCard(response)?.summary);
  if (!answer) return null;
  const parsed = parseReplenishmentMeta(answer);
  const quality = parseQuality(answer, lang);
  const beforeSource = /^([\s\S]*?)(?=\bSource:|数据来源[：:]|$)/i.exec(answer)?.[1]?.trim() || answer;
  const firstColon = beforeSource.indexOf(":");
  const issueListRaw = firstColon >= 0 ? beforeSource.slice(firstColon + 1).trim() : "";
  const flagged = [];
  if (issueListRaw) {
    const segments = issueListRaw.split(/,\s*(?=[^,]+?:\s*(?:negative stock|out of stock|negative inventory|missing|stale))/i);
    for (const segment of segments) {
      const match = /^(.+?):\s*(.+)$/s.exec(segment.trim());
      if (!match) continue;
      const name = match[1].trim();
      const clauses = match[2].split(/[;；]\s*/).map((clause) => clause.trim()).filter(Boolean);
      let reason = null;
      let note = null;
      for (const clause of clauses) {
        if (/negative stock|negative inventory|负库存/i.test(clause)) reason = reason || t(lang, "briefNegativeStock");
        else if (/stock reconciliation needed|核对库存|库存对账/i.test(clause)) note = note || t(lang, "briefStockReconcile");
        else if (/out of stock|缺货/i.test(clause)) reason = reason || t(lang, "briefOutOfStock");
        else if (!reason) reason = capitalise(clause);
        else note = note ? `${note} · ${clause}` : capitalise(clause);
      }
      if (name && (reason || note)) flagged.push({ name, reason: reason || t(lang, "briefNeedsReview"), note });
    }
  }
  const card = replenishmentCard(response);
  const cta = replenishmentCta(response, card, lang);
  const qualityNotes = [];
  if (quality.manualReview) qualityNotes.push(t(lang, "briefManualReview"));
  return {
    kind: "replenishment_issue",
    title: t(lang, "briefReplenishIncompleteTitle"),
    subtitle: t(lang, "briefNoQuantities"),
    status: { tone: "partial", label: t(lang, "briefStatusIncomplete") },
    flagged,
    flaggedTitle: t(lang, "briefAffectedProducts"),
    quality: quality.items.length ? { title: t(lang, "briefDataGaps"), items: quality.items, notes: qualityNotes } : null,
    nextStep: quality.updatePrompt ? t(lang, "briefUpdateRetry") : quality.manualReview ? t(lang, "briefManualReview") : null,
    nextStepLabel: t(lang, "briefNextStep"),
    detailsTitle: t(lang, "briefDetailsTitle"),
    details: replenishmentDetails(parsed, quality, lang),
    originalLabel: t(lang, "briefOriginalAnswer"),
    rawAnswer: answer,
    meta: replenishmentMeta(response, parsed, lang),
    cta,
  };
}

function buildReplenishmentBrief(response, lang) {
  const card = replenishmentCard(response);
  const answer = textValue(response.answer);
  const summary = textValue(card?.summary) || answer;
  if (!summary) return null;
  const patterns = [
    { re: /Top restock suggestions\s*[（(]\s*(\d+)d cover\s*[）)]\s*[：:]\s*([\d,]+)\s+items?\s+need order/i, count: 2, days: 1 },
    { re: /Store-wide scan[^:\n]*:\s*([\d,]+)\s+SKUs?\s+have suggested order\s*[（(]\s*(\d+)d cover\s*[）)]/i, count: 1, days: 2 },
    { re: /建议补货[（(]\s*覆盖\s*(\d+)\s*天\s*[）)]\s*[：:]\s*([\d,]+)\s*个商品需要补货/, count: 2, days: 1 },
    { re: /全店扫描[^：:\n]*[：:]\s*([\d,]+)\s*个\s*SKU\s*有建议量[（(]\s*覆盖\s*(\d+)\s*天\s*[）)]/i, count: 1, days: 2 },
  ];
  let headline = null;
  for (const pattern of patterns) {
    const match = pattern.re.exec(summary);
    if (!match) continue;
    const count = countValue(match[pattern.count]);
    const days = countValue(match[pattern.days]);
    if (count !== null && count > 0 && days !== null && days > 0) {
      headline = { count, days };
      break;
    }
  }
  if (!headline) return null;
  const labels = Array.isArray(card?.items) ? card.items.map(cardLabel).filter(Boolean) : [];
  let itemLabels = labels;
  if (!itemLabels.length) {
    itemLabels = Array.from(answer.matchAll(/^\s*[•*-]\s+(.+)$/gm), (match) => match[1].trim()).filter(Boolean);
  }
  const items = itemLabels.map((label) => parseRestockItem(label, lang)).filter(Boolean);
  const parsed = parseReplenishmentMeta(summary);
  const quality = parseQuality(summary, lang);
  const notices = [];
  if (/已按你的要求排除负库存|Negative-stock products are excluded as requested/i.test(summary)) {
    notices.push(t(lang, "briefExclusionAck"));
  }
  if (/按近期销售速度与\s*\d+\s*天覆盖目标估算|Based on the recent sales pace and a\s*\d+-day cover target/i.test(summary)) {
    notices.push(t(lang, "briefShortageNote", { days: headline.days }));
  }
  const status = statusInfo(card?.status, lang) || statusInfo(response.reportDataStatus, lang) || { tone: "ready", label: t(lang, "briefStatusAvailable") };
  const details = replenishmentDetails(parsed, quality, lang, { manualReview: false });
  return {
    kind: "replenishment",
    title: t(lang, "briefRestockTitle"),
    subtitle: t(lang, "briefRestockSubtitle"),
    status,
    headline: {
      value: formatInteger(headline.count, lang),
      label: t(lang, "briefItemsNeedOrder"),
      badge: t(lang, "briefCoverageDays", { days: headline.days }),
    },
    items,
    notices,
    quality: quality.items.length ? { title: t(lang, "briefDataGaps"), items: quality.items, notes: [] } : null,
    detailsTitle: t(lang, "briefDetailsTitle"),
    details,
    originalLabel: t(lang, "briefOriginalAnswer"),
    rawAnswer: answer || summary,
    meta: replenishmentMeta(response, parsed, lang),
    cta: replenishmentCta(response, card, lang),
  };
}

function findCard(response, predicate) {
  if (!Array.isArray(response?.cards)) return null;
  return response.cards.find((card) => card && typeof card === "object" && predicate(String(card.type || "").toLowerCase())) || null;
}

function cardItemLabels(card) {
  if (!Array.isArray(card?.items)) return [];
  return card.items.map(cardLabel).filter(Boolean);
}

function briefMetaFor(response, lang, fallbackSourceKey = "briefSourceReport") {
  return buildMeta({
    lang,
    sourceRaw: textValue(response.dataSource),
    fallbackSourceKey,
    periodFrom: textValue(response.reportPeriodFrom),
    periodTo: textValue(response.reportPeriodTo),
    timeZone: textValue(response.reportTimeZone),
    dataAsOfRaw: textValue(response.dataAsOf),
  });
}

function briefCardCta(response, card, lang) {
  const raw = card?.cta && typeof card.cta === "object" ? card.cta : null;
  const route = raw?.route || response.ui?.route || null;
  if (!route || typeof route !== "string") return null;
  return { route, label: textValue(raw?.label) || t(lang, "briefOpenInOrithos") };
}

function buildPricingBrief(response, lang) {
  const card = findCard(response, (type) => type === "pricing");
  if (!card) return null;
  const chinese = lang === "zh";
  const summary = textValue(card.summary).replace(/\r\n/g, "\n");
  const title = textValue(card.title) || (chinese ? "价格复核建议" : "Price review suggestions");
  const targetMarginPct = chinese
    ? countValue(/目标净毛利约\s*(\d+)%/.exec(summary)?.[1])
    : countValue(/target\s*≈\s*(\d+)%\s*net margin/i.exec(summary)?.[1]);
  const items = [];
  for (const label of cardItemLabels(card)) {
    const separator = label.indexOf(" — ");
    const name = (separator >= 0 ? label.slice(0, separator) : label).trim();
    const remainder = separator >= 0 ? label.slice(separator + 3).trim() : "";
    if (!name) continue;
    const change = /(?:A?\$)?\s*([\d,]+(?:\.\d+)?)\s*→\s*(?:建议\s*|suggest\s*)?(?:A?\$)?\s*([\d,]+(?:\.\d+)?)/i.exec(remainder);
    if (change) {
      const currentPrice = numberValue(change[1]);
      const suggestedPrice = numberValue(change[2]);
      const deltaPct = currentPrice && currentPrice > 0 && suggestedPrice !== null
        ? Math.round(((suggestedPrice - currentPrice) / currentPrice) * 100)
        : null;
      items.push({ name, currentPrice, suggestedPrice, status: null, deltaPct });
      continue;
    }
    const withStatus = /^(?:A?\$)?\s*([\d,]+(?:\.\d+)?)\s*(?:[（(]([^）)]+)[）)])?$/.exec(remainder);
    if (withStatus) {
      items.push({
        name,
        currentPrice: numberValue(withStatus[1]),
        suggestedPrice: null,
        status: withStatus[2]?.trim() || null,
        deltaPct: null,
      });
      continue;
    }
    items.push({ name, currentPrice: null, suggestedPrice: null, status: remainder || null, deltaPct: null });
  }
  if (!items.length) return null;
  return {
    kind: "pricing",
    chinese,
    title,
    subtitle: t(lang, "briefPricingSubtitle"),
    targetMarginPct,
    items,
    guardrail: chinese
      ? "按本店成本、税率与目标净毛利计算，不含竞品或市场价；任何改价都需员工在页面确认。"
      : "Based on store cost, tax and target net margin — not market prices. Staff confirm any price change on the page.",
    rawAnswer: textValue(response.answer),
    meta: briefMetaFor(response, lang),
    cta: briefCardCta(response, card, lang),
  };
}

function wineTypeLabel(value, chinese) {
  const normalized = textValue(value).toLowerCase();
  if (!normalized) return "";
  const labels = {
    red: ["红葡萄酒", "Red wine"],
    white: ["白葡萄酒", "White wine"],
    sparkling: ["起泡酒", "Sparkling"],
    champagne: ["香槟", "Champagne"],
    rose: ["桃红葡萄酒", "Rosé"],
    fortified: ["加强酒", "Fortified"],
  };
  return labels[normalized]?.[chinese ? 0 : 1] || textValue(value);
}

function groceryCategoryLabel(value, chinese) {
  const normalized = textValue(value).toLowerCase();
  if (!normalized) return "";
  if (!chinese) return normalized.replaceAll("_", " ");
  const labels = { beer: "啤酒", spirits: "烈酒", soft_drinks: "软饮", snacks: "零食" };
  return labels[normalized] || textValue(value).replaceAll("_", " ");
}

function parseRecommendationLabel(label, chinese) {
  const parts = label.split(/\s+—\s+/).map((part) => part.trim()).filter(Boolean);
  if (!parts.length) return null;
  let badge = parts[0];
  let name;
  let rest;
  if (parts.length >= 2) {
    name = parts[1];
    rest = parts.slice(2).join(" — ");
  } else {
    badge = chinese ? "推荐" : "Pick";
    name = parts[0];
    rest = "";
  }
  const priceMatch = /A?\$\s*([\d,]+(?:\.\d+)?)/.exec(rest);
  return {
    name,
    badge,
    price: priceMatch ? numberValue(priceMatch[1]) : null,
    stock: /缺货|out of stock/i.test(rest) ? "out" : null,
    stockQuantity: null,
    matchPct: null,
    tags: [],
    note: null,
    saleQuantity: null,
  };
}

function recommendationDate(value, chinese) {
  const raw = String(value || "");
  if (!raw) return "";
  if (chinese) return raw.replaceAll("-", ".");
  const parts = dateParts(raw);
  if (!parts) return raw;
  return new Intl.DateTimeFormat("en-AU", {
    timeZone: "UTC",
    day: "numeric",
    month: "short",
    year: "numeric",
  }).format(parts.date);
}

function buildRecommendationBrief(response, lang) {
  const card = findCard(response, (type) => type === "sommelier" || type === "recommend");
  if (!card) return null;
  const chinese = lang === "zh";
  const type = String(card.type || "").toLowerCase();
  const kind = type === "sommelier" ? "wine" : "grocery";
  const summary = textValue(card.summary);
  const title = textValue(card.title) || (chinese ? (kind === "wine" ? "品鉴推荐" : "商品推荐") : (kind === "wine" ? "Wine recommendations" : "Product recommendations"));
  const items = [];
  for (const raw of Array.isArray(card.items) ? card.items : []) {
    const source = raw && typeof raw === "object" ? raw : {};
    const label = typeof raw === "string" ? textValue(raw) : textValue(source.label);
    const parsedLabel = label ? parseRecommendationLabel(label, chinese) : null;
    const name = textValue(source.name) || parsedLabel?.name;
    if (!name) continue;
    const badge = textValue(source.badge) || parsedLabel?.badge || (chinese ? "推荐" : "Pick");
    const price = numberValue(source.price) ?? parsedLabel?.price ?? null;
    const stockQuantity = countValue(source.stockQuantity);
    const stock = stockQuantity === null
      ? (parsedLabel?.stock ?? null)
      : stockQuantity > 0 ? "in" : "out";
    const tags = (kind === "wine"
      ? [wineTypeLabel(source.wineType, chinese), textValue(source.varietal)]
      : [groceryCategoryLabel(source.category, chinese)]).filter(Boolean);
    const promotionName = textValue(source.promotionName);
    const endsRaw = textValue(source.promotionEndsAt);
    const promotionEndsAt = endsRaw ? endsRaw.slice(0, 10) : null;
    const promotion = promotionName
      ? promotionEndsAt
        ? (chinese ? `${promotionName}，截止 ${recommendationDate(promotionEndsAt, true)}` : `${promotionName}, ends ${recommendationDate(promotionEndsAt, false)}`)
        : promotionName
      : null;
    const note = promotion || textValue(source.reason) || null;
    items.push({
      name,
      badge,
      price,
      stock,
      stockQuantity,
      matchPct: countValue(source.matchPct),
      tags,
      note: note && note.length <= 140 ? note : null,
      saleQuantity: countValue(source.saleQuantity),
    });
  }
  if (!items.length) return null;
  return {
    kind,
    chinese,
    title,
    subtitle: summary || null,
    items,
    rawAnswer: textValue(response.answer),
    meta: null,
    cta: briefCardCta(response, card, lang),
  };
}

function buildProductCountBrief(response, lang) {
  const card = findCard(response, (type) => type === "product_count");
  if (!card) return null;
  const chinese = lang === "zh";
  const summary = textValue(card.summary) || textValue(response.answer);
  if (!summary) return null;
  const rawCount = chinese
    ? /共有\s*([\d,]+)\s*个/.exec(summary)?.[1] ?? /([\d,]+)\s*个(?:可售)?商品/.exec(summary)?.[1]
    : /([\d,]+)\s+(?:sellable\s+)?(?:products?|items?)/i.exec(summary)?.[1];
  const count = countValue(rawCount);
  if (count === null) return null;
  return {
    kind: "product_count",
    chinese,
    title: textValue(card.title) || (chinese ? "商品目录" : "Product catalogue"),
    subtitle: t(lang, "briefProductCountSubtitle"),
    count,
    label: t(lang, "briefProductCountLabel"),
    unit: t(lang, "briefProductCountUnit"),
    note: t(lang, "briefProductCountNote"),
    rawAnswer: textValue(response.answer),
    meta: briefMetaFor(response, lang),
    cta: briefCardCta(response, card, lang),
  };
}

function collectBriefs(response, language) {
  if (!response || typeof response !== "object") return [];
  if (!(hasOwn(response, "answer") || hasOwn(response, "text") || response.table || response.cards)) return [];
  if (hasReplenishmentIncompleteSignal(response)) {
    const issue = buildReplenishmentIssue(response, language);
    if (issue) return [issue];
  }
  const sales = buildSalesBrief(response, language);
  if (sales) return [sales];
  const ranking = buildRankingBrief(response, language);
  if (ranking) return [ranking];
  const briefs = [];
  const replenishment = buildReplenishmentBrief(response, language);
  if (replenishment) briefs.push(replenishment);
  const pricing = buildPricingBrief(response, language);
  if (pricing) briefs.push(pricing);
  const recommendation = buildRecommendationBrief(response, language);
  if (recommendation) briefs.push(recommendation);
  const productCount = buildProductCountBrief(response, language);
  if (productCount) briefs.push(productCount);
  return briefs;
}

export function buildAnswerBriefs(response, lang = "en") {
  const language = lang === "zh" ? "zh" : "en";
  return collectBriefs(response, language);
}

export function buildAnswerBrief(response, lang = "en") {
  const language = lang === "zh" ? "zh" : "en";
  return collectBriefs(response, language)[0] || null;
}

const BRIEF_COVERED_CARD_TYPES = {
  replenishment: "replenishment",
  replenishment_issue: "replenishment",
  pricing: "pricing",
  wine: "sommelier",
  grocery: "recommend",
  product_count: "product_count",
};

// Cards already drawn by a structured brief, so the renderer can show the
// remaining generic cards without duplicating the brief-worthy ones. Only the
// first card of each type is treated as consumed (matching the builders).
export function uncoveredAnswerCards(cards, briefs) {
  if (!Array.isArray(cards) || !cards.length) return [];
  const covered = new Set();
  for (const brief of Array.isArray(briefs) ? briefs : []) {
    const type = BRIEF_COVERED_CARD_TYPES[brief?.kind];
    if (type) covered.add(type);
  }
  const consumed = new Set();
  return cards.filter((card) => {
    const type = String(card?.type || "").toLowerCase();
    if (!covered.has(type) || consumed.has(type)) return true;
    consumed.add(type);
    return false;
  });
}
