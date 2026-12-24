#!/usr/bin/env python3
"""Build the reviewed, PII-free sample dataset used for new Orithos trials.

This is an offline maintenance tool. It only runs SELECT statements against a
source Orithos database and writes a compressed JSON snapshot. The POS service
never reads another tenant at signup: it loads the checked-in snapshot only.

Example (from the POS repository root):

    python scripts/sample-data/export_sample_snapshot.py \
        --env-file .env --vendor-id 152 --outlet-id 205 --source-store-key sca \
        --dataset-version sca-2026-12-24.1 \
        --out pos-api/src/main/resources/sample-data/sca-sample.json.gz

The source store is never modified. Customer, supplier and staff identifiers
are removed; customer and supplier names are replaced with synthetic labels.
Only the recent sales window and the tables needed by catalogue, stock, Sell
and Overview are copied. Integration tokens, credentials, contacts, notes,
receipts, imported Shopfront staging rows and audit/AI history are excluded.
"""

from __future__ import annotations

import argparse
import datetime as dt
import gzip
import hashlib
import io
import json
import os
from decimal import Decimal
from pathlib import Path
from typing import Any, Iterable

import psycopg2
import psycopg2.extras
from dotenv import dotenv_values


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--env-file", default=".env", help="POS .env containing POSTGRESQL_URL")
    parser.add_argument("--vendor-id", type=int, required=True)
    parser.add_argument("--outlet-id", type=int, required=True)
    parser.add_argument("--source-store-key", required=True)
    parser.add_argument("--dataset-version", required=True)
    parser.add_argument("--window-days", type=int, default=60)
    parser.add_argument(
        "--product-scope",
        choices=("full", "recent"),
        default="recent",
        help="recent keeps products sold in the window plus a bounded inactive/zero/negative stock edge set",
    )
    parser.add_argument("--out", required=True)
    parser.add_argument("--timezone", default="Australia/Melbourne")
    return parser.parse_args()


def json_value(value: Any) -> Any:
    if value is None or isinstance(value, (bool, int, str)):
        return value
    if isinstance(value, Decimal):
        return format(value, "f")
    if isinstance(value, (dt.datetime, dt.date, dt.time)):
        return value.isoformat()
    if isinstance(value, (dict, list)):
        return value
    return str(value)


def rows(cur, sql: str, params: Iterable[Any] = ()) -> list[dict[str, Any]]:
    cur.execute(sql, tuple(params))
    return [{key: json_value(value) for key, value in record.items()} for record in cur.fetchall()]


