"""Monte Carlo of the standalone ArUco measurement on synthetic scenes (no device, no real image).

Noise model (assumptions to check physically): marker corners 0.2 px (sub-pixel detector), silhouette edges 0.5 px
(MobileSAM boundary), shoulder/elbow 8 px (pose detector), focal length known to ±1 % (factory calibration).
For each condition: bias, MAE, RMSE, p95 of the perimeter error and rejection rate.

    research/.venv/bin/python research/scripts/aruco_standalone_montecarlo.py --trials 200 \
        --out docs/pre_anthrovision/preuves/aruco_standalone_montecarlo.csv
"""
from __future__ import annotations

import argparse
import csv
import math
import sys
from dataclasses import replace
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from muac.aruco_standalone import PHONE, Scene, card_scale_width_mm, measure, synthetic_views  # noqa: E402

CONDITIONS = [
    # name, scene, focal error
    ("ellipse_125_card_coplanar", Scene(), 0.0),
    ("ellipse_125_card_30mm_behind", Scene(arm_z_mm=30.0), 0.0),
    ("ellipse_125_card_30mm_front", Scene(arm_z_mm=-30.0), 0.0),
    ("circle_115", Scene(a_mm=18.3, b_mm=18.3), 0.0),
    ("circle_125", Scene(a_mm=19.9, b_mm=19.9), 0.0),
    ("ellipse_115_flat", Scene(a_mm=21.0, b_mm=15.0, phi_rad=1.2), 0.0),
    ("distance_500", Scene(distance_mm=500.0), 0.0),
    ("distance_700", Scene(distance_mm=700.0), 0.0),
    ("coverage_40", Scene(coverage_deg=40.0), 0.0),
    ("coverage_90", Scene(coverage_deg=90.0, n_views=12), 0.0),
    ("focal_plus_1pct", Scene(), 0.01),
    ("focal_minus_1pct", Scene(), -0.01),
    ("coverage_25_must_reject", Scene(coverage_deg=25.0), 0.0),
]


def run(trials: int, seed: int):
    rows = []
    rng = np.random.default_rng(seed)
    for name, scene, focal_err in CONDITIONS:
        K = replace(PHONE, fx=PHONE.fx * (1 + focal_err), fy=PHONE.fy * (1 + focal_err))
        errors, reasons = [], {}
        for _ in range(trials):
            views = synthetic_views(scene, PHONE, rng, corner_noise_px=0.2, edge_noise_px=0.5, landmark_noise_px=8.0)
            r = measure(views, K)
            if r.status == "success":
                errors.append(r.perimeter_mm - scene.perimeter_mm)
            else:
                reasons[r.reason] = reasons.get(r.reason, 0) + 1
        e = np.array(errors)
        rows.append(dict(
            condition=name, true_perimeter_mm=round(scene.perimeter_mm, 2), trials=trials, accepted=len(e),
            rejection_rate_pct=round(100 * (trials - len(e)) / trials, 1),
            rejection_reasons=";".join(f"{k}:{v}" for k, v in sorted(reasons.items())),
            bias_mm=round(float(e.mean()), 3) if len(e) else "", mae_mm=round(float(np.abs(e).mean()), 3) if len(e) else "",
            rmse_mm=round(float(np.sqrt((e ** 2).mean())), 3) if len(e) else "",
            p95_abs_mm=round(float(np.percentile(np.abs(e), 95)), 3) if len(e) else "",
            max_abs_mm=round(float(np.abs(e).max()), 3) if len(e) else "",
        ))
        print(rows[-1])
    # The assumption the module refuses: one view, scale from the marker size, arm assumed at the card depth.
    # Circular arm (perimeter 125 mm), card beside it and facing the camera; only the card depth changes.
    for dz in (-30.0, -10.0, 0.0, 10.0, 30.0):
        sc = Scene(a_mm=19.9, b_mm=19.9, arm_z_mm=dz, centre_deg=0.0, coverage_deg=0.0, n_views=1)
        v = synthetic_views(sc, PHONE)[0]
        w = card_scale_width_mm(v)
        rows.append(dict(condition=f"card_alone_single_view_card_depth_{-dz:+.0f}mm_vs_arm_axis", true_perimeter_mm=round(sc.perimeter_mm, 2),
                         trials=1, accepted=1, rejection_rate_pct=0.0,
                         rejection_reasons=f"width {w:.2f} mm for a true diameter of {2 * sc.a_mm:.2f} mm",
                         bias_mm=round(math.pi * w - sc.perimeter_mm, 2), mae_mm="", rmse_mm="", p95_abs_mm="", max_abs_mm=""))
        print(rows[-1])
    return rows


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--trials", type=int, default=200)
    ap.add_argument("--seed", type=int, default=20261216)
    ap.add_argument("--out", type=Path)
    a = ap.parse_args()
    rows = run(a.trials, a.seed)
    if a.out:
        a.out.parent.mkdir(parents=True, exist_ok=True)
        with a.out.open("w", newline="") as f:
            w = csv.DictWriter(f, fieldnames=list(rows[0]))
            w.writeheader()
            w.writerows(rows)
    return 0


if __name__ == "__main__":
    sys.exit(main())
