/**
 * Recommendation workspace state: URL <-> filters <-> API payload.
 *
 * The URL is the single source of truth for what the cashier asked for, so the
 * browser Back button undoes a filter, a refresh keeps the result, and an AI
 * chat answer can deep-link straight into the same result instead of an empty
 * form.
 *
 * Only the active kind's filters are serialized. The other kind is reset when
 * switching tabs, which keeps `min` / `max` unambiguous.
 */

export type RecommendKind = "wine" | "grocery";

export type WineType = "red" | "white" | "rose" | "sparkling" | "champagne" | "fortified";
export type WineDryness = "crisp" | "dry" | "very" | "fruit" | "sweet";
export type WineBody = "light" | "medium" | "full" | "very";
export type WineOccasion =
  | "dinner"
  | "gift"
  | "date"
  | "party"
  | "bbq"
  | "relaxing"
  | "special"
  | "exploring";
export type WineFood =
  | "steak"
  | "lamb"
  | "chicken"
  | "fish"
  | "seafood"
  | "pasta"
  | "pizza"
  | "cheese"
  | "spicy"
  | "asian"
  | "bbq";
export type GroceryCategory = "not_sure" | "beer" | "spirits" | "soft_drinks" | "snacks";

export interface WineFilters {
  type: WineType | null;
  min: number | null;
  max: number | null;
  dry: WineDryness | null;
  body: WineBody | null;
  food: WineFood[];
  occ: WineOccasion | null;
}

export interface GroceryFilters {
  cat: GroceryCategory | null;
  min: number | null;
  max: number | null;
}

export interface RecommendState {
  kind: RecommendKind;
  wine: WineFilters;
  grocery: GroceryFilters;
}

export const KIND_LABELS: Record<RecommendKind, string> = {
  wine: "Wine",
  grocery: "Beer, spirits & snacks",
};

export const WINE_TYPES = [
  { id: "red", label: "Red" },
  { id: "white", label: "White" },
  { id: "rose", label: "Rosé" },
  { id: "sparkling", label: "Sparkling" },
  { id: "champagne", label: "Champagne" },
  { id: "fortified", label: "Fortified" },
] as const satisfies ReadonlyArray<{ id: WineType; label: string }>;

export const WINE_BUDGETS: ReadonlyArray<{ id: string; label: string; min: number | null; max: number | null }> = [
  { id: "u15", label: "Under A$15", min: 0, max: 15 },
  { id: "15-20", label: "A$15–20", min: 15, max: 20 },
  { id: "20-25", label: "A$20–25", min: 20, max: 25 },
  { id: "25-35", label: "A$25–35", min: 25, max: 35 },
  { id: "35-50", label: "A$35–50", min: 35, max: 50 },
  { id: "50+", label: "A$50+", min: 50, max: null },
];

export const GROCERY_BUDGETS: ReadonlyArray<{ id: string; label: string; min: number | null; max: number | null }> = [
  { id: "u10", label: "Under A$10", min: 0, max: 10 },
  { id: "10-30", label: "A$10–30", min: 10, max: 30 },
  { id: "30+", label: "A$30+", min: 30, max: null },
];

export const WINE_DRYNESS = [
  { id: "crisp", label: "Fresh / Crisp", value: 0.55 },
  { id: "dry", label: "Dry", value: 0.78 },
  { id: "very", label: "Very dry", value: 0.92 },
  { id: "fruit", label: "A little fruity", value: 0.48 },
  { id: "sweet", label: "Sweet", value: 0.22 },
] as const satisfies ReadonlyArray<{ id: WineDryness; label: string; value: number }>;

export const WINE_BODY = [
  { id: "light", label: "Light", value: 0.3 },
  { id: "medium", label: "Medium", value: 0.55 },
  { id: "full", label: "Full body", value: 0.82 },
  { id: "very", label: "Very full body", value: 0.95 },
] as const satisfies ReadonlyArray<{ id: WineBody; label: string; value: number }>;

