"""Check coverage.py JSON totals using exact integer comparisons."""

import argparse
import json
import sys
from pathlib import Path


def count(totals, key):
    value = totals.get(key)
    if type(value) is not int or value < 0:
        raise ValueError(f"totals.{key} must be a nonnegative integer")
    return value


def counts(totals, kind, denominator):
    covered = count(totals, f"covered_{kind}")
    total = count(totals, denominator)
    if total == 0:
        raise ValueError(f"totals.{denominator} must be positive")
    if covered > total:
        raise ValueError(f"covered_{kind} exceeds {denominator}")
    missing = f"missing_{kind}"
    if missing in totals and count(totals, missing) != total - covered:
        raise ValueError(f"{missing} is inconsistent with covered_{kind} and {denominator}")
    return covered, total


def metrics(report):
    if not isinstance(report, dict) or not isinstance(report.get("meta"), dict):
        raise ValueError("expected a JSON object with a meta object")
    if report["meta"].get("branch_coverage") is not True:
        raise ValueError("meta.branch_coverage must be true")
    totals = report.get("totals")
    if not isinstance(totals, dict):
        raise ValueError("expected a totals object")
    lines, statements = counts(totals, "lines", "num_statements")
    branches, possible = counts(totals, "branches", "num_branches")
    return (
        ("Lines", lines, statements, 95),
        ("Branches", branches, possible, 90),
        ("Combined", lines + branches, statements + possible, 95),
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=Path)
    args = parser.parse_args()
    try:
        results = metrics(json.loads(args.report.read_text(encoding="utf-8")))
    except (OSError, ValueError, RecursionError) as error:
        print(f"Invalid coverage report {args.report}: {error}", file=sys.stderr)
        return 2

    failed = False
    for name, covered, total, minimum in results:
        passed = 100 * covered >= minimum * total
        status = "PASS" if passed else "FAIL"
        print(f"{name}: {covered}/{total} (minimum {minimum}%) {status}")
        if not passed:
            failed = True
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
