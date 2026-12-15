"""Python port of the §5 measurement pipeline (core: ScaleConverter, EllipseFitter, Perimeter,
UncertaintyEstimator, Calibration, MeasurementPipeline, Classifier, KeyframeMeasurer).

Same conventions and constants as the Kotlin `core` module (research/muac/config.py mirrors
MeasurementConfig.kt). The Python ↔ Kotlin agreement is tested in research/tests/test_pipeline.py
on research-generated synthetic cases and on results written by the Kotlin tests.
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field

import numpy as np

from .config import DEFAULT, MAX_FIT_RESIDUAL_MM, PIPELINE
from . import geometry

FIT = PIPELINE["fit"]
CAP = PIPELINE["capture"]
UNC = PIPELINE["uncertainty"]
DEPTH = PIPELINE["depth"]
CLS = PIPELINE["classification"]


# ---------------------------------------------------------------------------------------------
# Scale (§5.4)
# ---------------------------------------------------------------------------------------------
def focal_along(n, fx, fy):
    u = np.asarray(n, float) / np.linalg.norm(n)
    return 1.0 / math.hypot(u[0] / fx, u[1] / fy)


def depth_width_mm(width_px, z_surface_mm, focal_px, iterations=DEFAULT.geometry.axis_depth_iterations):
    k = width_px / (2 * focal_px)
    r = k * z_surface_mm
    for _ in range(iterations):
        r = k * math.sqrt(z_surface_mm ** 2 + 2 * z_surface_mm * r)
    return 2 * r


def card_depth_ratio(width_px, mm_per_px, focal_px):
    if width_px <= 0 or mm_per_px <= 0 or focal_px <= 0:
        return 1.0
    return depth_width_mm(width_px, focal_px * mm_per_px, focal_px) / (width_px * mm_per_px)


def ramanujan(a, b):
    return math.pi * (3 * (a + b) - math.sqrt((3 * a + b) * (a + 3 * b)))


# ---------------------------------------------------------------------------------------------
# Angles
# ---------------------------------------------------------------------------------------------
def wrap(a):
    a = math.fmod(a, 2 * math.pi)
    if a <= -math.pi:
        a += 2 * math.pi
    if a > math.pi:
        a -= 2 * math.pi
    return a


def coverage_rad(thetas):
    if len(thetas) < 2:
        return 0.0
    c = math.atan2(sum(math.sin(t) for t in thetas), sum(math.cos(t) for t in thetas))
    rel = [wrap(t - c) for t in thetas]
    return max(rel) - min(rel)


# ---------------------------------------------------------------------------------------------
# Ellipse fit (§5.5) — Levenberg–Marquardt with box constraints, identical to EllipseFitter.kt
# ---------------------------------------------------------------------------------------------
@dataclass
class EllipseFit:
    model: str
    a: float
    b: float
    phi: float
    perimeter_mm: float
    rms_residual_mm: float
    perimeter_sigma_mm: float
    coverage_deg: float
    bound_active: bool = False
    effective_frames: int = 0


def _model(theta, p):
    c, s = math.cos(theta - p[2]), math.sin(theta - p[2])
    return 2 * math.sqrt(p[0] ** 2 * c * c + p[1] ** 2 * s * s)


def _jac(theta, p):
    a, b, phi = p
    c, s = math.cos(theta - phi), math.sin(theta - phi)
    q = max(math.sqrt(a * a * c * c + b * b * s * s), 1e-12)
    return np.array([2 * a * c * c / q, 2 * b * s * s / q, 2 * c * s * (a * a - b * b) / q])


def _clamp(v):
    return min(max(v, FIT.min_semi_axis_mm), FIT.max_semi_axis_mm)


def _project(p):
    a, b, phi = abs(p[0]), abs(p[1]), p[2]
    if b > a:
        a, b, phi = b, a, phi + math.pi / 2
    return np.array([_clamp(a), _clamp(b), phi])


def _huber_weights(obs, p):
    errors = [abs(w - _model(t, p)) for t, w in obs]
    delta = 1.345 * max(1.4826 * np.median(errors), UNC.min_width_noise_mm)
    return [1.0 if e <= delta else delta / e for e in errors]


def _sse(obs, p, weights):
    return sum(weight * (_model(t, p) - w) ** 2 for (t, w), weight in zip(obs, weights))


def _solve3(m, r):
    a = np.column_stack((m, r))
    tolerance = 1e-12 * np.max(np.abs(np.diag(m)))
    for col in range(3):
        pivot = col + int(np.argmax(np.abs(a[col:, col])))
        if abs(a[pivot, col]) <= tolerance:
            return None
        a[[col, pivot]] = a[[pivot, col]]
        for row in range(3):
            if row != col:
                a[row, col:] -= (a[row, col] / a[col, col]) * a[col, col:]
    return a[:, 3] / a.diagonal()


def _lm(obs, start, weights):
    p = _project(np.array(start, float))
    cost = _sse(obs, p, weights)
    lam = FIT.initial_lambda
    for _ in range(FIT.max_iterations):
        jtj = np.zeros((3, 3)); jtr = np.zeros(3)
        for (t, w), weight in zip(obs, weights):
            j = _jac(t, p)
            jtr += weight * j * (w - _model(t, p))
            jtj += weight * np.outer(j, j)
        improved = False
        while lam < 1e12:
            m = jtj + np.diag(lam * (np.diag(jtj) + 1e-9))
            d = _solve3(m, jtr)
            if d is None:
                lam *= 10
                continue
            cand = _project(p + d)
            c = _sse(obs, cand, weights)
            if c < cost:
                rel = (cost - c) / max(cost, 1e-300)
                p, cost = cand, c
                lam = max(lam / 10, 1e-12)
                improved = True
                if rel < FIT.convergence_tolerance:
                    return p, cost
                break
            lam *= 10
        if not improved:
            break
    return p, cost


def _coverage_inflation(coverage):
    return max(1.0, CAP.target_coverage_deg / max(CAP.min_coverage_deg, coverage, 1e-9))


def fit_ellipse(obs):
    """obs: list of (theta_rad, width_mm)."""
    cov = math.degrees(coverage_rad([t for t, _ in obs]))
    widths = [w for _, w in obs]
    if len(obs) < FIT.min_frames_for_ellipse or cov < CAP.min_coverage_deg:
        d = float(np.median(widths))
        rms = math.sqrt(sum((w - d) ** 2 for w in widths) / len(widths))
        wsig = max(float(np.std(widths, ddof=1)) if len(widths) > 1 else 0.0, UNC.min_width_noise_mm)
        psig = math.pi * 1.2533 * wsig / math.sqrt(len(widths))
        return EllipseFit("CIRCLE", d / 2, d / 2, 0.0, math.pi * d, rms, psig * _coverage_inflation(cov), cov, effective_frames=len(obs))
    imax = int(np.argmax(widths)); imin = int(np.argmin(widths))
    a0 = _clamp(widths[imax] / 2); b0 = _clamp(min(widths[imin] / 2, a0))
    starts = [obs[imax][0], obs[imin][0] + math.pi / 2] + [k * math.pi / 4 for k in range(4)]
    best = None
    for phi0 in starts:
        p, c = _lm(obs, [a0, b0, phi0], [1.0] * len(obs))
        if best is None or c < best[1]:
            best = (p, c)
    p, _ = best
    weights = _huber_weights(obs, p)
    for _ in range(8):
        if all(weight == 1.0 for weight in weights):
            break
        previous = p
        p, _ = _lm(obs, previous, weights)
        weights = _huber_weights(obs, p)
        if np.linalg.norm(p - previous) < 1e-9:
            break
    sse = _sse(obs, p, weights)
    n = len(obs)
    a, b, phi = p
    s2 = max(sse / max(n - 3, 1), UNC.min_width_noise_mm ** 2)
    jtj = sum(weight * np.outer(_jac(t, p), _jac(t, p)) for (t, _), weight in zip(obs, weights))
    h = 1e-6
    g = np.array([(ramanujan(a + h, b) - ramanujan(a - h, b)) / (2 * h), (ramanujan(a, b + h) - ramanujan(a, b - h)) / (2 * h), 0.0])
    x = _solve3(jtj, g)
    sigma = (math.pi * math.sqrt(s2) * 1.2533 / math.sqrt(n) * 2) if x is None else math.sqrt(max(s2 * float(g @ x), 0.0))
    bound_active = any(abs(axis - bound) <= 1e-3 for axis in (a, b)
                       for bound in (FIT.min_semi_axis_mm, FIT.max_semi_axis_mm))
    supported_angles = [t for (t, _), weight in zip(obs, weights) if weight >= 0.5]
    cov = math.degrees(coverage_rad(supported_angles))
    sigma *= _coverage_inflation(cov)
    if bound_active:
        sigma += UNC.circular_model_penalty_mm
    return EllipseFit("ELLIPSE", a, b, phi % math.pi, ramanujan(a, b), math.sqrt(sse / sum(weights)), sigma, cov,
                      bound_active, len(supported_angles))


# ---------------------------------------------------------------------------------------------
# Pipeline (§5.7, T2.10)
# ---------------------------------------------------------------------------------------------
@dataclass
class KeyFrame:
    width_px: float
    theta_rad: float
    z_surface_mm: float | None = None
    focal_px: float | None = None
    reliable_pixels: int = 0
    mm_per_px: float | None = None  # card mode
    quality_ok: bool = True
    arm_to_marker_depth_ratio: float = 1.0
    dense_depth: bool = False


def _robust_sigma(v):
    v = np.asarray(v, float)
    return 0.0 if len(v) < 2 else 1.4826 * float(np.median(np.abs(v - np.median(v))))


def uncertainty(fit: EllipseFit, depths, mode, alpha, dense_depth=False):
    depth_term = 0.0
    if len(depths) >= 2:
        depth_term = fit.perimeter_mm * _robust_sigma(depths) / float(np.median(depths)) / math.sqrt(len(depths))
    cov = UNC.coverage_penalty_mm * max(0.0, (CAP.target_coverage_deg - fit.coverage_deg) / CAP.target_coverage_deg)
    model = UNC.circular_model_penalty_mm if fit.model == "CIRCLE" else 0.0
    card = UNC.card_mode_penalty_mm if mode == "CARD" else 0.0
    dense = UNC.dense_depth_penalty_mm if dense_depth else 0.0
    return abs(alpha) * math.sqrt(fit.perimeter_sigma_mm ** 2 + depth_term ** 2 + cov ** 2 + model ** 2 + card ** 2 + dense ** 2)


def run_pipeline(keyframes, mode="ARCORE", alpha=None, beta=None):
    """Returns a dict like MeasurementResult (status 'success' or 'rejected')."""
    cal = PIPELINE["calibration"]
    alpha = cal.alpha if alpha is None else alpha
    beta = cal.beta_mm if beta is None else beta
    ok = [k for k in keyframes if k.quality_ok and k.width_px > 0]
    usable = [k for k in ok if (k.mm_per_px or 0) > 0 or (
        k.mm_per_px is None and k.reliable_pixels >= DEPTH.min_reliable_pixels and (k.z_surface_mm or 0) > 0 and (k.focal_px or 0) > 0)]
    if not usable and ok:
        return {"status": "rejected", "reason": "NOT_ENOUGH_DEPTH"}
    minimum_views = max(CAP.reduced_keyframes, FIT.min_frames_for_ellipse)
    if len(usable) < minimum_views:
        return {"status": "rejected", "reason": "NOT_ENOUGH_KEYFRAMES"}
    widths = [k.width_px * k.mm_per_px * k.arm_to_marker_depth_ratio if k.mm_per_px
              else depth_width_mm(k.width_px, k.z_surface_mm, k.focal_px) for k in usable]
    fit = fit_ellipse([(k.theta_rad, w) for k, w in zip(usable, widths)])
    if fit.effective_frames < minimum_views:
        return {"status": "rejected", "reason": "NOT_ENOUGH_KEYFRAMES"}
    if not fit.rms_residual_mm < MAX_FIT_RESIDUAL_MM:
        return {"status": "rejected", "reason": "INCONSISTENT_WIDTHS", "rms": fit.rms_residual_mm}
    depths = [k.z_surface_mm for k in usable if k.mm_per_px is None]
    return {
        "status": "success", "raw_perimeter_mm": fit.perimeter_mm, "corrected_muac_mm": alpha * fit.perimeter_mm + beta,
        "uncertainty_mm": uncertainty(fit, depths, mode, alpha, any(k.dense_depth for k in usable)),
        "model": fit.model, "a_mm": fit.a, "b_mm": fit.b, "bound_active": fit.bound_active,
        "limited_fit": fit.bound_active or fit.coverage_deg < CAP.min_coverage_deg,
        "coverage_deg": fit.coverage_deg, "fit_residual_mm": fit.rms_residual_mm, "keyframes_used": len(usable), "widths_mm": widths,
    }


def classify(muac_mm, oedema="NO", uncertainty_mm=0.0, age_months=None, limited_fit=False):
    if oedema == "YES":
        return {"class": "SAM", "needs_tape_check": True, "incomplete_assessment": False}
    if age_months is not None and not CLS.min_age_months <= age_months <= CLS.max_age_months:
        return {"class": "OUT_OF_RANGE", "needs_tape_check": False, "incomplete_assessment": False}
    if oedema == "UNKNOWN" and muac_mm >= CLS.sam_threshold_mm:
        return {"class": "INCOMPLETE", "needs_tape_check": True, "incomplete_assessment": True}
    cls = "SAM" if muac_mm < CLS.sam_threshold_mm else "MAM" if muac_mm < CLS.mam_threshold_mm else "NORMAL"
    near = abs(muac_mm - CLS.sam_threshold_mm) <= CLS.borderline_band_mm or abs(muac_mm - CLS.mam_threshold_mm) <= CLS.borderline_band_mm
    return {"class": cls, "needs_tape_check": limited_fit or near or uncertainty_mm > UNC.max_uncertainty_mm,
            "incomplete_assessment": False}


# ---------------------------------------------------------------------------------------------
# One research-session keyframe → KeyFrame (KeyframeMeasurer.kt), with an injectable mask
# ---------------------------------------------------------------------------------------------
IDENTITY_UV = (0.0, 0.0, 1.0, 1.0)


def _depth_sample(depth_mm, confidence, mask, arm, half_spread_px, core_half_width_px, dense_mm, depth_uv):
    h, w = mask.shape
    dh, dw = depth_mm.shape
    ox, oy, sx, sy = depth_uv
    if not all(map(math.isfinite, depth_uv)) or sx <= 0 or sy <= 0:
        return None, 0, False

    def values(source, dense):
        full, core = [], []
        for dy, dx in np.argwhere((source >= DEPTH.min_valid_depth_mm) & (source <= DEPTH.max_valid_depth_mm)):
            if not dense and confidence[dy, dx] < DEPTH.min_confidence:
                continue
            ix = ((dx + 0.5) / dw - ox) / sx * w
            iy = ((dy + 0.5) / dh - oy) / sy * h
            if not (0 <= ix < w and 0 <= iy < h):
                continue
            rel = np.array([ix, iy]) - arm.mid
            if abs(rel @ arm.axis) > half_spread_px or geometry.sample(mask, ix, iy) < DEFAULT.geometry.edge_threshold:
                continue
            z = source[dy, dx]
            full.append(z)
            if core_half_width_px is not None and core_half_width_px > 0 and abs(rel @ arm.normal) <= core_half_width_px:
                core.append(z)
        return core if len(core) >= DEPTH.min_reliable_pixels else full

    raw = values(depth_mm, False)
    if len(raw) < DEPTH.min_reliable_pixels and dense_mm is not None:
        dense = values(dense_mm, True)
        if len(dense) > len(raw):
            return float(np.median(dense)), len(dense), True
    return (float(np.median(raw)), len(raw), False) if raw else (None, 0, False)


def sample_depth_in_mask(depth_mm, confidence, mask, arm, half_spread_px, core_half_width_px=None, dense_mm=None, depth_uv=IDENTITY_UV):
    """Return median depth and pixel count, preferring reliable raw depth and the arm core."""
    return _depth_sample(depth_mm, confidence, mask, arm, half_spread_px, core_half_width_px, dense_mm, depth_uv)[:2]


def measure_keyframe(mask, arm, fx, fy, theta, depth_mm=None, confidence=None, initial_z=None, mm_per_px=None, dense_mm=None, depth_uv=IDENTITY_UV):
    f = focal_along(arm.normal, fx, fy)
    mask = mask.astype(float, copy=False)

    def width(px_per_mm):
        return geometry.measure_width(mask, arm.mid, arm.axis, arm.normal, DEFAULT.geometry.scan_half_spread_mm * px_per_mm)

    if mm_per_px is None and (initial_z is None or depth_mm is None):
        return None
    initial_scale = 1.0 / mm_per_px if mm_per_px is not None else f / initial_z
    initial = width(initial_scale)
    if initial is None:
        return None
    if mm_per_px is not None:
        ratio = card_depth_ratio(initial["width_px"], mm_per_px, f)
        return KeyFrame(initial["width_px"], theta, focal_px=f, mm_per_px=mm_per_px, arm_to_marker_depth_ratio=ratio)
    core = 0.5 * initial["width_px"] * DEPTH.core_width_fraction
    z, n, dense = _depth_sample(depth_mm, confidence, mask, arm, DEPTH.sample_half_spread_mm * initial_scale, core, dense_mm, depth_uv)
    if z is None:
        return None
    refined = width(f / z)
    if refined is None:
        return None
    return KeyFrame(refined["width_px"], theta, z, f, n, quality_ok=n >= DEPTH.min_reliable_pixels, dense_depth=dense)
