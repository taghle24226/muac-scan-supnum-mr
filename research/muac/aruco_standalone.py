"""Standalone ArUco measurement (no ARCore / ARKit): Python reference of the experimental mode.

Ports: android/core/.../card/StandaloneAruco.kt and ios/MuacCore/Sources/MuacCore/StandaloneAruco.swift, checked against
this module on the same synthetic data (research/scripts/make_aruco_standalone_fixture.py).

Report: docs/pre_anthrovision/ARUCO_STANDALONE_REPORT.md. Tests: research/tests/test_aruco_standalone.py.

Principle (why the card alone is not enough, and what is done instead)
---------------------------------------------------------------------
A 50 mm card gives the camera pose *relative to the card* in every view. It does NOT give the depth of the arm: a card
held 20 mm in front of or behind the arm changes a single-view scale by ~3 % (several mm of perimeter). So the card is
used only to know where the camera is; the arm is reconstructed from the views themselves:

1. camera pose per view from the 4 marker corners (intrinsics + distortion, planar PnP, both planar solutions tried,
   Gauss-Newton refinement, ambiguity check);
2. arm axis direction from the shoulder/elbow image points triangulated across views;
3. each silhouette edge of the arm (image point on the left / right border at M) defines a plane tangent to the arm
   through the camera centre; seen along the axis it is a 2-D line tangent to the cross-section;
4. the cross-section ellipse is fitted to all tangent lines (dual conic, then geometric refinement), perimeter by
   Ramanujan, as in the app;
5. quality control: any missing information is a REJECTION with a reason, never a guess.

Assumptions that remain (to be tested physically, PHYSICAL_TEST_CAMPAIGN.csv): the card does not move relative to the
arm during the sweep; the arm is locally a straight (possibly elliptic) cylinder around M; intrinsics are the phone's
factory calibration (Camera2 LENS_INTRINSIC_CALIBRATION / LENS_DISTORTION, AVCameraCalibrationData), never a guess.

Conventions: card frame in mm, origin at the marker centre, x to the right, y up (printed arrow), z out of the card
toward the camera. Camera frame: x right, y down, z forward (OpenCV). Pixels: (u, v).
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field

import numpy as np

# ---------------------------------------------------------------------------------------------------------------------
# Configuration (proposed values; to confirm with the physical campaign before any use)
# ---------------------------------------------------------------------------------------------------------------------


@dataclass(frozen=True)
class StandaloneConfig:
    marker_side_mm: float = 50.0
    min_views: int = 6                     # same as reduced keyframes in the app
    min_marker_side_px: float = 60.0       # below: corner noise dominates the pose
    max_reprojection_px: float = 1.0       # RMS of the 4 corners after refinement
    min_ambiguity_ratio: float = 2.0       # 2nd planar solution error / best error; below: pose ambiguous...
    max_ambiguous_centre_mm: float = 3.0   # ...and harmful if the two solutions put the camera this far apart
    max_marker_tilt_deg: float = 70.0      # angle between card normal and line of sight
    min_coverage_deg: float = 30.0         # spread of the camera directions around the arm axis (app: 30)
    max_axis_residual_mm: float = 15.0     # shoulder/elbow triangulation (pose detector points are noisy)
    max_tangent_rms_mm: float = 1.0        # distance of the tangent lines to the fitted ellipse
    min_semi_axis_mm: float = 11.0         # same bounds as the app's ellipse fit
    max_semi_axis_mm: float = 60.0
    max_card_arm_distance_mm: float = 250.0


DEFAULT = StandaloneConfig()


@dataclass(frozen=True)
class Intrinsics:
    fx: float
    fy: float
    cx: float
    cy: float
    # Brown-Conrady, Android LENS_DISTORTION order: k1, k2, k3, p1, p2. None = unknown (NOT zero).
    distortion: tuple[float, float, float, float, float] | None = (0.0, 0.0, 0.0, 0.0, 0.0)
    source: str = "factory"  # "factory" (Camera2 / AVFoundation calibration) or "unknown"

    @property
    def K(self) -> np.ndarray:
        return np.array([[self.fx, 0, self.cx], [0, self.fy, self.cy], [0, 0, 1.0]])


@dataclass
class View:
    """One image: marker corners (TL, TR, BR, BL of the printed marker), arm silhouette points, shoulder/elbow."""
    corners_px: np.ndarray            # (4, 2)
    edge_left_px: np.ndarray          # (2,) a point on the left silhouette border near M
    edge_right_px: np.ndarray         # (2,)
    shoulder_px: np.ndarray           # (2,)
    elbow_px: np.ndarray              # (2,)


@dataclass
class Pose:
    R: np.ndarray                     # card -> camera rotation
    t: np.ndarray                     # card origin in camera frame (mm)
    reprojection_px: float
    ambiguity_ratio: float
    tilt_deg: float
    alternative_centre_mm: float = 0.0  # distance between the camera centres of the two planar solutions

    @property
    def camera_centre(self) -> np.ndarray:  # in card frame
        return -self.R.T @ self.t


@dataclass
class Result:
    status: str                       # "success" or "rejected"
    reason: str | None = None
    detail: str = ""
    perimeter_mm: float | None = None
    a_mm: float | None = None
    b_mm: float | None = None
    coverage_deg: float | None = None
    tangent_rms_mm: float | None = None
    views_used: int = 0
    rejected_views: dict = field(default_factory=dict)


# ---------------------------------------------------------------------------------------------------------------------
# Camera model
# ---------------------------------------------------------------------------------------------------------------------


def distort_normalized(xn: np.ndarray, d) -> np.ndarray:
    k1, k2, k3, p1, p2 = d
    x, y = xn[..., 0], xn[..., 1]
    r2 = x * x + y * y
    radial = 1 + k1 * r2 + k2 * r2 ** 2 + k3 * r2 ** 3
    xd = x * radial + 2 * p1 * x * y + p2 * (r2 + 2 * x * x)
    yd = y * radial + p1 * (r2 + 2 * y * y) + 2 * p2 * x * y
    return np.stack([xd, yd], axis=-1)


def undistort_px(px: np.ndarray, K: Intrinsics) -> np.ndarray:
    """Pixel -> undistorted normalized coordinates (x/z, y/z), fixed-point inversion of Brown-Conrady."""
    px = np.asarray(px, float)
    xd = np.stack([(px[..., 0] - K.cx) / K.fx, (px[..., 1] - K.cy) / K.fy], axis=-1)
    if K.distortion is None or not any(K.distortion):
        return xd
    x = xd.copy()
    for _ in range(30):
        x = x - (distort_normalized(x, K.distortion) - xd)
    return x


def project(points_cam: np.ndarray, K: Intrinsics) -> np.ndarray:
    p = np.asarray(points_cam, float)
    xn = p[..., :2] / p[..., 2:3]
    if K.distortion is not None and any(K.distortion):
        xn = distort_normalized(xn, K.distortion)
    return np.stack([K.fx * xn[..., 0] + K.cx, K.fy * xn[..., 1] + K.cy], axis=-1)


# ---------------------------------------------------------------------------------------------------------------------
# Marker pose (planar PnP)
# ---------------------------------------------------------------------------------------------------------------------


def marker_object_points(side_mm: float) -> np.ndarray:
    h = side_mm / 2
    return np.array([[-h, h, 0.0], [h, h, 0.0], [h, -h, 0.0], [-h, -h, 0.0]])  # TL, TR, BR, BL


def _rodrigues(w: np.ndarray) -> np.ndarray:
    th = float(np.linalg.norm(w))
    if th < 1e-12:
        return np.eye(3)
    k = w / th
    Kx = np.array([[0, -k[2], k[1]], [k[2], 0, -k[0]], [-k[1], k[0], 0]])
    return np.eye(3) + math.sin(th) * Kx + (1 - math.cos(th)) * Kx @ Kx


def _homography(src: np.ndarray, dst: np.ndarray) -> np.ndarray:
    rows = []
    for (X, Y), (x, y) in zip(src, dst):
        rows.append([X, Y, 1, 0, 0, 0, -x * X, -x * Y, -x])
        rows.append([0, 0, 0, X, Y, 1, -y * X, -y * Y, -y])
    _, _, vt = np.linalg.svd(np.asarray(rows))
    return vt[-1].reshape(3, 3)


def _nearest_rotation(M: np.ndarray) -> np.ndarray:
    u, _, vt = np.linalg.svd(M)
    R = u @ vt
    if np.linalg.det(R) < 0:
        u[:, -1] *= -1
        R = u @ vt
    return R


def _reproj_rms(R, t, obj, xn) -> float:
    p = (R @ obj.T).T + t
    pr = p[:, :2] / p[:, 2:3]
    return float(np.sqrt(np.mean(np.sum((pr - xn) ** 2, axis=1))))


def _refine(R, t, obj, xn, iterations=30):
    """Gauss-Newton on the normalized reprojection error, rotation updated on the left (R <- exp(w) R)."""
    for _ in range(iterations):
        p = (R @ obj.T).T + t
        z = p[:, 2]
        r = (p[:, :2] / z[:, None] - xn).ravel()
        J = np.zeros((2 * len(obj), 6))
        for i, (X, Y, Z) in enumerate(p):
            dproj = np.array([[1 / Z, 0, -X / Z ** 2], [0, 1 / Z, -Y / Z ** 2]])
            skew = np.array([[0, Z, -Y], [-Z, 0, X], [Y, -X, 0]])  # d(w x p)/dw = -[p]x
            J[2 * i:2 * i + 2, :3] = dproj @ skew
            J[2 * i:2 * i + 2, 3:] = dproj
        delta, *_ = np.linalg.lstsq(J, -r, rcond=None)
        R = _rodrigues(delta[:3]) @ R
        t = t + delta[3:]
        if np.linalg.norm(delta) < 1e-12:
            break
    return R, t


def marker_pose(corners_px: np.ndarray, K: Intrinsics, side_mm: float) -> Pose:
    obj = marker_object_points(side_mm)
    xn = undistort_px(corners_px, K)
    H = _homography(obj[:, :2], xn)
    if H[2, 2] < 0:
        H = -H
    lam = 2.0 / (np.linalg.norm(H[:, 0]) + np.linalg.norm(H[:, 1]))
    r1, r2, t = lam * H[:, 0], lam * H[:, 1], lam * H[:, 2]
    if t[2] < 0:
        r1, r2, t = -r1, -r2, -t
    R = _nearest_rotation(np.column_stack([r1, r2, np.cross(r1, r2)]))
    candidates = []
    R1, t1 = _refine(R, t, obj, xn)
    candidates.append((R1, t1))
    # Second planar solution: card normal mirrored about the line of sight (the classic planar-pose ambiguity).
    v = t1 / np.linalg.norm(t1)
    n1 = R1[:, 2]
    n2 = 2 * np.dot(n1, v) * v - n1
    axis = np.cross(n1, n2)
    s = np.linalg.norm(axis)
    if s > 1e-9:
        ang = math.atan2(s, float(np.dot(n1, n2)))
        R2, t2 = _refine(_rodrigues(axis / s * ang) @ R1, t1, obj, xn)
        candidates.append((R2, t2))
    errs = [_reproj_rms(Rc, tc, obj, xn) for Rc, tc in candidates]
    order = np.argsort(errs)
    Rb, tb = candidates[order[0]]
    best = errs[order[0]]
    second = errs[order[1]] if len(errs) > 1 else math.inf
    gap = 0.0
    if len(candidates) > 1:
        Ro, to = candidates[order[1]]
        gap = float(np.linalg.norm(-Rb.T @ tb + Ro.T @ to))
    f = 0.5 * (K.fx + K.fy)
    rms_px = best * f
    ratio = second / max(best, 1e-12)
    view_dir = tb / np.linalg.norm(tb)
    tilt = math.degrees(math.acos(min(1.0, abs(float(np.dot(Rb[:, 2], view_dir))))))
    return Pose(Rb, tb, rms_px, ratio, tilt, gap)


# ---------------------------------------------------------------------------------------------------------------------
# Multi-view geometry
# ---------------------------------------------------------------------------------------------------------------------


def _ray_in_card(pose: Pose, px: np.ndarray, K: Intrinsics) -> tuple[np.ndarray, np.ndarray]:
    xn = undistort_px(px, K)
    d_cam = np.array([xn[0], xn[1], 1.0])
    d = pose.R.T @ d_cam
    return pose.camera_centre, d / np.linalg.norm(d)


def triangulate(rays) -> tuple[np.ndarray, float]:
    """Least-squares point closest to all rays (origin, unit direction); returns point and RMS distance (mm)."""
    A = np.zeros((3, 3))
    b = np.zeros(3)
    for o, d in rays:
        P = np.eye(3) - np.outer(d, d)
        A += P
        b += P @ o
    X = np.linalg.solve(A, b)
    res = [np.linalg.norm((np.eye(3) - np.outer(d, d)) @ (X - o)) for o, d in rays]
    return X, float(np.sqrt(np.mean(np.square(res))))


def coverage_deg(angles: list[float]) -> float:
    """Smallest arc containing all angles (radians in, degrees out)."""
    a = sorted(x % (2 * math.pi) for x in angles)
    if len(a) < 2:
        return 0.0
    gaps = [a[i + 1] - a[i] for i in range(len(a) - 1)] + [a[0] + 2 * math.pi - a[-1]]
    return math.degrees(2 * math.pi - max(gaps))


def ramanujan(a: float, b: float) -> float:
    h = ((a - b) / (a + b)) ** 2
    return math.pi * (a + b) * (1 + 3 * h / (10 + math.sqrt(4 - 3 * h)))


def _support(n: np.ndarray, p) -> float:
    """Distance from the ellipse centre to its tangent line of unit normal n (support function)."""
    cx, cz, a, b, phi = p
    c, s = math.cos(phi), math.sin(phi)
    na = n[0] * c + n[1] * s
    nb = -n[0] * s + n[1] * c
    return math.sqrt((a * na) ** 2 + (b * nb) ** 2)


def _line_residuals(lines, p) -> np.ndarray:
    """Lines (n, d) with n·x = d, n unit, oriented so the ellipse centre is on the negative side."""
    cx, cz = p[0], p[1]
    return np.array([abs(d - (n[0] * cx + n[1] * cz)) - _support(n, p) for n, d in lines])


def fit_ellipse_to_tangents(lines, cfg: StandaloneConfig = DEFAULT):
    """Dual-conic linear fit, then Gauss-Newton on the geometric tangent distance. Returns (cx, cz, a, b, phi), rms."""
    L = np.array([[n[0], n[1], -d] for n, d in lines])
    scale = max(1.0, float(np.median(np.abs(L[:, 2]))))
    Ls = L.copy()
    Ls[:, 2] /= scale
    A = np.column_stack([Ls[:, 0] ** 2, 2 * Ls[:, 0] * Ls[:, 1], Ls[:, 1] ** 2,
                         2 * Ls[:, 0] * Ls[:, 2], 2 * Ls[:, 1] * Ls[:, 2], Ls[:, 2] ** 2])
    _, _, vt = np.linalg.svd(A)
    q = vt[-1]
    Cs = np.array([[q[0], q[1], q[3]], [q[1], q[2], q[4]], [q[3], q[4], q[5]]])
    S = np.diag([1.0, 1.0, 1.0 / scale])
    Cdual = S @ Cs @ S  # back to mm units
    if abs(Cdual[2, 2]) < 1e-15:
        raise ValueError("degenerate tangent set")
    # For an ellipse (x-c)^T M^-1 (x-c) = 1 the dual conic is k [[M - c c^T, -c], [-c^T, -1]]; normalised by its
    # (2,2) entry: [[c c^T - M, c], [c^T, 1]].
    Cdual = Cdual / Cdual[2, 2]
    centre = Cdual[:2, 2].copy()
    M = np.outer(centre, centre) - Cdual[:2, :2]
    w, V = np.linalg.eigh(M)
    if np.any(w <= 0):
        raise ValueError("tangent lines are not compatible with an ellipse")
    a, b = math.sqrt(w[1]), math.sqrt(w[0])
    phi = math.atan2(V[1, 1], V[0, 1])
    p = np.array([centre[0], centre[1], a, b, phi])
    for _ in range(50):
        r = _line_residuals(lines, p)
        J = np.zeros((len(lines), 5))
        for k in range(5):
            dp = np.zeros(5)
            dp[k] = 1e-6
            J[:, k] = (_line_residuals(lines, p + dp) - _line_residuals(lines, p - dp)) / 2e-6
        delta, *_ = np.linalg.lstsq(J, -r, rcond=None)
        p = p + delta
        if np.linalg.norm(delta) < 1e-10:
            break
    rms = float(np.sqrt(np.mean(_line_residuals(lines, p) ** 2)))
    if p[3] > p[2]:
        p = np.array([p[0], p[1], p[3], p[2], p[4] + math.pi / 2])
    return p, rms


# ---------------------------------------------------------------------------------------------------------------------
# Full measurement
# ---------------------------------------------------------------------------------------------------------------------


def measure(views: list[View], K: Intrinsics, cfg: StandaloneConfig = DEFAULT) -> Result:
    def reject(reason, detail="", **kw):
        return Result("rejected", reason, detail, **kw)

    if K.source != "factory" or K.distortion is None:
        return reject("INTRINSICS_UNKNOWN", "calibration usine du téléphone indisponible : aucune valeur supposée")
    poses, kept, rejected = [], [], {}
    for i, v in enumerate(views):
        side = float(np.mean([np.linalg.norm(v.corners_px[k] - v.corners_px[(k + 1) % 4]) for k in range(4)]))
        if side < cfg.min_marker_side_px:
            rejected[i] = f"MARKER_TOO_SMALL ({side:.0f} px)"
            continue
        p = marker_pose(v.corners_px, K, cfg.marker_side_mm)
        if p.reprojection_px > cfg.max_reprojection_px:
            rejected[i] = f"REPROJECTION ({p.reprojection_px:.2f} px)"
        elif p.ambiguity_ratio < cfg.min_ambiguity_ratio and p.alternative_centre_mm > cfg.max_ambiguous_centre_mm:
            rejected[i] = f"POSE_AMBIGUOUS (ratio {p.ambiguity_ratio:.2f})"
        elif p.tilt_deg > cfg.max_marker_tilt_deg:
            rejected[i] = f"MARKER_TILT ({p.tilt_deg:.0f}°)"
        else:
            poses.append(p)
            kept.append(v)
    if len(kept) < cfg.min_views:
        return reject("NOT_ENOUGH_VIEWS", f"{len(kept)} vues valides sur {len(views)}", rejected_views=rejected)

    S, s_res = triangulate([_ray_in_card(p, v.shoulder_px, K) for p, v in zip(poses, kept)])
    E, e_res = triangulate([_ray_in_card(p, v.elbow_px, K) for p, v in zip(poses, kept)])
    if max(s_res, e_res) > cfg.max_axis_residual_mm:
        return reject("AXIS_INCONSISTENT", f"épaule {s_res:.1f} mm, coude {e_res:.1f} mm", rejected_views=rejected)
    axis = (E - S) / np.linalg.norm(E - S)
    mid = (S + E) / 2
    card_to_axis = float(np.linalg.norm(-S - np.dot(-S, axis) * axis))
    if card_to_axis > cfg.max_card_arm_distance_mm:
        return reject("CARD_TOO_FAR", f"{card_to_axis:.0f} mm entre la carte et l'axe du bras", rejected_views=rejected)
    e1 = np.cross(axis, [0.0, 0.0, 1.0])
    if np.linalg.norm(e1) < 1e-6:
        e1 = np.cross(axis, [1.0, 0.0, 0.0])
    e1 /= np.linalg.norm(e1)
    e2 = np.cross(axis, e1)

    def to2d(x):
        x = x - mid
        return np.array([x @ e1, x @ e2])

    lines, angles = [], []
    for p, v in zip(poses, kept):
        C = p.camera_centre
        c2 = to2d(C)
        angles.append(math.atan2(c2[1], c2[0]))
        for px in (v.edge_left_px, v.edge_right_px):
            _, d = _ray_in_card(p, px, K)
            d2 = np.array([d @ e1, d @ e2])
            d2 /= np.linalg.norm(d2)
            n = np.array([-d2[1], d2[0]])
            dist = float(n @ c2)
            if dist < 0:  # orient: centre (origin of the 2-D frame, close to the arm) on the negative side
                n, dist = -n, -dist
            lines.append((n, dist))
    cov = coverage_deg(angles)
    if cov < cfg.min_coverage_deg:
        return reject("COVERAGE_TOO_SMALL", f"{cov:.0f}° autour du bras (minimum {cfg.min_coverage_deg:.0f}°)",
                      coverage_deg=cov, views_used=len(kept), rejected_views=rejected)
    try:
        prm, rms = fit_ellipse_to_tangents(lines, cfg)
    except (ValueError, np.linalg.LinAlgError) as e:
        return reject("FIT_FAILED", str(e), coverage_deg=cov, views_used=len(kept), rejected_views=rejected)
    a, b = abs(float(prm[2])), abs(float(prm[3]))  # the support function only sees a^2 and b^2
    if b > a:
        a, b = b, a
    if not (cfg.min_semi_axis_mm <= b <= a <= cfg.max_semi_axis_mm):
        return reject("IMPLAUSIBLE_SECTION", f"demi-axes {a:.1f} / {b:.1f} mm", coverage_deg=cov, views_used=len(kept),
                      rejected_views=rejected)
    if rms > cfg.max_tangent_rms_mm:
        return reject("INCONSISTENT_VIEWS", f"tangentes à {rms:.2f} mm de l'ellipse (carte ou bras a bougé ?)",
                      coverage_deg=cov, tangent_rms_mm=rms, views_used=len(kept), rejected_views=rejected)
    return Result("success", perimeter_mm=ramanujan(a, b), a_mm=a, b_mm=b, coverage_deg=cov, tangent_rms_mm=rms,
                  views_used=len(kept), rejected_views=rejected)


# ---------------------------------------------------------------------------------------------------------------------
# Comparison: what the card alone gives (scale from the marker size, as the current card mode does)
# ---------------------------------------------------------------------------------------------------------------------


def card_scale_width_mm(view: View) -> float:
    """Arm width from one view with mm/px = 50 mm / mean marker side in pixels: exact only if the arm silhouette is at the
    same depth as the card. This module does not rely on it; it is kept to measure the error of that assumption."""
    side_px = float(np.mean([np.linalg.norm(view.corners_px[k] - view.corners_px[(k + 1) % 4]) for k in range(4)]))
    return float(np.linalg.norm(view.edge_left_px - view.edge_right_px)) * DEFAULT.marker_side_mm / side_px


# ---------------------------------------------------------------------------------------------------------------------
# Synthetic scenes (tests and Monte Carlo only)
# ---------------------------------------------------------------------------------------------------------------------

PHONE = Intrinsics(fx=1500.0, fy=1500.0, cx=960.0, cy=720.0, distortion=(0.08, -0.15, 0.05, 0.001, -0.0005))


@dataclass
class Scene:
    a_mm: float = 22.0                 # semi-axes of the arm cross-section at M
    b_mm: float = 18.0
    phi_rad: float = 0.3
    arm_x_mm: float = 80.0             # arm axis position in the card frame (card beside the arm)
    arm_z_mm: float = 0.0              # depth of the arm axis relative to the card plane (the unknown a card alone hides)
    m_y_mm: float = -40.0              # height of M in the card frame
    distance_mm: float = 600.0         # camera to arm axis
    centre_deg: float = 40.0           # mean camera direction around the axis (0 = facing the card)
    coverage_deg: float = 60.0
    n_views: int = 10

    @property
    def perimeter_mm(self) -> float:
        return ramanujan(self.a_mm, self.b_mm)


def _tangent_points(c2, a, b, phi, P):
    """Points of the ellipse (centre c2, semi-axes a, b, angle phi) whose tangent passes through the 2-D point P."""
    R = np.array([[math.cos(phi), -math.sin(phi)], [math.sin(phi), math.cos(phi)]])

    def pt(t):
        return c2 + R @ np.array([a * math.cos(t), b * math.sin(t)])

    def g(t):
        d = R @ np.array([-a * math.sin(t), b * math.cos(t)])
        q = pt(t) - P
        return d[0] * q[1] - d[1] * q[0]

    ts = np.linspace(0, 2 * math.pi, 721)
    roots = []
    for t0, t1 in zip(ts[:-1], ts[1:]):
        g0, g1 = g(t0), g(t1)
        if g0 == 0 or g0 * g1 < 0:
            lo, hi = t0, t1
            for _ in range(60):
                mid = 0.5 * (lo + hi)
                if g(lo) * g(mid) <= 0:
                    hi = mid
                else:
                    lo = mid
            roots.append(pt(0.5 * (lo + hi)))
    return roots


def synthetic_views(scene: Scene, K: Intrinsics = PHONE, rng: np.random.Generator | None = None,
                    corner_noise_px: float = 0.0, edge_noise_px: float = 0.0, landmark_noise_px: float = 0.0,
                    card_moves_after: int | None = None, card_shift_mm: float = 0.0) -> list[View]:
    """Renders the card corners, the two silhouette points at M and shoulder/elbow in every view (pinhole + distortion).
    `card_moves_after`: from that view on, the card is shifted by `card_shift_mm` (card moved during the sweep)."""
    rng = rng or np.random.default_rng(0)
    obj = marker_object_points(DEFAULT.marker_side_mm)
    axis_c = np.array([scene.arm_x_mm, scene.arm_z_mm])
    views = []
    half = scene.coverage_deg / 2
    for i, ang in enumerate(np.linspace(scene.centre_deg - half, scene.centre_deg + half, scene.n_views)):
        th = math.radians(ang)
        C = np.array([scene.arm_x_mm + scene.distance_mm * math.sin(th), scene.m_y_mm + 20.0,
                      scene.arm_z_mm + scene.distance_mm * math.cos(th)])
        target = np.array([scene.arm_x_mm / 2, scene.m_y_mm / 2, scene.arm_z_mm / 2])
        zc = target - C
        zc /= np.linalg.norm(zc)
        yc = np.array([0.0, -1.0, 0.0])
        xc = np.cross(yc, zc)
        xc /= np.linalg.norm(xc)
        yc = np.cross(zc, xc)
        roll = math.radians(rng.normal(0, 3))
        Rr = _rodrigues(zc * roll)
        R = np.vstack([Rr @ xc, Rr @ yc, zc])  # rows: camera axes in card frame -> card->camera rotation
        t = -R @ C
        shift = np.array([card_shift_mm, 0.0, 0.0]) if card_moves_after is not None and i >= card_moves_after else 0.0

        def cam(Xw):
            # A moved card is equivalent to the whole scene moving the other way relative to the card.
            return (R @ (np.asarray(Xw) + shift).T).T + t if np.ndim(Xw) > 1 else R @ (np.asarray(Xw) + shift) + t

        corners = project(cam(obj - shift), K) + rng.normal(0, corner_noise_px, (4, 2))
        c2 = np.array([C[0], C[2]])
        tps = _tangent_points(axis_c, scene.a_mm, scene.b_mm, scene.phi_rad, c2)
        if len(tps) != 2:
            raise RuntimeError("camera inside the arm?")
        edges = [project(cam(np.array([p[0], scene.m_y_mm, p[1]])), K) + rng.normal(0, edge_noise_px, 2) for p in tps]
        S = project(cam(np.array([scene.arm_x_mm, scene.m_y_mm + 90, scene.arm_z_mm])), K) + rng.normal(0, landmark_noise_px, 2)
        E = project(cam(np.array([scene.arm_x_mm, scene.m_y_mm - 90, scene.arm_z_mm])), K) + rng.normal(0, landmark_noise_px, 2)
        views.append(View(corners, edges[0], edges[1], S, E))
    return views
