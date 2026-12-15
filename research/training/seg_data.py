"""Data for arm-segmentation training.

Two sources only:
- `SyntheticArms`: generated images (tapered "arm" on a textured background). Used to test the pipeline end to end;
  results on it say NOTHING about children and must never be reported as accuracy.
- `ManifestDataset`: images + masks listed in a manifest produced by `scripts/anthrovision.py prepare`, which refuses
  to run until every licence/ethics item of the checklist is true. This module re-checks the checklist.

No image is downloaded here. No pretrained weight is downloaded anywhere in research/training.
"""
from __future__ import annotations

import math
import sys
from pathlib import Path

import numpy as np
import torch
from torch.utils.data import Dataset

MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # research/, for the muac package


def to_tensor(rgb_uint8: np.ndarray) -> torch.Tensor:
    x = (rgb_uint8.astype(np.float32) / 255.0 - MEAN) / STD
    return torch.from_numpy(x.transpose(2, 0, 1).copy())


class SyntheticArms(Dataset):
    """Deterministic synthetic scenes: one tapered limb (skin-like colour drawn at random), random angle, width,
    background noise and a "sleeve" band of another colour above the arm. Mask: 1 = arm skin, 0 = rest."""

    def __init__(self, n: int, size: int = 256, seed: int = 0):
        self.n, self.size, self.seed = n, size, seed

    def __len__(self):
        return self.n

    def sample(self, i: int):
        rng = np.random.default_rng(self.seed * 100_003 + i)
        s = self.size
        img = rng.normal(rng.uniform(60, 180), 18, size=(s, s, 3)).clip(0, 255)
        img += rng.uniform(-30, 30, size=(1, 1, 3))
        yy, xx = np.mgrid[0:s, 0:s].astype(np.float32)
        ang = rng.uniform(-0.5, 0.5)
        cx = s * rng.uniform(0.35, 0.65)
        u = np.array([math.sin(ang), math.cos(ang)], dtype=np.float32)  # along the arm (x, y)
        n = np.array([u[1], -u[0]], dtype=np.float32)
        y0, y1 = s * 0.12, s * 0.92
        t = ((xx - cx) * u[0] + (yy - y0) * u[1]) / (y1 - y0)       # 0 at shoulder, 1 at elbow
        d = np.abs((xx - cx) * n[0] + (yy - y0) * n[1])
        half = s * rng.uniform(0.07, 0.13) * (1.0 - 0.25 * t)         # tapered
        limb = (t >= 0) & (t <= 1) & (d <= half)
        sleeve_end = rng.uniform(0.0, 0.3)
        sleeve = limb & (t < sleeve_end)
        arm = limb & ~sleeve
        skin = np.array([rng.uniform(90, 200), rng.uniform(55, 140), rng.uniform(35, 110)])
        cloth = rng.uniform(0, 255, size=3)
        img[arm] = skin + rng.normal(0, 6, size=(int(arm.sum()), 3))
        img[sleeve] = cloth + rng.normal(0, 6, size=(int(sleeve.sum()), 3))
        return img.clip(0, 255).astype(np.uint8), arm.astype(np.int64)

    def __getitem__(self, i):
        img, mask = self.sample(i)
        return to_tensor(img), torch.from_numpy(mask)


class ManifestDataset(Dataset):
    """Rows of a prepared manifest (columns image_path, mask_path, split). Requires the signed checklist."""

    def __init__(self, manifest_csv, split: str, checklist_json, size: int = 256):
        import pandas as pd
        from muac.dataset import checklist_ok
        ok, missing = checklist_ok(checklist_json)
        if not ok:
            raise PermissionError(f"checklist not complete, refusing to load data: {missing}")
        df = pd.read_csv(manifest_csv)
        need = {"image_path", "mask_path", "split"}
        if not need <= set(df.columns):
            raise ValueError(f"manifest needs columns {sorted(need)}")
        self.rows = df[(df["split"] == split) & df["mask_path"].notna()].reset_index(drop=True)
        self.root = Path(manifest_csv).parent
        self.size = size

    def __len__(self):
        return len(self.rows)

    def __getitem__(self, i):
        from PIL import Image
        r = self.rows.iloc[i]
        img = Image.open(self.root / r["image_path"]).convert("RGB").resize((self.size, self.size), Image.BILINEAR)
        mask = Image.open(self.root / r["mask_path"]).convert("L").resize((self.size, self.size), Image.NEAREST)
        return to_tensor(np.asarray(img)), torch.from_numpy((np.asarray(mask) > 127).astype(np.int64))
