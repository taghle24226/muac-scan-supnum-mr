#!/usr/bin/env python3
"""Train / evaluate / export a mobile arm segmenter: DeepLabV3 (ASPP head) on MobileNetV3-Large, torchvision,
2 classes (arm skin vs rest). Weights start RANDOM or from a local checkpoint: nothing is downloaded.

Examples
  # pipeline check on synthetic data (results are NOT accuracy, files are tagged DEMO_SYNTHETIC)
  python research/training/train_segmentation.py --synthetic --epochs 2 --out research/output/train_demo
  # real run, only after the AnthroVision checklist is fully signed (see ANTHROVISION_DATASET_REQUIREMENTS.md)
  python research/training/train_segmentation.py --manifest prepared/manifest.csv --checklist checklist.json \
      --init-checkpoint my_imagenet_backbone.pt --epochs 60 --out research/output/seg_run1

Outputs in --out: model.pt, model.onnx (opset 17, input 1x3xHxW float32 normalised ImageNet-style, output
1x2xHxW logits), metrics.json (IoU/Dice/boundary F on the val split, ONNX vs PyTorch max abs difference),
and model_card.md. Mobile integration: see PEDIATRIC_TRAINING_PIPELINE.md (ArmSegmenter interface, catalogue id
pediatric_arm_segmenter, status PLANNED until validated)."""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
import time
from pathlib import Path

import numpy as np
import torch
from torch.utils.data import DataLoader

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
sys.path.insert(0, str(HERE))
from seg_data import ManifestDataset, SyntheticArms  # noqa: E402
from muac.benchmarks import boundary_metrics, iou_dice  # noqa: E402


def build_model(num_classes: int = 2):
    from torchvision.models.segmentation import deeplabv3_mobilenet_v3_large
    return deeplabv3_mobilenet_v3_large(weights=None, weights_backbone=None, num_classes=num_classes, aux_loss=False)


class Exportable(torch.nn.Module):
    """Returns the logits tensor only (torchvision returns a dict)."""

    def __init__(self, m):
        super().__init__()
        self.m = m

    def forward(self, x):
        return self.m(x)["out"]


def dice_loss(logits, target):
    p = logits.softmax(1)[:, 1]
    t = (target == 1).float()
    inter = (p * t).sum((1, 2))
    return (1 - (2 * inter + 1) / (p.sum((1, 2)) + t.sum((1, 2)) + 1)).mean()


@torch.no_grad()
def recalibrate_bn(model, loader, device, max_batches: int = 50):
    """Re-estimates BatchNorm running statistics as a plain average over training batches. Needed because
    torchvision's MobileNetV3 uses BN momentum 0.01: after a short run the running stats are still near their
    initial values and eval-mode outputs are meaningless (seen: IoU 0 with a falling training loss)."""
    bns = [m for m in model.modules() if isinstance(m, torch.nn.modules.batchnorm._BatchNorm)]
    saved = [m.momentum for m in bns]
    for m in bns:
        m.reset_running_stats()
        m.momentum = None
    model.train()
    for i, (x, _) in enumerate(loader):
        if i >= max_batches:
            break
        model(x.to(device))
    for m, mom in zip(bns, saved):
        m.momentum = mom
    model.eval()


@torch.no_grad()
def evaluate(model, loader, device):
    model.eval()
    ious, dices, bfs = [], [], []
    for x, y in loader:
        pred = model(x.to(device))["out"].argmax(1).cpu().numpy().astype(bool)
        for p, g in zip(pred, y.numpy().astype(bool)):
            iou, dice = iou_dice(g, p)
            ious.append(iou)
            dices.append(dice)
            bfs.append(boundary_metrics(g, p, tolerance_px=2.0)["boundary_f"])
    return {"iou_mean": float(np.mean(ious)), "dice_mean": float(np.mean(dices)),
            "boundary_f2px_mean": float(np.nanmean(bfs)), "n": len(ious)}


