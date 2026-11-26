#!/usr/bin/env python3
"""Synthetic arm cross-sections seen by a pinhole camera (spec §9.1).

Generates JSON test cases shared by the Kotlin `core` tests and the Python notebooks, so both
implementations are checked on the same inputs (Python ↔ Kotlin consistency).

Geometry (same as android/core/src/test/kotlin/.../Synthetic.kt):
- the arm axis is the world Z axis; its section is an ellipse (a, b, phi);
- the camera is at distance D from the axis, in direction beta, looking at the axis;
- width_px is the exact perspective silhouette width; z_surface_mm is the depth of the front
  surface along the optical axis (what ARCore raw depth would give at M);
- the keyframe angle passed to the algorithm is theta = beta (see docs/DECISIONS.md).

Standard library only, so it runs anywhere:
    python research/scripts/synthetic_cylinders.py \
        --out android/core/src/test/resources/synthetic_cases.json
"""
from __future__ import annotations

import argparse
import json
import math
import random
from pathlib import Path


def ramanujan(a: float, b: float) -> float:
    return math.pi * (3 * (a + b) - math.sqrt((3 * a + b) * (a + 3 * b)))


def ellipse_view(a, b, phi, beta, distance_mm, focal_px, samples=4000):
    """Exact silhouette width (px) and front-surface depth (mm)."""
    fx, fy = -math.cos(beta), -math.sin(beta)
    lx, ly = -math.sin(beta), math.cos(beta)
    cx, cy = distance_mm * math.cos(beta), distance_mm * math.sin(beta)
    lo, hi = math.inf, -math.inf
    for i in range(samples):
        t = 2 * math.pi * i / samples
        ex, ey = a * math.cos(t), b * math.sin(t)
        px = ex * math.cos(phi) - ey * math.sin(phi) - cx
        py = ex * math.sin(phi) + ey * math.cos(phi) - cy
        depth = px * fx + py * fy
        tan = (px * lx + py * ly) / depth
        lo, hi = min(lo, tan), max(hi, tan)
    d = beta - phi
    r_along = 1.0 / math.sqrt(math.cos(d) ** 2 / a**2 + math.sin(d) ** 2 / b**2)
    return focal_px * (hi - lo), distance_mm - r_along


def make_case(rng, case_id, *, circular, coverage_deg, n_frames, width_noise_px):
    perimeter_target = rng.uniform(105.0, 165.0)
    if circular:
        a = b = perimeter_target / (2 * math.pi)
    else:
        ratio = rng.uniform(0.70, 0.95)  # b / a
        # Scale (a, b) so that the Ramanujan perimeter equals the target.
        a = perimeter_target / ramanujan(1.0, ratio)
        b = ratio * a
    phi = rng.uniform(0.0, math.pi)
    distance = rng.uniform(560.0, 680.0)
    focal = rng.uniform(1000.0, 1600.0)
    start = rng.uniform(-180.0, 180.0)
    frames = []
    for i in range(n_frames):
        beta = math.radians(start + coverage_deg * i / (n_frames - 1))
        w, z = ellipse_view(a, b, phi, beta, distance, focal)
        w += rng.gauss(0.0, width_noise_px)
        frames.append({"theta_rad": beta, "width_px": w, "z_surface_mm": z, "focal_px": focal, "reliable_pixels": 150})
    return {
        "id": case_id,
        "a_mm": a,
        "b_mm": b,
        "phi_rad": phi,
        "axis_distance_mm": distance,
        "true_perimeter_mm": ramanujan(a, b),
        "width_noise_px": width_noise_px,
        "coverage_deg": coverage_deg,
        "keyframes": frames,
    }


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--seed", type=int, default=2026)
    args = ap.parse_args()
    rng = random.Random(args.seed)
    cases = []
    for k in range(10):
        cases.append(make_case(rng, f"cyl_clean_{k}", circular=True, coverage_deg=80, n_frames=10, width_noise_px=0.0))
    for k in range(10):
        cases.append(make_case(rng, f"ell_clean_{k}", circular=False, coverage_deg=90, n_frames=12, width_noise_px=0.0))
    for k in range(10):
        cases.append(make_case(rng, f"ell_noisy_{k}", circular=False, coverage_deg=120, n_frames=12, width_noise_px=1.0))
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps({"version": 1, "seed": args.seed, "cases": cases}, indent=1))
    print(f"wrote {len(cases)} cases to {args.out}")


if __name__ == "__main__":
    main()
