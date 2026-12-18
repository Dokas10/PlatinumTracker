"""Exercise the coverage checker through its command-line interface."""

import json
import subprocess
import sys
from pathlib import Path

import pytest

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "check_coverage.py"


def run_checker(path):
    return subprocess.run(
        [sys.executable, "-B", str(SCRIPT), str(path)],
        capture_output=True,
        text=True,
        check=False,
    )


def report(lines=100, branches=100, total=100):
    return {
        "meta": {"branch_coverage": True},
        "totals": {
            "covered_lines": lines,
            "num_statements": total,
            "covered_branches": branches,
            "num_branches": total,
        },
    }


@pytest.mark.parametrize("delta", [-1, 0, 1], ids=["below", "equal", "above"])
@pytest.mark.parametrize(
    "target,lines,branches",
    [
        ("Lines", 95, 100),
        ("Branches", 100, 90),
        ("Combined", 97, 91),
    ],
)
def test_independent_thresholds(tmp_path, target, lines, branches, delta):
    # A single count must be decisive even below floating-point precision.
    scale = 10**16
    lines *= 2 * scale
    branches *= scale
    if target == "Lines":
        lines += delta
    else:
        branches += delta
    data = report(lines, branches, 100 * scale)
    data["totals"]["num_statements"] = 200 * scale
    path = tmp_path / "coverage.json"
    path.write_text(json.dumps(data), encoding="utf-8")

    result = run_checker(path)
    assert result.returncode == (1 if delta < 0 else 0)
    output = result.stdout.splitlines()
    assert len(output) == 3
    for row, name in zip(output, ("Lines", "Branches", "Combined")):
        assert row.startswith(f"{name}:")
        assert row.endswith("FAIL" if name == target and delta < 0 else "PASS")


@pytest.mark.parametrize(
    "content",
    [None, "{", "[]", "{}", '{"meta": []}', '{"meta": {"branch_coverage": true}}'],
)
def test_missing_or_malformed_report(tmp_path, content):
    path = tmp_path / "coverage.json"
    if content is not None:
        path.write_text(content, encoding="utf-8")
    result = run_checker(path)
    assert result.returncode == 2
    assert "Invalid coverage report" in result.stderr


@pytest.mark.parametrize(
    "section,key,value",
    [
        ("meta", "branch_coverage", False),
        ("meta", "branch_coverage", 1),
        ("meta", "branch_coverage", None),
        ("totals", "covered_lines", None),
        ("totals", "num_branches", None),
        ("totals", "covered_lines", -1),
        ("totals", "covered_branches", True),
        ("totals", "num_statements", 100.0),
        ("totals", "num_branches", "100"),
        ("totals", "num_statements", 0),
        ("totals", "num_branches", 0),
        ("totals", "covered_lines", 101),
        ("totals", "covered_branches", 101),
        ("totals", "missing_lines", 1),
        ("totals", "missing_branches", 1),
    ],
)
def test_invalid_fields(tmp_path, section, key, value):
    data = report()
    if value is None:
        del data[section][key]
    else:
        data[section][key] = value
    path = tmp_path / "coverage.json"
    path.write_text(json.dumps(data), encoding="utf-8")
    result = run_checker(path)
    assert result.returncode == 2
    assert key in result.stderr
