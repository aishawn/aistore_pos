"""Validate and stage sourced alcohol-product facts without touching POS products."""

from __future__ import annotations

import argparse
import csv
import json
import re
import sys
from datetime import date
from decimal import Decimal, InvalidOperation
from pathlib import Path
from urllib.parse import urlparse


FACT_KEYS = {
    "abv", "vintage", "allergens", "alcohol_free", "barcode", "brand",
    "product_name", "package_ml", "varietal", "wine_type", "region",
    "producer", "color", "style",
}
PROTECTED_FACTS = {"abv", "vintage", "allergens", "alcohol_free"}
OFFICIAL_SOURCES = {"producer", "importer", "label", "authorized"}
IDENTITY_SOURCES = {"producer", "importer", "label", "authorized", "gs1", "open_food_facts"}
INFERRED_FACTS = {"varietal", "wine_type", "color", "style"}
SOURCE_TYPES = IDENTITY_SOURCES | {"inferred"}
EXCLUDED_HOSTS = {"vivino.com", "danmurphys.com.au", "bws.com.au"}


class CandidateValidationError(ValueError):
    pass


def _value_for(fact_key: str, raw: str):
    value = raw.strip()
    if not value:
        raise CandidateValidationError("value is required")
    if fact_key == "abv":
        match = re.fullmatch(r"(<=|<|>=|>|=)?\s*(\d{1,3}(?:\.\d{1,2})?)\s*%?", value)
        if not match:
            raise CandidateValidationError("ABV must be numeric or a threshold such as <0.5%")
        try:
            number = Decimal(match.group(2))
        except InvalidOperation as exc:
            raise CandidateValidationError("ABV must be numeric") from exc
        if number < 0 or number > 100:
            raise CandidateValidationError("ABV must be between 0 and 100")
        if match.group(1) and match.group(1) != "=":
            return {"operator": match.group(1), "value": float(number)}
        return number.normalize()
    if fact_key == "vintage":
        vintage = value.upper()
        if vintage != "NV" and not re.fullmatch(r"(?:19|20)\d{2}", vintage):
            raise CandidateValidationError("vintage must be NV or a four-digit year")
        return vintage
    if fact_key == "alcohol_free":
        normalized = value.lower()
        if normalized not in {"true", "false", "1", "0", "yes", "no"}:
            raise CandidateValidationError("alcohol_free must be a boolean")
        return normalized in {"true", "1", "yes"}
    if fact_key == "package_ml":
        try:
            size = int(value)
        except ValueError as exc:
            raise CandidateValidationError("package_ml must be a positive integer") from exc
        if size <= 0:
            raise CandidateValidationError("package_ml must be a positive integer")
        return size
    if fact_key == "allergens" and value.startswith(("[", '"')):
        try:
            parsed = json.loads(value)
        except json.JSONDecodeError as exc:
            raise CandidateValidationError("allergens JSON is invalid") from exc
        if not isinstance(parsed, (str, list, dict)):
            raise CandidateValidationError("allergens must be text, an array, or an object")
        return parsed
    return value


def read_source_registry(path: Path) -> dict[str, dict[str, str]]:
    registry = {}
    with path.open(encoding="utf-8-sig", newline="") as handle:
        for line, row in enumerate(csv.DictReader(handle), start=2):
            host = (row.get("host") or "").strip().lower().removeprefix("www.").rstrip(".")
            if not host:
                raise CandidateValidationError(f"source registry line {line}: host is required")
            if host in registry:
                raise CandidateValidationError(f"source registry line {line}: duplicate host {host}")
            registry[host] = {key: (value or "").strip() for key, value in row.items() if key != "host"}
    return registry


def _robots_path_allowed(parsed_url, source_record: dict[str, str]) -> bool:
    target = parsed_url.path or "/"
    if parsed_url.query:
        target += "?" + parsed_url.query
    rules: list[tuple[int, bool]] = []

    for field, allowed in (("robots_disallowed_paths", False), ("robots_allowed_paths", True)):
        for raw_rule in (source_record.get(field) or "").split(";"):
            rule = raw_rule.strip()
            if rule and target.startswith(rule):
                rules.append((len(rule), allowed))

    for raw_rule in (source_record.get("robots_disallowed_patterns") or "").split(";"):
        rule = raw_rule.strip()
        if not rule:
            continue
        terminal = rule.endswith("$")
        pattern = rule[:-1] if terminal else rule
        regex = re.escape(pattern).replace(r"\*", ".*")
        if re.match("^" + regex + ("$" if terminal else ""), target):
            rules.append((len(rule.replace("*", "").replace("$", "")), False))

    if not rules:
        return source_record.get("robots_status", "").lower() in {"allowed", "path_allowed"}
    longest = max(length for length, _ in rules)
    return any(allowed for length, allowed in rules if length == longest)


