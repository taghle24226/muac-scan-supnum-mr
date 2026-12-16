"""Reception, audit and preparation of an external paediatric dataset (AnthroVision or any other).

Nothing here assumes the real content of AnthroVision. The flow is:
1. inventory(root)            — what files are there (automatic, read-only);
2. a mapping JSON written by a human after reading the dataset documentation, which says which source
   column / file gives each field of OUR schema (or that it is absent);
3. normalise(...)             — builds our manifest from the mapping;
4. quality_report(manifest)   — missing fields, ages outside 6–59 months, non-pseudonymised ids, duplicates;
5. split_by_child(manifest)   — deterministic train/val/test split, never one child in two splits;
6. export_coco_keypoints / mask lists for RTMPose and segmentation training.
The licence/ethics questions are a separate human checklist (ANTHROVISION_DATASET_REQUIREMENTS.md);
the code refuses to prepare training data while that checklist is not signed (see checklist_ok).
"""
from __future__ import annotations

import hashlib
import json
import os
import re
from collections import Counter
from pathlib import Path

import pandas as pd

IMAGE_EXT = {".jpg", ".jpeg", ".png", ".bmp", ".tif", ".tiff", ".heic", ".webp"}
ANNOTATION_EXT = {".json", ".csv", ".xml", ".txt", ".tsv", ".yaml", ".yml", ".mat", ".npz", ".npy"}

# Our schema. "required_for" says which use needs the field; None = always required.
SCHEMA = {
    "child_id": dict(required_for=None, doc="pseudonymised child identifier (never a name)"),
    "image_path": dict(required_for=None, doc="path relative to the dataset root"),
    "age_months": dict(required_for=None, doc="age in months (6–59 kept)"),
    "sex": dict(required_for=None, doc="F / M"),
    "arm_side": dict(required_for=None, doc="L / R, arm visible in the image"),
    "muac_tape_mm": dict(required_for="calibration", doc="MUAC measured with the tape (mm)"),
    "view_id": dict(required_for="multiview", doc="view index / angle of the image around the arm"),
    "shoulder_x": dict(required_for="pose", doc="shoulder landmark, px of the original image"),
    "shoulder_y": dict(required_for="pose", doc=""),
    "elbow_x": dict(required_for="pose", doc="elbow landmark, px of the original image"),
    "elbow_y": dict(required_for="pose", doc=""),
    "acromion_x": dict(required_for="pose_anatomical", doc="acromion (if annotated: MUAC midpoint definition)"),
    "acromion_y": dict(required_for="pose_anatomical", doc=""),
    "olecranon_x": dict(required_for="pose_anatomical", doc="olecranon"),
    "olecranon_y": dict(required_for="pose_anatomical", doc=""),
    "mask_path": dict(required_for="segmentation", doc="binary arm mask (skin of the upper arm)"),
    "focal_px": dict(required_for="metric", doc="focal length in px (or EXIF focal + sensor size)"),
    "depth_path": dict(required_for="metric", doc="depth map if any"),
    "scale_mm_per_px": dict(required_for="metric", doc="known scale (marker) if any"),
    "consent_ok": dict(required_for=None, doc="consent recorded for this child (True)"),
}
USES = sorted({v["required_for"] for v in SCHEMA.values() if v["required_for"]})


def file_sha256(path, chunk=1 << 20) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(chunk), b""):
            h.update(b)
    return h.hexdigest()


def inventory(root, max_images_for_exif: int = 200) -> dict:
    """Read-only inventory: counts by extension, image sizes, EXIF camera fields present."""
    root = Path(root)
    ext = Counter()
    images, annotations = [], []
    for p in root.rglob("*"):
        if p.is_file() and not p.name.startswith("."):
            e = p.suffix.lower()
            ext[e] += 1
            (images if e in IMAGE_EXT else annotations if e in ANNOTATION_EXT else []).append(p)
    sizes, exif_fields = Counter(), Counter()
    try:
        from PIL import ExifTags, Image
        names = {v: k for k, v in ExifTags.TAGS.items()}
        for p in images[:max_images_for_exif]:
            try:
                with Image.open(p) as im:
                    sizes[f"{im.width}x{im.height}"] += 1
                    ex = im.getexif()
                    sub = ex.get_ifd(0x8769) if ex else {}
                    for tag in ("Make", "Model", "FocalLength", "FocalLengthIn35mmFilm"):
                        if names[tag] in ex or names[tag] in sub:
                            exif_fields[tag] += 1
            except Exception:  # unreadable image: counted below
                sizes["unreadable"] += 1
    except ImportError:
        pass
    return {
        "root": str(root), "n_files": sum(ext.values()), "by_extension": dict(ext.most_common()),
        "n_images": len(images), "n_annotation_like_files": len(annotations),
        "annotation_files_sample": [str(p.relative_to(root)) for p in annotations[:20]],
        "image_sizes_sample": dict(sizes.most_common(10)), "exif_fields_in_sample": dict(exif_fields),
        "exif_sample_size": min(len(images), max_images_for_exif),
    }


