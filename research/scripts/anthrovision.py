#!/usr/bin/env python3
"""Reception of AnthroVision (or any authorised paediatric dataset). Read-only on the source folder.

  # 1. inventory (no assumption on the content)
  python research/scripts/anthrovision.py inventory /path/AnthroVision --out research/data/anthrovision/audit
  # 2. a human writes mapping.json (template: --template) after reading the dataset documentation,
  #    and checklist.json (licence, ethics, consent: every item must be true)
  python research/scripts/anthrovision.py template --out research/data/anthrovision
  # 3. audit + clean + split by child + COCO export (refused while the checklist is not all true)
  python research/scripts/anthrovision.py prepare /path/AnthroVision --mapping mapping.json \
      --checklist checklist.json --out research/data/anthrovision/prepared
  # 4. annotation package (landmarks, masks, reference MUAC) for the images that lack them (signed checklist only)
  python research/scripts/anthrovision.py annotate research/data/anthrovision/prepared /path/AnthroVision \
      --checklist checklist.json --out research/data/anthrovision/annotation
  # 5. check the filled annotation CSV and masks before training
  python research/scripts/anthrovision.py check-annotations annotation/annotation_tasks.csv --root annotation
Outputs stay in research/data/ (never committed). Formats: docs/pre_anthrovision/ANTHROVISION_DATASET_REQUIREMENTS.md.
"""
import argparse
import json
import os
import sys
from pathlib import Path

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from muac import dataset as ds  # noqa: E402


def cmd_inventory(a):
    inv = ds.inventory(a.root)
    Path(a.out).mkdir(parents=True, exist_ok=True)
    with open(Path(a.out) / "inventory.json", "w", encoding="utf-8") as f:
        json.dump(inv, f, ensure_ascii=False, indent=1)
    print(json.dumps(inv, ensure_ascii=False, indent=1))


def cmd_template(a):
    Path(a.out).mkdir(parents=True, exist_ok=True)
    mapping = {"table": "<labels file, relative to the dataset root>", "sep": ",", "age_unit": "months",
               "columns": {k: None for k in ds.SCHEMA}, "constants": {},
               "_doc": {k: v["doc"] for k, v in ds.SCHEMA.items()}}
    with open(Path(a.out) / "mapping_TEMPLATE.json", "w", encoding="utf-8") as f:
        json.dump(mapping, f, ensure_ascii=False, indent=1)
    with open(Path(a.out) / "checklist_TEMPLATE.json", "w", encoding="utf-8") as f:
        json.dump({k: False for k in ds.CHECKLIST_ITEMS} | {"_signed_by": "", "_date": "", "_evidence": ""}, f, indent=1)
    print(f"templates written to {a.out}")


def cmd_prepare(a):
    ok, missing = ds.checklist_ok(a.checklist)
    if not ok and not a.audit_only:
        sys.exit(f"REFUSED: checklist incomplete ({', '.join(missing)}). Use --audit-only to audit without preparing.")
    manifest = ds.normalise(a.root, ds.load_mapping(a.mapping))
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    report = ds.quality_report(manifest, a.root)
    report["checklist_ok"], report["checklist_missing"] = ok, missing
    with open(out / "quality_report.json", "w", encoding="utf-8") as f:
        json.dump(report, f, ensure_ascii=False, indent=1, default=str)
    print(json.dumps(report, ensure_ascii=False, indent=1, default=str))
    if a.audit_only:
        return
    kept, excluded = ds.clean(manifest)
    kept["split"] = ds.split_by_child(kept)
    kept.to_csv(out / "manifest.csv", index=False)
    excluded.to_csv(out / "excluded.csv", index=False)
    from PIL import Image
    sizes = {}
    for p in kept["image_path"].astype(str):
        with Image.open(Path(a.root) / p) as im:
            sizes[p] = (im.width, im.height)
    for split, g in kept.groupby("split"):
        n = ds.export_coco_keypoints(g, sizes, out / f"coco_{split}.json")
        g[g["mask_path"].notna()][["image_path", "mask_path", "child_id"]].to_csv(out / f"seg_{split}.csv", index=False)
        print(f"{split}: {g['child_id'].nunique()} children, {len(g)} images, {n} with landmarks")


def cmd_annotate(a):
    ok, missing = ds.checklist_ok(a.checklist)
    if not ok:
        sys.exit(f"REFUSED: checklist incomplete ({', '.join(missing)}). No annotation package without authorisation.")
    import pandas as pd
    from PIL import Image
    manifest = pd.read_csv(Path(a.prepared) / "manifest.csv")
    problems = ds.check_pseudonymised_and_split(manifest)
    if problems:
        sys.exit("REFUSED: " + "; ".join(problems))
    sizes = {}
    for p in manifest["image_path"].astype(str):
        with Image.open(Path(a.root) / p) as im:
            sizes[p] = (im.width, im.height)
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    tasks = ds.annotation_tasks(manifest, sizes)
    tasks.to_csv(out / "annotation_tasks.csv", index=False)
    ds.muac_reference_sheet(manifest).to_csv(out / "muac_reference.csv", index=False)
    with open(out / "coco_landmarks_template.json", "w", encoding="utf-8") as f:
        json.dump(ds.coco_annotation_template(tasks), f)
    for split in sorted(manifest["split"].unique()):
        (out / "masks" / split).mkdir(parents=True, exist_ok=True)
    todo = tasks["to_annotate"].str.len().gt(0).sum()
    print(f"{len(tasks)} images ({manifest['child_id'].nunique()} children), {todo} with something to annotate -> {out}")


def cmd_check_annotations(a):
    import pandas as pd
    report = ds.check_annotations(pd.read_csv(a.csv), a.root)
    print(json.dumps(report, ensure_ascii=False, indent=1))
    if not report["ok"]:
        sys.exit(1)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("inventory"); p.add_argument("root"); p.add_argument("--out", required=True); p.set_defaults(f=cmd_inventory)
    p = sub.add_parser("template"); p.add_argument("--out", required=True); p.set_defaults(f=cmd_template)
    p = sub.add_parser("prepare"); p.add_argument("root"); p.add_argument("--mapping", required=True)
    p.add_argument("--checklist"); p.add_argument("--out", required=True); p.add_argument("--audit-only", action="store_true")
    p.set_defaults(f=cmd_prepare)
    p = sub.add_parser("annotate"); p.add_argument("prepared"); p.add_argument("root"); p.add_argument("--checklist")
    p.add_argument("--out", required=True); p.set_defaults(f=cmd_annotate)
    p = sub.add_parser("check-annotations"); p.add_argument("csv"); p.add_argument("--root", required=True)
    p.set_defaults(f=cmd_check_annotations)
    a = ap.parse_args()
    a.f(a)


if __name__ == "__main__":
    main()
