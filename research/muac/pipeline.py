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


def _sse(obs, p):
    return sum((_model(t, p) - w) ** 2 for t, w in obs)


def _solve3(m, r):
    try:
        if abs(np.linalg.det(m)) < 1e-30:
            return None
        return np.linalg.solve(m, r)
    except np.linalg.LinAlgError:
        return None


def _lm(obs, start):
    p = _project(np.array(start, float))
    cost = _sse(obs, p)
    lam = FIT.initial_lambda
    for _ in range(FIT.max_iterations):
        jtj = np.zeros((3, 3)); jtr = np.zeros(3)
        for t, w in obs:
            j = _jac(t, p)
            jtr += j * (w - _model(t, p))
            jtj += np.outer(j, j)
        improved = False
        while lam < 1e12:
            m = jtj + np.diag(lam * (np.diag(jtj) + 1e-9))
            d = _solve3(m, jtr)
            if d is None:
                lam *= 10
                continue
            cand = _project(p + d)
            c = _sse(obs, cand)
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


def fit_ellipse(obs):
    """obs: list of (theta_rad, width_mm)."""
    cov = math.degrees(coverage_rad([t for t, _ in obs]))
    widths = [w for _, w in obs]
    if len(obs) < FIT.min_frames_for_ellipse or cov < CAP.min_coverage_deg:
        d = float(np.median(widths))
        rms = math.sqrt(sum((w - d) ** 2 for w in widths) / len(widths))
        wsig = max(float(np.std(widths, ddof=1)) if len(widths) > 1 else 0.0, UNC.min_width_noise_mm)
        psig = math.pi * 1.2533 * wsig / math.sqrt(len(widths))
        return EllipseFit("CIRCLE", d / 2, d / 2, 0.0, math.pi * d, rms, psig, cov)
    imax = int(np.argmax(widths)); imin = int(np.argmin(widths))
    a0 = _clamp(widths[imax] / 2); b0 = _clamp(min(widths[imin] / 2, a0))
    starts = [obs[imax][0], obs[imin][0] + math.pi / 2] + [k * math.pi / 4 for k in range(4)]
    best = None
    for phi0 in starts:
        p, c = _lm(obs, [a0, b0, phi0])
        if best is None or c < best[1]:
            best = (p, c)
    p, sse = best
    n = len(obs)
    a, b, phi = p
    s2 = max(sse / max(n - 3, 1), UNC.min_width_noise_mm ** 2)
    jtj = sum(np.outer(_jac(t, p), _jac(t, p)) for t, _ in obs)
    h = 1e-6
    g = np.array([(ramanujan(a + h, b) - ramanujan(a - h, b)) / (2 * h), (ramanujan(a, b + h) - ramanujan(a, b - h)) / (2 * h), 0.0])
    x = _solve3(jtj, g)
    sigma = (math.pi * math.sqrt(s2) * 1.2533 / math.sqrt(n) * 2) if x is None else math.sqrt(max(s2 * float(g @ x), 0.0))
    return EllipseFit("ELLIPSE", a, b, phi % math.pi, ramanujan(a, b), math.sqrt(sse / n), sigma, cov)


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
    if len(usable) < FIT.min_frames_for_ellipse:
        return {"status": "rejected", "reason": "NOT_ENOUGH_KEYFRAMES"}
    widths = [k.width_px * k.mm_per_px if k.mm_per_px else depth_width_mm(k.width_px, k.z_surface_mm, k.focal_px) for k in usable]
    fit = fit_ellipse([(k.theta_rad, w) for k, w in zip(usable, widths)])
    if not fit.rms_residual_mm < MAX_FIT_RESIDUAL_MM:
        return {"status": "rejected", "reason": "INCONSISTENT_WIDTHS", "rms": fit.rms_residual_mm}
    depths = [k.z_surface_mm for k in usable if k.mm_per_px is None]
    return {
        "status": "success", "raw_perimeter_mm": fit.perimeter_mm, "corrected_muac_mm": alpha * fit.perimeter_mm + beta,
        "uncertainty_mm": uncertainty(fit, depths, mode, alpha), "model": fit.model, "a_mm": fit.a, "b_mm": fit.b,
        "coverage_deg": fit.coverage_deg, "fit_residual_mm": fit.rms_residual_mm, "keyframes_used": len(usable), "widths_mm": widths,
    }


def classify(muac_mm, oedema="NO", uncertainty_mm=0.0):
    if oedema == "YES":
        return {"class": "SAM", "needs_tape_check": False}
    cls = "SAM" if muac_mm < CLS.sam_threshold_mm else "MAM" if muac_mm < CLS.mam_threshold_mm else "NORMAL"
    near = abs(muac_mm - CLS.sam_threshold_mm) <= CLS.borderline_band_mm or abs(muac_mm - CLS.mam_threshold_mm) <= CLS.borderline_band_mm
    return {"class": cls, "needs_tape_check": near or uncertainty_mm > UNC.max_uncertainty_mm}


# ---------------------------------------------------------------------------------------------
# One research-session keyframe → KeyFrame (KeyframeMeasurer.kt), with an injectable mask
# ---------------------------------------------------------------------------------------------
def sample_depth_in_mask(depth_mm, confidence, mask, arm, half_spread_px):
    """Median confident depth inside the mask within ± half_spread_px of M along the axis (DepthSampler)."""
    h, w = mask.shape
    dh, dw = depth_mm.shape
    sx, sy = w / dw, h / dh
    vals = []
    for dy in range(dh):
        iy = (dy + 0.5) * sy
        for dx in range(dw):
            c = int(confidence[dy, dx]); z = int(depth_mm[dy, dx])
            if c < DEPTH.min_confidence or z < DEPTH.min_valid_depth_mm or z > DEPTH.max_valid_depth_mm:
                continue
            ix = (dx + 0.5) * sx
            rel = np.array([ix - arm.mid[0], iy - arm.mid[1]])
            if abs(rel @ arm.axis) > half_spread_px:
                continue
            if geometry.sample(mask, ix, iy) < DEFAULT.geometry.edge_threshold:
                continue
            vals.append(z)
    return (float(np.median(vals)), len(vals)) if vals else (None, 0)


def measure_keyframe(mask, arm, fx, fy, theta, depth_mm=None, confidence=None, initial_z=None, mm_per_px=None):
    f = focal_along(arm.normal, fx, fy)
    if mm_per_px is not None:
        px_per_mm = 1.0 / mm_per_px
        z, n = None, 0
    else:
        if initial_z is None or depth_mm is None:
            return None
        z, n = sample_depth_in_mask(depth_mm, confidence, mask, arm, DEPTH.sample_half_spread_mm * f / initial_z)
        if z is None:
            return None
        px_per_mm = f / z
    wr = geometry.measure_width(mask.astype(float), arm.mid, arm.axis, arm.normal, DEFAULT.geometry.scan_half_spread_mm * px_per_mm)
    if wr is None:
        return None
    return KeyFrame(wr["width_px"], theta, z, f, n, mm_per_px)
