#!/usr/bin/env python3
"""Compares pose models (BlazePose, Apple Vision, RTMPose-s/m/l…) on the SAME authorised images.

Input: one CSV (columns below; results go to docs/pre_anthrovision/POSE_BENCHMARK.csv) with one row
per (image, model); optional reference masks named <image_id>.png in --masks.
  image_id, child_id, model, gt_sx, gt_sy, gt_ex, gt_ey, pred_sx, pred_sy, pred_ex, pred_ey,
  rejected, px_per_mm, latency_ms (detector included), ram_mb, model_size_mb
Output: <out>_per_image.csv and <out>_summary.csv (one row per model). No model is chosen here.

  python research/scripts/pose_benchmark.py predictions.csv --masks masks/ --out results/pose
  python research/scripts/pose_benchmark.py --demo --out /tmp/pose_demo   # synthetic, marked DEMO
"""
import argparse
import os
import sys

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from muac import benchmarks as bm  # noqa: E402


def load_masks(folder, ids):
    import cv2
    masks = {}
    for i in ids:
        p = os.path.join(folder, f"{i}.png")
        if os.path.exists(p):
            m = cv2.imread(p, cv2.IMREAD_GRAYSCALE)
            masks[i] = (m.astype(float) / 255.0) if m is not None else None
    return {k: v for k, v in masks.items() if v is not None}


def demo(seed=0):
    """Synthetic predictions with KNOWN error models. Never report these numbers."""
    rng = np.random.default_rng(seed)
    rows, masks = [], {}
    ys, xs = np.mgrid[0:480, 0:360] + 0.5
    for k in range(20):
        img = f"DEMO_{k:03d}"
        top, bottom = 90 + rng.normal(0, 5), 60 + rng.normal(0, 5)
        masks[img] = (np.abs(xs - 180) <= (top + (bottom - top) * ys / 480) / 2).astype(float)
        gt = dict(image_id=img, child_id=f"C{k // 4}", gt_sx=180, gt_sy=60, gt_ex=180, gt_ey=420, px_per_mm=2.5)
        for model, bias, sd, refuse in (("DEMO_REF", 0, 3, 0.0), ("DEMO_BIASED", 8, 3, 0.1)):
            if rng.random() < refuse:
                rows.append(dict(gt, model=model, rejected=True))
                continue
            e = rng.normal(0, sd, 4) + [0, bias, 0, bias]
            rows.append(dict(gt, model=model, pred_sx=180 + e[0], pred_sy=60 + e[1], pred_ex=180 + e[2], pred_ey=420 + e[3],
                             latency_ms=float(rng.normal(40, 5)), ram_mb=60.0, model_size_mb=9.4))
    return pd.DataFrame(rows), masks


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("predictions", nargs="?")
    ap.add_argument("--masks")
    ap.add_argument("--out", required=True)
    ap.add_argument("--demo", action="store_true")
    a = ap.parse_args()
    if a.demo:
        df, masks = demo()
    else:
        if not a.predictions:
            ap.error("predictions CSV required (or --demo)")
        df = pd.read_csv(a.predictions)
        masks = load_masks(a.masks, df["image_id"].unique()) if a.masks else None
    err = bm.pose_errors(df, masks)
    summary = bm.summarize_pose(err)
    if a.demo:
        summary.insert(0, "data", "DEMO_SYNTHETIC_DO_NOT_REPORT")
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    err.to_csv(f"{a.out}_per_image.csv", index=False)
    summary.to_csv(f"{a.out}_summary.csv", index=False)
    print(summary.to_string(index=False))


if __name__ == "__main__":
    main()
