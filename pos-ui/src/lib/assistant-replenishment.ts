/**
 * Turns the assistant's existing replenishment copy into a small, typed view model.
 *
 * The backend still returns the same text and cards, so saved conversations keep working.
 * Unknown formats deliberately fall back to the generic assistant card.
 */

export interface ReplenishmentQualityCounts {
  inventory: number;
  supplier: number;
  cost: number;
}

export interface ReplenishmentExcludedItem {
  name: string;
  reason: string;
}

export interface ReplenishmentQuality {
  counts: ReplenishmentQualityCounts;
  total: number;
  title: string;
  note: string;
  action: string | null;
  excluded: ReplenishmentExcludedItem[];
}

export interface ReplenishmentItemView {
  name: string;
  quantity: string;
  unit: string;
  pack: string | null;
  stock: {
    kind: "out" | "low" | "unknown";
    label: string;
  } | null;
  leadTimeLabel: string | null;
  leadTimeDetail: string | null;
  arrivalDate: string | null;
  notes: string[];
}

export interface ReplenishmentTimestamp {
  kind: "sales" | "inventory" | "data";
  value: string;
}

export interface ReplenishmentProvenance {
  sourceLabel: string | null;
  sourceNote: string | null;
  sourceParsedFully: boolean;
  scope: string | null;
  comparison: string | null;
  caveat: string | null;
  timeZone: string | null;
  periodFrom: string | null;
  periodTo: string | null;
  salesUpdatedAt: string | null;
  inventoryUpdatedAt: string | null;
  timestamps: ReplenishmentTimestamp[];
  storeLabel: string | null;
}

export interface ReplenishmentBriefView {
  chinese: boolean;
  title: string;
  count: number;
  coverageDays: number;
  items: ReplenishmentItemView[];
  quality: ReplenishmentQuality | null;
  provenance: ReplenishmentProvenance;
}

export interface ReplenishmentBriefInput {
  chinese: boolean;
  title: string;
  summary?: string | null;
  itemLabels?: string[];
  dataSourceLabel?: string | null;
  storeLabel?: string | null;
  dataAsOf?: string | null;
  reportPeriodFrom?: string | null;
  reportPeriodTo?: string | null;
  reportTimeZone?: string | null;
  reportDataStatus?: string | null;
  cardStatus?: string | null;
  inventoryGapCount?: number | null;
  supplierGapCount?: number | null;
}

function countValue(value: string | undefined): number | null {
  if (!value) return null;
  const parsed = Number(value.replaceAll(",", ""));
  return Number.isFinite(parsed) ? parsed : null;
}

function firstCount(text: string, patterns: RegExp[]): number | null {
  for (const pattern of patterns) {
    const count = countValue(pattern.exec(text)?.[1]);
    if (count !== null) return count;
  }
  return null;
}

function validDate(value: string | null | undefined): string | null {
  const trimmed = value?.trim();
  if (!trimmed || !/^\d{4}-\d{2}-\d{2}$/.test(trimmed)) return null;
  return Number.isNaN(Date.parse(`${trimmed}T00:00:00Z`)) ? null : trimmed;
}

function parseHeadline(summary: string): { count: number; coverageDays: number } | null {
  const patterns: RegExp[] = [
    /建议补货[（(]\s*覆盖\s*(\d+)\s*天\s*[）)]\s*[：:]\s*([\d,]+)\s*个商品需要补货/,
    /全店扫描[^：:\n]*[：:]\s*([\d,]+)\s*个\s*SKU\s*有建议量[（(]\s*覆盖\s*(\d+)\s*天\s*[）)]/i,
    /Top restock suggestions\s*[（(]\s*(\d+)d cover\s*[）)]\s*[：:]\s*([\d,]+)\s+items?\s+need order/i,
    /Store-wide scan[^:\n]*:\s*([\d,]+)\s+SKUs?\s+have suggested order\s*[（(]\s*(\d+)d cover\s*[）)]/i,
  ];
  for (const [index, pattern] of patterns.entries()) {
    const match = pattern.exec(summary);
    if (!match) continue;
    const previewCountFirst = index === 1 || index === 3;
    const count = countValue(previewCountFirst ? match[1] : match[2]);
    const coverageDays = countValue(previewCountFirst ? match[2] : match[1]);
    if (count !== null && coverageDays !== null && count > 0 && coverageDays > 0) {
      return { count, coverageDays };
    }
  }
  return null;
}

