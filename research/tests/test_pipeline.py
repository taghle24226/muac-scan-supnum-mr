"""T8.1 — Python port of §5 vs Kotlin `core`, on the same synthetic cases (gap < 0.5 mm required)."""
import json
import math
import os
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from muac import geometry, pipeline  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
CASES = ROOT / "android/core/src/test/resources/synthetic_cases.json"
KOTLIN = Path(__file__).parent / "fixtures" / "kotlin_synthetic_results.json"


def keyframes(case):
    return [pipeline.KeyFrame(k["width_px"], k["theta_rad"], k["z_surface_mm"], k["focal_px"], k["reliable_pixels"]) for k in case["keyframes"]]


def test_python_matches_kotlin_on_shared_cases():
    cases = json.loads(CASES.read_text())["cases"]
    kotlin = json.loads(KOTLIN.read_text())
    gaps = []
    for c in cases:
        r = pipeline.run_pipeline(keyframes(c))
        k = kotlin[c["id"]]
        assert r["status"] == "success" and r["model"] == k["model"], c["id"]
        gaps.append(abs(r["raw_perimeter_mm"] - k["raw_perimeter_mm"]))
        assert abs(r["uncertainty_mm"] - k["uncertainty_mm"]) < 0.05, c["id"]
    assert max(gaps) < 0.5, max(gaps)
    assert max(gaps) < 1e-3  # in practice the two implementations agree to the micrometre


def test_python_recovers_truth():
    for c in json.loads(CASES.read_text())["cases"]:
        err = pipeline.run_pipeline(keyframes(c))["raw_perimeter_mm"] - c["true_perimeter_mm"]
        assert abs(err) <= (2.5 if "noisy" in c["id"] else 0.5), (c["id"], err)


def test_scale_ramanujan_classify():
    assert abs(pipeline.ramanujan(20, 20) - 2 * math.pi * 20) < 1e-9
    assert abs(pipeline.focal_along((1, 0), 1000, 1200) - 1000) < 1e-9
    assert pipeline.classify(114)["class"] == "SAM" and pipeline.classify(114)["needs_tape_check"]
    assert pipeline.classify(130) == {"class": "NORMAL", "needs_tape_check": False}
    assert pipeline.classify(140, "YES")["class"] == "SAM"
    assert pipeline.run_pipeline([])["reason"] == "NOT_ENOUGH_KEYFRAMES"
    bad = [pipeline.KeyFrame(400 if i % 2 else 300, math.radians(8 * i), mm_per_px=0.1) for i in range(10)]
    assert pipeline.run_pipeline(bad, "CARD")["reason"] == "INCONSISTENT_WIDTHS"


def test_measure_keyframe_from_mask_and_depth():
    mask = np.zeros((480, 640)); mask[:, 287:353] = 1          # 66 px wide vertical arm
    arm = geometry.arm_frame((320, 100), 1, (320, 380), 1, 480)
    depth = np.full((120, 160), 600, np.uint16); conf = np.full((120, 160), 255, np.uint16)
    kf = pipeline.measure_keyframe(mask, arm, 1000, 1000, 0.3, depth, conf, 610.0)
    assert abs(kf.width_px - 66) < 0.01 and kf.z_surface_mm == 600 and kf.reliable_pixels >= 30
    assert pipeline.measure_keyframe(mask, arm, 1000, 1000, 0, mm_per_px=0.6).mm_per_px == 0.6
