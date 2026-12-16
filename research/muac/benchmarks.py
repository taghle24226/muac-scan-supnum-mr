"""Model comparison metrics (pose estimators, arm segmenters) on the SAME authorised images.

Nothing here selects a model: these functions only turn per-image predictions into errors that a
human compares. All inputs are plain tables (pandas) and masks (numpy), so the same code reads
exports from Android, iOS or a desktop run.

Conventions (identical to the app, see DECISIONS.md and M7_INTEGRATION_AUDIT.md):
- coordinates are pixels of the ORIGINAL keyframe (CPU ARCore image, sensor orientation on Android);
- S = shoulder (landmark 11), E = elbow (13), M = S + 0.5·(E − S), u = (E − S)/|E − S|, n = u rotated +90°;
- the arm width is the median of 5 scan lines spread ±10 mm along u around M (geometry.measure_width).
"""
from __future__ import annotations

import math
from dataclasses import dataclass

import numpy as np
import pandas as pd

from . import geometry
from .config import DEFAULT

# ---------------------------------------------------------------------------------------------
# Pose
# ---------------------------------------------------------------------------------------------

POSE_REQUIRED = ["image_id", "model", "gt_sx", "gt_sy", "gt_ex", "gt_ey"]
POSE_PRED = ["pred_sx", "pred_sy", "pred_ex", "pred_ey"]


def _frame(sx, sy, ex, ey):
    s = np.array([sx, sy], float)
    e = np.array([ex, ey], float)
    d = e - s
    length = float(np.hypot(*d))
    u = d / length if length > 0 else np.array([np.nan, np.nan])
    return s, e, s + 0.5 * d, u, np.array([-u[1], u[0]]), length


def pose_errors(df: pd.DataFrame, gt_masks: dict | None = None, half_spread_mm: float = DEFAULT.geometry.scan_half_spread_mm) -> pd.DataFrame:
    """Per-image errors of one or several pose models.

    Required columns: image_id, model, gt_sx, gt_sy, gt_ex, gt_ey and, for accepted images,
    pred_sx, pred_sy, pred_ex, pred_ey. Optional: child_id, rejected (bool), px_per_mm,
    latency_ms (detector included), ram_mb, model_size_mb.
    gt_masks: optional {image_id: float mask} (reference arm mask). When given, the width is
    measured at the predicted M along the predicted axis and compared with the width at the
    reference M: this is the MUAC impact of the landmark error alone (same mask, same scale).
    """
    missing = [c for c in POSE_REQUIRED if c not in df.columns]
    if missing:
        raise ValueError(f"missing columns: {missing}")
    rows = []
    for r in df.itertuples(index=False):
        d = r._asdict()
        flag = d.get("rejected", False)
        rejected = (False if pd.isna(flag) else bool(flag)) or any(pd.isna(d.get(c)) for c in POSE_PRED)
        out = {k: d.get(k) for k in ("image_id", "child_id", "model", "latency_ms", "ram_mb", "model_size_mb") if k in d}
        out["rejected"] = rejected
        if not rejected:
            gs, ge, gm, gu, gn, glen = _frame(d["gt_sx"], d["gt_sy"], d["gt_ex"], d["gt_ey"])
            ps, pe, pm, pu, pn, _ = _frame(d["pred_sx"], d["pred_sy"], d["pred_ex"], d["pred_ey"])
            ds, de, dm = ps - gs, pe - ge, pm - gm
            out.update(
                err_s_x_px=ds[0], err_s_y_px=ds[1], err_e_x_px=de[0], err_e_y_px=de[1],
                err_s_px=float(np.hypot(*ds)), err_e_px=float(np.hypot(*de)), err_m_px=float(np.hypot(*dm)),
                # M error decomposed in the reference arm frame: along the axis changes WHICH section is
                # measured (M7 E10a: the dominant bias); across the axis only shifts the scan line.
                err_m_along_axis_px=float(dm @ gu), err_m_across_axis_px=float(dm @ gn),
                axis_angle_err_deg=math.degrees(math.atan2(gu[0] * pu[1] - gu[1] * pu[0], gu @ pu)),
                arm_length_px=glen,
            )
            ppm = d.get("px_per_mm")
            if ppm and not pd.isna(ppm):
                out["err_m_along_axis_mm"] = out["err_m_along_axis_px"] / ppm
                out["err_m_mm"] = out["err_m_px"] / ppm
            if gt_masks is not None and d["image_id"] in gt_masks:
                mask = gt_masks[d["image_id"]]
                spread = half_spread_mm * (ppm if ppm and not pd.isna(ppm) else 1.0)
                ref = geometry.measure_width(mask, gm, gu, gn, spread)
                pred = geometry.measure_width(mask, pm, pu, pn, spread)
                if ref and pred:
                    out["width_ref_px"] = ref["width_px"]
                    out["width_pred_px"] = pred["width_px"]
                    # MUAC scales with the width (P ∝ w for a fixed shape): relative impact on MUAC.
                    out["muac_impact_pct"] = 100.0 * (pred["width_px"] / ref["width_px"] - 1.0)
        rows.append(out)
    return pd.DataFrame(rows)