function parentheticalParts(token: string): string[] {
  const outside = token.replace(/（[^（）]*）|\([^()]*\)/g, "").trim();
  if (outside || !/[（(]/.test(token)) return [token];
  return Array.from(token.matchAll(/（([^（）]*)）|\(([^()]*)\)/g), (match) => (match[1] ?? match[2] ?? "").trim())
    .filter(Boolean);
}

function parseItemLabel(label: string, chinese: boolean): ReplenishmentItemView | null {
  const text = label.trim();
  if (!text) return null;

  let match: RegExpExecArray | null;
  let unit: string;
  if (chinese) {
    match = /^(.+?)\s+—\s+建议(?:订购)?\s+([\d.,]+)\s*([^\s（(·；;]*)/.exec(text);
    unit = match?.[3] || "件";
  } else {
    match = /^(.+?)\s+—\s+(?:order|suggested)\s+([\d.,]+)\s*([A-Za-z]*)/i.exec(text);
    unit = match?.[3]?.toLowerCase() === "unit" ? "unit" : match?.[3] || "units";
  }
  if (!match) return null;

  const name = match[1].trim();
  const quantity = match[2].replaceAll(",", "");
  const rest = text.slice(match[0].length).trim();
  const tokens = rest
    .split(/\s*[·；;]\s*/)
    .flatMap(parentheticalParts)
    .map((token) => token.trim())
    .filter(Boolean);

  let pack: string | null = null;
  let stock: ReplenishmentItemView["stock"] = null;
  let leadTimeLabel: string | null = null;
  let leadTimeDetail: string | null = null;
  let arrivalDate: string | null = null;
  const notes: string[] = [];

  for (const token of tokens) {
    const inventory = chinese
      ? token.match(/当前缺货|约剩\s*([\d.]+)\s*天|现货约可售\s*([\d.]+)\s*天|销售速度不足[^·；;]*|库存覆盖[^·；;]*/)
      : token.match(/out of stock|(?:≈|about)\s*([\d.]+)\s*(?:d left|days of stock on hand)|stock cover unavailable[^·;]*/i);
    if (inventory) {
      const out = /当前缺货|out of stock/i.test(inventory[0]);
      const days = inventory[1] ?? inventory[2];
      if (out) {
        stock = { kind: "out", label: chinese ? "当前缺货" : "Out of stock" };
      } else if (days) {
        stock = {
          kind: "low",
          label: chinese ? `约可售 ${days} 天` : `About ${days} days of cover`,
        };
      } else {
        stock = { kind: "unknown", label: chinese ? "库存天数暂不可估" : "Stock cover unavailable" };
      }
      continue;
    }

    const leadTime = chinese
      ? token.match(/(?:供应商交期未记录|到货(?:时间|日)未知)|供应商记录交期约\s*([\d.]+)\s*天/)
      : token.match(/supplier lead time not recorded[^·;]*|arrival (?:timing|date) unknown|supplier-recorded lead time:\s*about\s*([\d.]+)\s*days?/i);
    if (leadTime) {
      const days = leadTime[1];
      if (days) {
        leadTimeLabel = chinese ? `交期约 ${days} 天` : `Lead time ~${days} days`;
        leadTimeDetail = chinese ? "非确认到货日期" : "not a confirmed arrival date";
      } else {
        leadTimeLabel = chinese ? "交期未记录，到货时间未知" : "Lead time not recorded; arrival unknown";
        const unavailableCause = token.match(/数据时间或门店时区不可用|data timestamp or store timezone unavailable/i);
        leadTimeDetail = unavailableCause
          ? (chinese ? "数据时间或门店时区不可用" : "data timestamp or store timezone unavailable")
          : null;
      }
      continue;
    }

    const arrival = chinese
      ? token.match(/(?:预计到货日期|预计到货)\s*(\d{4}-\d{2}-\d{2})/)
      : token.match(/estimated arrival date\s*(\d{4}-\d{2}-\d{2})/i);
    if (arrival) {
      arrivalDate = validDate(arrival[1]);
      continue;
    }

    if (chinese ? /(?:箱规|每箱|箱 ×|\d+\s*箱)/.test(token) : /(?:\bcases?\b|case size|units\/case)/i.test(token)) {
      pack = token;
      continue;
    }

    notes.push(token);
  }

  return {
    name,
    quantity,
    unit,
    pack,
    stock,
    leadTimeLabel,
    leadTimeDetail,
    arrivalDate,
    notes,
  };
}

function localizeGapReason(reason: string, chinese: boolean): string {
  const text = reason.trim().replace(/\.$/, "");
  if (/^supplier unavailable$/i.test(text)) return chinese ? "供应商资料不可用" : "Supplier unavailable";
  if (/^inventory data stale$/i.test(text)) return chinese ? "库存数据过期" : "Inventory data stale";
  if (/^inventory data missing$/i.test(text)) return chinese ? "库存数据缺失" : "Inventory data missing";
  if (/^negative stock\b/i.test(text)) return chinese ? "库存为负，需要核对" : "Negative stock — reconcile";
  if (/^positive recorded purchase cost unavailable$/i.test(text)) return chinese ? "缺少有效采购成本" : "Purchase cost unavailable";
  return text;
}

function parseExcluded(summary: string, chinese: boolean): ReplenishmentExcludedItem[] {
  const excluded: ReplenishmentExcludedItem[] = [];
  const excludedLine = (chinese
    ? /部分商品因数据不全暂未纳入[：:]\s*([^\n]+)/.exec(summary)?.[1]
    : /Some items are excluded pending data review:\s*([^\n]+)/i.exec(summary)?.[1]) ?? null;
  if (excludedLine) {
    const gapMarker = chinese ? excludedLine.indexOf("数据缺口：") : excludedLine.search(/Data gaps:/i);
    const left = (gapMarker >= 0 ? excludedLine.slice(0, gapMarker) : excludedLine).trim().replace(/[.。]\s*$/, "");
    const knownReason = "(?:supplier unavailable|inventory data (?:stale|missing|unavailable)|negative stock(?:; stock reconciliation needed)?|positive recorded purchase cost unavailable)";
    const parts = left.split(new RegExp(`,\\s*(?=[^,]+:\\s*${knownReason})`, "i"));
    for (const part of parts) {
      const colon = part.lastIndexOf(":");
      if (colon < 1) continue;
      const name = part.slice(0, colon).trim();
      const reason = part.slice(colon + 1).trim();
      if (name) excluded.push({ name, reason: localizeGapReason(reason, chinese) });
    }
  }
  const negative = (chinese
    ? /负库存优先复核[：:]\s*([^\n]+)/.exec(summary)?.[1]
    : /Negative stock to review:\s*([^\n]+)/i.exec(summary)?.[1]) ?? null;
  if (negative) {
    for (const name of negative.split(chinese ? /[、,]\s*/ : /,\s*/)) {
      const trimmed = name.trim().replace(/[.。]\s*$/, "");
      if (trimmed && !excluded.some((item) => item.name === trimmed)) {
        excluded.push({ name: trimmed, reason: chinese ? "库存为负，优先核对" : "Negative stock — review first" });
      }
    }
  }
  return excluded;
}

function buildQuality(
  summary: string,
  input: ReplenishmentBriefInput,
  chinese: boolean,
): ReplenishmentQuality | null {
  const inventory = firstCount(summary, chinese
    ? [/库存为负数或库存资料缺失、过期\s*([\d,]+)\s*项/, /([\d,]+)\s*个商品的库存需核对/]
    : [/inventory is negative, stale or missing required data for\s+([\d,]+)\s+items?/i, /([\d,]+)\s+products?\s+need inventory review/i],
  ) ?? (Number.isFinite(input.inventoryGapCount) ? Number(input.inventoryGapCount) : 0);
  const supplier = firstCount(summary, chinese
    ? [/供应商资料不完整\s*([\d,]+)\s*项/, /([\d,]+)\s*个商品缺少供应商资料/]
    : [/supplier details are incomplete for\s+([\d,]+)\s+items?/i, /([\d,]+)\s+lack supplier details/i],
  ) ?? (Number.isFinite(input.supplierGapCount) ? Number(input.supplierGapCount) : 0);
  const cost = firstCount(summary, chinese
    ? [/另有\s*([\d,]+)\s*(?:项|个商品)缺少有效采购成本/]
    : [/positive recorded purchase cost unavailable/i, /([\d,]+)\s+product\(s\) need a positive recorded purchase cost/i, /([\d,]+)\s+products?\s+lack(?:s)? a recorded purchase cost/i],
  ) ?? 0;
  const total = inventory + supplier + cost;
  const partial = ["partial", "incomplete"].includes((input.reportDataStatus ?? "").toLowerCase())
    || input.cardStatus?.toLowerCase() === "partial";
  if (total === 0 && !partial) return null;

  const excluded = parseExcluded(summary, chinese);
  if (total === 0) {
    const reviewNote = /报表数据不完整，请人工复核[。.]?|Report data is incomplete; review manually\.?/i.exec(summary)?.[0];
    return {
      counts: { inventory, supplier, cost },
      total,
      title: chinese ? "补货数据不完整" : "Replenishment data is incomplete",
      note: reviewNote ?? (chinese ? "部分报表数据不完整，请人工复核。" : "Some report data is incomplete; review it manually."),
      action: null,
      excluded,
    };
  }

  let action: string;
  if (chinese) {
    const fixes: string[] = [];
    if (inventory > 0) fixes.push("更新库存记录");
    if (supplier > 0) fixes.push("补齐供应商资料");
    const guidance = fixes.length ? `请${fixes.join("并")}后重试。` : "";
    action = `${guidance}${cost > 0 ? `${guidance ? "另" : ""}有 ${cost} 项缺少有效采购成本，请补齐成本记录。` : ""}`;
  } else {
    const fixes: string[] = [];
    if (inventory > 0) fixes.push("update inventory records");
    if (supplier > 0) fixes.push("complete supplier details");
    const guidance = fixes.length
      ? `${fixes.map((fix, index) => index === 0 ? fix[0].toUpperCase() + fix.slice(1) : fix).join(" and ")}, then retry.`
      : "";
    action = `${guidance}${cost > 0 ? `${guidance ? " Also add a recorded purchase cost for" : "Add a recorded purchase cost for"} ${cost} ${cost === 1 ? "item" : "items"}.` : ""}`;
  }

  return {
    counts: { inventory, supplier, cost },
    total,
    title: chinese ? "部分商品暂未纳入建议" : "Some products are excluded",
    note: chinese
      ? `共 ${total} 项资料待补齐，相关商品暂未计算订购数量。`
      : `${total} data ${total === 1 ? "gap needs" : "gaps need"} attention before order quantities can be calculated.`,
    action: action || null,
    excluded,
  };
}

function parseProvenance(input: ReplenishmentBriefInput, chinese: boolean): ReplenishmentProvenance {
  const raw = (input.summary ?? "")
    .split(/\r?\n/)
    .map((line) => line.trim())
    .find((line) => /^数据来源[：:]|^Source:/i.test(line)) ?? null;

  let sourceLabel = input.dataSourceLabel ?? null;
  let scope: string | null = null;
  let comparison: string | null = null;
  let caveat: string | null = null;
  let timeZone = input.reportTimeZone ?? null;
  let periodFrom = validDate(input.reportPeriodFrom);
  let periodTo = validDate(input.reportPeriodTo);
  let salesUpdatedAt: string | null = null;
  let inventoryUpdatedAt: string | null = null;

  if (raw) {
    sourceLabel = (chinese
      ? /^数据来源[：:]\s*(.*?)(?:；|$)/.exec(raw)?.[1]
      : /^Source:\s*(.*?)(?:;|$)/i.exec(raw)?.[1])?.trim() || sourceLabel;
    scope = (chinese
      ? /商品范围[：:]\s*([^；]+)/.exec(raw)?.[1] ?? /酒类范围([^；]+)/.exec(raw)?.[1]
      : /scope:\s*([^;]+)/i.exec(raw)?.[1] ?? /alcohol scope([^;]+)/i.exec(raw)?.[1])?.trim() || null;
    const window = chinese
      ? /销售窗口[：:]\s*(\d{4}-\d{2}-\d{2})\s*至\s*(\d{4}-\d{2}-\d{2})/.exec(raw)
      : /sales window\s+(\d{4}-\d{2}-\d{2})\s+to\s+(\d{4}-\d{2}-\d{2})/i.exec(raw);
    if (window) {
      periodFrom = validDate(window[1]) ?? periodFrom;
      periodTo = validDate(window[2]) ?? periodTo;
    }
    const rawComparison = (chinese
      ? /（([^（）]*最近\s*28\s*天[^（）]*)）/.exec(raw)?.[1]
      : /\(([^()]*latest 28 days[^()]*)\)/i.exec(raw)?.[1]) ?? null;
    if (rawComparison) {
      const parsedZone = chinese
        ? /[，,；;]\s*门店时区\s*([^，,；;）)]+)/.exec(rawComparison)?.[1]
        : /[;,]\s*store timezone\s*([^,;) ]+)/i.exec(rawComparison)?.[1];
      if (parsedZone) timeZone = parsedZone.trim();
      comparison = rawComparison.replace(/[，,；;]\s*(?:门店时区|store timezone)[\s\S]*$/i, "").trim() || null;
    }
    salesUpdatedAt = (chinese
      ? /销售数据更新时间[：:]\s*([^；。\n]+)/.exec(raw)?.[1]
      : /sales data updated\s+([^;\s]+)/i.exec(raw)?.[1])?.trim() || null;
    inventoryUpdatedAt = (chinese
      ? /库存最新更新时间[：:]\s*([^。\n]+)/.exec(raw)?.[1]
      : /latest inventory update\s+([^;\s]+)/i.exec(raw)?.[1])?.trim() || null;
    caveat = (chinese
      ? /。\s*((?:库存缺失|库存为负)[\s\S]*?。)/.exec(raw)?.[1]
      : /\.\s*((?:Items with|Products with)[\s\S]*?\.)/i.exec(raw)?.[1])?.trim() || null;
  }

  const timestamps: ReplenishmentTimestamp[] = [];
  if (salesUpdatedAt) timestamps.push({ kind: "sales", value: salesUpdatedAt });
  if (inventoryUpdatedAt) timestamps.push({ kind: "inventory", value: inventoryUpdatedAt });
  if (!timestamps.length && input.dataAsOf) timestamps.push({ kind: "data", value: input.dataAsOf });

  return {
    sourceLabel,
    sourceNote: raw,
    sourceParsedFully: Boolean(raw && sourceLabel && periodFrom && periodTo && comparison && caveat && timestamps.length),
    scope,
    comparison,
    caveat,
    timeZone,
    periodFrom,
    periodTo,
    salesUpdatedAt,
    inventoryUpdatedAt,
    timestamps,
    storeLabel: input.storeLabel ?? null,
  };
}

