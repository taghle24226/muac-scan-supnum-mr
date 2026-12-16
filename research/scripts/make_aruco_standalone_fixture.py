"""Shared reference data for the standalone ArUco parity tests (Python reference -> Kotlin core and Swift MuacCore).

    research/.venv/bin/python research/scripts/make_aruco_standalone_fixture.py

Writes android/core/src/test/resources/aruco_standalone_cases.json: for each SYNTHETIC case, the intrinsics, the
per-view observations (marker corners, two silhouette points at M, shoulder, elbow) and the result of the Python
reference (status, reason, perimeter, semi-axes, coverage, rejected views). The Kotlin (StandaloneArucoParityTest) and
Swift (StandaloneArucoParityTests) tests read the same file. Synthetic data: no physical or clinical validation.
"""
from __future__ import annotations

import json
import sys
from dataclasses import replace
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "research"))
from dataclasses import asdict  # noqa: E402
from muac.aruco_standalone import DEFAULT, PHONE, Scene, measure, synthetic_views  # noqa: E402

OUT = ROOT / "android/core/src/test/resources/aruco_standalone_cases.json"
NOISE = dict(corner_noise_px=0.2, edge_noise_px=0.5, landmark_noise_px=8.0)


def cases():
    yield "exact_ellipse", Scene(), PHONE, {}
    yield "exact_circle_card_30mm_in_front", Scene(a_mm=19.9, b_mm=19.9, arm_z_mm=30.0), PHONE, {}
    yield "exact_flat_card_30mm_behind", Scene(a_mm=21.0, b_mm=15.0, phi_rad=1.2, arm_z_mm=-30.0), PHONE, {}
    yield "exact_circle_115_coverage_90", Scene(a_mm=18.3, b_mm=18.3, coverage_deg=90.0, n_views=12), PHONE, {}
    for seed in (11, 12, 13, 14):
        yield f"noisy_seed{seed}", Scene(), PHONE, dict(rng=np.random.default_rng(seed), **NOISE)
    yield "reject_intrinsics_unknown", Scene(), replace(PHONE, source="unknown"), {}
    yield "reject_distortion_unknown", Scene(), replace(PHONE, distortion=None), {}
    yield "reject_not_enough_views", Scene(n_views=4), PHONE, {}
    yield "reject_coverage", Scene(coverage_deg=20.0), PHONE, {}
    yield "reject_marker_too_small", Scene(distance_mm=1800.0), PHONE, {}
    yield "reject_card_moved", Scene(), PHONE, dict(card_moves_after=5, card_shift_mm=15.0)
    yield "reject_card_far", Scene(arm_x_mm=300.0, distance_mm=600.0), PHONE, {}


def main() -> int:
    out = []
    for cid, scene, K, kw in cases():
        render_k = PHONE  # observations always come from the true camera; K is what the phone reports
        views = synthetic_views(scene, render_k, **kw)
        r = measure(views, K)
        out.append(dict(
            id=cid,
            true_perimeter_mm=scene.perimeter_mm,
            intrinsics=dict(fx=K.fx, fy=K.fy, cx=K.cx, cy=K.cy,
                            distortion=list(K.distortion) if K.distortion is not None else None, source=K.source),
            views=[dict(corners=v.corners_px.tolist(), edge_left=v.edge_left_px.tolist(),
                        edge_right=v.edge_right_px.tolist(), shoulder=v.shoulder_px.tolist(), elbow=v.elbow_px.tolist())
                   for v in views],
            expected=dict(status=r.status, reason=r.reason, perimeter_mm=r.perimeter_mm, a_mm=r.a_mm, b_mm=r.b_mm,
                          coverage_deg=r.coverage_deg, views_used=r.views_used,
                          rejected_views={str(k): v.split(" ")[0] for k, v in sorted(r.rejected_views.items())}),
        ))
        print(cid, r.status, r.reason, None if r.perimeter_mm is None else round(r.perimeter_mm, 4), r.rejected_views)
    OUT.write_text(json.dumps(dict(
        note="SYNTHETIC data from research/muac/aruco_standalone.py (Python reference). Not a physical or clinical validation.",
        config=asdict(DEFAULT), cases=out), indent=1))
    print(f"{len(out)} cases -> {OUT.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
