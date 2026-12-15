"""Same cases as WidthEstimatorTest.kt, to keep the Python port faithful. Run: python -m pytest research/tests"""
import os
import sys

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from muac import geometry  # noqa: E402


def supersampled(w, h, inside, ss=8):
    ys, xs = np.mgrid[0:h, 0:w]
    acc = np.zeros((h, w))
    for j in range(ss):
        for i in range(ss):
            acc += inside(xs + (i + 0.5) / ss, ys + (j + 0.5) / ss)
    return acc / (ss * ss)


def test_binary_rectangle_exact():
    m = np.zeros((200, 120)); m[:, 40:80] = 1
    r = geometry.measure_width(m, (60, 100), (0, 1), (1, 0), 10)
    assert abs(r["width_px"] - 40) < 0.01


def test_antialiased_rectangle_subpixel():
    m = supersampled(110, 160, lambda x, y: (x >= 30.3) & (x <= 71.65), ss=16)
    r = geometry.measure_width(m, (50, 80), (0, 1), (1, 0), 10)
    assert abs(r["width_px"] - (71.65 - 30.3)) < 0.25


def test_outside_returns_none():
    m = np.zeros((100, 100)); m[:, :10] = 1
    assert geometry.measure_width(m, (60, 50), (0, 1), (1, 0), 5) is None


def test_clipped_scan_lines():
    mask = np.ones((50, 50))
    assert geometry.line_width(mask, (25, 25), (1, 0)) is None
    mask[:, 0] = mask[:, 36:] = 0
    assert geometry.line_width(mask, (20, 25), (1, 0)) is None


def test_arm_frame():
    f = geometry.arm_frame((100, 100), 0.9, (100, 300), 0.95, 1000)
    assert np.allclose(f.mid, (100, 200))
    assert geometry.arm_frame((0, 0), 0.45, (0, 500), 0.9, 1000) == "low_visibility"
    assert geometry.arm_frame((0, 0), 0.9, (0, 149), 0.9, 1000) == "arm_too_short"


def test_clean_mask_keeps_component_with_mid():
    m = np.zeros((50, 50), bool); m[10:40, 10:20] = True; m[10:40, 30:45] = True
    out = geometry.clean_mask(m, (15, 25), kernel_px=3)
    assert out[25, 15] and not out[25, 35]


def test_width_follows_fractional_logit_edge():
    x = np.arange(40) + 0.5
    for right in (24.46, 24.54):
        logits = np.tile(2.0 + np.minimum(x - 8.0, right - x), (9, 1))
        clean = logits > 2.0
        soft = geometry.soft_mask_from_logits(logits, clean, logit_threshold=2.0)
        _, _, soft_edge = geometry.line_width(soft, (16, 4.5), (1, 0))
        _, _, binary_edge = geometry.line_width(clean, (16, 4.5), (1, 0))
        assert abs(soft_edge[0] - right) < 0.05
        assert abs(binary_edge[0] - right) > 0.45


def test_soft_mask_excludes_detached_logits_and_preserves_filled_pinholes():
    clean = np.zeros((25, 25), bool)
    clean[6:15, 6:15] = True
    logits = np.where(clean, 40.0, -40.0)
    logits[10, 10] = -40.0
    logits[10, 20] = 40.0
    soft = geometry.soft_mask_from_logits(logits, clean, edge_threshold=0.6)
    assert soft[10, 20] == 0
    assert soft[10, 10] == np.float32(0.601)
    assert soft[10, 15] > 0
    assert soft[15, 15] == 0