def validate_row(row: dict[str, str], source_registry: dict[str, dict[str, str]] | None = None,
                 collection_mode: str = "manual") -> dict:
    if collection_mode not in {"manual", "automated"}:
        raise CandidateValidationError("collection_mode must be manual or automated")
    try:
        outlet_id = int(row.get("outlet_id", ""))
        product_id = int(row.get("product_id", ""))
    except (TypeError, ValueError) as exc:
        raise CandidateValidationError("outlet_id and product_id must be integers") from exc
    if outlet_id <= 0 or product_id <= 0:
        raise CandidateValidationError("outlet_id and product_id must be positive")

    fact_key = (row.get("fact_key") or "").strip().lower()
    source_type = (row.get("source_type") or "").strip().lower()
    if fact_key not in FACT_KEYS:
        raise CandidateValidationError(f"unsupported fact_key: {fact_key!r}")
    if source_type not in SOURCE_TYPES:
        raise CandidateValidationError(f"unsupported source_type: {source_type!r}")
    if fact_key in PROTECTED_FACTS and source_type not in OFFICIAL_SOURCES:
        raise CandidateValidationError(f"{fact_key} requires a label, producer, importer, or authorized source")
    if source_type == "inferred" and fact_key not in INFERRED_FACTS:
        raise CandidateValidationError(f"inferred source cannot provide {fact_key}")
    if source_type in {"gs1", "open_food_facts"} and fact_key not in {
        "barcode", "brand", "product_name", "package_ml", "producer"
    }:
        raise CandidateValidationError(f"{source_type} may only support product identity fields")

    source_url = (row.get("source_url") or "").strip()
    source_name = (row.get("source_name") or "").strip()
    license_basis = (row.get("license_basis") or "").strip()
    if not source_name:
        raise CandidateValidationError("source_name is required")
    if source_type == "inferred":
        if source_url:
            raise CandidateValidationError("inferred values must not claim an external source URL")
        source_record = {}
    elif source_type == "label" and source_url.startswith("label://"):
        source_record = {}
    else:
        parsed_url = urlparse(source_url)
        if parsed_url.scheme != "https" or not parsed_url.hostname:
            raise CandidateValidationError("external source_url must use HTTPS")
        host = parsed_url.hostname.lower().removeprefix("www.")
        if any(host == excluded or host.endswith("." + excluded) for excluded in EXCLUDED_HOSTS):
            raise CandidateValidationError(f"excluded source domain: {host}")
        registry = source_registry or {}
        source_record = next((record for domain, record in registry.items()
                              if host == domain or host.endswith("." + domain)), None)
        if source_record is None:
            raise CandidateValidationError(f"source domain has not passed access review: {host}")
        if source_record.get("source_type", "").lower() != source_type:
            raise CandidateValidationError(f"source registry classifies {host} as {source_record.get('source_type')!r}")
        if source_record.get("terms_status", "").lower() == "denied":
            raise CandidateValidationError(f"source terms prohibit collection from {host}")
        if not _robots_path_allowed(parsed_url, source_record):
            raise CandidateValidationError(f"robots.txt disallows this path on {host}")
        if collection_mode == "automated":
            if source_record.get("robots_status", "").lower() not in {"allowed", "path_allowed"}:
                raise CandidateValidationError(f"robots policy is not approved for {host}")
            if source_record.get("terms_status", "").lower() != "allowed":
                raise CandidateValidationError(f"terms of service are not approved for {host}")
            if source_record.get("automated_status", "").lower() != "allowed":
                raise CandidateValidationError(f"automated access is not approved for {host}")
        try:
            date.fromisoformat(source_record.get("reviewed_at", ""))
        except ValueError:
            raise CandidateValidationError(f"source access review date is missing for {host}")
    if source_type in {"authorized", "gs1", "open_food_facts"} and not (license_basis or source_record.get("license_basis")):
        raise CandidateValidationError(f"{source_type} requires license_basis")

    captured_at = (row.get("captured_at") or "").strip()
    try:
        date.fromisoformat(captured_at)
    except ValueError:
        raise CandidateValidationError("captured_at must be YYYY-MM-DD")

    return {
        "outlet_id": outlet_id,
        "product_id": product_id,
        "fact_key": fact_key,
        "candidate_value": _value_for(fact_key, row.get("value", "")),
        "source_type": source_type,
        "source_name": source_name,
        "source_url": source_url,
        "collection_method": collection_mode,
        "captured_at": captured_at,
        "market": (row.get("market") or "").strip().upper(),
        "vintage": (row.get("vintage") or "").strip().upper(),
        "lot": (row.get("lot") or "").strip(),
        "license_basis": license_basis or source_record.get("license_basis", ""),
        "evidence_note": (row.get("evidence_note") or row.get("note") or "").strip(),
    }


