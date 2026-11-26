"""T8.2 — linear correction MUAC = α·P + β, learnt on TRAIN participants only (§5.7).

Input: the app's CSV export (E8 → Exporter) with the tape MUAC entered on E7, one or several
files in research/data/mesures/. The participant id is the "code ménage" field (the team enters
V01, V02… for adult volunteers, or the child's anonymous id in phase 2).
"""
from __future__ import annotations

from pathlib import Path

import numpy as np
import pandas as pd

from . import evaluation

APP_COLUMNS = [
    "identifiant", "date_heure", "age_mois", "sexe", "code_menage", "muac_brut_mm", "muac_corrige_mm", "incertitude_mm",
    "classe", "couleur", "verifier_ruban", "oedeme", "mode", "modele", "images_cles", "couverture_deg", "residu_mm",
    "temps_calcul_ms", "muac_ruban_mm", "version_app", "session_recherche",
]


def load_app_csv(folder: Path, seed: int = 0):
    """Concatenates app CSV exports. Returns (df, is_demo). Rows without participant id are dropped."""
    files = sorted(Path(folder).glob("*.csv")) if Path(folder).exists() else []
    if not files:
        return demo_measurements(seed), True
    frames = []
    for f in files:
        d = pd.read_csv(f, sep=";", decimal=",", encoding="utf-8-sig", dtype={"code_menage": str})
        missing = set(APP_COLUMNS) - set(d.columns)
        if missing:
            raise ValueError(f"{f.name}: colonnes manquantes {sorted(missing)}")
        frames.append(d)
    df = pd.concat(frames, ignore_index=True).drop_duplicates("identifiant")
    df = df.rename(columns={"code_menage": "participant"})
    return df[df["participant"].notna() & (df["participant"].astype(str).str.len() > 0)].reset_index(drop=True), False


def demo_measurements(seed: int = 0, participants: int = 24, repeats: int = 3) -> pd.DataFrame:
    """SIMULATED adult-volunteer data in the app's export layout (never report these numbers)."""
    rng = np.random.default_rng(seed)
    rows = []
    for p in range(participants):
        tape = rng.uniform(230, 340)
        person_bias = rng.normal(0, 2.0)
        for r in range(repeats):
            raw = 0.96 * tape + 6.0 + person_bias + rng.normal(0, 3.0)
            rows.append({
                "identifiant": f"DEMO-{p}-{r}", "date_heure": "DEMO", "age_mois": 0, "sexe": "F" if p % 2 else "M",
                "participant": f"V{p + 1:02d}", "muac_brut_mm": raw, "muac_corrige_mm": raw, "incertitude_mm": abs(rng.normal(2.5, 0.8)),
                "classe": "NORMAL", "couleur": "GREEN", "verifier_ruban": "non", "oedeme": "non", "mode": "ARCORE", "modele": "ELLIPSE",
                "images_cles": int(rng.integers(6, 13)), "couverture_deg": rng.uniform(55, 95), "residu_mm": abs(rng.normal(1, 0.4)),
                "temps_calcul_ms": int(rng.normal(2400, 400)), "muac_ruban_mm": tape, "version_app": "demo", "session_recherche": "",
            })
    return pd.DataFrame(rows)


def split_by_participant(participants, test_fraction: float = 1 / 3, seed: int = 2026):
    """Deterministic split of participant ids: no participant in both sets."""
    ids = sorted(set(map(str, participants)))
    rng = np.random.default_rng(seed)
    order = list(rng.permutation(ids))
    n_test = max(1, int(round(len(ids) * test_fraction)))
    return sorted(order[n_test:]), sorted(order[:n_test])


def fit_linear(raw, tape):
    """Ordinary least squares tape = α·raw + β. Returns dict with α, β, R², n."""
    raw = np.asarray(raw, float); tape = np.asarray(tape, float)
    ok = ~(np.isnan(raw) | np.isnan(tape))
    raw, tape = raw[ok], tape[ok]
    if len(raw) < 3 or np.ptp(raw) == 0:
        raise ValueError("au moins 3 mesures avec des valeurs différentes sont nécessaires")
    alpha, beta = np.polyfit(raw, tape, 1)
    pred = alpha * raw + beta
    r2 = 1 - ((tape - pred) ** 2).sum() / ((tape - tape.mean()) ** 2).sum()
    return {"alpha": float(alpha), "beta_mm": float(beta), "r2": float(r2), "n": int(len(raw))}


def calibrate(df: pd.DataFrame, test_fraction: float = 1 / 3, seed: int = 2026):
    """Split by participant, fit on train, report errors on TEST ONLY (before and after correction)."""
    d = df.dropna(subset=["muac_ruban_mm", "muac_brut_mm"])
    train_ids, test_ids = split_by_participant(d["participant"], test_fraction, seed)
    train = d[d["participant"].astype(str).isin(train_ids)]
    test = d[d["participant"].astype(str).isin(test_ids)]
    fit = fit_linear(train["muac_brut_mm"], train["muac_ruban_mm"])
    corrected = fit["alpha"] * test["muac_brut_mm"] + fit["beta_mm"]
    report = pd.DataFrame({
        "sans correction (test)": evaluation.error_stats(test["muac_brut_mm"], test["muac_ruban_mm"]),
        "avec correction (test)": evaluation.error_stats(corrected, test["muac_ruban_mm"]),
    }).T
    return {"fit": fit, "train_ids": train_ids, "test_ids": test_ids, "report": report,
            "test": test.assign(muac_calibre_mm=corrected)}


def kotlin_snippet(alpha: float, beta: float) -> str:
    return (
        "// research/notebooks/04_calibration.ipynb — paste into MeasurementConfig.Calibration\n"
        f"val alpha: Double = {alpha:.6f},\nval betaMm: Double = {beta:.4f},"
    )
