"use client";

import { useState } from "react";
import {
  GROCERY_BUDGETS,
  GROCERY_CATEGORIES,
  WINE_BODY,
  WINE_BUDGETS,
  WINE_DRYNESS,
  WINE_FOODS,
  WINE_OCCASIONS,
  WINE_TYPES,
  isActionable,
  type GroceryFilters,
  type RecommendState,
  type WineFilters,
  type WineFood,
} from "@/lib/recommend-profile";
import { RecommendChip, RecommendFilterGroup } from "@/components/recommend/RecommendChips";

export function RecommendFilters({
  state,
  onWineChange,
  onGroceryChange,
  onClear,
}: {
  state: RecommendState;
  onWineChange: (patch: Partial<WineFilters>) => void;
  onGroceryChange: (patch: Partial<GroceryFilters>) => void;
  onClear: () => void;
}) {
  return (
    <section
      aria-label="Recommendation filters"
      className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3.5 shadow-[var(--oh-shadow-card)] md:p-4"
    >
      {state.kind === "wine" ? (
        <WineFilterFields wine={state.wine} onChange={onWineChange} />
      ) : (
        <GroceryFilterFields grocery={state.grocery} onChange={onGroceryChange} />
      )}
      {isActionable(state) ? (
        <button
          type="button"
          onClick={onClear}
          className="mt-4 min-h-11 text-[13px] font-semibold text-[var(--oh-muted)] underline-offset-2 hover:text-[var(--oh-text)] hover:underline"
        >
          Clear filters
        </button>
      ) : null}
    </section>
  );
}

function WineFilterFields({
  wine,
  onChange,
}: {
  wine: WineFilters;
  onChange: (patch: Partial<WineFilters>) => void;
}) {
  const budgetId = WINE_BUDGETS.find((budget) => budget.min === wine.min && budget.max === wine.max)?.id ?? null;
  const hasRefineFilters = wine.dry != null || wine.body != null || wine.food.length > 0 || wine.occ != null;
  const [refineOpen, setRefineOpen] = useState(hasRefineFilters);

  return (
    <div className="grid gap-4">
      <RecommendFilterGroup label="Type">
        {WINE_TYPES.map((option) => (
          <RecommendChip
            key={option.id}
            label={option.label}
            active={wine.type === option.id}
            onClick={() => onChange({ type: wine.type === option.id ? null : option.id })}
          />
        ))}
      </RecommendFilterGroup>

      <RecommendFilterGroup label="Budget">
        {WINE_BUDGETS.map((budget) => (
          <RecommendChip
            key={budget.id}
            label={budget.label}
            active={budgetId === budget.id}
            onClick={() =>
              onChange(budgetId === budget.id ? { min: null, max: null } : { min: budget.min, max: budget.max })
            }
          />
        ))}
      </RecommendFilterGroup>

      <details
        className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)]"
        open={refineOpen}
        onToggle={(event) => setRefineOpen(event.currentTarget.open)}
      >
        <summary className="min-h-11 cursor-pointer list-none px-3 py-2.5 text-[13px] font-semibold text-[var(--oh-text)] outline-none focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
          Refine taste, food &amp; occasion
        </summary>
        <div className="grid gap-4 border-t border-[var(--oh-border)] p-3">
          <RecommendFilterGroup label="Dryness">
            {WINE_DRYNESS.map((option) => (
              <RecommendChip
                key={option.id}
                label={option.label}
                active={wine.dry === option.id}
                onClick={() => onChange({ dry: wine.dry === option.id ? null : option.id })}
              />
            ))}
          </RecommendFilterGroup>

          <RecommendFilterGroup label="Body">
            {WINE_BODY.map((option) => (
              <RecommendChip
                key={option.id}
                label={option.label}
                active={wine.body === option.id}
                onClick={() => onChange({ body: wine.body === option.id ? null : option.id })}
              />
            ))}
          </RecommendFilterGroup>

          <RecommendFilterGroup label="Food" hint="Pick up to five; they raise pairing matches.">
            {WINE_FOODS.map((option) => (
              <RecommendChip
                key={option.id}
                label={option.label}
                active={wine.food.includes(option.id)}
                onClick={() => onChange({ food: toggleFood(wine.food, option.id) })}
              />
            ))}
          </RecommendFilterGroup>

          <RecommendFilterGroup label="Occasion">
            {WINE_OCCASIONS.map((option) => (
              <RecommendChip
                key={option.id}
                label={option.label}
                active={wine.occ === option.id}
                onClick={() => onChange({ occ: wine.occ === option.id ? null : option.id })}
              />
            ))}
          </RecommendFilterGroup>
        </div>
      </details>
    </div>
  );
}

function GroceryFilterFields({
  grocery,
  onChange,
}: {
  grocery: GroceryFilters;
  onChange: (patch: Partial<GroceryFilters>) => void;
}) {
  const budgetId = GROCERY_BUDGETS.find((budget) => budget.min === grocery.min && budget.max === grocery.max)?.id ?? null;

  return (
    <div className="grid gap-4">
      <RecommendFilterGroup label="Category">
        {GROCERY_CATEGORIES.map((option) => (
          <RecommendChip
            key={option.id}
            label={option.label}
            active={grocery.cat === option.id}
            onClick={() => onChange({ cat: grocery.cat === option.id ? null : option.id })}
          />
        ))}
      </RecommendFilterGroup>

      <RecommendFilterGroup label="Budget">
        {GROCERY_BUDGETS.map((budget) => (
          <RecommendChip
            key={budget.id}
            label={budget.label}
            active={budgetId === budget.id}
            onClick={() =>
              onChange(budgetId === budget.id ? { min: null, max: null } : { min: budget.min, max: budget.max })
            }
          />
        ))}
      </RecommendFilterGroup>
    </div>
  );
}

function toggleFood(food: WineFood[], id: WineFood): WineFood[] {
  if (food.includes(id)) return food.filter((item) => item !== id);
  return [...food, id].slice(0, 5);
}
