#!/usr/bin/env python3
"""Exports MobileSAM (Apache 2.0) to two ONNX files for ONNX Runtime Android (T3.4).

    python research/scripts/export_mobilesam_onnx.py \
        --weights research/models/mobile_sam.pt \
        --out android/app/src/main/assets/models \
        --reference android/segmentation/src/test/resources/sam_reference

Encoder  mobile_sam_encoder.onnx
    in : image            float32 [1, 3, 1024, 1024]  RGB, (x − mean) / std, resized so the longest
                          side is 1024 and zero-padded bottom/right (SAM preprocessing)
    out: image_embeddings float32 [1, 256, 64, 64]
Decoder  mobile_sam_decoder.onnx  (SamOnnxModel, return_single_mask=False)
    in : image_embeddings [1,256,64,64], point_coords [1,N,2] (in the 1024 frame),
         point_labels [1,N] (1 positive, 0 negative, 2/3 box corners, −1 padding),
         mask_input [1,1,256,256], has_mask_input [1], orig_im_size [2] (h, w)
    out: masks [1,4,h,w] logits, iou_predictions [1,4], low_res_masks [1,4,256,256]
    The app keeps the best of masks 1..3 by iou_predictions (= SamPredictor multimask_output=True).

--reference writes synthetic test images (no personal data), prompts and the PyTorch masks so
the Android/JVM implementation can be checked against PyTorch (IoU), see ArmSegmenterJvmTest.
"""
from __future__ import annotations

import argparse
import json
import sys
import warnings
from pathlib import Path

import numpy as np
import torch

warnings.filterwarnings("ignore")
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from mobile_sam import SamPredictor, sam_model_registry  # noqa: E402
from mobile_sam.utils.onnx import SamOnnxModel  # noqa: E402

from muac import geometry  # noqa: E402
from muac.config import DEFAULT  # noqa: E402

OPSET = 17
PIXEL_MEAN = [123.675, 116.28, 103.53]
PIXEL_STD = [58.395, 57.12, 57.375]


FP16_WEIGHTS = True  # store weights as float16 on disk, compute in float32 (APK < 80 MB, §3)
FP16_MIN_ELEMENTS = 1024  # small tensors (biases, scalars) stay float32


def fp16_weight_storage(path: Path) -> None:
    """Halves the file size: each large float32 initializer W becomes W_fp16 + Cast(to=float32).
    Arithmetic stays float32 (ONNX Runtime CPU kernels), only weight precision is reduced
    (relative error ≈ 5e-4). Checked against PyTorch by SamOnnxSegmenterTest (IoU)."""
    import onnx
    from onnx import TensorProto, helper, numpy_helper

    model = onnx.load(str(path))
    g = model.graph
    keep, casts = [], []
    for init in g.initializer:
        arr = numpy_helper.to_array(init)
        if init.data_type == TensorProto.FLOAT and arr.size >= FP16_MIN_ELEMENTS:
            half = numpy_helper.from_array(arr.astype(np.float16), init.name + "__fp16")
            keep.append(half)
            casts.append(helper.make_node("Cast", [half.name], [init.name], to=TensorProto.FLOAT, name=init.name + "__cast"))
        else:
            keep.append(init)
    del g.initializer[:]
    g.initializer.extend(keep)
    nodes = list(g.node)
    del g.node[:]
    g.node.extend(casts + nodes)
    onnx.save(model, str(path))


class EncoderOnly(torch.nn.Module):
    def __init__(self, sam):
        super().__init__()
        self.encoder = sam.image_encoder

    def forward(self, image):
        return self.encoder(image)


def export(sam, out: Path):
    out.mkdir(parents=True, exist_ok=True)
    enc_path, dec_path = out / "mobile_sam_encoder.onnx", out / "mobile_sam_decoder.onnx"
    dummy = torch.randn(1, 3, 1024, 1024)
    torch.onnx.export(EncoderOnly(sam), (dummy,), str(enc_path), input_names=["image"],
                      output_names=["image_embeddings"], opset_version=OPSET, dynamo=False)
    dec = SamOnnxModel(sam, return_single_mask=False)
    emb = torch.randn(1, 256, 64, 64)
    inputs = (
        emb,
        torch.randint(0, 1024, (1, 5, 2), dtype=torch.float),
        torch.randint(0, 4, (1, 5), dtype=torch.float),
        torch.zeros(1, 1, 256, 256),
        torch.tensor([0.0]),
        torch.tensor([960.0, 1280.0]),
    )
    torch.onnx.export(
        dec, inputs, str(dec_path),
        input_names=["image_embeddings", "point_coords", "point_labels", "mask_input", "has_mask_input", "orig_im_size"],
        output_names=["masks", "iou_predictions", "low_res_masks"],
        dynamic_axes={"point_coords": {1: "num_points"}, "point_labels": {1: "num_points"}},
        opset_version=OPSET, dynamo=False,
    )
    import onnx
    for p in (enc_path, dec_path):
        if FP16_WEIGHTS:
            fp16_weight_storage(p)
        onnx.checker.check_model(str(p))
        print(f"{p.name}: {p.stat().st_size / 1e6:.1f} Mo, opset {OPSET}")


