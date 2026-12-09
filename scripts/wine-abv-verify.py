"""Convert ABV evidence rows into pending, review-only fact candidates.

This command never connects to a database and never emits UPDATE statements.
Rows from prohibited or unapproved source types are rejected by the shared
candidate validator; accepted rows only insert into wine_fact_candidate.

Usage:
    python scripts/wine-abv-verify.py evidence.csv --outlet 87 --sql out.sql
"""

from __future__ import annotations

import argparse
import csv
import sys
from pathlib import Path

from wine_fact_candidates import CandidateValidationError, insert_sql, read_source_registry, validate_row


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("evidence", type=Path)
    parser.add_argument("--outlet", required=True, type=int)
    parser.add_argument("--sql", required=True, type=Path)
    parser.add_argument("--source-registry", required=True, type=Path)
    parser.add_argument("--collection-mode", choices=("manual", "automated"), default="manual")
    args = parser.parse_args()

    try:
        source_registry = read_source_registry(args.source_registry)
    except (OSError, CandidateValidationError) as exc:
        parser.error(str(exc))

    candidates: list[dict] = []
    errors: list[str] = []
    with args.evidence.open(encoding="utf-8-sig", newline="") as handle:
        for line, row in enumerate(csv.DictReader(handle), start=2):
            staged = {
                "outlet_id": args.outlet,
                "product_id": row.get("product_id", ""),
                "fact_key": "abv",
                "value": row.get("abv", ""),
                "source_type": row.get("source_type", ""),
                "source_name": row.get("source_name", ""),
                "source_url": row.get("source_url", ""),
                "captured_at": row.get("captured_at", ""),
                "market": row.get("market", ""),
                "vintage": row.get("vintage", ""),
                "lot": row.get("lot", ""),
                "license_basis": row.get("license_basis", ""),
                "evidence_note": row.get("note", ""),
            }
            try:
                candidates.append(validate_row(staged, source_registry, args.collection_mode))
            except CandidateValidationError as exc:
                errors.append(f"line {line}: {exc}")

    statements = [insert_sql(candidate) for candidate in candidates]
    sql = "BEGIN;\n" + "\n".join(statements) + "\nCOMMIT;\n" if statements else "-- no candidates accepted\n"
    args.sql.parent.mkdir(parents=True, exist_ok=True)
    args.sql.write_text(sql, encoding="utf-8")
    print(f"pending ABV candidates: {len(candidates)}")
    print(f"rejected rows: {len(errors)}")
    print(f"staging SQL: {args.sql}")
    for error in errors:
        print(f"! {error}", file=sys.stderr)
    return 2 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