def export_onnx(model, size: int, path: Path) -> dict:
    """Exports, then compares ONNX Runtime with PyTorch on a random input: max |difference|, the same relative to
    the largest logit, and the fraction of pixels whose predicted class agrees."""
    wrapped = Exportable(model).eval()
    x = torch.randn(1, 3, size, size)
    torch.onnx.export(wrapped, (x,), str(path), input_names=["image"], output_names=["logits"], opset_version=17,
                      dynamo=False)
    import onnx
    onnx.checker.check_model(onnx.load(str(path)))
    try:
        import onnxruntime as ort
    except ImportError:
        return {"max_abs_diff": None, "max_rel_diff": None, "mask_agreement": None}
    sess = ort.InferenceSession(str(path), providers=["CPUExecutionProvider"])
    out = sess.run(None, {"image": x.numpy()})[0]
    with torch.no_grad():
        ref = wrapped(x).numpy()
    diff = float(np.abs(out - ref).max())
    return {"max_abs_diff": diff, "max_rel_diff": diff / float(np.abs(ref).max()),
            "mask_agreement": float((out.argmax(1) == ref.argmax(1)).mean())}


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    src = ap.add_mutually_exclusive_group(required=True)
    src.add_argument("--synthetic", action="store_true", help="generated data, pipeline test only")
    src.add_argument("--manifest", help="prepared manifest CSV (image_path, mask_path, split)")
    ap.add_argument("--checklist", help="signed checklist JSON (required with --manifest)")
    ap.add_argument("--init-checkpoint", help="local state_dict to start from (no download)")
    ap.add_argument("--size", type=int, default=256)
    ap.add_argument("--epochs", type=int, default=2)
    ap.add_argument("--batch", type=int, default=8)
    ap.add_argument("--lr", type=float, default=1e-3)
    ap.add_argument("--n-train", type=int, default=64, help="synthetic only")
    ap.add_argument("--n-val", type=int, default=16, help="synthetic only")
    ap.add_argument("--seed", type=int, default=2026)
    ap.add_argument("--device", help="cpu / mps / cuda (default: mps if available, else cpu)")
    ap.add_argument("--out", required=True)
    a = ap.parse_args(argv)

    torch.manual_seed(a.seed)
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    if a.synthetic:
        train, val = SyntheticArms(a.n_train, a.size, seed=1), SyntheticArms(a.n_val, a.size, seed=2)
        tag = "DEMO_SYNTHETIC_DO_NOT_REPORT"
    else:
        train = ManifestDataset(a.manifest, "train", a.checklist, a.size)
        val = ManifestDataset(a.manifest, "val", a.checklist, a.size)
        tag = "AUTHORISED_DATA"
    device = a.device or ("mps" if torch.backends.mps.is_available() else "cpu")
    model = build_model().to(device)
    if a.init_checkpoint:
        missing, unexpected = model.load_state_dict(torch.load(a.init_checkpoint, map_location="cpu"), strict=False)
        print(f"checkpoint loaded; missing {len(missing)} unexpected {len(unexpected)} keys")
    opt = torch.optim.AdamW(model.parameters(), lr=a.lr, weight_decay=1e-4)
    ce = torch.nn.CrossEntropyLoss()
    dl = DataLoader(train, batch_size=a.batch, shuffle=True, num_workers=0)
    history = []
    t0 = time.time()
    for ep in range(a.epochs):
        model.train()
        losses = []
        for x, y in dl:
            logits = model(x.to(device))["out"]
            loss = ce(logits, y.to(device)) + dice_loss(logits, y.to(device))
            opt.zero_grad()
            loss.backward()
            opt.step()
            losses.append(loss.item())
        history.append(float(np.mean(losses)))
        print(f"epoch {ep + 1}/{a.epochs} loss {history[-1]:.4f}")
    recalibrate_bn(model, dl, device)
    metrics = evaluate(model, DataLoader(val, batch_size=a.batch), device)
    model = model.to("cpu")
    torch.save(model.state_dict(), out / "model.pt")
    onnx_check = export_onnx(model, a.size, out / "model.onnx")
    digest = hashlib.sha256((out / "model.onnx").read_bytes()).hexdigest()
    report = {"tag": tag, "model": "deeplabv3_mobilenet_v3_large (torchvision), 2 classes, random init"
              if not a.init_checkpoint else "deeplabv3_mobilenet_v3_large, init from local checkpoint",
              "size": a.size, "epochs": a.epochs, "train_loss": history, "val": metrics,
              "onnx_vs_torch": onnx_check, "onnx_sha256": digest,
              "onnx_mb": round((out / "model.onnx").stat().st_size / 1e6, 2),
              "params_m": round(sum(p.numel() for p in model.parameters()) / 1e6, 3),
              "train_seconds": round(time.time() - t0, 1), "device": device, "torch": torch.__version__}
    (out / "metrics.json").write_text(json.dumps(report, indent=2))
    (out / "model_card.md").write_text(
        f"# Arm segmenter ({tag})\n\nNot validated on children. Not for clinical use.\n\n```json\n"
        f"{json.dumps(report, indent=2)}\n```\n")
    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
