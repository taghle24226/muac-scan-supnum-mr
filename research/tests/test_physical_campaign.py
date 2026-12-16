"""Metrology campaign tools (research/scripts/physical_campaign.py), on a synthetic filled campaign."""
import csv
import math
import random
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "research/scripts/physical_campaign.py"
sys.path.insert(0, str(ROOT / "research/scripts"))
from physical_campaign import plan_rows, summarize  # noqa: E402


def test_plan_separates_test_types_and_covers_the_brief():
    rows = plan_rows()
    assert {r["type_test"] for r in rows} == {"pipeline_complet", "geometrie_isolee"}
    assert {r["distance_cm"] for r in rows} == {50, 60, 70}
    assert {r["forme"] for r in rows} == {"cylindre", "ellipse", "irregulier"}
    assert {r["perimetre_nominal_mm"] for r in rows} >= {115, 125}
    assert {r["couverture_deg"] for r in rows} == {30, 60, 90}
    assert len({r["eclairage"] for r in rows}) == 3
    assert len({r["telephone"] for r in rows}) == 4
    assert len({r["id"] for r in rows}) == len(rows)
    assert all(r["perimetre_estime_mm"] == "" for r in rows)


def test_statistics_on_known_errors():
    # Two conditions x 5 repetitions with known errors, plus one rejection.
    rows = []
    for cond, errs in (("A", [1, 2, 3, 2, 2]), ("B", [-1, 0, 1, 0, 0])):
        for i, e in enumerate(errs, 1):
            rows.append(dict(id=f"{cond}-{i}", type_test="pipeline_complet", telephone="X", statut="OK",
                             perimetre_ruban_mm="125", perimetre_estime_mm=str(125 + e)))
    rows.append(dict(id="B-6", type_test="pipeline_complet", telephone="X", statut="REFUS", perimetre_ruban_mm="125",
                     perimetre_estime_mm=""))
    (s,) = summarize(rows, ["type_test", "telephone"])
    errs = [1, 2, 3, 2, 2, -1, 0, 1, 0, 0]
    assert s["n_captures"] == 11 and s["n_acceptees"] == 10
    assert s["taux_rejet_pct"] == round(100 / 11, 1)
    assert s["biais_mm"] == round(sum(errs) / 10, 2)
    assert s["mae_mm"] == round(sum(abs(e) for e in errs) / 10, 2)
    assert s["rmse_mm"] == round(math.sqrt(sum(e * e for e in errs) / 10), 2)
    assert s["sd_repetabilite_mm"] == round(math.sqrt(0.5), 2)  # both conditions have variance 0.5
    assert s["coef_repetabilite_mm"] == round(2.77 * math.sqrt(0.5), 2)


def test_plan_and_analyze_command_line(tmp_path):
    plan = tmp_path / "plan.csv"
    subprocess.run([sys.executable, str(SCRIPT), "plan", "--out", str(plan)], check=True, capture_output=True)
    rows = list(csv.DictReader(plan.open(encoding="utf-8")))
    rng = random.Random(1)
    for r in rows[:40]:
        r["statut"] = "OK" if rng.random() > 0.1 else "REFUS"
        r["perimetre_ruban_mm"] = str(r["perimetre_nominal_mm"])
        r["perimetre_estime_mm"] = f"{float(r['perimetre_nominal_mm']) + rng.gauss(0.5, 1.5):.1f}" if r["statut"] == "OK" else ""
    filled = tmp_path / "filled.csv"
    with filled.open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)
    out = tmp_path / "res.csv"
    subprocess.run([sys.executable, str(SCRIPT), "analyze", str(filled), "--out", str(out)], check=True, capture_output=True)
    res = list(csv.DictReader(out.open(encoding="utf-8")))
    assert res and res[0]["serie"] == "TOUS"
    assert all(r["type_test"] in {"pipeline_complet", "geometrie_isolee"} for r in res)
