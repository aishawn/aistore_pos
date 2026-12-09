"""Run scripts/audit-wine-profile-coverage.sql without requiring a psql client.

The SQL file stays the single source of truth; this runner only understands the
psql meta-commands that file uses (\\echo, \\if/\\else/\\endif, \\set outlet N)
and binds :outlet as a query parameter. The session is opened read-only.

Usage:
    python scripts/audit-wine-profile-coverage.py            # outlet 87 (SKR)
    python scripts/audit-wine-profile-coverage.py --outlet 1 --outlet 203

Connection string is read from ../.env (POSTGRESQL_URL) or the environment.
Secrets are never printed: only host, port and database name.
"""

from __future__ import annotations

import argparse
import os
import re
import sys
from pathlib import Path
from urllib.parse import urlsplit

try:
    import psycopg2
except ImportError:  # pragma: no cover - environment guidance only
    sys.exit("psycopg2 is required: pip install psycopg2-binary")

HERE = Path(__file__).resolve().parent
REPO = HERE.parent
SQL_FILE = HERE / "audit-wine-profile-coverage.sql"
DEFAULT_OUTLET = 87


def connection_string() -> str:
    for candidate in (REPO / ".env", Path.cwd() / ".env"):
        if candidate.is_file():
            for line in candidate.read_text(encoding="utf-8").splitlines():
                if line.startswith("POSTGRESQL_URL="):
                    return line.split("=", 1)[1].strip().strip('"').strip("'")
    value = os.environ.get("POSTGRESQL_URL")
    if not value:
        sys.exit("POSTGRESQL_URL not found in .env or environment")
    return value


def load_sections(path: Path) -> tuple[list[tuple[str, str]], int]:
    """Split the psql script into (header, statement) pairs."""
    sections: list[tuple[str, str]] = []
    header = ""
    buffer: list[str] = []
    default_outlet = DEFAULT_OUTLET

    def flush() -> None:
        sql = "\n".join(buffer).strip()
        if sql:
            sections.append((header, sql))
        buffer.clear()

    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.rstrip()
        stripped = line.strip()
        if stripped.startswith("\\echo"):
            flush()
            header = stripped[len("\\echo"):].strip().strip("'")
            continue
        if stripped.startswith("\\set"):
            parts = stripped.split()
            if len(parts) >= 3 and parts[1] == "outlet":
                default_outlet = int(parts[2])
            continue
        if stripped.startswith("\\"):
            continue  # \if, \else, \endif and friends
        if stripped.startswith("--"):
            continue
        buffer.append(line)
    flush()
    return sections, default_outlet


def run(outlets: list[int]) -> int:
    sections, default_outlet = load_sections(SQL_FILE)
    if not outlets:
        outlets = [default_outlet]
    dsn = connection_string()
    parsed = urlsplit(dsn)
    print(f"database: {parsed.hostname}:{parsed.port} db={parsed.path.lstrip('/')}")
    conn = psycopg2.connect(dsn, connect_timeout=15)
    conn.set_session(readonly=True, autocommit=True)
    failures = 0
    try:
        with conn.cursor() as cur:
            for outlet in outlets:
                print(f"\n########## outlet {outlet} ##########")
                for header, sql in sections:
                    if header:
                        print(f"\n{header}")
                    if ":outlet" not in sql:
                        try:
                            cur.execute(sql)
                        except Exception as error:  # noqa: BLE001 - report and continue
                            print(f"  ! skipped: {type(error).__name__}: {error}")
                            failures += 1
                            continue
                        _print_rows(cur)
                        continue
                    try:
                        # outlet is an int from argparse, so literal substitution is safe
                        # and avoids psycopg2's %-placeholder parsing inside LIKE patterns.
                        cur.execute(sql.replace(":outlet", str(int(outlet))))
                    except Exception as error:  # noqa: BLE001
                        print(f"  ! failed: {type(error).__name__}: {error}")
                        failures += 1
                        continue
                    _print_rows(cur)
    finally:
        conn.close()
    return 0 if failures == 0 else 1


def _print_rows(cur) -> None:
    columns = [d[0] for d in cur.description or []]
    rows = cur.fetchall()
    if not columns:
        print("  (no result set)")
        return
    widths = [len(c) for c in columns]
    rendered = [[("" if v is None else str(v)) for v in row] for row in rows]
    for row in rendered:
        for i, value in enumerate(row):
            widths[i] = max(widths[i], len(value))
    print("  " + " | ".join(c.ljust(widths[i]) for i, c in enumerate(columns)))
    print("  " + "-+-".join("-" * w for w in widths))
    for row in rendered:
        print("  " + " | ".join(value.ljust(widths[i]) for i, value in enumerate(row)))
    print(f"  ({len(rows)} row{'s' if len(rows) != 1 else ''})")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Read-only wine profile coverage audit.")
    parser.add_argument("--outlet", type=int, action="append", default=[],
                        help="outlet_id; repeat for multiple outlets (default 87)")
    args = parser.parse_args()
    sys.exit(run(args.outlet))