def _sql_literal(value: str) -> str:
    return "'" + value.replace("'", "''") + "'"


def insert_sql(candidate: dict) -> str:
    raw_value = candidate["candidate_value"]
    value_json = (format(raw_value, "f") if isinstance(raw_value, Decimal)
                  else json.dumps(raw_value, ensure_ascii=False, separators=(",", ":")))
    fields = (
        "outlet_id, product_id, fact_key, candidate_value, source_type, source_name, source_url, "
        "captured_at, collection_method, market, vintage, lot, license_basis, evidence_note, review_status"
    )
    values = (
        f"{candidate['outlet_id']}, {candidate['product_id']}, {_sql_literal(candidate['fact_key'])}, "
        f"{_sql_literal(value_json)}::jsonb, {_sql_literal(candidate['source_type'])}, "
        f"{_sql_literal(candidate['source_name'])}, {_sql_literal(candidate['source_url'])}, "
        f"{_sql_literal(candidate['captured_at'])}::date, {_sql_literal(candidate['collection_method'])}, "
        f"{_sql_literal(candidate['market'])}, "
        f"{_sql_literal(candidate['vintage'])}, {_sql_literal(candidate['lot'])}, "
        f"{_sql_literal(candidate['license_basis'])}, {_sql_literal(candidate['evidence_note'])}, 'pending'"
    )
    return (
        f"INSERT INTO wine_fact_candidate ({fields})\nVALUES ({values})\n"
        "ON CONFLICT (outlet_id, product_id, fact_key, candidate_value, source_url, captured_at, market, vintage, lot)\n"
        "DO NOTHING;"
    )


def read_candidates(path: Path, source_registry: dict[str, dict[str, str]] | None = None,
                    collection_mode: str = "manual") -> tuple[list[dict], list[str]]:
    candidates: list[dict] = []
    errors: list[str] = []
    with path.open(encoding="utf-8-sig", newline="") as handle:
        for line, row in enumerate(csv.DictReader(handle), start=2):
            try:
                candidates.append(validate_row(row, source_registry, collection_mode))
            except CandidateValidationError as exc:
                errors.append(f"line {line}: {exc}")
    return candidates, errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("evidence", type=Path, help="CSV evidence rows; no network or database access")
    parser.add_argument("--sql", required=True, type=Path, help="reviewable staging SQL output")
    parser.add_argument("--source-registry", required=True, type=Path,
                        help="CSV of domains with approved robots and terms review")
    parser.add_argument("--collection-mode", choices=("manual", "automated"), default="manual")
    args = parser.parse_args()

    try:
        source_registry = read_source_registry(args.source_registry)
    except (OSError, CandidateValidationError) as exc:
        parser.error(str(exc))
    candidates, errors = read_candidates(args.evidence, source_registry, args.collection_mode)
    statements = [insert_sql(candidate) for candidate in candidates]
    sql = "BEGIN;\n" + "\n".join(statements) + "\nCOMMIT;\n" if statements else "-- no candidates accepted\n"
    args.sql.parent.mkdir(parents=True, exist_ok=True)
    args.sql.write_text(sql, encoding="utf-8")
    print(f"staged candidates: {len(candidates)}")
    print(f"rejected rows: {len(errors)}")
    print(f"staging SQL: {args.sql}")
    for error in errors:
        print(f"! {error}", file=sys.stderr)
    return 2 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