def load_mapping(path) -> dict:
    """Mapping JSON: {"table": "labels.csv", "sep": ",", "columns": {our_field: source_column | null},
    "constants": {our_field: value}, "age_unit": "months" | "years" | "days"}."""
    with open(path, encoding="utf-8") as f:
        m = json.load(f)
    unknown = set(m.get("columns", {})) | set(m.get("constants", {}))
    unknown -= set(SCHEMA)
    if unknown:
        raise ValueError(f"mapping names fields outside the schema: {sorted(unknown)}")
    return m


def normalise(root, mapping: dict) -> pd.DataFrame:
    root = Path(root)
    src = pd.read_csv(root / mapping["table"], sep=mapping.get("sep", ","))
    out = pd.DataFrame(index=src.index)
    for field in SCHEMA:
        col = mapping.get("columns", {}).get(field)
        if col is not None:
            if col not in src.columns:
                raise ValueError(f"source column '{col}' (for {field}) not in {mapping['table']}")
            out[field] = src[col]
        elif field in mapping.get("constants", {}):
            out[field] = mapping["constants"][field]
        else:
            out[field] = pd.NA
    unit = mapping.get("age_unit", "months")
    factor = {"months": 1.0, "years": 12.0, "days": 12.0 / 365.25}[unit]
    out["age_months"] = pd.to_numeric(out["age_months"], errors="coerce") * factor
    out["child_id"] = out["child_id"].astype("string")
    return out


_NAME_LIKE = re.compile(r"^[A-Za-zÀ-ÿ'\- ]+\s+[A-Za-zÀ-ÿ'\- ]+$")


def quality_report(manifest: pd.DataFrame, root=None) -> dict:
    n = len(manifest)
    present = {f: int(manifest[f].notna().sum()) for f in SCHEMA}
    uses = {u: all(present[f] == n and n > 0 for f, s in SCHEMA.items() if s["required_for"] in (None, u)) for u in USES}
    age = manifest["age_months"]
    issues = {
        "rows": n,
        "children": int(manifest["child_id"].nunique()),
        "fields_present": present,
        "usable_for": uses,
        "age_outside_6_59": int(((age < 6) | (age >= 60)).sum()),
        "age_missing": int(age.isna().sum()),
        "child_id_name_like": int(manifest["child_id"].dropna().astype(str).str.match(_NAME_LIKE).sum()),
        "consent_not_true": int((manifest["consent_ok"].astype("string").str.lower() != "true").sum()),
        "duplicate_image_paths": int(manifest["image_path"].duplicated().sum()),
    }
    if root is not None:
        rootp = Path(root)
        paths = manifest["image_path"].dropna().astype(str)
        issues["missing_image_files"] = int(sum(not (rootp / p).exists() for p in paths))
        masks = manifest["mask_path"].dropna().astype(str)
        issues["missing_mask_files"] = int(sum(not (rootp / p).exists() for p in masks))
    if manifest["muac_tape_mm"].notna().any():
        t = pd.to_numeric(manifest["muac_tape_mm"], errors="coerce")
        issues["muac_tape_mm_range"] = [float(t.min()), float(t.max())]
        issues["muac_tape_outside_80_220"] = int(((t < 80) | (t > 220)).sum())
    return issues


def clean(manifest: pd.DataFrame) -> tuple[pd.DataFrame, pd.DataFrame]:
    """Keeps rows usable for the target population; returns (kept, excluded_with_reason)."""
    reasons = pd.Series("", index=manifest.index, dtype="string")
    age = manifest["age_months"]
    reasons[age.isna()] += "age_missing;"
    reasons[(age < 6) | (age >= 60)] += "age_outside_6_59;"
    reasons[manifest["child_id"].isna()] += "child_id_missing;"
    reasons[manifest["consent_ok"].astype("string").str.lower() != "true"] += "consent_not_recorded;"
    reasons[manifest["image_path"].duplicated()] += "duplicate_image;"
    excluded = manifest[reasons != ""].assign(exclusion_reason=reasons[reasons != ""])
    return manifest[reasons == ""].copy(), excluded