export function parseReplenishmentBrief(input: ReplenishmentBriefInput): ReplenishmentBriefView | null {
  const summary = (input.summary ?? "").replace(/\r\n/g, "\n").trim();
  if (!summary) return null;
  const headline = parseHeadline(summary);
  if (!headline) return null;

  const labels = input.itemLabels?.length
    ? input.itemLabels
    : summary.split("\n").map((line) => /^\s*[•*-]\s+(.+)$/.exec(line)?.[1]?.trim()).filter((line): line is string => Boolean(line));
  const items = labels.map((label) => parseItemLabel(label, input.chinese)).filter((item): item is ReplenishmentItemView => item !== null);

  return {
    chinese: input.chinese,
    title: input.title,
    count: headline.count,
    coverageDays: headline.coverageDays,
    items,
    quality: buildQuality(summary, input, input.chinese),
    provenance: parseProvenance(input, input.chinese),
  };
}

function partsOf(date: Date, timeZone: string, options: Intl.DateTimeFormatOptions): Record<string, string> | null {
  try {
    const parts = new Intl.DateTimeFormat("en-CA", { timeZone, ...options }).formatToParts(date);
    return Object.fromEntries(parts.map(({ type, value }) => [type, value]));
  } catch {
    return null;
  }
}

export function formatReplenishmentTimestamp(value: string, timeZone: string | null | undefined, chinese: boolean): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime()) || !timeZone) return value;
  const parts = partsOf(date, timeZone, {
    year: "numeric",
    month: chinese ? "2-digit" : "short",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  });
  if (!parts?.year || !parts.month || !parts.day || !parts.hour || !parts.minute) return value;
  if (chinese) return `${parts.year}.${parts.month}.${parts.day} ${parts.hour}:${parts.minute}`;
  return `${Number(parts.day)} ${parts.month} ${parts.year}, ${parts.hour}:${parts.minute}`;
}