export const WINE_FOODS = [
  { id: "steak", label: "Steak" },
  { id: "lamb", label: "Lamb" },
  { id: "chicken", label: "Chicken" },
  { id: "fish", label: "Fish" },
  { id: "seafood", label: "Seafood" },
  { id: "pasta", label: "Pasta" },
  { id: "pizza", label: "Pizza" },
  { id: "cheese", label: "Cheese" },
  { id: "spicy", label: "Spicy" },
  { id: "asian", label: "Asian" },
  { id: "bbq", label: "BBQ" },
] as const satisfies ReadonlyArray<{ id: WineFood; label: string }>;

export const WINE_OCCASIONS = [
  { id: "dinner", label: "Dinner tonight" },
  { id: "gift", label: "Gift" },
  { id: "date", label: "Date night" },
  { id: "party", label: "Party" },
  { id: "bbq", label: "BBQ" },
  { id: "relaxing", label: "Relaxing at home" },
  { id: "special", label: "Special occasion" },
  { id: "exploring", label: "Just exploring" },
] as const satisfies ReadonlyArray<{ id: WineOccasion; label: string }>;

export const GROCERY_CATEGORIES = [
  { id: "beer", label: "Beer" },
  { id: "spirits", label: "Spirits" },
  { id: "soft_drinks", label: "Soft drinks" },
  { id: "snacks", label: "Snacks & mixers" },
  { id: "not_sure", label: "Not sure" },
] as const satisfies ReadonlyArray<{ id: GroceryCategory; label: string }>;

export function emptyWineFilters(): WineFilters {
  return { type: null, min: null, max: null, dry: null, body: null, food: [], occ: null };
}

export function emptyGroceryFilters(): GroceryFilters {
  return { cat: null, min: null, max: null };
}

export const DEFAULT_RECOMMEND_STATE: RecommendState = {
  kind: "wine",
  wine: emptyWineFilters(),
  grocery: emptyGroceryFilters(),
};

export type WinePreset = { id: string; kind: "wine"; label: string; filters: Partial<WineFilters> };
export type GroceryPreset = { id: string; kind: "grocery"; label: string; filters: Partial<GroceryFilters> };
export type RecommendPreset = WinePreset | GroceryPreset;

export const WINE_PRESETS: readonly WinePreset[] = [
  { id: "red-under-25", kind: "wine", label: "Red under A$25", filters: { type: "red", max: 25 } },
  { id: "white-seafood", kind: "wine", label: "White for seafood", filters: { type: "white", food: ["seafood"] } },
  { id: "sparkling-party", kind: "wine", label: "Sparkling for a party", filters: { type: "sparkling", occ: "party" } },
  { id: "gift-30-50", kind: "wine", label: "Gift A$30–50", filters: { min: 30, max: 50, occ: "gift" } },
];

export const GROCERY_PRESETS: readonly GroceryPreset[] = [
  { id: "beer-bbq-20", kind: "grocery", label: "Beer for a BBQ under A$20", filters: { cat: "beer", max: 20 } },
  { id: "snacks-under-10", kind: "grocery", label: "Snacks under A$10", filters: { cat: "snacks", max: 10 } },
  { id: "soft-drinks-party", kind: "grocery", label: "Soft drinks for a party", filters: { cat: "soft_drinks" } },
  { id: "spirits-under-40", kind: "grocery", label: "Spirits under A$40", filters: { cat: "spirits", max: 40 } },
];

/** Anything that can read a raw query value — URLSearchParams in the app, a stub in tests. */
export interface QueryReader {
  get(name: string): string | null;
}

const MAX_BUDGET = 10_000;
const MAX_FOOD = 5;

function pickId<T extends string>(options: ReadonlyArray<{ id: T }>, value: string | null): T | null {
  if (!value) return null;
  return options.find((option) => option.id === value)?.id ?? null;
}

function readBudget(value: string | null): number | null {
  if (value == null || !/^\d+(\.\d{1,2})?$/.test(value.trim())) return null;
  const parsed = Number(value);
  if (!Number.isFinite(parsed) || parsed > MAX_BUDGET) return null;
  return Math.round(parsed * 100) / 100;
}

