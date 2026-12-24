#!/usr/bin/env python3
"""Read-only DB reconciliation for the diversity-question live results.

Compares every product ranking, product-revenue ranking, category ranking and
quantity-series result with an independent SQL aggregate over the reporting
view. No business rows are written.
"""
import argparse
import json
import os
from pathlib import Path

import psycopg


GROUPS = [
    {"啤酒", "beer", "beers", "ale", "ales", "lager", "lagers"},
    {"红酒", "红葡萄酒", "red wine", "red wines"},
    {"白葡萄酒", "white wine", "white wines"},
    {"葡萄酒", "wine", "wines", "red wine", "red wines", "white wine", "white wines",
     "sparkling", "sparkling wine", "sparkling wines", "champagne", "prosecco"},
    {"威士忌", "whisky", "whiskies", "whiskey", "whiskeys"},
    {"苹果酒", "cider", "ciders"},
    {"零食", "snack", "snacks", "chips", "crisps", "nuts", "peanuts", "cashews",
     "chocolate", "lollies", "candy"},
    {"薯片", "chips", "crisps"},
    {"饮料", "软饮", "软饮料", "soft drink", "soft drinks", "softdrink", "softdrinks",
     "soda", "sodas", "sprite", "sprites", "lemonade", "mineral water"},
    {"可乐", "cola", "colas", "coke", "cokes", "coca", "coca cola", "coca-cola"},
    {"烈酒", "洋酒", "spirit", "spirits", "liquor", "liquors"},
]


def category_terms(raw):
    token = (raw or "").strip().lower()
    for group in GROUPS:
        if token in group:
            return sorted(group)
    return [raw.strip()] if raw and raw.strip() else []


def category_predicate(raw, params):
    terms = category_terms(raw)
    if not terms:
        return ""
    parts = []
    for term in terms:
        parts.append("(p.category_name ILIKE %s OR p.name ILIKE %s)")
        like = f"%{term}%"
        params.extend([like, like])
    return " AND (" + " OR ".join(parts) + ")"


def rows_equal(actual, expected):
    if len(actual) != len(expected):
        return False
    for got, want in zip(actual, expected):
        if str(got.get("id", "")) != str(want["id"]):
            return False
        if got.get("name") != want["name"]:
            return False
        if int(float(got.get("units_sold", -1))) != int(want["units_sold"]):
            return False
        if abs(float(got.get("sales_amount", -1)) - float(want["sales_amount"])) > 0.011:
            return False
    return True


