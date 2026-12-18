"""Audit a fixed read-only forecast snapshot before using it for model work.

The export format is the one written by
``scripts/ai-eval/fetch-skr-forecast-readonly.mjs``.  This command never
connects to a store or database and never changes forecast inputs.  It reports
whether the snapshot can distinguish real zero demand from missing data,
closed trading days and unavailable stock, instead of silently treating all
of those as zero sales.
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
from typing import Any


def _number(value: Any) -> float | None:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return None
    number = float(value)
    return number if math.isfinite(number) else None


def _declared(data_quality: dict[str, Any], key: str) -> str:
    value = data_quality.get(key)
    return str(value) if value is not None else "NOT_DECLARED"


def _series_audit(series: Any, index: int) -> dict[str, Any]:
    if not isinstance(series, dict):
        raise ValueError(f"series[{index}] must be an object")
    dates = series.get("dates")
    units = series.get("units")
    if not isinstance(dates, list) or not isinstance(units, list) or len(dates) != len(units):
        raise ValueError(f"series[{index}] must have aligned dates and units")
    if not dates:
        raise ValueError(f"series[{index}] has no observations")

    values: list[float] = []
    invalid_values = 0
    negative_values = 0
    for value in units:
        number = _number(value)
        if number is None:
            invalid_values += 1
            continue
        if number < 0:
            negative_values += 1
        values.append(number)

    flags = series.get("stockoutFlags")
    if flags is None:
        flags = []
    if not isinstance(flags, list):
        raise ValueError(f"series[{index}].stockoutFlags must be a list")
    flags = [bool(value) for value in flags]
    if flags and len(flags) != len(units):
        raise ValueError(f"series[{index}].stockoutFlags must align with units")
    if any(not isinstance(value, bool) for value in series.get("stockoutFlags") or []):
        raise ValueError(f"series[{index}].stockoutFlags must contain booleans")

    quality = series.get("stockoutDataQuality")
    if flags and not quality:
        stockout_status = "QUALITY_NOT_DECLARED"
    elif flags:
        stockout_status = str(quality)
    else:
        stockout_status = "UNAVAILABLE"

    zero_days = sum(value == 0 for value in values)
    return {
        "productId": series.get("productId"),
        "observations": len(units),
        "dateFrom": dates[0],
        "dateTo": dates[-1],
        "zeroSalesDays": zero_days,
        "zeroSalesRate": zero_days / len(units) if units else None,
        "invalidUnits": invalid_values,
        "negativeUnits": negative_values,
        "stockoutFlagsProvided": bool(flags),
        "stockoutDays": sum(flags),
        "stockoutStatus": stockout_status,
    }


def _all_products_zero_days(series: list[dict[str, Any]]) -> list[str]:
    observed: dict[str, list[float | None]] = {}
    for item in series:
        dates = item.get("dates")
        units = item.get("units")
        if not isinstance(dates, list) or not isinstance(units, list):
            continue
        for day, value in zip(dates, units):
            observed.setdefault(str(day), []).append(_number(value))

    result: list[str] = []
    for day in sorted(observed):
        values = observed[day]
        # A day with no reported units is not evidence of zero demand.
        if values and all(value is not None for value in values) and sum(values) == 0:
            result.append(day)
    return result


def _revenue_audit(sales_daily: Any) -> dict[str, Any]:
    if sales_daily is None:
        return {
            "status": "UNAVAILABLE",
            "rows": 0,
            "rowsWithRevenue": 0,
            "rowsWithUnitsButNoRevenue": 0,
            "negativeRevenueRows": 0,
            "unitShareWithRevenue": None,
        }
    if not isinstance(sales_daily, list):
        raise ValueError("salesDaily must be a list")

    rows = 0
    with_revenue = 0
    units_with_revenue = 0.0
    units_total = 0.0
    missing_revenue = 0
    negative_revenue = 0
    for row in sales_daily:
        if not isinstance(row, dict):
            continue
        rows += 1
        units = _number(row.get("units")) or 0.0
        units_total += max(0.0, units)
        revenue = _number(row.get("revenue"))
        if revenue is None:
            missing_revenue += 1 if units > 0 else 0
            continue
        with_revenue += 1
        units_with_revenue += max(0.0, units)
        if revenue < 0:
            negative_revenue += 1
    return {
        "status": "AVAILABLE" if rows and with_revenue else "UNAVAILABLE",
        "rows": rows,
        "rowsWithRevenue": with_revenue,
        "rowsWithUnitsButNoRevenue": missing_revenue,
        "negativeRevenueRows": negative_revenue,
        "unitShareWithRevenue": units_with_revenue / units_total if units_total else None,
    }


def audit_snapshot(snapshot: dict[str, Any]) -> dict[str, Any]:
    """Return a deterministic data-quality report without changing the input."""
    series = snapshot.get("series")
    if not isinstance(series, list) or not series:
        raise ValueError("snapshot must contain at least one series")

    series_rows = [_series_audit(item, index) for index, item in enumerate(series)]
    declared = snapshot.get("dataQuality")
    data_quality = declared if isinstance(declared, dict) else {}
    all_zero_days = _all_products_zero_days(series)
    revenue = _revenue_audit(snapshot.get("salesDaily"))
    stockout_values = {item["stockoutStatus"] for item in series_rows}

    blockers: list[dict[str, str]] = []
    warnings: list[dict[str, str]] = []

    if _declared(data_quality, "stockoutHistory") != "AVAILABLE":
        blockers.append({
            "code": "STOCKOUT_HISTORY_UNAVAILABLE",
            "detail": "Zero sales cannot be separated from days the product could not be sold.",
        })
    elif any(value in {"UNAVAILABLE", "QUALITY_NOT_DECLARED"} for value in stockout_values):
        blockers.append({
            "code": "STOCKOUT_HISTORY_UNVERIFIED",
            "detail": "Some series carry no trustworthy stockout labels.",
        })

    if _declared(data_quality, "zeroSalesDays") != "AVAILABLE":
        blockers.append({
            "code": "ZERO_SALES_DAY_COMPLETENESS_UNKNOWN",
            "detail": "A zero-filled calendar day may mean no demand, no import or no trading.",
        })

    # The current export has no open/closed calendar or holiday field.  All-zero
    # dates are therefore ambiguous; they must not be promoted as zero demand.
    blockers.append({
        "code": "TRADING_CALENDAR_NOT_REPRESENTED",
        "detail": "The snapshot has no open/closed calendar; all-zero days are not identifiable as closures.",
    })

    if revenue["status"] != "AVAILABLE":
        warnings.append({
            "code": "REVENUE_HISTORY_UNAVAILABLE",
            "detail": "Sales value cannot be forecast or reconciled from this snapshot.",
        })
    elif revenue["rowsWithUnitsButNoRevenue"]:
        warnings.append({
            "code": "REVENUE_ROWS_INCOMPLETE",
            "detail": f"{revenue['rowsWithUnitsButNoRevenue']} sales rows have units but no revenue value.",
        })

    promotions = _declared(data_quality, "promotions")
    if promotions != "AVAILABLE":
        warnings.append({
            "code": "PROMOTION_HISTORY_UNAVAILABLE",
            "detail": f"Promotion history is {promotions}; promotional lift cannot be measured.",
        })

    if revenue["status"] == "AVAILABLE":
        warnings.append({
            "code": "PRICE_HISTORY_DERIVED_ONLY",
            "detail": "Only revenue/units can be derived; list price, discount and future price plans are absent.",
        })

    for item in series_rows:
        if item["invalidUnits"] or item["negativeUnits"]:
            warnings.append({
                "code": "INVALID_SALES_VALUE",
                "detail": f"productId={item['productId']} has invalid={item['invalidUnits']} negative={item['negativeUnits']}.",
            })

    unit_gate = "BLOCKED" if blockers else "READY_FOR_REVIEW"
    revenue_gate = (
        "BLOCKED"
        if unit_gate == "BLOCKED" or revenue["status"] != "AVAILABLE" or promotions != "AVAILABLE"
        else "READY_FOR_REVIEW"
    )
    return {
        "status": "COMPLETED",
        "readOnly": True,
        "snapshot": {
            "schemaVersion": snapshot.get("schemaVersion"),
            "source": snapshot.get("source"),
            "sourceVersion": snapshot.get("sourceVersion"),
            "timezone": snapshot.get("timezone"),
            "period": snapshot.get("period"),
        },
        "declaredDataQuality": data_quality,
        "series": series_rows,
        "observation": {
            "seriesCount": len(series_rows),
            "allProductsZeroDays": all_zero_days,
            "allProductsZeroDayCount": len(all_zero_days),
        },
        "revenue": revenue,
        "findings": {"blockers": blockers, "warnings": warnings},
        "promotionGate": {
            "unitSalesModel": unit_gate,
            "revenueModel": revenue_gate,
        },
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("snapshot", nargs="?", default="reports/ai-forecast-snapshot.json")
    parser.add_argument("output", nargs="?", default="reports/ai-forecast-data-audit.json")
    args = parser.parse_args(argv)

    snapshot_path = Path(args.snapshot)
    snapshot = json.loads(snapshot_path.read_text(encoding="utf-8"))
    report = audit_snapshot(snapshot)
    report["sourceSnapshot"] = str(snapshot_path)
    output_path = Path(args.output)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps({
        "status": report["status"],
        "seriesCount": report["observation"]["seriesCount"],
        "allProductsZeroDayCount": report["observation"]["allProductsZeroDayCount"],
        "blockers": [item["code"] for item in report["findings"]["blockers"]],
        "warnings": [item["code"] for item in report["findings"]["warnings"]],
        "promotionGate": report["promotionGate"],
        "output": str(output_path),
    }, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