function readFood(value: string | null): WineFood[] {
  if (!value) return [];
  const ids = value
    .split(",")
    .map((part) => part.trim())
    .map((part) => pickId(WINE_FOODS, part))
    .filter((id): id is WineFood => id != null);
  return [...new Set(ids)].slice(0, MAX_FOOD);
}

function readRange(params: QueryReader): { min: number | null; max: number | null } {
  const min = readBudget(params.get("min"));
  const max = readBudget(params.get("max"));
  // A contradictory range is dropped rather than sent to the API to fail.
  if (min != null && max != null && min > max) return { min: null, max };
  return { min, max };
}

export function parseRecommendParams(params: QueryReader, fallbackKind: RecommendKind = "wine"): RecommendState {
  const rawKind = params.get("kind");
  const kind: RecommendKind = rawKind === "grocery" ? "grocery" : rawKind === "wine" ? "wine" : fallbackKind;
  const range = kind === "wine" ? readRange(params) : { min: null, max: null };
  const groceryRange = kind === "grocery" ? readRange(params) : { min: null, max: null };

  return {
    kind,
    wine:
      kind === "wine"
        ? {
            type: pickId(WINE_TYPES, params.get("type")),
            min: range.min,
            max: range.max,
            dry: pickId(WINE_DRYNESS, params.get("dry")),
            body: pickId(WINE_BODY, params.get("body")),
            food: readFood(params.get("food")),
            occ: pickId(WINE_OCCASIONS, params.get("occ")),
          }
        : emptyWineFilters(),
    grocery:
      kind === "grocery"
        ? {
            cat: pickId(GROCERY_CATEGORIES, params.get("cat")),
            min: groceryRange.min,
            max: groceryRange.max,
          }
        : emptyGroceryFilters(),
  };
}

function budgetParams(min: number | null, max: number | null): string[] {
  const parts: string[] = [];
  if (min != null) parts.push(`min=${min}`);
  if (max != null) parts.push(`max=${max}`);
  return parts;
}

export function toRecommendHref(state: RecommendState): string {
  const parts: string[] = [`kind=${state.kind}`];
  if (state.kind === "wine") {
    const { type, min, max, dry, body, food, occ } = state.wine;
    if (type) parts.push(`type=${type}`);
    parts.push(...budgetParams(min, max));
    if (dry) parts.push(`dry=${dry}`);
    if (body) parts.push(`body=${body}`);
    if (food.length) parts.push(`food=${food.join(",")}`);
    if (occ) parts.push(`occ=${occ}`);
  } else {
    const { cat, min, max } = state.grocery;
    if (cat) parts.push(`cat=${cat}`);
    parts.push(...budgetParams(min, max));
  }
  return `/recommend?${parts.join("&")}`;
}

/** Stable request identity: two states with the same href ask the API the same thing. */
export function recommendProfileKey(state: RecommendState): string {
  return toRecommendHref(state);
}

export function isActionable(state: RecommendState): boolean {
  if (state.kind === "wine") {
    const { type, min, max, dry, body, food, occ } = state.wine;
    return type != null || min != null || max != null || dry != null || body != null || food.length > 0 || occ != null;
  }
  const { cat, min, max } = state.grocery;
  return cat != null || min != null || max != null;
}

function labelOf<T extends string>(options: ReadonlyArray<{ id: T; label: string }>, id: T | null): string | null {
  if (!id) return null;
  return options.find((option) => option.id === id)?.label ?? null;
}

export function budgetText(min: number | null, max: number | null): string | null {
  if (min != null && max != null) return `A$${min}–${max}`;
  if (max != null) return `under A$${max}`;
  if (min != null) return `from A$${min}`;
  return null;
}

