"""Dataset reception tools on a SYNTHETIC fixture (no real child data). Run: python -m pytest research/tests"""
import json
import os
import subprocess
import sys

import numpy as np
import pandas as pd
from PIL import Image

HERE = os.path.dirname(__file__)
sys.path.insert(0, os.path.join(HERE, ".."))
from muac import dataset as ds  # noqa: E402

SCRIPT = os.path.join(HERE, "..", "scripts", "anthrovision.py")


def make_fake_dataset(root):
    os.makedirs(os.path.join(root, "img"), exist_ok=True)
    rows = []
    for c in range(12):
        for v in range(3):
            name = f"img/c{c}_v{v}.png"
            Image.fromarray(np.zeros((40, 30), np.uint8)).save(os.path.join(root, name))
            rows.append(dict(kid=f"K{c:03d}", file=name, age_y=[0.4, 2, 3.5, 6][c % 4], gender="F", tape=120 + c,
                             view=v, shx=10, shy=5, elx=12, ely=30, ok="true"))
    rows.append(dict(kid="Fatou Diallo", file="img/c0_v0.png", age_y=2, gender="F", tape=130, view=0, shx=1, shy=1, elx=2, ely=9, ok="false"))
    pd.DataFrame(rows).to_csv(os.path.join(root, "labels.csv"), index=False)
    mapping = {"table": "labels.csv", "age_unit": "years",
               "columns": {"child_id": "kid", "image_path": "file", "age_months": "age_y", "sex": "gender",
                           "muac_tape_mm": "tape", "view_id": "view", "shoulder_x": "shx", "shoulder_y": "shy",
                           "elbow_x": "elx", "elbow_y": "ely", "consent_ok": "ok"},
               "constants": {"arm_side": "L"}}
    with open(os.path.join(root, "mapping.json"), "w") as f:
        json.dump(mapping, f)
    return mapping


def test_quality_report_flags_problems(tmp_path):
    root = str(tmp_path / "ds")
    mapping = make_fake_dataset(root)
    m = ds.normalise(root, mapping)
    r = ds.quality_report(m, root)
    assert r["rows"] == 37 and r["children"] == 13
    assert r["age_outside_6_59"] == 18  # children c%4 == 0 (0.4 y = 4.8 months) and c%4 == 3 (6 y = 72 months): 6 × 3 views
    assert r["child_id_name_like"] == 1 and r["consent_not_true"] == 1 and r["duplicate_image_paths"] == 1
    assert r["usable_for"]["pose"] is True and r["usable_for"]["segmentation"] is False
    assert r["missing_image_files"] == 0


def test_split_never_mixes_children(tmp_path):
    root = str(tmp_path / "ds")
    m = ds.normalise(root, make_fake_dataset(root))
    kept, excluded = ds.clean(m)
    assert set(kept["age_months"].between(6, 59.999)) == {True}
    assert "consent_not_recorded" in "".join(excluded["exclusion_reason"])
    split = ds.split_by_child(kept)
    assert kept.assign(split=split).groupby("child_id")["split"].nunique().max() == 1
    assert split.equals(ds.split_by_child(kept))  # deterministic


def test_prepare_refused_without_checklist_then_runs(tmp_path):
    root = str(tmp_path / "ds")
    make_fake_dataset(root)
    out = str(tmp_path / "out")
    r = subprocess.run([sys.executable, SCRIPT, "prepare", root, "--mapping", os.path.join(root, "mapping.json"), "--out", out],
                       capture_output=True, text=True)
    assert r.returncode != 0 and "REFUSED" in r.stderr
    checklist = tmp_path / "checklist.json"
    checklist.write_text(json.dumps({k: True for k in ds.CHECKLIST_ITEMS}))
    r = subprocess.run([sys.executable, SCRIPT, "prepare", root, "--mapping", os.path.join(root, "mapping.json"),
                        "--checklist", str(checklist), "--out", out], capture_output=True, text=True)
    assert r.returncode == 0, r.stderr
    coco = json.load(open(os.path.join(out, [f for f in os.listdir(out) if f.startswith("coco_")][0])))
    kp = coco["annotations"][0]["keypoints"]
    assert kp[3 * 5 + 2] == 2 and kp[3 * 7 + 2] == 2 and kp[3 * 6 + 2] == 0  # left shoulder/elbow only
    manifest = pd.read_csv(os.path.join(out, "manifest.csv"))
    assert manifest.groupby("child_id")["split"].nunique().max() == 1
