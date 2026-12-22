#!/usr/bin/env python3
"""Causal rolling-origin SKU demand backtest on the complete Orithos sales history.

This is an offline, read-only evaluation. It does not call or edit the
replenishment workspace, supplier settings, inventory, or purchase orders.

Scope:
  * SKR = outlet 87 (vendor 55), SCA = outlet 205 (vendor 152)
  * current ACTIVE, inventory-tracked products at each outlet
  * target = net sold units from the completed retail ledger
  * every origin is a Sunday; only data at or before the origin is read by a
    forecasting candidate, targets are the following 7 / 28 store days
  * 365-day warm-up for the first scored origin; no random split

The v8 policy replay mirrors the deployed per-product policy with a strictly
causal timeline: recent-56-day segmentation, recency-weighted weekday for fast
sellers (365 days + best-seller seasonal factor), recency-weighted mean for
intermittent lines, and two-stage occurrence/quantity otherwise. It is a local
reimplementation for backtesting, not a call to the production forecast API.
"""
from __future__ import annotations

import argparse
import csv
import json
import math
from collections import defaultdict
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from statistics import mean

import numpy as np
import psycopg

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
ENV = ROOT / "orithopos-master" / ".env"
STORE_OUTLETS = {"SKR": 87, "SCA": 205}
SOURCE = "SHOPFRONT_INVENTORY_AT_DATE"
HORIZONS = (7, 28)
RECENCY_DECAY = 0.90
SEASONAL_SHIFT_DAYS = 364
SEASONAL_FACTOR_MIN = 0.75
SEASONAL_FACTOR_MAX = 1.35
BEST_SELLER_MIN_DAILY_UNITS = 1.0
INTERMITTENT_MAX_OCCURRENCE_RATE = 0.30
DEFAULT_THROUGH = date(2026, 12, 21)