def synthetic_images(n=10, seed=0):
    """Arm-like bands at various angles/widths/colours on textured backgrounds, longest side 1024."""
    import cv2
    rng = np.random.default_rng(seed)
    cases = []
    for k in range(n):
        h, w = (1024, 768) if k % 2 == 0 else (768, 1024)
        # Smooth low-entropy background (a vertical gradient) so reference PNGs stay small in git.
        top, bottom = rng.integers(40, 140, 3), rng.integers(40, 140, 3)
        t = np.linspace(0, 1, h)[:, None, None]
        img = np.repeat((top * (1 - t) + bottom * t).astype(np.uint8), w, axis=1)
        for _ in range(6):  # background clutter
            c = tuple(int(v) for v in rng.integers(0, 255, 3))
            cv2.circle(img, (int(rng.integers(0, w)), int(rng.integers(0, h))), int(rng.integers(20, 90)), c, -1)
        angle = np.deg2rad(rng.uniform(-25, 25))
        u = np.array([np.sin(angle), np.cos(angle)])
        s = np.array([w / 2 + rng.uniform(-80, 80), h * 0.15])
        length = h * rng.uniform(0.55, 0.7)
        e = s + u * length
        width = rng.uniform(0.25, 0.4) * length
        n_ = np.array([-u[1], u[0]])
        quad = np.array([s + n_ * width / 2, e + n_ * width / 2, e - n_ * width / 2, s - n_ * width / 2]).astype(np.int32)
        skin = tuple(int(v) for v in rng.choice([[200, 160, 130], [140, 95, 70], [90, 60, 45], [60, 40, 30]]))
        cv2.fillConvexPoly(img, quad, skin)
        cases.append((img, s, e))
    return cases


def write_reference(sam, out: Path):
    import cv2
    out.mkdir(parents=True, exist_ok=True)
    predictor = SamPredictor(sam)
    L = DEFAULT.landmarks
    index = []
    for k, (img, s, e) in enumerate(synthetic_images()):
        frame = geometry.arm_frame(s, 1.0, e, 1.0, img.shape[0], L)
        pos = frame.points_along(L.positive_prompt_fractions)
        neg = frame.negative_prompts(L.initial_width_fraction_of_arm_length * frame.length_px, L.negative_prompt_width_factor)
        box = frame.bounding_box(L.box_margin_fraction)
        predictor.set_image(img)  # RGB
        coords = np.array(pos + neg, np.float32)
        labels = np.array([1] * len(pos) + [0] * len(neg))
        masks, scores, _ = predictor.predict(point_coords=coords, point_labels=labels, box=box.astype(np.float32), multimask_output=True)
        best = int(np.argmax(scores))
        name = f"synth_{k:02d}"
        cv2.imwrite(str(out / f"{name}.png"), cv2.cvtColor(img, cv2.COLOR_RGB2BGR))
        cv2.imwrite(str(out / f"{name}_mask.png"), (masks[best] * 255).astype(np.uint8))
        clean = geometry.clean_mask(masks[best], frame.mid, DEFAULT.segmentation.morph_kernel_px)
        cv2.imwrite(str(out / f"{name}_mask_clean.png"), clean.astype(np.uint8) * 255)
        index.append({
            "name": name, "width": int(img.shape[1]), "height": int(img.shape[0]),
            "shoulder": [float(v) for v in s], "elbow": [float(v) for v in e],
            "points": coords.tolist(), "labels": labels.tolist(), "box": box.tolist(),
            "score": float(scores[best]), "mask_area": int(masks[best].sum()),
        })
        print(f"{name}: score {scores[best]:.3f}, area {int(masks[best].sum())}")
    (out / "index.json").write_text(json.dumps({"pixel_mean": PIXEL_MEAN, "pixel_std": PIXEL_STD, "cases": index}, indent=1))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--weights", type=Path, required=True)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--reference", type=Path)
    args = ap.parse_args()
    def load():
        return sam_model_registry["vit_t"](checkpoint=str(args.weights)).eval()

    # Use a FRESH model for each step: torch.onnx.export alters internal state of the traced
    # model (observed: masks from the same object after export no longer match the exported
    # graph nor a freshly loaded model; see docs/DECISIONS.md).
    if args.reference:
        write_reference(load(), args.reference)
    export(load(), args.out)


if __name__ == "__main__":
    main()
