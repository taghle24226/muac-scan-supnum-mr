"""T8.1 — Python port of §5 vs Kotlin `core`, on the same synthetic cases (gap < 0.5 mm required)."""
import json
import math
import os
import sys
from dataclasses import replace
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
    for c in cases:
        r = pipeline.run_pipeline(keyframes(c))
        k = kotlin[c["id"]]
        assert r["status"] == "success" and r["model"] == k["model"], c["id"]
        assert r["bound_active"] == k["bound_active"]
        for field in ("raw_perimeter_mm", "uncertainty_mm", "a_mm", "b_mm", "fit_residual_mm", "coverage_deg"):
            assert abs(r[field] - k[field]) < 1e-4, (c["id"], field, r[field], k[field])


def test_python_recovers_truth():
    for c in json.loads(CASES.read_text())["cases"]:
        err = pipeline.run_pipeline(keyframes(c))["raw_perimeter_mm"] - c["true_perimeter_mm"]
        assert abs(err) <= (2.5 if "noisy" in c["id"] else 0.5), (c["id"], err)


def test_scale_ramanujan_classify():
    assert abs(pipeline.ramanujan(20, 20) - 2 * math.pi * 20) < 1e-9
    assert abs(pipeline.focal_along((1, 0), 1000, 1200) - 1000) < 1e-9
    assert pipeline.classify(114)["class"] == "SAM" and pipeline.classify(114)["needs_tape_check"]
    assert pipeline.classify(130) == {"class": "NORMAL", "needs_tape_check": False, "incomplete_assessment": False}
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


def test_depth_prefers_core_then_full_raw_before_dense():
    mask = np.zeros((480, 640))
    mask[:, 287:353] = 1
    arm = geometry.arm_frame((320, 100), 1, (320, 380), 1, 480)
    depth = np.full((120, 160), 900, np.uint16)
    conf = np.full_like(depth, 255)
    depth[:, 77:83] = 600

    def sample(raw, dense=None):
        return pipeline.measure_keyframe(mask, arm, 1000, 1000, 0, raw, conf, 610.0, dense_mm=dense)

    assert sample(depth).z_surface_mm == 600
    edges = np.where(depth == 600, 0, depth)
    assert sample(edges, depth).z_surface_mm == 900
    empty = np.zeros_like(depth)
    dense_core = sample(empty, depth)
    assert dense_core.dense_depth and dense_core.z_surface_mm == 600
    assert sample(empty, edges).z_surface_mm == 900


def test_width_uses_refined_masked_depth():
    mask = np.zeros((480, 640))
    mask[:, 287:353] = 1
    mask[234:247] = 0
    mask[234:247, 297:343] = 1
    arm = geometry.arm_frame((320, 100), 1, (320, 380), 1, 480)
    depth = np.full((120, 160), 600, np.uint16)
    key = pipeline.measure_keyframe(mask, arm, 1000, 1000, 0, depth, np.full_like(depth, 255), 1200.0)
    assert abs(key.width_px - 66) < 0.01


def test_card_cylinder_perspective():
    mask = np.zeros((480, 640))
    mask[:, 287:353] = 1
    arm = geometry.arm_frame((320, 100), 1, (320, 380), 1, 480)
    key = pipeline.measure_keyframe(mask, arm, 1000, 1000, 0, mm_per_px=0.65)
    k = 66 / 2000
    circumference = 2 * math.pi * 650 * k * (k + math.sqrt(1 + k * k))
    assert abs(circumference - math.pi * 66 * 0.65 - 4.5) < 0.1
    frames = [replace(key, theta_rad=math.radians(i * 15)) for i in range(6)]
    result = pipeline.run_pipeline(frames, mode="CARD")
    assert abs(result["raw_perimeter_mm"] - circumference) < 0.01


def test_small_and_bound_active_phantoms():
    scale = 92 / pipeline.ramanujan(17, 12)
    for a, b, truth in [(14.324, 14.324, 90), (17 * scale, 12 * scale, 92), (11, 11, 22 * math.pi)]:
        obs = [(t, 2 * math.hypot(a * math.cos(t - 0.3), b * math.sin(t - 0.3)))
               for t in np.linspace(-math.pi / 3, math.pi / 2, 12)]
        fit = pipeline.fit_ellipse(obs)
        assert abs(fit.perimeter_mm - truth) < 0.05
        assert fit.bound_active == (a == 11)
        if fit.bound_active:
            assert fit.perimeter_sigma_mm >= pipeline.UNC.circular_model_penalty_mm


def test_age_oedema_and_limited_fit():
    for age in (5, 60):
        assert pipeline.classify(105, "UNKNOWN", age_months=age)["class"] == "OUT_OF_RANGE"
        result = pipeline.classify(140, "YES", age_months=age)
        assert result == {"class": "SAM", "needs_tape_check": True, "incomplete_assessment": False}
    for age in (6, 59):
        assert pipeline.classify(115, "UNKNOWN", age_months=age) == {
            "class": "INCOMPLETE", "needs_tape_check": True, "incomplete_assessment": True}
        assert pipeline.classify(114.9, "UNKNOWN", age_months=age)["class"] == "SAM"
    assert pipeline.classify(145, limited_fit=True)["needs_tape_check"]


def test_crop_registration_and_invalid_depth_scale():
    raw = np.tile(np.array([600, 900, 900, 900]), (4, 1))
    conf = np.full_like(raw, 255)
    arm = geometry.arm_frame((31, 0), 1, (31, 20), 1, 20)
    mask = np.zeros((20, 100))
    mask[:, 30:33] = 1
    def sample(uv):
        return pipeline.sample_depth_in_mask(raw, conf, mask, arm, 20, depth_uv=uv)
    assert sample((-0.5, 0, 2, 1)) == (600, 4)
    assert sample((0, 0, 0, 1)) == (None, 0)
    mask[:] = 0
    mask[:, 11:14] = 1
    assert sample((-0.5, 0, 2, 1)) == (None, 0)


def test_post_filter_count_and_relative_pivots():
    frames = [pipeline.KeyFrame(300, math.radians(8 * i), mm_per_px=0.1, quality_ok=i < 5) for i in range(10)]
    assert pipeline.run_pipeline(frames)["reason"] == "NOT_ENOUGH_KEYFRAMES"
    for scale in (1e-18, 1e18):
        assert pipeline._solve3(np.diag([scale, scale, scale * 1e-13]), np.ones(3)) is None
        assert np.allclose(pipeline._solve3(np.eye(3) * scale, np.ones(3) * scale), 1)


def test_huber_single_corrupted_width():
    obs = [(t, 2 * math.hypot(24 * math.cos(t - 0.3), 17 * math.sin(t - 0.3)))
           for t in np.linspace(0, math.radians(150), 12)]
    expected = pipeline.ramanujan(24, 17)
    assert abs(pipeline.fit_ellipse(obs).perimeter_mm - expected) < 1e-4
    t, w = obs[5]
    obs[5] = t, w + 10
    fit = pipeline.fit_ellipse(obs)
    assert abs(fit.perimeter_mm - expected) < 0.3
    assert fit.rms_residual_mm < 1.0