def reconcile_store(conn, store_result, outlet_id):
    checked = 0
    failures = []
    by_kind = {}
    with conn.cursor() as cur:
        for result in store_result["results"]:
            response = result["turns"][-1]["response"] or {}
            intent = response.get("intent")
            table_rows = (response.get("table") or {}).get("rows") or []
            slots = response.get("slots") or {}
            if intent in {"report_top_product", "report_top_product_revenue"}:
                by_revenue = intent == "report_top_product_revenue"
                order = ("SUM(si.amount) DESC, SUM(si.qty) DESC, p.name" if by_revenue
                         else "SUM(si.qty) DESC, SUM(si.amount) DESC, p.name")
                sql = f"""
                    SELECT p.id, p.name, SUM(si.qty)::bigint AS units_sold,
                           ROUND(SUM(si.amount), 2)::float8 AS sales_amount
                    FROM ai_rpt_sale_item si
                    JOIN ai_rpt_product p ON p.id = si.product_id AND p.outlet_id = si.outlet_id
                    WHERE si.outlet_id = %s AND p.outlet_id = %s
                      AND si.business_date >= %s AND si.business_date <= %s
                """
                params = [outlet_id, outlet_id, response.get("reportPeriodFrom"), response.get("reportPeriodTo")]
                sql += category_predicate(slots.get("category"), params)
                sql += f" GROUP BY p.id, p.name ORDER BY {order} LIMIT %s"
                params.append(int(slots.get("limit") or 10))
                cur.execute(sql, params)
                expected = [
                    {"id": str(row[0]), "name": row[1], "units_sold": int(row[2]), "sales_amount": float(row[3])}
                    for row in cur.fetchall()
                ]
                checked += 1
                kind = "product_revenue_ranking" if by_revenue else "product_unit_ranking"
                by_kind[kind] = by_kind.get(kind, 0) + 1
                if not rows_equal(table_rows, expected):
                    failures.append({"id": result["id"], "kind": kind, "expected": expected, "actual": table_rows})
            elif intent == "report_qty":
                params = [outlet_id, outlet_id, response.get("reportPeriodFrom"), response.get("reportPeriodTo")]
                sql = """
                    SELECT si.business_date::text AS date, SUM(si.qty)::bigint AS qty
                    FROM ai_rpt_sale_item si
                    JOIN ai_rpt_product p ON p.id = si.product_id AND p.outlet_id = si.outlet_id
                    WHERE si.outlet_id = %s AND p.outlet_id = %s
                      AND si.business_date >= %s AND si.business_date <= %s
                """
                sql += category_predicate(slots.get("category"), params)
                sql += " GROUP BY si.business_date ORDER BY si.business_date LIMIT 366"
                cur.execute(sql, params)
                expected = [{"date": row[0], "qty": int(row[1])} for row in cur.fetchall()]
                actual = [{"date": row["date"], "qty": int(float(row["qty"]))} for row in table_rows]
                checked += 1
                kind = "quantity_series"
                by_kind[kind] = by_kind.get(kind, 0) + 1
                if actual != expected:
                    failures.append({"id": result["id"], "kind": kind, "expected": expected, "actual": actual})
            elif intent == "report_top_category":
                params = [outlet_id, outlet_id, response.get("reportPeriodFrom"), response.get("reportPeriodTo")]
                cur.execute("""
                    SELECT COALESCE(NULLIF(BTRIM(p.category_name), ''), 'Uncategorised') AS category,
                           SUM(si.qty)::bigint AS units_sold,
                           ROUND(SUM(si.amount), 2)::float8 AS sales_amount,
                           COUNT(DISTINCT si.product_id)::bigint AS products_sold
                    FROM ai_rpt_sale_item si
                    JOIN ai_rpt_product p ON p.id = si.product_id AND p.outlet_id = si.outlet_id
                    WHERE si.outlet_id = %s AND p.outlet_id = %s
                      AND si.business_date >= %s AND si.business_date <= %s
                    GROUP BY p.category_id, COALESCE(NULLIF(BTRIM(p.category_name), ''), 'Uncategorised')
                    ORDER BY SUM(si.qty) DESC, SUM(si.amount) DESC, category
                    LIMIT 10
                """, params)
                expected = [
                    {"category": row[0], "units_sold": int(row[1]), "sales_amount": float(row[2]),
                     "products_sold": int(row[3])}
                    for row in cur.fetchall()
                ]
                actual = [
                    {"category": row["category"], "units_sold": int(float(row["units_sold"])),
                     "sales_amount": round(float(row["sales_amount"]), 2),
                     "products_sold": int(float(row["products_sold"]))}
                    for row in table_rows
                ]
                checked += 1
                kind = "category_ranking"
                by_kind[kind] = by_kind.get(kind, 0) + 1
                if actual != expected:
                    failures.append({"id": result["id"], "kind": kind, "expected": expected, "actual": actual})
    return {"checked": checked, "passed": checked - len(failures), "byKind": by_kind, "failures": failures}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--demo", required=True)
    parser.add_argument("--skr", required=True)
    parser.add_argument("--env-file", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    env = {}
    for line in Path(args.env_file).read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, value = line.split("=", 1)
            env[key.strip()] = value.strip().strip('"').strip("'")
    conn = psycopg.connect(env["POSTGRESQL_URL"], connect_timeout=10)
    report = {}
    try:
        with conn.cursor() as cur:
            cur.execute("""
                SELECT v.subdomain, o.id
                FROM vendor v JOIN outlet o ON o.vendor_id = v.id
                WHERE v.subdomain IN ('demo', 'skr')
                ORDER BY v.subdomain, o.id
            """)
            outlets = {}
            for subdomain, outlet_id in cur.fetchall():
                if subdomain in outlets:
                    raise RuntimeError(f"Multiple outlets for {subdomain}; pass an explicit mapping")
                outlets[subdomain] = outlet_id
        for subdomain, path in (("demo", args.demo), ("skr", args.skr)):
            if subdomain not in outlets:
                raise RuntimeError(f"Missing outlet for {subdomain}")
            store = json.loads(Path(path).read_text(encoding="utf-8"))
            store_result = store.get("skr") or store.get("demo") or store
            report[subdomain] = reconcile_store(conn, store_result, outlets[subdomain])
    finally:
        conn.close()
    report["total"] = sum(store["checked"] for store in report.values() if isinstance(store, dict))
    report["passed"] = sum(store["passed"] for store in report.values() if isinstance(store, dict))
    Path(args.output).write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False))
    if report["passed"] != report["total"]:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
