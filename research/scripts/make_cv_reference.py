#!/usr/bin/env python3
"""OpenCV reference outputs for the pure-Kotlin re-implementations in core (MaskOps, ImageQuality).

    python research/scripts/make_cv_reference.py android/core/src/test/resources/cv_reference
"""
import json
import sys
from pathlib import Path

import cv2
import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from muac import geometry  # noqa: E402

out = Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
rng = np.random.default_rng(7)
cases = []
for k in range(4):
    h, w = 90 + 10 * k, 120
    m = np.zeros((h, w), np.uint8)
    cv2.ellipse(m, (60, h // 2), (18 + 3 * k, 35), 10 * k, 0, 360, 1, -1)       # main "arm"
    cv2.circle(m, (15, 15), 6 + k, 1, -1)                                       # separate blob
    m[rng.random((h, w)) < 0.03] = 1                                            # salt
    m[(rng.random((h, w)) < 0.03) & (m == 1)] = 0                               # pepper
    for kernel in (3, 5):
        mid = (60.4, h / 2 + 0.3) if k != 3 else (2.0, 2.0)                     # case 3: M on background
        clean = geometry.clean_mask(m > 0, mid, kernel)
        name = f"mask{k}_k{kernel}"
        cv2.imwrite(str(out / f"{name}_in.png"), m * 255)
        cv2.imwrite(str(out / f"{name}_out.png"), clean.astype(np.uint8) * 255)
        cases.append({"name": name, "kernel": kernel, "mid": mid})

img = np.zeros((64, 80), np.float64)
img += np.linspace(0, 200, 80)[None, :]
img[20:40, 30:50] = 255 - img[20:40, 30:50]
img = np.clip(img + rng.normal(0, 8, img.shape), 0, 255).astype(np.uint8)
cv2.imwrite(str(out / "gray.png"), img)
lap = cv2.Laplacian(img.astype(np.float64), cv2.CV_64F, ksize=1)[1:-1, 1:-1]
roi_lap = cv2.Laplacian(img.astype(np.float64), cv2.CV_64F, ksize=1)[10:50, 20:70]
ref = {
    "cases": cases,
    "laplacian_var_interior": float(lap.var()),
    "laplacian_var_roi_x20_70_y10_50": float(roi_lap.var()),
    "mean_roi_x20_70_y10_50": float(img[10:50, 20:70].mean()),
    "kernels": {str(s): cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (s, s)).tolist() for s in (1, 3, 5, 7, 9)},
}
(out / "reference.json").write_text(json.dumps(ref, indent=1))
print("wrote", len(cases), "mask cases to", out)
