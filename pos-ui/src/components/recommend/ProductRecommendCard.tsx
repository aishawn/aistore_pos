"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useOptionalSellScreen } from "@/lib/sell-screen";
import { formatMoney, promotionEndLabel } from "@/lib/format-money";
import type { GroceryRecommendCard as GroceryCard } from "@/lib/api";

const CATEGORY_LABEL: Record<string, string> = {
  beer: "Beer",
  spirits: "Spirits",
  soft_drinks: "Soft drinks",
  snacks: "Snacks",
  other: "Other",
  not_sure: "In stock",
};

function conciseReason(reason: string | null | undefined, outOfStock: boolean) {
  if (!reason || outOfStock) return null;
  const budget = reason.match(/\b(within your budget|above your minimum budget)\b/i);
  if (budget) return budget[1][0].toUpperCase() + budget[1].slice(1).toLowerCase();
  // The remaining sentence only restates the price, category, stock and
  // promotion already shown by the card's structured fields.
  if (/positive available stock at A\$|is out of stock at this store|Shopfront offer:/i.test(reason)) return null;
  return reason;
}

/**
 * Grocery recommendation card.
 *
 * The price shown is the price point the API returned for this candidate. When
 * it is a multi-unit price point, the card says "N for A$X" and does not offer
 * a one-tap add: the till settles the multi-buy, and the UI must not divide the
 * server price into an invented unit price. Out-of-stock candidates stay
 * visible for reference and never offer an add.
 */
export function ProductRecommendCard({ card }: { card: GroceryCard }) {
  const sell = useOptionalSellScreen();
  const router = useRouter();
  const saleQuantity = Number(card.saleQuantity ?? 1);
  const isMultiBuy = saleQuantity > 1;
  const outOfStock = Number(card.stockQuantity ?? 0) <= 0;
  const canAdd = sell != null && !isMultiBuy && !outOfStock;
  const badge = outOfStock ? "Out of stock at this store" : card.badge;
  const categoryLabel = (card.category ? CATEGORY_LABEL[card.category] : null) ?? card.category ?? "In stock";
  const showCategory = !badge || categoryLabel.toLowerCase() !== badge.toLowerCase();
  const reason = conciseReason(card.reason, outOfStock);

  function addToCart() {
    if (!sell || outOfStock) return;
    sell.addProduct({
      id: String(card.productId),
      name: card.name,
      unitPrice: Number(card.sellPrice),
      caseQuantity: card.caseQuantity && card.caseQuantity > 0 ? Number(card.caseQuantity) : undefined,
    });
    router.push("/");
  }

  return (
    <article className="flex h-full min-w-0 flex-col rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[var(--oh-shadow-card)]">
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          {badge ? (
            <p className={`text-[13px] font-semibold ${outOfStock ? "text-amber-800" : "text-[var(--oh-primary)]"}`}>
              {badge}
            </p>
          ) : null}
          <p className="mt-1 text-[26px] font-semibold leading-none text-[var(--oh-text)]">
            {formatMoney(card.sellPrice)}
          </p>
          <p className="mt-1 text-[12px] text-[var(--oh-muted)]">
            {isMultiBuy ? `${saleQuantity} for this price` : "Per unit"}
          </p>
          {card.promotionName ? (
            <p className="mt-1 text-[13px] font-medium text-emerald-700">{card.promotionName}</p>
          ) : null}
          {card.promotionName ? (
            <p className="text-[12px] text-[var(--oh-muted)]">
              {promotionEndLabel(card.promotionEndsAt, null)}
            </p>
          ) : null}
        </div>
      </div>

      <h3 className="mt-3 text-[18px] font-semibold leading-6 text-[var(--oh-text)]">{card.name}</h3>
      {showCategory ? <p className="mt-1 text-[13px] text-[var(--oh-muted)]">{categoryLabel}</p> : null}

      {reason ? <p className="mt-3 flex-1 text-[14px] leading-6 text-[var(--oh-text-secondary)]">{reason}</p> : <div className="flex-1" />}

      <div className="mt-auto grid gap-2 pt-4 sm:grid-cols-2">
        {canAdd ? (
          <button
            type="button"
            onClick={addToCart}
            className="min-h-11 rounded-lg bg-[var(--oh-primary)] px-3 py-2.5 text-[14px] font-semibold text-white transition hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            Add to cart
          </button>
        ) : null}
        <Link
          href={`/products/${card.productId}/view`}
          className={`inline-flex min-h-11 items-center justify-center rounded-lg border border-[var(--oh-border)] px-3 py-2.5 text-[14px] font-semibold text-[var(--oh-text)] transition hover:bg-slate-50 ${
            canAdd ? "" : "sm:col-span-2"
          }`}
        >
          View product
        </Link>
      </div>
      {isMultiBuy && !outOfStock ? (
        <p className="mt-2 text-[12px] leading-4 text-[var(--oh-muted)]">
          Multi-buy price point · add at the register
        </p>
      ) : null}
      {!outOfStock ? (
        <p className="mt-2 text-[13px] text-[var(--oh-muted)]">
          In stock: {card.stockQuantity} unit{Number(card.stockQuantity) === 1 ? "" : "s"}
        </p>
      ) : null}
    </article>
  );
}