def _p95(x):
    x = np.asarray(x, float)
    x = x[np.isfinite(x)]
    return float(np.percentile(np.abs(x), 95)) if x.size else float("nan")


def summarize_pose(errors: pd.DataFrame) -> pd.DataFrame:
    """One row per model: refusal rate, signed biases, MAE/P95, latency, RAM, size (POSE_BENCHMARK.csv)."""
    out = []
    for model, g in errors.groupby("model", sort=False):
        ok = g[~g["rejected"]]
        row = {"model": model, "n_images": len(g), "n_accepted": len(ok),
               "refusal_rate_pct": 100.0 * (1 - len(ok) / len(g)) if len(g) else float("nan")}
        for c in ("err_s_x_px", "err_s_y_px", "err_e_x_px", "err_e_y_px", "err_m_along_axis_px", "err_m_across_axis_px", "axis_angle_err_deg"):
            if c in ok:
                row[f"bias_{c}"] = float(ok[c].mean())
        for c in ("err_s_px", "err_e_px", "err_m_px", "err_m_mm", "muac_impact_pct"):
            if c in ok and ok[c].notna().any():
                row[f"mean_abs_{c}"] = float(ok[c].abs().mean())
                row[f"p95_abs_{c}"] = _p95(ok[c])
        if "muac_impact_pct" in ok and ok["muac_impact_pct"].notna().any():
            row["bias_muac_impact_pct"] = float(ok["muac_impact_pct"].mean())
        for c in ("latency_ms",):
            if c in g and g[c].notna().any():
                row["latency_median_ms"] = float(g[c].median())
                row["latency_p95_ms"] = float(np.percentile(g[c].dropna(), 95))
        for c in ("ram_mb", "model_size_mb"):
            if c in g and g[c].notna().any():
                row[c] = float(g[c].max())
        out.append(row)
    return pd.DataFrame(out)


# ---------------------------------------------------------------------------------------------
# Segmentation
# ---------------------------------------------------------------------------------------------

def iou_dice(gt: np.ndarray, pred: np.ndarray) -> tuple[float, float]:
    g, p = gt.astype(bool), pred.astype(bool)
    inter = np.logical_and(g, p).sum()
    union = np.logical_or(g, p).sum()
    s = g.sum() + p.sum()
    return (float(inter / union) if union else 1.0, float(2 * inter / s) if s else 1.0)


def _boundary(mask: np.ndarray) -> np.ndarray:
    m = mask.astype(bool)
    inner = m.copy()
    inner[1:, :] &= m[:-1, :]
    inner[:-1, :] &= m[1:, :]
    inner[:, 1:] &= m[:, :-1]
    inner[:, :-1] &= m[:, 1:]
    return m & ~inner


def _distance_to(points_from: np.ndarray, boundary_to: np.ndarray) -> np.ndarray:
    """Euclidean distance (px) from each boundary pixel of one mask to the nearest boundary pixel of the other."""
    a = np.argwhere(points_from)
    b = np.argwhere(boundary_to)
    if len(a) == 0 or len(b) == 0:
        return np.full(len(a), np.inf)
    out = np.empty(len(a))
    for i in range(0, len(a), 2048):  # chunked brute force: masks are small (≤ 1024²), no SciPy needed
        d = a[i:i + 2048, None, :] - b[None, :, :]
        out[i:i + 2048] = np.sqrt((d ** 2).sum(-1)).min(1)
    return out