def load_env(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8-sig").splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, value = line.split("=", 1)
            values[key.strip()] = value.strip().strip('"').strip("'")
    return values


def connect_readonly(env: dict[str, str]):
    url = env.get("POSTGRESQL_URL") or env.get("DATABASE_URL")
    if not url:
        raise RuntimeError("POSTGRESQL_URL / DATABASE_URL not available in the approved env file")
    return psycopg.connect(
        url,
        connect_timeout=15,
        options="-c statement_timeout=300000 -c default_transaction_read_only=on",
    )


class StoreData:
    def __init__(self, outlet: int, products: np.ndarray, dates: list[date], units: np.ndarray,
                 closed: np.ndarray, stockout: np.ndarray, categories: list[str]):
        self.outlet = outlet
        self.products = products
        self.dates = dates
        self.units = units
        self.closed = closed
        self.stockout = stockout
        self.categories = categories
        self.weekday = np.array([item.weekday() for item in dates], dtype=np.int8)
        self.index_by_date = {item: index for index, item in enumerate(dates)}

    @property
    def shape(self):
        return self.units.shape


def load_store(conn, outlet: int, through: date) -> StoreData:
    # Use the same active tracked universe as replenishment, but never read a
    # live suggested quantity: this script only reads product identity, sales,
    # closure labels and stockout labels.
    catalog = conn.execute(
        """
        SELECT p.id, COALESCE(c.name, 'Uncategorised')
        FROM product p
        LEFT JOIN category c ON c.id = p.category_id AND c.outlet_id = p.outlet_id AND c.deleted_at IS NULL
        WHERE p.outlet_id = %s AND p.deleted_at IS NULL AND p.status = 'ACTIVE' AND p.track_inventory = 1
        ORDER BY p.id
        """,
        (outlet,),
    ).fetchall()
    active = {int(row[0]): row[1] for row in catalog}

    rows = conn.execute(
        """
        SELECT si.product_id,
               COALESCE(s.business_date, s.local_sold_at::date) AS business_date,
               SUM(si.quantity) AS units
        FROM sale s
        JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
        JOIN product p ON p.id = si.product_id AND p.outlet_id = s.outlet_id AND p.deleted_at IS NULL
        WHERE s.outlet_id = %s AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
          AND s.linked_sale_id IS NULL AND COALESCE(s.total_price, 0) >= 0
          AND si.product_id IS NOT NULL
          AND p.status = 'ACTIVE' AND p.track_inventory = 1
          AND COALESCE(s.business_date, s.local_sold_at::date) <= %s
        GROUP BY 1, 2
        ORDER BY 2, 1
        """,
        (outlet, through),
    ).fetchall()
    if not rows:
        raise RuntimeError(f"no completed sales for outlet {outlet}")

    first_day = min(row[1] for row in rows)
    dates: list[date] = []
    cursor = first_day
    while cursor <= through:
        dates.append(cursor)
        cursor += timedelta(days=1)
    date_index = {item: index for index, item in enumerate(dates)}
    products = sorted({int(row[0]) for row in rows if int(row[0]) in active})
    product_index = {product: index for index, product in enumerate(products)}
    units = np.zeros((len(dates), len(products)), dtype=np.float64)
    for product_id, business_date, raw_units in rows:
        product_id = int(product_id)
        if product_id not in active or business_date not in date_index:
            continue
        # Same non-negative daily target handling as the production adapter.
        value = max(0.0, float(raw_units))
        units[date_index[business_date], product_index[product_id]] = value
    keep = units.sum(axis=0) > 0
    products = products[keep] if isinstance(products, np.ndarray) else [item for item, flag in zip(products, keep) if flag]
    units = units[:, keep]
    product_index = {product: index for index, product in enumerate(products)}

    closed_dates = {
        row[0]
        for row in conn.execute(
            "SELECT calendar_date FROM ai_forecast_trading_closure WHERE outlet_id = %s AND calendar_date <= %s",
            (outlet, through),
        ).fetchall()
    }
    closed = np.array([item in closed_dates for item in dates], dtype=bool)

    stockout = np.zeros_like(units, dtype=bool)
    flagged = conn.execute(
        """
        SELECT d.product_id, d.business_date
        FROM ai_forecast_stockout_day d
        JOIN ai_forecast_stockout_source_day s
          ON s.outlet_id = d.outlet_id AND s.source = d.source AND s.business_date = d.business_date
        WHERE d.outlet_id = %s AND d.source = %s AND d.business_date <= %s AND s.complete = TRUE
        """,
        (outlet, SOURCE, through),
    ).fetchall()
    for product_id, business_date in flagged:
        product_id = int(product_id)
        if product_id in product_index and business_date in date_index:
            stockout[date_index[business_date], product_index[product_id]] = True

    return StoreData(
        outlet,
        np.array(products, dtype=np.int64),
        dates,
        units,
        closed,
        stockout,
        [active[int(item)] for item in products],
    )


def _valid_window(store: StoreData, start: int, end_inclusive: int) -> np.ndarray:
    return ~(store.closed[start:end_inclusive + 1, None] | store.stockout[start:end_inclusive + 1])


def _recency_weighted_mean(values: np.ndarray, valid: np.ndarray) -> np.ndarray:
    """Scalar recency-weighted mean per product; masked days have zero weight."""
    count = values.shape[0]
    weights = RECENCY_DECAY ** ((count - 1 - np.arange(count)) / 7.0)
    numerator = (values * valid * weights[:, None]).sum(axis=0)
    denominator = (valid * weights[:, None]).sum(axis=0)
    return np.divide(numerator, denominator, out=np.zeros(values.shape[1], dtype=np.float64), where=denominator > 0)


def v8_replay(store: StoreData, origin_index: int):
    """Return causal v8-policy P50 daily forecasts (products x 28) plus masks.

    The production service is a Java adapter plus Python per-product engine.
    This backtest replay reproduces the documented selection thresholds and
    formulas on a strictly past-only timeline. It does not persist anything.
    """
    units = store.units
    n_products = units.shape[1]
    recent = units[origin_index - 55:origin_index + 1]
    daily = recent.sum(axis=0) / 56.0
    occurrence = (recent > 0).sum(axis=0) / 56.0
    total_selling_days = (units[:origin_index + 1] > 0).sum(axis=0)
    eligible = (daily > 0) & (total_selling_days >= 2)
    best = eligible & (daily >= BEST_SELLER_MIN_DAILY_UNITS)
    intermittent = eligible & ~best & (occurrence < INTERMITTENT_MAX_OCCURRENCE_RATE)
    other = eligible & ~best & ~intermittent

    pred = np.zeros((n_products, 28), dtype=np.float64)

    # Recency-weighted scalar mean (last 56 days) for intermittent lines.
    valid56 = _valid_window(store, origin_index - 55, origin_index)
    recent_mean = _recency_weighted_mean(recent, valid56)
    pred[intermittent, :] = recent_mean[intermittent, None]

    # Two-stage occurrence x positive quantity for the remaining regular lines.
    clean56 = np.where(valid56, recent, 0.0)
    valid_count = valid56.sum(axis=0)
    nonzero = (recent > 0) & valid56
    nonzero_count = nonzero.sum(axis=0)
    probability = np.divide(nonzero_count, valid_count, out=np.zeros(n_products), where=valid_count > 0)
    amount = np.divide(clean56.sum(axis=0), nonzero_count, out=np.zeros(n_products), where=nonzero_count > 0)
    two_stage = probability * amount
    pred[other, :] = two_stage[other, None]

    # Fast sellers: 365-day recency-weighted weekday profile.
    long_length = min(365, origin_index + 1)
    long_start = origin_index - long_length + 1
    long_values = units[long_start:origin_index + 1][:, best]
    long_valid = _valid_window(store, long_start, origin_index)[:, best]
    long_weekday = store.weekday[long_start:origin_index + 1]
    long_weights = RECENCY_DECAY ** ((long_length - 1 - np.arange(long_length)) / 7.0)
    profile = np.ones((7, long_values.shape[1]), dtype=np.float64) * recent_mean[best][None, :]
    for weekday in range(7):
        selected = (long_weekday == weekday)[:, None] & long_valid
        numerator = (long_values * selected * long_weights[:, None]).sum(axis=0)
        denominator = (selected * long_weights[:, None]).sum(axis=0)
        profile[weekday] = np.divide(numerator, denominator, out=profile[weekday].copy(), where=denominator > 0)
    target_dates = [store.dates[origin_index] + timedelta(days=offset + 1) for offset in range(28)]
    forecast_weekday = np.array([item.weekday() for item in target_dates])
    pred[best, :] = profile[forecast_weekday, :].T

    # v8 best-seller factor: aggregate same-cohort year-ago shift, winsorised.
    factors = _with_bestseller_factor(store, origin_index, best, pred)
    masks = {"eligible": eligible, "best": best, "intermittent": intermittent, "other": other}
    return pred, eligible, masks, factors


def _with_bestseller_factor(store: StoreData, origin_index: int, best: np.ndarray, base: np.ndarray):
    """Apply the same horizon-specific best-seller cohort factor as v8."""
    factors: dict[int, np.ndarray] = {}
    for horizon in HORIZONS:
        factor = 1.0
        if best.any():
            f = store.dates[origin_index] + timedelta(days=1)
            previous_start = f - timedelta(days=horizon - 1 + SEASONAL_SHIFT_DAYS)
            previous_end = f - timedelta(days=SEASONAL_SHIFT_DAYS)
            future_start = f + timedelta(days=1 - SEASONAL_SHIFT_DAYS)
            future_end = f + timedelta(days=horizon - SEASONAL_SHIFT_DAYS)
            previous = _sum_units_between(store, best, previous_start, previous_end)
            future = _sum_units_between(store, best, future_start, future_end)
            if previous > 0 and future > 0:
                factor = min(SEASONAL_FACTOR_MAX, max(SEASONAL_FACTOR_MIN, future / previous))
        factors[horizon] = base.copy()
        if best.any() and factor != 1.0:
            factors[horizon][best, :] *= factor
    return factors


def all_history_weekday_replay(store: StoreData, origin_index: int):
    """Challenger: use the full past (weekly decay) for every SKU's weekday shape.

    Unlike the v8 policy this does not limit non-best sellers to 56 days or
    fast sellers to 365 days. Masked closed/stockout days are omitted from the
    weekday averages. A scalar recency-weighted mean is the fallback.
    """
    units = store.units
    n_products = units.shape[1]
    recent = units[origin_index - 55:origin_index + 1]
    daily = recent.sum(axis=0) / 56.0
    total_selling_days = (units[:origin_index + 1] > 0).sum(axis=0)
    eligible = (daily > 0) & (total_selling_days >= 2)
    best = eligible & (daily >= BEST_SELLER_MIN_DAILY_UNITS)
    valid56 = _valid_window(store, origin_index - 55, origin_index)
    fallback = _recency_weighted_mean(recent, valid56)
    # Keep the same segment labels only for stratified reporting.
    occurrence = (recent > 0).sum(axis=0) / 56.0
    intermittent = eligible & ~best & (occurrence < INTERMITTENT_MAX_OCCURRENCE_RATE)
    other = eligible & ~best & ~intermittent
    values = units[:origin_index + 1]
    valid = ~(store.closed[:origin_index + 1, None] | store.stockout[:origin_index + 1])
    weights = RECENCY_DECAY ** ((origin_index - np.arange(origin_index + 1)) / 7.0)
    profile = np.zeros((7, n_products))
    weekday = store.weekday[:origin_index + 1]
    for day_of_week in range(7):
        selected = valid & (weekday == day_of_week)[:, None]
        numerator = (values * selected * weights[:, None]).sum(axis=0)
        denominator = (selected * weights[:, None]).sum(axis=0)
        profile[day_of_week] = np.divide(numerator, denominator, out=fallback.copy(), where=denominator > 0)
    target_dates = [store.dates[origin_index] + timedelta(days=offset + 1) for offset in range(28)]
    forecast_weekday = np.array([item.weekday() for item in target_dates])
    pred = profile[forecast_weekday, :].T.copy()
    factors = _with_bestseller_factor(store, origin_index, best, pred)
    masks = {"eligible": eligible, "best": best, "intermittent": intermittent, "other": other}
    return pred, eligible, masks, factors


def hierarchical_weekday_replay(store: StoreData, origin_index: int):
    """Challenger: recent SKU level x shrunk full-history weekday factor.

    The level is the last-56-day recency-weighted mean. Each SKU's own
    full-history weekday factor is shrunk toward the store's weekday factor;
    the shrinkage prior is four positive selling observations (K=4), fixed a
    priori rather than tuned on the confirmation tail. Weekly decay in the
    long-history shape is 0.985, so all history can contribute without letting
    a discontinued price/pack shape dominate recent demand.
    """
    units = store.units
    n_products = units.shape[1]
    recent = units[origin_index - 55:origin_index + 1]
    daily = recent.sum(axis=0) / 56.0
    total_selling_days = (units[:origin_index + 1] > 0).sum(axis=0)
    eligible = (daily > 0) & (total_selling_days >= 2)
    best = eligible & (daily >= BEST_SELLER_MIN_DAILY_UNITS)
    occurrence = (recent > 0).sum(axis=0) / 56.0
    intermittent = eligible & ~best & (occurrence < INTERMITTENT_MAX_OCCURRENCE_RATE)
    other = eligible & ~best & ~intermittent
    valid56 = _valid_window(store, origin_index - 55, origin_index)
    level = _recency_weighted_mean(recent, valid56)

    values = units[:origin_index + 1]
    valid = ~(store.closed[:origin_index + 1, None] | store.stockout[:origin_index + 1])
    weights = 0.985 ** ((origin_index - np.arange(origin_index + 1)) / 7.0)
    weekday = store.weekday[:origin_index + 1]
    # Store-level weekday factor: total sales per weighted open day, normalised
    # so that the weighted mean of the seven factors is one.
    totals_per_weekday = np.zeros(7)
    weight_per_weekday = np.zeros(7)
    for day_of_week in range(7):
        open_day = ~store.closed[:origin_index + 1] & (weekday == day_of_week)
        totals_per_weekday[day_of_week] = (values[:, eligible].sum(axis=1)[open_day] * weights[open_day]).sum()
        weight_per_weekday[day_of_week] = (weights[open_day] * (~store.stockout[:origin_index + 1, eligible]).sum(axis=1)[open_day]).sum()
    store_daily = totals_per_weekday / np.maximum(weight_per_weekday, 1e-12)
    store_level = (store_daily * weight_per_weekday).sum() / max(weight_per_weekday.sum(), 1e-12)
    parent_factor = np.divide(store_daily, store_level, out=np.ones(7), where=store_level > 0)

    profile = np.zeros((7, n_products))
    positive_per_weekday = np.zeros((7, n_products))
    for day_of_week in range(7):
        selected = valid & (weekday == day_of_week)[:, None]
        numerator = (values * selected * weights[:, None]).sum(axis=0)
        denominator = (selected * weights[:, None]).sum(axis=0)
        long_mean = np.divide(numerator, denominator, out=np.zeros(n_products), where=denominator > 0)
        positive_per_weekday[day_of_week] = ((values > 0) & selected).sum(axis=0)
        own_factor = np.divide(long_mean, level, out=np.ones(n_products), where=level > 0)
        own_weight = positive_per_weekday[day_of_week] / (positive_per_weekday[day_of_week] + 4.0)
        profile[day_of_week] = own_weight * own_factor + (1.0 - own_weight) * parent_factor[day_of_week]
    # Re-centre each SKU's seven factors around its recent level so the
    # shrinkage cannot silently change the scale of the order quantity.
    profile = np.divide(profile, profile.mean(axis=0, keepdims=True), out=np.ones_like(profile), where=profile.mean(axis=0, keepdims=True) > 0)
    target_dates = [store.dates[origin_index] + timedelta(days=offset + 1) for offset in range(28)]
    forecast_weekday = np.array([item.weekday() for item in target_dates])
    pred = level[:, None] * profile[forecast_weekday, :].T
    pred[~eligible] = 0.0
    factors = _with_bestseller_factor(store, origin_index, best, pred)
    masks = {"eligible": eligible, "best": best, "intermittent": intermittent, "other": other}
    return pred, eligible, masks, factors


def _sum_units_between(store: StoreData, columns: np.ndarray, start: date, end: date) -> float:
    if start > end:
        return 0.0
    part = store.units[:, columns]
    total = 0.0
    for current in (start + timedelta(days=offset) for offset in range((end - start).days + 1)):
        index = store.index_by_date.get(current)
        if index is not None:
            total += float(part[index].sum())
    return total


def accumulate(state: dict, name: str, errors: float, actual: float, signed: float, n: int):
    bucket = state.setdefault(name, {"abs": 0.0, "actual": 0.0, "signed": 0.0, "n": 0})
    bucket["abs"] += errors
    bucket["actual"] += actual
    bucket["signed"] += signed
    bucket["n"] += n


def finish(bucket: dict) -> dict:
    actual = bucket["actual"]
    return {
        "wape": bucket["abs"] / actual if actual > 0 else None,
        "bias": bucket["signed"] / actual if actual > 0 else None,
        "maePerSkuFold": bucket["abs"] / bucket["n"] if bucket["n"] else None,
        "absErrorUnits": bucket["abs"],
        "actualUnits": actual,
        "foldSkuCount": bucket["n"],
    }


CANDIDATES = (
    ("v8_policy_replay", v8_replay),
    ("all_history_weekday_ew_v1", all_history_weekday_replay),
    ("hierarchical_weekday_shrink_v1", hierarchical_weekday_replay),
)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--through", type=date.fromisoformat, default=DEFAULT_THROUGH)
    parser.add_argument("--output", type=Path, default=Path.cwd())
    args = parser.parse_args()
    env = load_env(ENV)
    args.output.mkdir(parents=True, exist_ok=True)
    metadata = {
        "generatedAtUtc": datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "through": args.through.isoformat(),
        "mode": "read-only live Orithos ledger; no replenishment writes or API calls",
        "candidates": [name for name, _ in CANDIDATES],
        "origins": "weekly Sunday; first origin after >=365 completed days; target t+1..t+h",
        "source": "Orithos native sale/sale_item + product; labels from ai_forecast_trading_closure / ai_forecast_stockout_day",
    }
    folds: list[dict] = []
    result_state: dict[str, dict] = defaultdict(lambda: defaultdict(dict))
    store_meta: dict[str, dict] = {}
    with connect_readonly(env) as conn:
        for store_name, outlet in STORE_OUTLETS.items():
            store = load_store(conn, outlet, args.through)
            first_day = store.dates[0]
            first_origin = first_day + timedelta(days=365)
            while first_origin.weekday() != 6:
                first_origin += timedelta(days=1)
            origins: list[date] = []
            cursor = first_origin
            while cursor + timedelta(days=28) <= args.through:
                origins.append(cursor)
                cursor += timedelta(days=7)
            # Last 16 weekly origins are the untouched confirmation tail.
            holdout_from = origins[-16] if len(origins) >= 16 else origins[0]
            store_meta[store_name] = {
                "outlet": outlet,
                "historyStart": first_day.isoformat(),
                "through": args.through.isoformat(),
                "calendarDays": len(store.dates),
                "activeTrackedProductsWithSales": len(store.products),
                "closedLabeledDays": int(store.closed.sum()),
                "stockoutLabeledProductDays": int(store.stockout.sum()),
                "originCount": len(origins),
                "firstOrigin": origins[0].isoformat(),
                "lastOrigin": origins[-1].isoformat(),
                "confirmationTailFrom": holdout_from.isoformat(),
            }
            for origin in origins:
                origin_index = store.index_by_date[origin]
                for candidate_name, candidate in CANDIDATES:
                    _, eligible, masks, by_horizon = candidate(store, origin_index)
                    if not eligible.any():
                        continue
                    codes = np.full(len(store.products), "", dtype=object)
                    codes[masks["best"]] = "fast_weekday"
                    codes[masks["intermittent"]] = "intermittent_recency"
                    codes[masks["other"]] = "regular_two_stage"
                    for horizon in HORIZONS:
                        predicted = by_horizon[horizon]
                        target_slice = slice(origin_index + 1, origin_index + horizon + 1)
                        target_units = store.units[target_slice]
                        target_dates = store.dates[target_slice.start:target_slice.stop]
                        target_closed = store.closed[target_slice]
                        # Closed store days carry no demand and production forces them to zero.
                        day_ok = (~target_closed)[None, :]
                        actual_total = (target_units.T * day_ok).sum(axis=1)
                        pred_total = (predicted[:, :horizon] * day_ok).sum(axis=1)
                        selected = eligible
                        actual = actual_total[selected]
                        pred = pred_total[selected]
                        signed = pred - actual
                        errors = np.abs(signed).sum()
                        actual_sum = float(actual.sum())
                        signed_sum = float(signed.sum())
                        if actual_sum <= 0:
                            continue
                        period = "confirmation_tail" if origin >= holdout_from else "development"
                        # Overall and stratified calibration evidence.
                        for period_name in ("all", period):
                            state = result_state[store_name][candidate_name].setdefault((horizon, period_name), {})
                            accumulate(state, "overall", float(errors), actual_sum, signed_sum, int(selected.sum()))
                            current_year = target_dates[0].year
                            accumulate(state, f"year:{current_year}", float(errors), actual_sum, signed_sum, int(selected.sum()))
                            for code in ("fast_weekday", "intermittent_recency", "regular_two_stage"):
                                part = selected & (codes == code)
                                part_actual = actual_total[part]
                                part_pred = pred_total[part]
                                part_signed = part_pred - part_actual
                                if part.any():
                                    accumulate(state, f"segment:{code}", float(np.abs(part_signed).sum()),
                                               float(part_actual.sum()), float(part_signed.sum()), int(part.sum()))
                        # Sensitivity: exclude target days explicitly flagged as stockouts.
                        future_stockout = store.stockout[target_slice]
                        nonstock_mask = (~target_closed)[None, :] & ~future_stockout.T
                        observed_actual = (target_units.T * nonstock_mask).sum(axis=1)[selected]
                        observed_pred = (predicted[:, :horizon] * nonstock_mask).sum(axis=1)[selected]
                        observed_signed = observed_pred - observed_actual
                        if observed_actual.sum() > 0:
                            accumulate(result_state[store_name][candidate_name].setdefault((horizon, "all"), {}),
                                       "excluding_flagged_stockouts", float(np.abs(observed_signed).sum()),
                                       float(observed_actual.sum()), float(observed_signed.sum()), int(selected.sum()))
                        folds.append({
                            "store": store_name, "outlet": outlet, "candidate": candidate_name,
                            "horizon_days": horizon, "origin": origin.isoformat(),
                            "target_start": target_dates[0].isoformat(), "target_end": target_dates[-1].isoformat(),
                            "period": period, "skus_scored": int(selected.sum()),
                            "actual_units": actual_sum, "predicted_units": float(pred.sum()),
                            "wape": float(errors / actual_sum), "bias": float(signed_sum / actual_sum),
                            "abs_error_units": float(errors),
                            "stockout_flagged_target_product_days": int((future_stockout[:, selected]).sum()),
                            "observed_ex_stockout_wape": float(np.abs(observed_signed).sum() / observed_actual.sum())
                            if observed_actual.sum() > 0 else None,
                        })
            # Compact per-store fold coverage.
            print(store_name, store_meta[store_name])

    metrics = {
        "metadata": metadata,
        "stores": store_meta,
        "results": [],
    }
    for store_name, candidates in sorted(result_state.items()):
        for candidate_name, groups in sorted(candidates.items()):
            for (horizon, period_name), state in sorted(groups.items()):
                metrics["results"].append({
                    "store": store_name, "candidate": candidate_name, "horizonDays": horizon,
                    "period": period_name, **{key: finish(value) for key, value in state.items()},
                })
    (args.output / "sku-backtest-v1-metrics.json").write_text(json.dumps(metrics, indent=2), encoding="utf-8")
    with (args.output / "sku-backtest-v1-folds.csv").open("w", newline="", encoding="utf-8") as file:
        writer = csv.DictWriter(file, fieldnames=list(folds[0]))
        writer.writeheader()
        writer.writerows(folds)
    print(json.dumps({"folds": len(folds), "output": str(args.output)}, indent=2))


if __name__ == "__main__":
    main()