def split_by_child(manifest: pd.DataFrame, fractions=(0.70, 0.15, 0.15), salt: str = "muac-scan") -> pd.Series:
    """Deterministic split on a hash of child_id: all images of a child go to the same split."""
    assert abs(sum(fractions) - 1.0) < 1e-9

    def bucket(cid):
        h = int(hashlib.sha256(f"{salt}:{cid}".encode()).hexdigest()[:8], 16) / 0xFFFFFFFF
        return "train" if h < fractions[0] else "val" if h < fractions[0] + fractions[1] else "test"

    return manifest["child_id"].astype(str).map(bucket).rename("split")


def export_coco_keypoints(manifest: pd.DataFrame, image_sizes: dict, out_path, anatomical: bool = False) -> int:
    """COCO keypoints (17 points, MMPose format) with only shoulder and elbow of the visible arm filled.
    COCO indices: 5/6 shoulders, 7/8 elbows (left/right). Points not annotated have v = 0."""
    sx, sy, ex, ey = (("acromion_x", "acromion_y", "olecranon_x", "olecranon_y") if anatomical
                      else ("shoulder_x", "shoulder_y", "elbow_x", "elbow_y"))
    images, anns = [], []
    for i, r in enumerate(manifest.itertuples(index=False), start=1):
        d = r._asdict()
        if any(pd.isna(d[k]) for k in (sx, sy, ex, ey)):
            continue
        w, h = image_sizes[d["image_path"]]
        kp = [0.0] * 51
        left = str(d.get("arm_side", "L")).upper().startswith("L")
        s_idx, e_idx = (5, 7) if left else (6, 8)
        kp[3 * s_idx:3 * s_idx + 3] = [float(d[sx]), float(d[sy]), 2]
        kp[3 * e_idx:3 * e_idx + 3] = [float(d[ex]), float(d[ey]), 2]
        images.append({"id": i, "file_name": d["image_path"], "width": int(w), "height": int(h)})
        anns.append({"id": i, "image_id": i, "category_id": 1, "num_keypoints": 2, "keypoints": kp,
                     "bbox": [0, 0, int(w), int(h)], "area": float(w * h), "iscrowd": 0})
    coco = {"images": images, "annotations": anns,
            "categories": [{"id": 1, "name": "person", "keypoints": [f"kp{k}" for k in range(17)], "skeleton": []}]}
    Path(out_path).parent.mkdir(parents=True, exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(coco, f)
    return len(anns)


def checklist_ok(path) -> tuple[bool, list[str]]:
    """The human checklist (JSON {item: true/false}) must have every item true before preparation."""
    if not path or not os.path.exists(path):
        return False, ["checklist file missing"]
    with open(path, encoding="utf-8") as f:
        c = json.load(f)
    missing = [k for k in CHECKLIST_ITEMS if c.get(k) is not True]
    return not missing, missing


CHECKLIST_ITEMS = [
    "licence_allows_research_use",
    "licence_allows_model_training_and_weight_distribution",
    "data_use_agreement_signed",
    "ethics_approval_documented",
    "parental_consent_covers_this_use",
    "ids_pseudonymised_no_faces_or_masked_if_required",
    "storage_encrypted_access_restricted",
    "deletion_or_retention_rule_known",
]


# ---------------------------------------------------------------------------------------------------------------------
# Annotation (after `prepare`, signed checklist only)
# ---------------------------------------------------------------------------------------------------------------------

LANDMARKS = ["shoulder", "elbow", "acromion", "olecranon"]
ANNOTATION_COLUMNS = (["image_path", "child_id", "split", "image_width", "image_height"]
                      + [f"{k}_{a}" for k in LANDMARKS for a in ("x", "y")]
                      + ["mask_path", "to_annotate", "annotator", "date", "reviewed_by", "comment"])
MUAC_REFERENCE_COLUMNS = ["child_id", "split", "age_months", "sex", "arm_side", "muac_tape_mm_dataset", "muac_tape_mm_1",
                          "muac_tape_mm_2", "muac_tape_mm_3", "measurer", "date", "tape_model", "comment"]


def check_pseudonymised_and_split(manifest: pd.DataFrame) -> list[str]:
    """Blocking problems before any annotation export: name-like ids, missing ids, a child in two splits."""
    problems = []
    ids = manifest["child_id"]
    if ids.isna().any():
        problems.append(f"{int(ids.isna().sum())} rows without child_id")
    named = ids.dropna().astype(str).str.match(_NAME_LIKE)
    if named.any():
        problems.append(f"{int(named.sum())} child_id look like names (pseudonymise first)")
    if "split" not in manifest:
        problems.append("no split column (run prepare)")
    elif manifest.groupby("child_id")["split"].nunique().max() > 1:
        problems.append("a child appears in several splits")
    return problems


def annotation_tasks(manifest: pd.DataFrame, image_sizes: dict) -> pd.DataFrame:
    """One row per image: existing landmarks copied, missing ones empty, expected mask file name, what is missing."""
    rows = []
    for _, r in manifest.iterrows():
        img = str(r["image_path"])
        w, h = image_sizes.get(img, (None, None))
        row = {c: "" for c in ANNOTATION_COLUMNS}
        row.update(image_path=img, child_id=r["child_id"], split=r["split"], image_width=w, image_height=h)
        todo = []
        for k in LANDMARKS:
            x, y = r.get(f"{k}_x"), r.get(f"{k}_y")
            if pd.notna(x) and pd.notna(y):
                row[f"{k}_x"], row[f"{k}_y"] = x, y
            else:
                todo.append(k)
        mask = r.get("mask_path")
        if pd.notna(mask):
            row["mask_path"] = mask
        else:
            row["mask_path"] = f"masks/{r['split']}/{Path(img).stem}_mask.png"
            todo.append("mask")
        row["to_annotate"] = ";".join(todo)
        rows.append(row)
    return pd.DataFrame(rows, columns=ANNOTATION_COLUMNS)


def muac_reference_sheet(manifest: pd.DataFrame) -> pd.DataFrame:
    """One row per child for the reference MUAC (tape) measured by trained staff, three repetitions."""
    first = manifest.sort_values("image_path").groupby("child_id", as_index=False).first()
    out = pd.DataFrame({c: "" for c in MUAC_REFERENCE_COLUMNS}, index=first.index)
    for c in ("child_id", "split", "age_months", "sex", "arm_side"):
        out[c] = first[c]
    out["muac_tape_mm_dataset"] = first["muac_tape_mm"]
    return out[MUAC_REFERENCE_COLUMNS]


def coco_annotation_template(tasks: pd.DataFrame) -> dict:
    """COCO keypoints file for an annotation tool (CVAT, Label Studio): images + existing points, 4 named keypoints."""
    images, anns = [], []
    for i, r in enumerate(tasks.itertuples(index=False), start=1):
        images.append({"id": i, "file_name": r.image_path, "width": r.image_width, "height": r.image_height})
        kp, n = [], 0
        for k in LANDMARKS:
            x, y = getattr(r, f"{k}_x"), getattr(r, f"{k}_y")
            if x != "" and pd.notna(x):
                kp += [float(x), float(y), 2]
                n += 1
            else:
                kp += [0.0, 0.0, 0]
        anns.append({"id": i, "image_id": i, "category_id": 1, "keypoints": kp, "num_keypoints": n,
                     "bbox": [0, 0, r.image_width or 0, r.image_height or 0], "iscrowd": 0})
    return {"images": images, "annotations": anns,
            "categories": [{"id": 1, "name": "upper_arm", "keypoints": LANDMARKS, "skeleton": [[3, 4], [1, 2]]}]}


def check_annotations(tasks: pd.DataFrame, root) -> dict:
    """Validates a filled annotation CSV: points inside the image, masks present, binary and of the image size."""
    from PIL import Image
    import numpy as np
    root = Path(root)
    problems = []
    for r in tasks.itertuples(index=False):
        w, h = float(r.image_width), float(r.image_height)
        for k in LANDMARKS:
            x, y = getattr(r, f"{k}_x"), getattr(r, f"{k}_y")
            if pd.isna(x) or x == "":
                continue
            if not (0 <= float(x) < w and 0 <= float(y) < h):
                problems.append(f"{r.image_path}: {k} outside the image")
        given = all(pd.notna(v) and v != "" for v in (r.shoulder_x, r.shoulder_y, r.elbow_x, r.elbow_y))
        if given and (float(r.shoulder_x), float(r.shoulder_y)) == (float(r.elbow_x), float(r.elbow_y)):
            problems.append(f"{r.image_path}: shoulder and elbow at the same point")
        m = root / str(r.mask_path)
        if not m.exists():
            problems.append(f"{r.image_path}: mask missing ({r.mask_path})")
            continue
        with Image.open(m) as im:
            a = np.asarray(im.convert("L"))
        if a.shape != (int(h), int(w)):
            problems.append(f"{r.image_path}: mask size {a.shape[1]}x{a.shape[0]} != image {int(w)}x{int(h)}")
        elif not set(np.unique(a)).issubset({0, 255}):
            problems.append(f"{r.image_path}: mask not binary (0/255)")
        elif not a.any():
            problems.append(f"{r.image_path}: empty mask")
    return {"images": len(tasks), "problems": problems, "ok": not problems}