def boundary_metrics(gt: np.ndarray, pred: np.ndarray, tolerance_px: float = 2.0) -> dict:
    """Boundary F-score at a pixel tolerance and mean symmetric contour distance."""
    bg, bp = _boundary(gt), _boundary(pred)
    d_pg = _distance_to(bp, bg)
    d_gp = _distance_to(bg, bp)
    precision = float((d_pg <= tolerance_px).mean()) if len(d_pg) else 0.0
    recall = float((d_gp <= tolerance_px).mean()) if len(d_gp) else 0.0
    f = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
    both = np.r_[d_pg, d_gp]
    return {"boundary_precision": precision, "boundary_recall": recall, "boundary_f": f,
            "mean_contour_distance_px": float(both[np.isfinite(both)].mean()) if np.isfinite(both).any() else float("inf")}


@dataclass
class SegSample:
    image_id: str
    model: str
    gt_mask: np.ndarray
    pred_mask: np.ndarray | None          # None = the model refused or failed
    shoulder_xy: tuple[float, float]       # reference landmarks (same for every model)
    elbow_xy: tuple[float, float]
    px_per_mm: float | None = None
    reference_muac_mm: float | None = None
    latency_ms: float | None = None
    ram_mb: float | None = None
    energy_mj: float | None = None
    child_id: str | None = None


def segmentation_errors(samples, tolerance_px: float = 2.0) -> pd.DataFrame:
    rows = []
    for s in samples:
        row = {"image_id": s.image_id, "child_id": s.child_id, "model": s.model, "latency_ms": s.latency_ms,
               "ram_mb": s.ram_mb, "energy_mj": s.energy_mj, "rejected": s.pred_mask is None}
        if s.pred_mask is not None:
            gt = s.gt_mask.astype(float)
            pr = s.pred_mask.astype(float)
            row["iou"], row["dice"] = iou_dice(gt > 0.5, pr > 0.5)
            row.update(boundary_metrics(gt > 0.5, pr > 0.5, tolerance_px))
            _, _, m, u, n, _ = _frame(*s.shoulder_xy, *s.elbow_xy)
            spread = DEFAULT.geometry.scan_half_spread_mm * (s.px_per_mm or 1.0)
            wg = geometry.measure_width(gt, m, u, n, spread)
            wp = geometry.measure_width(pr, m, u, n, spread)
            if wg and wp:
                row["width_gt_px"], row["width_pred_px"] = wg["width_px"], wp["width_px"]
                row["width_err_px"] = wp["width_px"] - wg["width_px"]
                if s.px_per_mm:
                    row["width_err_mm"] = row["width_err_px"] / s.px_per_mm
                row["perimeter_impact_pct"] = 100.0 * (wp["width_px"] / wg["width_px"] - 1.0)
                if s.reference_muac_mm:
                    row["perimeter_impact_mm"] = s.reference_muac_mm * row["perimeter_impact_pct"] / 100.0
            else:
                row["width_failed"] = True
        rows.append(row)
    return pd.DataFrame(rows)


def summarize_segmentation(errors: pd.DataFrame) -> pd.DataFrame:
    """One row per model (SEGMENTATION_BENCHMARK.csv)."""
    out = []
    for model, g in errors.groupby("model", sort=False):
        ok = g[~g["rejected"]]
        row = {"model": model, "n_images": len(g), "n_accepted": len(ok),
               "refusal_rate_pct": 100.0 * (1 - len(ok) / len(g)) if len(g) else float("nan")}
        for c in ("iou", "dice", "boundary_f", "mean_contour_distance_px"):
            if c in ok and ok[c].notna().any():
                row[f"mean_{c}"] = float(ok[c].mean())
        for c in ("width_err_px", "width_err_mm", "perimeter_impact_pct", "perimeter_impact_mm"):
            if c in ok and ok[c].notna().any():
                row[f"bias_{c}"] = float(ok[c].mean())
                row[f"mean_abs_{c}"] = float(ok[c].abs().mean())
                row[f"p95_abs_{c}"] = _p95(ok[c])
        for c in ("latency_ms", "ram_mb", "energy_mj"):
            if c in g and g[c].notna().any():
                row[f"median_{c}"] = float(g[c].median())
        out.append(row)
    return pd.DataFrame(out)
