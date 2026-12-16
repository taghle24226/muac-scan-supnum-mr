"""Before/after comparison of MobileSAM masks written by the iOS memory tests (SamMemoryProfileTests).

Each variant folder holds <image>_raw.u8 and <image>_clean.u8 (1 byte per pixel, 0 or 1). Every variant is compared
pixel by pixel with the baseline variant: number of differing pixels and IoU. An optimisation is acceptable only if its
masks are identical to the baseline, or if the differences stay within the parity thresholds (raw IoU > 0.99,
cleaned IoU > 0.95) AND are explained.

    python3 research/scripts/compare_sam_masks.py <dump_dir> --baseline baseline --out docs/pre_anthrovision/preuves/sam_memory_masks.csv
"""
from __future__ import annotations

import argparse
import csv
import sys
from pathlib import Path


def load(p: Path) -> bytes:
    return p.read_bytes()


def compare(a: bytes, b: bytes) -> tuple[int, float]:
    if len(a) != len(b):
        raise ValueError("different mask sizes")
    diff = sum(1 for x, y in zip(a, b) if x != y)
    inter = sum(1 for x, y in zip(a, b) if x and y)
    union = sum(1 for x, y in zip(a, b) if x or y)
    return diff, (1.0 if union == 0 else inter / union)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("dump_dir", type=Path)
    ap.add_argument("--baseline", default="baseline")
    ap.add_argument("--out", type=Path)
    a = ap.parse_args()
    base = a.dump_dir / a.baseline
    if not base.is_dir():
        print(f"baseline folder missing: {base}", file=sys.stderr)
        return 2
    rows = []
    worst = 1.0
    for variant in sorted(p for p in a.dump_dir.iterdir() if p.is_dir() and p.name != a.baseline):
        for ref in sorted(base.glob("*.u8")):
            other = variant / ref.name
            if not other.exists():
                rows.append(dict(variant=variant.name, file=ref.name, differing_pixels="MISSING", iou_vs_baseline=""))
                worst = 0.0
                continue
            diff, iou = compare(load(ref), load(other))
            worst = min(worst, iou)
            rows.append(dict(variant=variant.name, file=ref.name, differing_pixels=diff, iou_vs_baseline=round(iou, 6)))
    for v in sorted({r["variant"] for r in rows}):
        rs = [r for r in rows if r["variant"] == v]
        missing = sum(1 for r in rs if r["differing_pixels"] == "MISSING")
        if missing:
            print(f"{v}: FAIL, {missing}/{len(rs)} masks missing (the variant did not run to the end)")
            continue
        total = sum(r["differing_pixels"] for r in rs)
        print(f"{v}: {len(rs)} masks, {total} differing pixels in total, min IoU vs {a.baseline} "
              f"{min(r['iou_vs_baseline'] for r in rs):.6f}")
    if a.out:
        a.out.parent.mkdir(parents=True, exist_ok=True)
        with a.out.open("w", newline="") as f:
            w = csv.DictWriter(f, fieldnames=["variant", "file", "differing_pixels", "iou_vs_baseline"])
            w.writeheader()
            w.writerows(rows)
    return 0 if worst > 0.99 else 1


if __name__ == "__main__":
    sys.exit(main())
