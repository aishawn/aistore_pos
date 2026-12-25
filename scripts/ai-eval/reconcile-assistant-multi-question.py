#!/usr/bin/env python3
"""Independent read-only SQL reconciliation for compound-turn ranking and quantity answers.

Reads only the recorded Demo/SKR evaluation JSON and runs SELECT aggregates against the
reporting views. No business row is written. Sales/AOV parts are also reconciled by the
production runner against the native overview API; this script adds independent coverage
for product rankings (including contextual category/limit follow-ups) and quantity series.
"""
import argparse
import json
from pathlib import Path

import psycopg


CATEGORY_GROUPS = [
    {"啤酒", "beer", "beers", "ale", "ales", "lager", "lagers"},
    {"红酒", "红葡萄酒", "red wine", "red wines"},
    {"白葡萄酒", "white wine", "white wines"},
    {"葡萄酒", "wine", "wines", "red wine", "red wines", "white wine", "white wines",
     "sparkling", "sparkling wine", "sparkling wines", "champagne", "prosecco"},
    {"威士忌", "whisky", "whiskies", "whiskey", "whiskeys"},
    {"苹果酒", "cider", "ciders"},
    {"零食", "snack", "snacks", "chips", "crisps", "nuts", "peanuts", "cashews",
     "chocolate", "lollies", "candy"},
    {"饮料", "软饮", "软饮料", "soft drink", "soft drinks", "softdrink", "softdrinks",
     "soda", "sodas", "sprite", "sprites", "lemonade", "mineral water"},
    {"烈酒", "洋酒", "spirit", "spirits", "liquor", "liquors"},
]


def category_terms(raw):
    token = (raw or "").strip().lower()
    for group in CATEGORY_GROUPS:
        if token in group:
            return sorted(group)
    return [raw.strip()] if raw and raw.strip() else []


def category_predicate(raw, params):
    parts = []
    for term in category_terms(raw):
        like = f"%{term}%"
        params.extend([like, like])
        parts.append("(p.category_name ILIKE %s OR p.name ILIKE %s)")
    return " AND (" + " OR ".join(parts) + ")" if parts else ""


def same_ranking(actual, expected):
    if len(actual) != len(expected):
        return False
    for got, want in zip(actual, expected):
        if str(got.get("id")) != str(want["id"]) or got.get("name") != want["name"]:
            return False
        if int(float(got.get("units_sold", -1))) != int(want["units_sold"]):
            return False
        if abs(float(got.get("sales_amount", -1)) - float(want["sales_amount"])) > 0.011:
            return False
    return True


def reconcile_store(conn, store, outlet_id):
    checked = 0
    by_kind = {}
    failures = []
    with conn.cursor() as cur:
        for evaluation in store["results"]:
            response = (evaluation.get("turn") or {}).get("response") or {}
            # Single-question responses carry the same report fields at top level;
            # compound responses expose one independent report per part.
            for part in response.get("parts") or [response]:
                intent = part.get("intent")
                rows = (part.get("table") or {}).get("rows") or []
                slots = part.get("slots") or {}
                if intent in {"report_top_product", "report_top_product_revenue"}:
                    by_revenue = intent == "report_top_product_revenue"
                    order = ("SUM(si.amount) DESC, SUM(si.qty) DESC, p.name" if by_revenue
                             else "SUM(si.qty) DESC, SUM(si.amount) DESC, p.name")
                    params = [outlet_id, outlet_id, part.get("reportPeriodFrom"), part.get("reportPeriodTo")]
                    sql = f"""
                        SELECT p.id, p.name, SUM(si.qty)::bigint AS units_sold,
                               ROUND(SUM(si.amount), 2)::float8 AS sales_amount
                        FROM ai_rpt_sale_item si
                        JOIN ai_rpt_product p ON p.id = si.product_id AND p.outlet_id = si.outlet_id
                        WHERE si.outlet_id = %s AND p.outlet_id = %s
                          AND si.business_date >= %s AND si.business_date <= %s
                    """
                    sql += category_predicate(slots.get("category"), params)
                    sql += f" GROUP BY p.id, p.name ORDER BY {order} LIMIT %s"
                    params.append(int(slots.get("limit") or 10))
                    cur.execute(sql, params)
                    expected = [
                        {"id": str(row[0]), "name": row[1], "units_sold": int(row[2]), "sales_amount": float(row[3])}
                        for row in cur.fetchall()
                    ]
                    kind = "product_revenue_ranking" if by_revenue else "product_unit_ranking"
                    if not same_ranking(rows, expected):
                        failures.append({"caseId": evaluation["id"], "part": part.get("index"), "kind": kind,
                                         "expected": expected, "actual": rows})
                    checked += 1
                    by_kind[kind] = by_kind.get(kind, 0) + 1
                elif intent == "report_qty":
                    params = [outlet_id, outlet_id, part.get("reportPeriodFrom"), part.get("reportPeriodTo")]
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
                    actual = [{"date": row["date"], "qty": int(float(row["qty"]))} for row in rows]
                    if actual != expected:
                        failures.append({"caseId": evaluation["id"], "part": part.get("index"), "kind": "quantity_series",
                                         "expected": expected, "actual": actual})
                    checked += 1
                    by_kind["quantity_series"] = by_kind.get("quantity_series", 0) + 1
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
            store = json.loads(Path(path).read_text(encoding="utf-8"))
            report[subdomain] = reconcile_store(conn, store, outlets[subdomain])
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