/** Human sentence for the result header and the screen-reader announcement. */
export function recommendSummary(state: RecommendState): string {
  const parts: string[] = [];
  if (state.kind === "wine") {
    const { type, min, max, dry, body, food, occ } = state.wine;
    const typeLabel = labelOf(WINE_TYPES, type);
    if (typeLabel) parts.push(typeLabel);
    const budget = budgetText(min, max);
    if (budget) parts.push(budget);
    const dryLabel = labelOf(WINE_DRYNESS, dry);
    if (dryLabel) parts.push(dryLabel);
    const bodyLabel = labelOf(WINE_BODY, body);
    if (bodyLabel) parts.push(bodyLabel);
    if (food.length) {
      parts.push(
        food
          .slice(0, 2)
          .map((id) => labelOf(WINE_FOODS, id) ?? id)
          .join(" + "),
      );
    }
    const occasionLabel = labelOf(WINE_OCCASIONS, occ);
    if (occasionLabel) parts.push(occasionLabel);
  } else {
    const { cat, min, max } = state.grocery;
    if (cat === "not_sure") parts.push("Any category");
    else {
      const categoryLabel = labelOf(GROCERY_CATEGORIES, cat);
      if (categoryLabel) parts.push(categoryLabel);
    }
    const budget = budgetText(min, max);
    if (budget) parts.push(budget);
  }
  return parts.join(" · ");
}

export function toSommelierPayload(state: RecommendState): {
  wineType: string | null;
  budgetMin: number | null;
  budgetMax: number | null;
  dryness: number | null;
  body: number | null;
  food: string[];
  occasion: string | null;
} {
  const wine = state.kind === "wine" ? state.wine : emptyWineFilters();
  return {
    wineType: wine.type ?? "not_sure",
    budgetMin: wine.min,
    budgetMax: wine.max,
    dryness: wine.dry ? (WINE_DRYNESS.find((option) => option.id === wine.dry)?.value ?? null) : null,
    body: wine.body ? (WINE_BODY.find((option) => option.id === wine.body)?.value ?? null) : null,
    food: wine.food,
    occasion: wine.occ,
  };
}

export function toGroceryPayload(state: RecommendState): {
  category: string;
  budgetMin: number | null;
  budgetMax: number | null;
} {
  const grocery = state.kind === "grocery" ? state.grocery : emptyGroceryFilters();
  return {
    category: grocery.cat ?? "not_sure",
    budgetMin: grocery.min,
    budgetMax: grocery.max,
  };
}

/**
 * The backend ignores an unmatched grocery occasion, so the UI never offers
 * one. Wine occasions do change the ranking (WineMatcher).
 */
export function applyPreset(preset: RecommendPreset): RecommendState {
  if (preset.kind === "grocery") {
    return {
      kind: "grocery",
      wine: emptyWineFilters(),
      grocery: { ...emptyGroceryFilters(), ...preset.filters },
    };
  }
  return {
    kind: "wine",
    wine: { ...emptyWineFilters(), ...preset.filters },
    grocery: emptyGroceryFilters(),
  };
}

/** No budget left to widen (or no budget filter at all) returns null. */
export function widenBudget(state: RecommendState): RecommendState | null {
  if (state.kind === "wine") {
    const { min, max } = state.wine;
    if (max != null) return { ...state, wine: { ...state.wine, min: null, max: max + 10 } };
    if (min != null) return { ...state, wine: { ...state.wine, min: Math.max(0, min - 10), max: null } };
    return null;
  }
  const { min, max } = state.grocery;
  if (max != null) return { ...state, grocery: { ...state.grocery, min: null, max: max + 10 } };
  if (min != null) return { ...state, grocery: { ...state.grocery, min: Math.max(0, min - 10), max: null } };
  return null;
}

export function clearFilters(state: RecommendState): RecommendState {
  return { kind: state.kind, wine: emptyWineFilters(), grocery: emptyGroceryFilters() };
}

/** Selected budget chip for the active kind, if the range matches one exactly. */
export function activeBudgetId(state: RecommendState): string | null {
  const budgets = state.kind === "wine" ? WINE_BUDGETS : GROCERY_BUDGETS;
  const { min, max } = state.kind === "wine" ? state.wine : state.grocery;
  if (min == null && max == null) return null;
  return budgets.find((budget) => budget.min === min && budget.max === max)?.id ?? null;
}
