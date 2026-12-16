#!/usr/bin/env python3
"""MobileSAM parity, Python side: runs the SAME two ONNX files as the apps
(android/app/src/main/assets/models/mobile_sam_{encoder,decoder}.onnx) with ONNX Runtime Python, on the SAME reference
images and prompts as the Android (SamOnnxSegmenterTest) and iOS (SamParityTests) tests, and compares with the PyTorch
masks of export_mobilesam_onnx.py. Same pre/post-processing as SamTransforms (Kotlin/Swift): RGB normalised, longest
side 1024, zero padding bottom/right, box corners labels 2/3, best of masks 1..3, logit > 0, then clean_mask.

  python research/scripts/sam_parity.py --out docs/pre_anthrovision/preuves/sam_parity_python.csv
Needs onnxruntime (not available for Python 3.15 yet: use a 3.12 environment)."""
from __future__ import annotations

import argparse
import csv
import json
import resource
import sys
import time
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "research"))
from muac import geometry  # noqa: E402
from muac.config import DEFAULT  # noqa: E402

REF = ROOT / "android/segmentation/src/test/resources/sam_reference"
MODELS = ROOT / "android/app/src/main/assets/models"


def read_png(path):
    from PIL import Image
    return np.asarray(Image.open(path).convert("RGB"))


def iou(a, b):
    u = np.logical_or(a, b).sum()
    return 1.0 if u == 0 else float(np.logical_and(a, b).sum() / u)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", required=True)
    a = ap.parse_args(argv)
    import onnxruntime as ort
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = DEFAULT.segmentation.onnx_threads if hasattr(DEFAULT.segmentation, "onnx_threads") else 4
    enc = ort.InferenceSession(str(MODELS / "mobile_sam_encoder.onnx"), opts, providers=["CPUExecutionProvider"])
    dec = ort.InferenceSession(str(MODELS / "mobile_sam_decoder.onnx"), opts, providers=["CPUExecutionProvider"])
    io = {"encoder_inputs": [(i.name, i.shape, i.type) for i in enc.get_inputs()],
          "encoder_outputs": [(o.name, o.shape, o.type) for o in enc.get_outputs()],
          "decoder_inputs": [(i.name, i.shape, i.type) for i in dec.get_inputs()],
          "decoder_outputs": [(o.name, o.shape, o.type) for o in dec.get_outputs()]}
    print(json.dumps(io))
    index = json.loads((REF / "index.json").read_text())
    mean, std = np.array(index["pixel_mean"], np.float32), np.array(index["pixel_std"], np.float32)
    rows = []
    for c in index["cases"]:
        name, w, h = c["name"], c["width"], c["height"]
        img = read_png(REF / f"{name}.png")
        scale = 1024 / max(w, h)
        assert abs(scale - 1) < 1e-9, "reference images already have their longest side = 1024"
        x = np.zeros((1, 3, 1024, 1024), np.float32)
        x[0, :, :h, :w] = ((img.astype(np.float32) - mean) / std).transpose(2, 0, 1)
        t0 = time.perf_counter()
        emb = enc.run(None, {"image": x})[0]
        t1 = time.perf_counter()
        pts = np.array(c["points"], np.float32) * scale
        box = np.array(c["box"], np.float32).reshape(2, 2) * scale
        coords = np.concatenate([pts, box])[None]
        labels = np.array(c["labels"] + [2, 3], np.float32)[None]
        masks, ious = dec.run(["masks", "iou_predictions"], {
            "image_embeddings": emb, "point_coords": coords, "point_labels": labels,
            "mask_input": np.zeros((1, 1, 256, 256), np.float32), "has_mask_input": np.zeros(1, np.float32),
            "orig_im_size": np.array([h, w], np.float32)})
        t2 = time.perf_counter()
        best = 1 + int(np.argmax(ious[0, 1:]))
        raw = masks[0, best] > DEFAULT.segmentation.mask_logit_threshold
        frame = geometry.arm_frame(np.array(c["shoulder"]), 1.0, np.array(c["elbow"]), 1.0, h, DEFAULT.landmarks)
        clean = geometry.clean_mask(raw, frame.mid, DEFAULT.segmentation.morph_kernel_px)
        ref = read_png(REF / f"{name}_mask.png")[..., 0] > 127
        ref_clean = read_png(REF / f"{name}_mask_clean.png")[..., 0] > 127
        rows.append(dict(platform="python_onnxruntime", runtime=f"onnxruntime {ort.__version__}", device="Mac (CPU)",
                         image=name, iou_raw_vs_pytorch=round(iou(raw, ref), 5),
                         iou_clean_vs_pytorch=round(iou(clean, ref_clean), 5),
                         area_px=int(raw.sum()), area_pytorch_px=int(ref.sum()), score=round(float(ious[0, best]), 4),
                         score_pytorch=round(c["score"], 4), encoder_ms=round((t1 - t0) * 1000),
                         decoder_ms=round((t2 - t1) * 1000),
                         peak_rss_mb=round(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1048576)))
        r = rows[-1]
        print(f"SAM_PARITY python {name}: IoU raw={r['iou_raw_vs_pytorch']:.4f} clean={r['iou_clean_vs_pytorch']:.4f} "
              f"score={r['score']:.3f} (pytorch {r['score_pytorch']:.3f}) enc={r['encoder_ms']}ms dec={r['decoder_ms']}ms")
    Path(a.out).parent.mkdir(parents=True, exist_ok=True)
    with open(a.out, "w", newline="") as f:
        wr = csv.DictWriter(f, fieldnames=list(rows[0]))
        wr.writeheader()
        wr.writerows(rows)
    mn = min(r["iou_raw_vs_pytorch"] for r in rows)
    mc = min(r["iou_clean_vs_pytorch"] for r in rows)
    print(f"SAM_PARITY python min raw {mn:.4f}, min clean {mc:.4f}")
    return 0 if (mn > 0.99 and mc > 0.95) else 1


if __name__ == "__main__":
    sys.exit(main())