def main() -> int:
    args = parse_args()
    env = dotenv_values(args.env_file)
    url = env.get("POSTGRESQL_URL")
    if not url:
        raise SystemExit("POSTGRESQL_URL is not present in the env file")
    if args.window_days < 1 or args.window_days > 2000:
        raise SystemExit("--window-days must be between 1 and 2000")

    connection = psycopg2.connect(url, connect_timeout=20)
    connection.set_session(readonly=True, autocommit=False)
    cur = connection.cursor(cursor_factory=psycopg2.extras.RealDictCursor)
    try:
        # Refuse to build a snapshot if the two stores do not line up.
        cur.execute("SELECT id, subdomain FROM vendor WHERE id=%s", (args.vendor_id,))
        vendor = cur.fetchone()
        if not vendor:
            raise SystemExit("source vendor not found")
        cur.execute("SELECT COUNT(*) AS n FROM outlet WHERE id=%s AND vendor_id=%s", (args.outlet_id, args.vendor_id))
        if cur.fetchone()["n"] != 1:
            raise SystemExit("source outlet does not belong to the requested vendor")

        cur.execute("SELECT MAX(created_at) AS cutoff FROM sale WHERE outlet_id=%s", (args.outlet_id,))
        cutoff = cur.fetchone()["cutoff"]
        if cutoff is None:
            raise SystemExit("source store has no sales to anchor the snapshot")
        window_start = cutoff - dt.timedelta(days=args.window_days)
        generated_at = dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")

        cur.execute("SELECT MAX(business_date) AS anchor FROM sale WHERE outlet_id=%s AND created_at BETWEEN %s AND %s",
                    (args.outlet_id, window_start, cutoff))
        anchor_business_date = cur.fetchone()["anchor"] or cutoff.date()

        def by_outlet(table: str, columns: str) -> list[dict[str, Any]]:
            return rows(cur, f"SELECT {columns} FROM {table} WHERE outlet_id=%s ORDER BY id", (args.outlet_id,))

        tax_rates = by_outlet("tax_rate", "id, name, amount, is_default, deleted_at")
        payment_methods = by_outlet(
            "payment_method",
            "id, name, type, surcharge, always_open_drawer, always_print, use_rounding, "
            "default_pay_exact, background_colour, text_colour, deleted_at",
        )
        categories = by_outlet("category", "id, name, deleted_at")
        brands = by_outlet("brand", "id, name, deleted_at")
        families = by_outlet("family", "id, name, deleted_at")
        tags = by_outlet("tag", "id, name, deleted_at")
        customer_groups = by_outlet(
            "customer_group",
            "id, name, loyalty_enabled, loyalty_rate, disable_promotions, allow_account_sales, account_limit, "
            "auto_print_receipt, auto_print_parked_receipt, auto_email_receipt, auto_print_payment_receipt, "
            "require_order_reference, credit_terms, deleted_at",
        )
        price_lists = by_outlet(
            "price_list", "id, name, allow_higher_price, allow_discounting_promotions, active"
        )

        # Master data whose free-text identity fields could identify a person:
        # only the non-personal business shape is exported.
        customers = []
        source_customers = by_outlet(
            "customer",
            "id, customer_group_id, loyalty_enabled, loyalty_rate, loyalty_points, disable_promotions, "
            "account_limit, override_customer_group, allow_marketing_emails, deleted_at",
        )
        for index, source in enumerate(source_customers, start=1):
            source["name"] = f"Sample customer {index:02d}"
            source["code"] = f"SAMPLE-C-{index:03d}"
            source["allow_marketing_emails"] = 0
            customers.append(source)

        suppliers = []
        source_suppliers = by_outlet(
            "supplier",
            "id, status, minimum_order_value, maximum_order_value, default_days_until_due, "
            "freight_fixed_cost_per_case, fee_amount, allow_order_below_minimum, deleted_at, lead_time_days",
        )
        for index, source in enumerate(source_suppliers, start=1):
            source["name"] = f"Sample supplier {index:02d}"
            suppliers.append(source)

        sold_product_ids: set[str] = set()
        if args.product_scope == "recent":
            sold_product_ids = {str(r["product_id"]) for r in rows(
                cur,
                "SELECT DISTINCT i.product_id FROM sale s JOIN sale_item i ON i.sale_id=s.id "
                "WHERE s.outlet_id=%s AND s.created_at BETWEEN %s AND %s AND i.product_id IS NOT NULL",
                (args.outlet_id, window_start, cutoff),
            )}

        products = by_outlet(
            "product",
            "id, name, type, status, description, category_id, brand_id, family_id, core_supplier_id, "
            "tax_rate_id, cost_tax_rate_id, cost, case_quantity, case_cost, cost_percentage, track_inventory, "
            "use_scales, use_barcode_templates, use_price_label, prevent_manual_discounts, request_quantity, "
            "request_price, show_shortcuts, abv, volume_ml, region, vintage, align_family, active_name, "
            "temp_product, shopfront_catalog_confirmed, shopfront_managed",
        )
        for product in products:
            # No confirmed-import marker: the sample is not a Shopfront-managed live store.
            # shopfront_managed itself is kept because the source's duplicate product names
            # are allowed by the partial unique index only for those rows.
            product["shopfront_catalog_confirmed"] = None

        if args.product_scope == "recent":
            # Keep a bounded, deterministic set of edge cases for CRUD tests without
            # shipping five thousand unsold products in every signup snapshot.
            inactive_ids = sorted(str(p["id"]) for p in products if p["status"] != "ACTIVE")[:80]
            negative_ids = [str(r["product_id"]) for r in rows(
                cur, "SELECT product_id FROM product_inventory WHERE outlet_id=%s AND source_quantity<0 "
                     "ORDER BY product_id LIMIT 15", (args.outlet_id,)
            )]
            zero_ids = [str(r["product_id"]) for r in rows(
                cur, "SELECT product_id FROM product_inventory WHERE outlet_id=%s AND quantity=0 "
                     "ORDER BY product_id LIMIT 15", (args.outlet_id,)
            )]
            selected_ids = sold_product_ids | set(inactive_ids) | set(negative_ids) | set(zero_ids)
            products = [p for p in products if str(p["id"]) in selected_ids]

        product_prices = by_outlet(
            "product_price", "id, product_id, price_set_id, quantity, price, price_ex"
        )
        product_barcodes = by_outlet(
            "product_barcode", "id, product_id, code, quantity, template_id, promotion_price"
        )
        product_inventory = rows(
            cur,
            "SELECT product_id, quantity, reorder_level, reorder_amount, reorder_limit, max_quantity, "
            "reorder_rounding, on_order, source_quantity FROM product_inventory WHERE outlet_id=%s ORDER BY product_id",
            (args.outlet_id,),
        )
        product_suppliers = by_outlet(
            "product_supplier", "id, product_id, supplier_id, code, minimum_order_quantity"
        )
        product_tags = rows(
            cur,
            "SELECT product_id, tag_id FROM product_tag WHERE outlet_id=%s ORDER BY product_id, tag_id",
            (args.outlet_id,),
        )
        register_ids = [str(r["id"]) for r in rows(
            cur, "SELECT id FROM register WHERE outlet_id=%s ORDER BY id", (args.outlet_id,)
        )]

        product_ids = {str(item["id"]) for item in products}
        price_set_count = sum(1 for item in product_prices if item.get("price_set_id") is not None)
        if price_set_count:
            raise SystemExit("source uses price_set_id; extend the snapshot export before using this store")
        product_prices = [item for item in product_prices if str(item["product_id"]) in product_ids]
        product_barcodes = [item for item in product_barcodes if str(item["product_id"]) in product_ids]
        product_suppliers = [item for item in product_suppliers if str(item["product_id"]) in product_ids]
        product_inventory = [item for item in product_inventory if str(item["product_id"]) in product_ids]
        product_tags = [item for item in product_tags if str(item["product_id"]) in product_ids]

        sales = rows(
            cur,
            "SELECT id, register_id, customer_id, status, account_sale, total_quantity, total_cost, "
            "total_savings, total_discount, total_tax, total_price, outstanding, cashout, total_change, "
            "total_rounding, discount_amount, loyalty_value, created_at, business_date, local_sold_at, "
            "updated_at, stock_applied "
            "FROM sale WHERE outlet_id=%s AND created_at >= %s AND created_at <= %s ORDER BY id",
            (args.outlet_id, window_start, cutoff),
        )
        sale_ids = {str(item["id"]) for item in sales}
        # Join against the exported sale window instead of binding tens of
        # thousands of ids as an array parameter. This stays fast for full-year
        # AI-ready snapshots while producing the same rows.
        sale_items = rows(
            cur,
            "SELECT i.id, i.sale_id, i.product_id, i.quantity, i.case_quantity, i.cost, i.base_price, i.total_price, "
            "i.savings, i.tax, i.tax_rate_id, i.discount_amount, i.loyalty_value, i.refund_of_sale_item_id "
            "FROM sale_item i JOIN sale s ON s.id = i.sale_id AND s.outlet_id = i.outlet_id "
            "WHERE i.outlet_id=%s AND s.outlet_id=%s AND s.created_at >= %s AND s.created_at <= %s ORDER BY i.id",
            (args.outlet_id, args.outlet_id, window_start, cutoff),
        )
        sale_payments = rows(
            cur,
            "SELECT p.id, p.sale_id, p.payment_method_id, p.subtype, p.register_id, p.status, p.amount, p.rounding, "
            "p.cashout, p.process_time, p.cancelled_at FROM sale_payment p "
            "JOIN sale s ON s.id = p.sale_id AND s.outlet_id = p.outlet_id "
            "WHERE p.outlet_id=%s AND s.outlet_id=%s AND s.created_at >= %s AND s.created_at <= %s ORDER BY p.id",
            (args.outlet_id, args.outlet_id, window_start, cutoff),
        )
        # Only lines/payments belonging to exported sales may be present.
        sale_items = [item for item in sale_items if str(item["sale_id"]) in sale_ids]
        sale_payments = [item for item in sale_payments if str(item["sale_id"]) in sale_ids]

        # Strip links to rows outside the chosen window for a self-contained graph.
        sale_item_ids = {str(item["id"]) for item in sale_items}
        for item in sale_items:
            linked = item.get("refund_of_sale_item_id")
            if linked is not None and str(linked) not in sale_item_ids:
                item["refund_of_sale_item_id"] = None

        snapshot = {
            "schema_version": 1,
            "dataset_key": f"{args.source_store_key}-sample",
            "dataset_version": args.dataset_version,
            "source_store_key": args.source_store_key,
            "generated_at": generated_at,
            "snapshot_cutoff": json_value(cutoff),
            "window_start": json_value(window_start),
            "window_days": args.window_days,
            "product_scope": args.product_scope,
            "anchor_business_date": json_value(anchor_business_date),
            "timezone": args.timezone,
            "register_ids": register_ids,
            "tax_rates": tax_rates,
            "payment_methods": payment_methods,
            "categories": categories,
            "brands": brands,
            "families": families,
            "tags": tags,
            "customer_groups": customer_groups,
            "price_lists": price_lists,
            "customers": customers,
            "suppliers": suppliers,
            "products": products,
            "product_prices": product_prices,
            "product_barcodes": product_barcodes,
            "product_inventory": product_inventory,
            "product_suppliers": product_suppliers,
            "product_tags": product_tags,
            "sales": sales,
            "sale_items": sale_items,
            "sale_payments": sale_payments,
        }

        # Fail loudly if any anonymous field smells like a direct contact value.
        serialized = json.dumps(snapshot, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        forbidden = [b"@gmail.", b"@hotmail.", b"@outlook.", b"@yahoo.", b"@icloud."]
        lowered = serialized.lower()
        for needle in forbidden:
            if needle in lowered:
                raise SystemExit(f"Refusing to write snapshot: unexpected email fragment {needle!r}")

        out_path = Path(args.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        buffer = io.BytesIO()
        with gzip.GzipFile(filename="", mode="wb", fileobj=buffer, mtime=0, compresslevel=9) as gz:
            gz.write(serialized)
        out_path.write_bytes(buffer.getvalue())
        summary = {key: len(value) for key, value in snapshot.items() if isinstance(value, list)}
        print(json.dumps({
            "output": str(out_path),
            "bytes": out_path.stat().st_size,
            "sha256": hashlib.sha256(out_path.read_bytes()).hexdigest(),
            "dataset_key": snapshot["dataset_key"],
            "dataset_version": snapshot["dataset_version"],
            "cutoff": snapshot["snapshot_cutoff"],
            "anchor_business_date": snapshot["anchor_business_date"],
            "counts": summary,
        }, indent=2))
        return 0
    finally:
        cur.close()
        connection.rollback()
        connection.close()


if __name__ == "__main__":
    raise SystemExit(main())
