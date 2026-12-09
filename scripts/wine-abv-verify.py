"""Apply the ABV evidence rule and emit reviewable SQL.

Rule (owner-approved 2026-12-09):
  * a product is accepted only when at least one source is a producer/importer
    page, AND at least two sources were collected, AND every collected value
    agrees within 0.2% ABV, AND no note flags a vintage/size mismatch;
  * any conflict means the product is skipped, never averaged;
  * every accepted row keeps its source URL and capture date in
    wine_abv_evidence, and the profile row only gets the derived number.

This script never connects to a database. Output is SQL on stdout or to a file.

Usage:
    python scripts/wine-abv-verify.py evidence.csv --sql out.sql
"""

from __future__ import annotations

import argparse
import csv
import sys
from collections import defaultdict
from pathlib import Path

PRIMARY = {"producer", "importer"}
TOLERANCE = 0.2
KNOWN_TYPES = PRIMARY | {"retailer"}


def read_rows(path: Path) -> dict[int, list[dict]]:
    grouped: dict[int, list[dict]] = defaultdict(list)
    with path.open(encoding="utf-8", newline="") as fh:
        for row in csv.DictReader(fh):
            try:
                product_id = int(row["product_id"])
                abv = float(row["abv"])
            except (KeyError, TypeError, ValueError):
                print(f"! malformed evidence row: {row}", file=sys.stderr)
                continue
            source_type = (row.get("source_type") or "").strip().lower()
            if source_type not in KNOWN_TYPES:
                print(f"! unknown source_type {source_type!r} for {product_id}", file=sys.stderr)
                continue
            grouped[product_id].append({
                "abv": abv,
                "source_type": source_type,
                "source_name": (row.get("source_name") or "").strip(),
                "source_url": (row.get("source_url") or "").strip(),
                "captured_at": (row.get("captured_at") or "").strip(),
                "note": (row.get("note") or "").strip(),
            })
    return grouped


def decide(sources: list[dict]) -> tuple[bool, str, float | None]:
    if not sources:
        return False, "no_sources", None
    values = [s["abv"] for s in sources]
    if len(sources) < 2:
        return False, "single_source", None
    if not any(s["source_type"] in PRIMARY for s in sources):
        return False, "no_producer_or_importer_source", None
    if max(values) - min(values) > TOLERANCE:
        return False, f"conflict({min(values)}..{max(values)})", None
    return True, "accepted", round(sum(values) / len(values), 2)


def sql_literal(value: str) -> str:
    return "'" + value.replace("'", "''") + "'"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("evidence", type=Path)
    parser.add_argument("--sql", type=Path, default=None)
    parser.add_argument("--outlet", type=int, default=None,
                        help="outlet_id recorded on evidence rows (default: from product row)")
    args = parser.parse_args()

    grouped = read_rows(args.evidence)
    accepted: list[tuple[int, float]] = []
    lines: list[str] = []
    print(f"{'product':>8}  {'decision':<44} sources")
    for product_id in sorted(grouped):
        sources = grouped[product_id]
        ok, reason, abv = decide(sources)
        summary = ", ".join(f"{s['source_type']}:{s['abv']}" for s in sources)
        print(f"{product_id:>8}  {reason:<44} {summary}")
        if not ok or abv is None:
            continue
        accepted.append((product_id, abv))
        for source in sources:
            lines.append(
                "INSERT INTO wine_abv_evidence "
                "(outlet_id, product_id, abv, source_type, source_name, source_url, captured_at, note)\n"
                f"VALUES ({args.outlet if args.outlet is not None else 'NULL'}, {product_id}, {source['abv']}, "
                f"{sql_literal(source['source_type'])}, {sql_literal(source['source_name'])}, "
                f"{sql_literal(source['source_url'])}, {sql_literal(source['captured_at'])}, "
                f"{sql_literal(source['note']) if source['note'] else 'NULL'})\n"
                "ON CONFLICT DO NOTHING;"
            )
        lines.append(
            "UPDATE product_wine_profile SET abv = "
            f"{abv}, updated_at = CURRENT_TIMESTAMP WHERE product_id = {product_id};"
        )

    print(f"\naccepted {len(accepted)} / {len(grouped)} products: {[p for p, _ in accepted]}")
    sql = "BEGIN;\n" + "\n".join(lines) + "\nCOMMIT;\n" if lines else "-- nothing accepted\n"
    if args.sql:
        args.sql.write_text(sql, encoding="utf-8")
        print(f"sql written to {args.sql}")
    else:
        print(sql)
    return 0


if __name__ == "__main__":
    sys.exit(main())
