#!/usr/bin/env python3
"""Fails if research/muac/config.py diverges from MeasurementConfig.kt (same default values).

Compares every Kotlin `val camelName: Type = number` default that has a snake_case twin in Python.
"""
import re
import sys
from dataclasses import fields
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "research"))
from muac import config as py  # noqa: E402

KT = ROOT / "android/core/src/main/kotlin/mr/supnum/muacscan/core/config/MeasurementConfig.kt"


def snake(name: str) -> str:
    return re.sub(r"(?<!^)(?=[A-Z])", "_", name).lower()


def main() -> int:
    kt = {}
    text = KT.read_text()
    # The standalone ArUco block (app-only, no Python twin) reuses names such as targetCoverageDeg with its own
    # values: it is left out so it cannot shadow the pipeline values compared here.
    text = re.sub(r"data class Standalone\(.*?\n    \)", "", text, flags=re.S)
    for m in re.finditer(r"val (\w+): (?:Double|Int|Long) = ([-\d._e]+)", text):
        kt[snake(m.group(1))] = float(m.group(2).replace("_", ""))
    py_values = {}
    for group in (py.DEFAULT.landmarks, py.DEFAULT.segmentation, py.DEFAULT.geometry):
        for f in fields(group):
            v = getattr(group, f.name)
            if isinstance(v, (int, float)):
                py_values[f.name] = float(v)
    py_values.update({k: float(v) for k, v in py.OBJECT_TEST.items()})
    for group in py.PIPELINE.values():
        for f in fields(group):
            v = getattr(group, f.name)
            if isinstance(v, (int, float)):
                py_values[f.name] = float(v)
    py_values["max_fit_residual_mm"] = py.MAX_FIT_RESIDUAL_MM
    errors = [f"{k}: python={v} kotlin={kt[k]}" for k, v in py_values.items() if k in kt and kt[k] != v]
    missing = [k for k in py_values if k not in kt]
    for e in errors:
        print("MISMATCH", e)
    for k in missing:
        print("NOT IN KOTLIN", k)
    print(f"checked {len(py_values) - len(missing)} values")
    return 1 if errors or missing else 0


if __name__ == "__main__":
    sys.exit(main())
