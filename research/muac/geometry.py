"""Port of core/geometry (ArmGeometry, FloatMask, WidthEstimator) — same conventions as Kotlin:
pixel i covers [i, i+1), its value sits at its centre (i + 0.5); outside the image the mask is 0.
Only numpy is required.
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np

from .config import DEFAULT, Geometry, Landmarks


@dataclass
class ArmFrame:
    shoulder: np.ndarray
    elbow: np.ndarray
    mid: np.ndarray
    axis: np.ndarray    # u, unit, shoulder → elbow
    normal: np.ndarray  # n, u rotated by +90°
    length_px: float

    def points_along(self, fractions):
        return [self.shoulder + (self.elbow - self.shoulder) * f for f in fractions]

    def negative_prompts(self, estimated_width_px: float, factor: float):
        d = self.normal * factor * estimated_width_px
        return [self.mid + d, self.mid - d]

    def bounding_box(self, margin_fraction: float):
        m = self.length_px * margin_fraction
        return np.array([
            min(self.shoulder[0], self.elbow[0]) - m, min(self.shoulder[1], self.elbow[1]) - m,
            max(self.shoulder[0], self.elbow[0]) + m, max(self.shoulder[1], self.elbow[1]) + m,
        ])


def arm_frame(shoulder_xy, shoulder_vis, elbow_xy, elbow_vis, image_height, cfg: Landmarks = DEFAULT.landmarks):
    """Returns an ArmFrame, or a string reason ('low_visibility' / 'arm_too_short')."""
    if shoulder_vis < cfg.min_visibility or elbow_vis < cfg.min_visibility:
        return "low_visibility"
    s = np.asarray(shoulder_xy, float)
    e = np.asarray(elbow_xy, float)
    length = float(np.linalg.norm(e - s))
    if length < cfg.min_arm_length_fraction_of_height * image_height:
        return "arm_too_short"
    u = (e - s) / length
    return ArmFrame(s, e, s + (e - s) * cfg.mid_arm_fraction, u, np.array([-u[1], u[0]]), length)


def sample(mask: np.ndarray, x: float, y: float) -> float:
    """Bilinear interpolation between pixel centres (mask[row, col] = mask[y, x])."""
    gx, gy = x - 0.5, y - 0.5
    x0, y0 = int(np.floor(gx)), int(np.floor(gy))
    tx, ty = gx - x0, gy - y0
    h, w = mask.shape

    def at(i, j):
        return float(mask[j, i]) if 0 <= i < w and 0 <= j < h else 0.0

    return ((at(x0, y0) * (1 - tx) + at(x0 + 1, y0) * tx) * (1 - ty)
            + (at(x0, y0 + 1) * (1 - tx) + at(x0 + 1, y0 + 1) * tx) * ty)


def _find_edge(mask, c, d, max_dist, cfg: Geometry):
    s_in, s = 0.0, cfg.march_step_px
    while s <= max_dist:
        p = c + d * s
        if sample(mask, p[0], p[1]) < cfg.edge_threshold:
            lo, hi = s_in, s
            while hi - lo > cfg.edge_tolerance_px:
                m = (lo + hi) / 2
                q = c + d * m
                if sample(mask, q[0], q[1]) >= cfg.edge_threshold:
                    lo = m
                else:
                    hi = m
            return (lo + hi) / 2
        s_in = s
        s += cfg.march_step_px
    return None


def line_width(mask, c, n, cfg: Geometry = DEFAULT.geometry):
    """Width of the mask along c + s·n, or None. Returns (width, left_point, right_point)."""
    c = np.asarray(c, float)
    n = np.asarray(n, float) / np.linalg.norm(n)
    if sample(mask, c[0], c[1]) < cfg.edge_threshold:
        return None
    max_dist = float(np.hypot(*mask.shape))
    plus = _find_edge(mask, c, n, max_dist, cfg)
    minus = _find_edge(mask, c, -n, max_dist, cfg)
    if plus is None or minus is None:
        return None
    left, right = c - n * minus, c + n * plus
    h, w = mask.shape
    if any(x < 2 or x > w - 2 or y < 2 or y > h - 2 for x, y in (left, right)):
        return None
    return plus + minus, left, right


def measure_width(mask, mid, axis, normal, half_spread_px, cfg: Geometry = DEFAULT.geometry):
    """Median width over scan lines spread along the axis (§5.3). Returns dict or None."""
    u = np.asarray(axis, float) / np.linalg.norm(axis)
    k = cfg.scan_line_count
    offsets = [0.0] if k == 1 else [-half_spread_px + 2 * half_spread_px * i / (k - 1) for i in range(k)]
    lines = [line_width(mask, np.asarray(mid, float) + u * t, normal, cfg) for t in offsets]
    valid = [l for l in lines if l is not None]
    if len(valid) < cfg.min_valid_scan_lines:
        return None
    return {"width_px": float(np.median([l[0] for l in valid])), "lines": lines}


def largest_component_containing(mask_bool: np.ndarray, point_xy) -> np.ndarray:
    """Keeps the connected component (8-connectivity) that contains the point; else the largest."""
    import cv2

    n, labels, stats, _ = cv2.connectedComponentsWithStats(mask_bool.astype(np.uint8), connectivity=8)
    if n <= 1:
        return mask_bool
    x, y = int(point_xy[0]), int(point_xy[1])
    h, w = mask_bool.shape
    label = labels[y, x] if 0 <= x < w and 0 <= y < h else 0
    if label == 0:
        label = 1 + int(np.argmax(stats[1:, cv2.CC_STAT_AREA]))
    return labels == label


def clean_mask(mask_bool: np.ndarray, mid_xy, kernel_px: int = DEFAULT.segmentation.morph_kernel_px) -> np.ndarray:
    """Morphological opening + closing, then the component containing M (§5.2)."""
    import cv2

    k = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (kernel_px, kernel_px))
    m = mask_bool.astype(np.uint8)
    m = cv2.morphologyEx(m, cv2.MORPH_OPEN, k)
    m = cv2.morphologyEx(m, cv2.MORPH_CLOSE, k)
    return largest_component_containing(m > 0, mid_xy)


def soft_mask_from_logits(logits, clean_mask, logit_threshold=0.0, edge_threshold=0.5):
    """Preserve soft edges in the one-pixel band and keep the cleaned interior above threshold."""
    import cv2

    logits = np.asarray(logits, dtype=np.float32)
    clean = np.asarray(clean_mask, dtype=bool)
    if logits.ndim != 2 or logits.shape != clean.shape:
        raise ValueError("logits and clean_mask must have the same 2D shape")
    kernel = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (3, 3))
    support = cv2.dilate(clean.astype(np.uint8), kernel).astype(bool)
    mask = np.zeros(clean.shape, dtype=np.float32)
    z = np.clip(logits[support].astype(np.float64) - logit_threshold, -30.0, 30.0)
    mask[support] = 1.0 / (1.0 + np.exp(-z))
    mask[clean] = np.maximum(mask[clean], np.float32(edge_threshold + 1e-3))
    return mask
