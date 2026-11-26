import os
import sys

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from muac import calibration, evaluation  # noqa: E402


def test_split_is_by_participant_and_deterministic():
    ids = [f"V{i:02d}" for i in range(24)] * 3
    tr, te = calibration.split_by_participant(ids)
    assert not set(tr) & set(te) and len(te) == 8 and len(tr) == 16
    assert (tr, te) == calibration.split_by_participant(ids)


def test_fit_recovers_line():
    raw = np.linspace(200, 350, 30)
    f = calibration.fit_linear(raw, 1.02 * raw - 3)
    assert abs(f["alpha"] - 1.02) < 1e-9 and abs(f["beta_mm"] + 3) < 1e-6 and f["r2"] > 0.999999


def test_calibration_improves_test_error_on_demo():
    df = calibration.demo_measurements()
    out = calibration.calibrate(df)
    rep = out["report"]
    assert rep.loc["avec correction (test)", "erreur_abs_moy_mm"] < rep.loc["sans correction (test)", "erreur_abs_moy_mm"]
    assert set(out["test"]["participant"]) == set(out["test_ids"])
    assert "val alpha: Double" in calibration.kotlin_snippet(out["fit"]["alpha"], out["fit"]["beta_mm"])


def test_class_metrics():
    ref = [110, 112, 120, 130, 140, 118]
    app = [113, 116, 119, 131, 124, 126]
    m = evaluation.confusion(app, ref)
    assert m.values.sum() == 6 and m.loc["SAM", "SAM"] == 1 and m.loc["SAM", "MAM"] == 1 and m.loc["NORMAL", "MAM"] == 1
    sam = evaluation.detection_metrics(app, ref, 115)
    assert (sam["VP"], sam["FN"], sam["VN"], sam["FP"]) == (1, 1, 4, 0)
    assert abs(sam["sensibilite"] - 0.5) < 1e-12 and sam["specificite"] == 1.0
    assert evaluation.refusal_rate(9, 1) == 0.1
    t = evaluation.timing_summary([1000, 2000, 4000])
    assert t["n"] == 3 and abs(t["part_sous_3s"] - 2 / 3) < 1e-12
