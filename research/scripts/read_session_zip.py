#!/usr/bin/env python3
"""Reads MUAC-Scan research sessions (§2.6, T5.6) exported from the phone.

A session ZIP (format_version 1, written by core/io/SessionArchive.kt) contains:
    session.json                 metadata, child, result, tape MUAC, frame ids
    frames/NN.jpg                keyframe (sensor orientation, full resolution)
    frames/NN_depth.png          raw depth, uint16 millimetres (0 = no data)
    frames/NN_confidence.png     raw depth confidence, uint16 0–255
    frames/NN.json               intrinsics, pose (mm + quaternion xyzw), theta, landmarks

The phone exports either one session ZIP or a ZIP containing several session ZIPs.

    python research/scripts/read_session_zip.py export.zip          # prints a summary
    from read_session_zip import load_sessions                       # in notebooks
"""
from __future__ import annotations

import io
import json
import sys
import zipfile
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np

SUPPORTED_VERSIONS = {1}


@dataclass
class Frame:
    index: str
    meta: dict
    image: np.ndarray | None = None        # H×W×3 RGB uint8
    depth_mm: np.ndarray | None = None     # h×w uint16
    confidence: np.ndarray | None = None   # h×w uint16 (0–255)

    @property
    def intrinsics(self) -> dict:
        return self.meta["intrinsics"]

    @property
    def pose(self) -> tuple[np.ndarray, np.ndarray]:
        """(translation mm [3], quaternion xyzw [4]) — ARCore camera→world."""
        p = self.meta["pose"]
        return np.array(p["translation_mm"], float), np.array(p["rotation_xyzw"], float)


@dataclass
class Session:
    meta: dict
    frames: list[Frame] = field(default_factory=list)

    @property
    def session_id(self) -> str:
        return self.meta.get("session_id", "?")


def _decode_png16(data: bytes) -> np.ndarray:
    import cv2
    arr = cv2.imdecode(np.frombuffer(data, np.uint8), cv2.IMREAD_UNCHANGED)
    if arr is None or arr.dtype != np.uint16:
        raise ValueError("expected a 16-bit PNG")
    return arr


def _decode_jpeg(data: bytes) -> np.ndarray:
    import cv2
    bgr = cv2.imdecode(np.frombuffer(data, np.uint8), cv2.IMREAD_COLOR)
    return None if bgr is None else cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)


def read_session(zf: zipfile.ZipFile, load_images: bool = True) -> Session:
    meta = json.loads(zf.read("session.json"))
    version = meta.get("format_version")
    if version not in SUPPORTED_VERSIONS:
        raise ValueError(f"unsupported session format {version}")
    names = set(zf.namelist())
    session = Session(meta)
    for idx in meta.get("frames", []):
        stem = f"frames/{idx}"
        f = Frame(idx, json.loads(zf.read(f"{stem}.json")))
        if load_images:
            if f"{stem}.jpg" in names:
                f.image = _decode_jpeg(zf.read(f"{stem}.jpg"))
            if f"{stem}_depth.png" in names:
                f.depth_mm = _decode_png16(zf.read(f"{stem}_depth.png"))
            if f"{stem}_confidence.png" in names:
                f.confidence = _decode_png16(zf.read(f"{stem}_confidence.png"))
        session.frames.append(f)
    return session


def load_sessions(path: str | Path, load_images: bool = True) -> list[Session]:
    """One session ZIP, or a ZIP of session ZIPs (export of several sessions)."""
    with zipfile.ZipFile(path) as zf:
        if "session.json" in zf.namelist():
            return [read_session(zf, load_images)]
        sessions = []
        for name in sorted(n for n in zf.namelist() if n.endswith(".zip")):
            with zipfile.ZipFile(io.BytesIO(zf.read(name))) as inner:
                sessions.append(read_session(inner, load_images))
        return sessions


def main(argv):
    for path in argv[1:]:
        for s in load_sessions(path):
            m = s.meta
            print(f"{s.session_id}: mode={m.get('mode')} frames={len(s.frames)} "
                  f"muac={m.get('result', {}).get('corrected_muac_mm') if isinstance(m.get('result'), dict) else None} "
                  f"tape={m.get('tape_muac_mm')}")
            for f in s.frames:
                d = f.depth_mm
                print(f"  {f.index}: theta={f.meta.get('theta_rad')} image={None if f.image is None else f.image.shape} "
                      f"depth={None if d is None else (d.shape, int(np.median(d[d > 0])) if (d > 0).any() else None)}")


if __name__ == "__main__":
    main(sys.argv)
