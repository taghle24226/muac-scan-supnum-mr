#!/usr/bin/env python3
"""Compares arm segmenters (MobileSAM, EdgeSAM, future paediatric model…) on the SAME images.

Input CSV, one row per (image, model):
  image_id, child_id, model, gt_mask, pred_mask (empty = refused), sx, sy, ex, ey (REFERENCE landmarks,
  identical for all models so only the mask differs), px_per_mm, reference_muac_mm, latency_ms, ram_mb, energy_mj
Mask paths are PNG (0 / 255), relative to the CSV folder.
Output: <out>_per_image.csv and <out>_summary.csv: IoU, Dice, boundary F (2 px), contour distance,
width at M (median of the 5 scan lines, as in the app), its impact on the perimeter, latency, memory, energy.

  python research/scripts/segmentation_benchmark.py masks.csv --out results/seg
  python research/scripts/segmentation_benchmark.py --demo --out /tmp/seg_demo   # synthetic, marked DEMO
"""
import argparse
import os
import sys

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from muac import benchmarks as bm  # noqa: E402


def read_mask(base, path):
    import cv2
    if not isinstance(path, str) or not path:
        return None
    m = cv2.imread(os.path.join(base, path), cv2.IMREAD_GRAYSCALE)
    if m is None:
        raise FileNotFoundError(path)
    return m.astype(float) / 255.0


def demo(seed=0):
    """Synthetic masks with KNOWN defects (dilation, erosion, ragged edge). Never report these numbers."""
    rng = np.random.default_rng(seed)
    ys, xs = np.mgrid[0:480, 0:360] + 0.5
    samples = []
    for k in range(12):
        half = 40 + rng.normal(0, 4)
        gt = (np.abs(xs - 180) <= half).astype(float)
        common = dict(shoulder_xy=(180, 60), elbow_xy=(180, 420), px_per_mm=2.5, reference_muac_mm=2 * np.pi * half / 2.5 * 0.92,
                      child_id=f"C{k // 3}")
        samples.append(bm.SegSample(f"DEMO_{k:03d}", "DEMO_REF", gt, gt.copy(), latency_ms=1400, ram_mb=180, **common))
        ragged = (np.abs(xs - 180) <= half + 2 + 1.5 * np.sin(ys / 7)).astype(float)
        samples.append(bm.SegSample(f"DEMO_{k:03d}", "DEMO_CANDIDATE", gt, ragged if rng.random() > 0.1 else None,
                                    latency_ms=120, ram_mb=90, **common))
    return samples


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("table", nargs="?")
    ap.add_argument("--out", required=True)
    ap.add_argument("--tolerance-px", type=float, default=2.0)
    ap.add_argument("--demo", action="store_true")
    a = ap.parse_args()
    if a.demo:
        samples = demo()
    else:
        if not a.table:
            ap.error("CSV required (or --demo)")
        base = os.path.dirname(os.path.abspath(a.table))
        df = pd.read_csv(a.table)
        samples = []
        for r in df.itertuples(index=False):
            d = r._asdict()
            opt = lambda k: None if k not in d or pd.isna(d[k]) else d[k]  # noqa: E731
            samples.append(bm.SegSample(str(d["image_id"]), str(d["model"]), read_mask(base, d["gt_mask"]), read_mask(base, opt("pred_mask")),
                                        (d["sx"], d["sy"]), (d["ex"], d["ey"]), opt("px_per_mm"), opt("reference_muac_mm"),
                                        opt("latency_ms"), opt("ram_mb"), opt("energy_mj"), opt("child_id")))
    err = bm.segmentation_errors(samples, a.tolerance_px)
    summary = bm.summarize_segmentation(err)
    if a.demo:
        summary.insert(0, "data", "DEMO_SYNTHETIC_DO_NOT_REPORT")
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    err.to_csv(f"{a.out}_per_image.csv", index=False)
    summary.to_csv(f"{a.out}_summary.csv", index=False)
    print(summary.to_string(index=False))


if __name__ == "__main__":
    main()
