"""Benchmark metrics on synthetic masks whose answers are known. Run: python -m pytest research/tests"""
import os
import sys

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from muac import benchmarks as bm  # noqa: E402


def tapered_arm(h=400, w=300, top=100.0, bottom=60.0):
    """Vertical 'arm' whose width goes linearly from `top` px (y=0) to `bottom` px (y=h)."""
    ys, xs = np.mgrid[0:h, 0:w] + 0.5
    half = (top + (bottom - top) * ys / h) / 2
    return (np.abs(xs - w / 2) <= half).astype(float)


def test_iou_dice_known_overlap():
    a = np.zeros((10, 10), bool); a[:, :5] = True
    b = np.zeros((10, 10), bool); b[:, 2:7] = True
    iou, dice = bm.iou_dice(a, b)
    assert abs(iou - 30 / 70) < 1e-9 and abs(dice - 60 / 100) < 1e-9


def test_boundary_identical_and_shifted():
    m = np.zeros((60, 60), bool); m[10:50, 10:50] = True
    same = bm.boundary_metrics(m, m)
    assert same["boundary_f"] == 1.0 and same["mean_contour_distance_px"] == 0.0
    shifted = np.roll(m, 4, axis=1)
    far = bm.boundary_metrics(m, shifted, tolerance_px=2)
    assert far["boundary_f"] < 0.6


def test_pose_along_axis_error_changes_width():
    mask = tapered_arm()
    base = dict(image_id="img1", model="REF", gt_sx=150, gt_sy=50, gt_ex=150, gt_ey=350, px_per_mm=2.0)
    perfect = dict(base, pred_sx=150, pred_sy=50, pred_ex=150, pred_ey=350)
    down = dict(base, model="SHIFT", pred_sx=150, pred_sy=70, pred_ex=150, pred_ey=370)   # M moves +20 px along u
    across = dict(base, model="ACROSS", pred_sx=160, pred_sy=50, pred_ex=160, pred_ey=350)  # +10 px along n
    rejected = dict(base, model="SHIFT", image_id="img2", rejected=True)
    err = bm.pose_errors(pd.DataFrame([perfect, down, across, rejected]), gt_masks={"img1": mask})
    p, d, a = err.iloc[0], err.iloc[1], err.iloc[2]
    assert abs(p["err_m_px"]) < 1e-9 and abs(p["muac_impact_pct"]) < 1e-6
    assert abs(d["err_m_along_axis_px"] - 20) < 1e-9 and abs(d["err_m_across_axis_px"]) < 1e-9
    assert abs(d["err_m_along_axis_mm"] - 10) < 1e-9
    # width at y=220 vs 200: 100 - 40*220/400 = 78 vs 80 px → −2.5 %
    assert abs(d["muac_impact_pct"] - (-2.5)) < 0.2
    # a sideways shift keeps the section: width unchanged
    assert abs(a["err_m_across_axis_px"] + 10) < 1e-9 or abs(a["err_m_across_axis_px"] - 10) < 1e-9
    assert abs(a["muac_impact_pct"]) < 0.2
    summary = bm.summarize_pose(err).set_index("model")
    assert summary.loc["SHIFT", "n_images"] == 2 and summary.loc["SHIFT", "refusal_rate_pct"] == 50.0


def test_segmentation_width_bias_propagates_to_perimeter():
    gt = tapered_arm(top=80, bottom=80)
    wider = tapered_arm(top=84, bottom=84)  # +4 px everywhere → +5 % width
    samples = [
        bm.SegSample("img1", "REF", gt, gt.copy(), (150, 50), (150, 350), px_per_mm=2.0, reference_muac_mm=130.0),
        bm.SegSample("img1", "WIDE", gt, wider, (150, 50), (150, 350), px_per_mm=2.0, reference_muac_mm=130.0),
        bm.SegSample("img2", "WIDE", gt, None, (150, 50), (150, 350)),
    ]
    err = bm.segmentation_errors(samples)
    ref, wide = err.iloc[0], err.iloc[1]
    assert ref["iou"] == 1.0 and abs(ref["width_err_px"]) < 1e-6
    assert abs(wide["width_err_mm"] - 2.0) < 0.05
    assert abs(wide["perimeter_impact_pct"] - 5.0) < 0.1 and abs(wide["perimeter_impact_mm"] - 6.5) < 0.15
    s = bm.summarize_segmentation(err).set_index("model")
    assert s.loc["WIDE", "refusal_rate_pct"] == 50.0
