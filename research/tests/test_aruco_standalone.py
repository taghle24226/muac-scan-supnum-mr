"""Standalone ArUco measurement (research/muac/aruco_standalone.py): synthetic tests only.

What these tests can prove: the geometry is exact without noise, independent of the card depth, consistent with
OpenCV's planar PnP, unbiased under realistic noise, and every missing piece of information gives a rejection.
What they cannot prove: real corner / edge noise, real intrinsics, a card that slides on a real arm, lighting,
motion blur. Those need PHYSICAL_TEST_CAMPAIGN.csv on phones.
"""
import math
import sys
from dataclasses import replace
from pathlib import Path

import numpy as np
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from muac.aruco_standalone import (  # noqa: E402
    DEFAULT, PHONE, Scene, card_scale_width_mm, marker_object_points, marker_pose, measure, project, synthetic_views,
    undistort_px,
)


def test_undistort_inverts_distortion():
    rng = np.random.default_rng(1)
    pts = rng.uniform([100, 100], [1800, 1300], (50, 2))
    xn = undistort_px(pts, PHONE)
    back = project(np.column_stack([xn, np.ones(len(xn))]), PHONE)
    assert np.abs(back - pts).max() < 1e-6


def test_pose_is_exact_without_noise():
    v = synthetic_views(Scene())[0]
    p = marker_pose(v.corners_px, PHONE, DEFAULT.marker_side_mm)
    assert p.reprojection_px < 1e-6
    back = project((p.R @ marker_object_points(50.0).T).T + p.t, PHONE)
    assert np.abs(back - v.corners_px).max() < 1e-6


def test_pose_agrees_with_opencv_ippe():
    cv2 = pytest.importorskip("cv2")
    rng = np.random.default_rng(2)
    for v in synthetic_views(Scene(), rng=rng, corner_noise_px=0.2):
        p = marker_pose(v.corners_px, PHONE, 50.0)
        ok, rvec, tvec = cv2.solvePnP(marker_object_points(50.0), v.corners_px.astype(np.float64), PHONE.K,
                                      np.array([PHONE.distortion[0], PHONE.distortion[1], PHONE.distortion[3],
                                                PHONE.distortion[4], PHONE.distortion[2]]),
                                      flags=cv2.SOLVEPNP_IPPE_SQUARE)
        assert ok
        # IPPE is analytic; refine it with OpenCV's own Levenberg-Marquardt to compare minimum against minimum.
        rvec, tvec = cv2.solvePnPRefineLM(marker_object_points(50.0), v.corners_px.astype(np.float64), PHONE.K,
                                          np.array([PHONE.distortion[0], PHONE.distortion[1], PHONE.distortion[3],
                                                    PHONE.distortion[4], PHONE.distortion[2]]), rvec, tvec)
        R_cv, _ = cv2.Rodrigues(rvec)
        centre_cv = (-R_cv.T @ tvec).ravel()
        assert np.linalg.norm(centre_cv - p.camera_centre) < 0.05   # mm
        angle = math.degrees(math.acos(min(1.0, (np.trace(R_cv.T @ p.R) - 1) / 2)))
        assert angle < 0.01


@pytest.mark.parametrize("arm_z", [-30.0, 0.0, 30.0])
@pytest.mark.parametrize("axes", [(22.0, 18.0, 0.3), (19.9, 19.9, 0.0), (21.0, 15.0, 1.2)])
def test_exact_without_noise_whatever_the_card_depth(arm_z, axes):
    a, b, phi = axes
    sc = Scene(a_mm=a, b_mm=b, phi_rad=phi, arm_z_mm=arm_z)
    r = measure(synthetic_views(sc), PHONE)
    assert r.status == "success", r
    assert abs(r.perimeter_mm - sc.perimeter_mm) < 1e-6


def test_card_alone_depends_on_the_card_depth():
    """The single-view card scale (what the card alone gives) changes with the card depth; the module does not use it."""
    widths = []
    for dz in (-30.0, 30.0):
        sc = Scene(a_mm=19.9, b_mm=19.9, arm_z_mm=dz, centre_deg=0.0, coverage_deg=0.0, n_views=1)
        widths.append(card_scale_width_mm(synthetic_views(sc)[0]))
    assert abs(widths[1] - widths[0]) > 3.0  # > 3 mm of width, > 9 mm of perimeter


def test_unbiased_under_realistic_noise():
    rng = np.random.default_rng(3)
    sc = Scene()
    errs = []
    for _ in range(40):
        r = measure(synthetic_views(sc, rng=rng, corner_noise_px=0.2, edge_noise_px=0.5, landmark_noise_px=8.0), PHONE)
        assert r.status == "success", r
        errs.append(r.perimeter_mm - sc.perimeter_mm)
    errs = np.array(errs)
    assert abs(errs.mean()) < 1.0
    assert np.sqrt((errs ** 2).mean()) < 3.0


def test_unknown_intrinsics_are_refused():
    v = synthetic_views(Scene())
    assert measure(v, replace(PHONE, source="unknown")).reason == "INTRINSICS_UNKNOWN"
    assert measure(v, replace(PHONE, distortion=None)).reason == "INTRINSICS_UNKNOWN"


def test_too_few_views_are_refused():
    assert measure(synthetic_views(Scene(n_views=4)), PHONE).reason == "NOT_ENOUGH_VIEWS"


def test_small_coverage_is_refused():
    r = measure(synthetic_views(Scene(coverage_deg=20.0)), PHONE)
    assert r.reason == "COVERAGE_TOO_SMALL"


def test_marker_too_small_is_refused():
    r = measure(synthetic_views(Scene(distance_mm=1800.0)), PHONE)
    assert r.status == "rejected"
    assert r.reason == "NOT_ENOUGH_VIEWS"
    assert all("MARKER_TOO_SMALL" in why for why in r.rejected_views.values())


def test_card_moved_during_the_sweep_is_refused():
    r = measure(synthetic_views(Scene(), card_moves_after=5, card_shift_mm=15.0), PHONE)
    assert r.status == "rejected"
    assert r.reason in {"INCONSISTENT_VIEWS", "AXIS_INCONSISTENT"}


def test_card_far_from_the_arm_is_refused():
    r = measure(synthetic_views(Scene(arm_x_mm=300.0, distance_mm=600.0)), PHONE)
    assert r.reason == "CARD_TOO_FAR"


def test_shared_parity_fixture_is_current():
    """The JSON read by the Kotlin and Swift parity tests still matches this reference (regenerate with
    research/scripts/make_aruco_standalone_fixture.py after any change)."""
    import json
    data = json.loads((Path(__file__).resolve().parents[2] / "android/core/src/test/resources/aruco_standalone_cases.json").read_text())
    from muac.aruco_standalone import Intrinsics, View
    assert data["config"]["min_views"] == DEFAULT.min_views and data["config"]["max_marker_tilt_deg"] == DEFAULT.max_marker_tilt_deg
    for c in data["cases"]:
        k = c["intrinsics"]
        K = Intrinsics(k["fx"], k["fy"], k["cx"], k["cy"], tuple(k["distortion"]) if k["distortion"] else None, k["source"])
        views = [View(np.array(v["corners"]), np.array(v["edge_left"]), np.array(v["edge_right"]), np.array(v["shoulder"]),
                      np.array(v["elbow"])) for v in c["views"]]
        r = measure(views, K)
        exp = c["expected"]
        assert (r.status, r.reason) == (exp["status"], exp["reason"]), c["id"]
        if r.status == "success":
            assert abs(r.perimeter_mm - exp["perimeter_mm"]) < 1e-9, c["id"]
