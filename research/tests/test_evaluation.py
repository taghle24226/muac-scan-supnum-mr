import os
import re
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from muac import evaluation  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]


def test_columns_match_android_log():
    kt = (ROOT / "android/app/src/main/kotlin/mr/supnum/muacscan/data/ObjectTestLog.kt").read_text()
    block = kt[kt.index("val HEADER = listOf("):]
    block = block[:block.index(")")]
    assert re.findall(r'"([a-z_]+)"', block) == evaluation.OBJECT_COLUMNS


def test_error_stats_and_go_no_go():
    s = evaluation.error_stats([101, 99, 104], [100, 100, 100])
    assert s["n"] == 3 and abs(s["biais_mm"] - 4 / 3) < 1e-9 and abs(s["erreur_abs_moy_mm"] - 2) < 1e-9
    df = evaluation.demo_object_tests()
    d = evaluation.go_no_go(df, 10.0)
    assert d["decision"] == "GO"
    df2 = df.assign(perimetre_mm=df["perimetre_ref_mm"] + 12)
    assert evaluation.go_no_go(df2, 10.0)["decision"] == "NO-GO"


def test_bland_altman_and_repeatability():
    ba = evaluation.bland_altman([1, 2, 3, 4], [0, 1, 2, 3])
    assert abs(ba["biais_mm"] - 1) < 1e-12 and ba["limite_basse_mm"] == ba["limite_haute_mm"]
    rep = evaluation.repeatability(evaluation.demo_object_tests())
    assert (rep["n"] == 3).all() and len(rep) == 90


def test_load_demo_when_empty(tmp_path):
    df, demo = evaluation.load_object_tests(tmp_path)
    assert demo and len(df) == 270
    df.to_csv(tmp_path / "a.csv", sep=";", index=False, encoding="utf-8-sig")
    df2, demo2 = evaluation.load_object_tests(tmp_path)
    assert not demo2 and len(df2) == 270 and np.isclose(df2["perimetre_mm"].sum(), df["perimetre_mm"].sum())