export function formatReplenishmentDate(value: string, chinese: boolean): string {
  if (chinese) return value.replaceAll("-", ".");
  const date = new Date(`${value}T12:00:00Z`);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat("en-AU", { timeZone: "UTC", day: "numeric", month: "short", year: "numeric" }).format(date);
}

export function formatReplenishmentRange(from: string | null, to: string | null, chinese: boolean): string | null {
  if (!from) return null;
  const start = formatReplenishmentDate(from, chinese);
  if (!to || to === from) return start;
  return `${start} – ${formatReplenishmentDate(to, chinese)}`;
}

const TIME_ZONE_NAMES: Record<string, [string, string]> = {
  "Australia/Melbourne": ["墨尔本时间", "Melbourne time"],
  "Australia/Sydney": ["悉尼时间", "Sydney time"],
  "Australia/Brisbane": ["布里斯班时间", "Brisbane time"],
  "Australia/Adelaide": ["阿德莱德时间", "Adelaide time"],
  "Australia/Perth": ["珀斯时间", "Perth time"],
};

export function replenishmentTimeZoneLabel(timeZone: string | null, chinese: boolean): string | null {
  if (!timeZone) return null;
  const known = TIME_ZONE_NAMES[timeZone];
  if (known) return known[chinese ? 0 : 1];
  const tail = timeZone.split("/").at(-1)?.replaceAll("_", " ").trim();
  if (!tail) return timeZone;
  return chinese ? `${tail}时间` : `${tail} time`;
}
