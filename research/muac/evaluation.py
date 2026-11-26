"""Evaluation helpers for 05_evaluation.ipynb (T1.3 objects now; adults/children later, T8.3)."""
from __future__ import annotations

from pathlib import Path

import numpy as np
import pandas as pd

# Same columns as android/app/.../data/ObjectTestLog.kt HEADER.
OBJECT_COLUMNS = [
    "horodatage", "objet", "perimetre_ref_mm", "distance_cm", "lumiere",
    "z_surface_mm", "largeur_px", "focale_px",
    "diametre_stenope_mm", "perimetre_stenope_mm", "diametre_mm", "perimetre_mm",
    "pixels_profondeur", "sigma_profondeur_mm", "profondeur_fiable", "telephone", "version_app",
]


def load_object_tests(folder: Path, seed: int = 0):
    """Concatenates every exported CSV in `folder`. Returns (df, is_demo)."""
    files = sorted(Path(folder).glob("*.csv")) if Path(folder).exists() else []
    if not files:
        return demo_object_tests(seed), True
    frames = []
    for f in files:
        d = pd.read_csv(f, sep=";", encoding="utf-8-sig")
        missing = set(OBJECT_COLUMNS) - set(d.columns)
        if missing:
            raise ValueError(f"{f.name}: colonnes manquantes {sorted(missing)}")
        d["fichier"] = f.name
        frames.append(d)
    return pd.concat(frames, ignore_index=True), False


def demo_object_tests(seed: int = 0) -> pd.DataFrame:
    """SIMULATED data with the real file layout, only to check that the notebook runs."""
    rng = np.random.default_rng(seed)
    rows = []
    refs = np.linspace(110, 160, 10)
    for k, ref in enumerate(refs):
        for dist in (50, 60, 70):
            for light in ("ombre", "soleil", "interieur"):
                for rep in range(3):
                    err = 1.5 + 0.05 * (dist - 60) + (1.5 if light == "soleil" else 0.0) + rng.normal(0, 3.0)
                    p = ref + err
                    rows.append({
                        "horodatage": f"DEMO-{k}-{dist}-{light}-{rep}", "objet": f"O{k + 1:02d}", "perimetre_ref_mm": ref,
                        "distance_cm": dist, "lumiere": light, "z_surface_mm": dist * 10 - ref / (2 * np.pi),
                        "largeur_px": np.nan, "focale_px": np.nan,
                        "diametre_stenope_mm": (p - 3) / np.pi, "perimetre_stenope_mm": p - 3,
                        "diametre_mm": p / np.pi, "perimetre_mm": p,
                        "pixels_profondeur": 60, "sigma_profondeur_mm": 4.0, "profondeur_fiable": 1,
                        "telephone": "DEMO", "version_app": "demo",
                    })
    return pd.DataFrame(rows, columns=OBJECT_COLUMNS)


def error_stats(pred, ref) -> pd.Series:
    e = np.asarray(pred, float) - np.asarray(ref, float)
    e = e[~np.isnan(e)]
    return pd.Series({
        "n": len(e),
        "biais_mm": e.mean() if len(e) else np.nan,
        "erreur_abs_moy_mm": np.abs(e).mean() if len(e) else np.nan,
        "rmse_mm": np.sqrt((e ** 2).mean()) if len(e) else np.nan,
        "erreur_abs_max_mm": np.abs(e).max() if len(e) else np.nan,
    })


def grouped_errors(df: pd.DataFrame, key: str, pred="perimetre_mm", ref="perimetre_ref_mm") -> pd.DataFrame:
    return df.groupby(key).apply(lambda g: error_stats(g[pred], g[ref]), include_groups=False)


def bland_altman(pred, ref, ax=None, title=""):
    """Bias and 95 % limits of agreement; plots if `ax` is given."""
    pred = np.asarray(pred, float); ref = np.asarray(ref, float)
    ok = ~(np.isnan(pred) | np.isnan(ref))
    pred, ref = pred[ok], ref[ok]
    mean, diff = (pred + ref) / 2, pred - ref
    bias = diff.mean()
    sd = diff.std(ddof=1) if len(diff) > 1 else np.nan
    lo, hi = bias - 1.96 * sd, bias + 1.96 * sd
    if ax is not None:
        ax.scatter(mean, diff, s=14, alpha=0.6)
        for y, style, label in [(bias, "-", f"biais {bias:.1f}"), (lo, "--", f"−1,96 σ {lo:.1f}"), (hi, "--", f"+1,96 σ {hi:.1f}")]:
            ax.axhline(y, ls=style, c="k", lw=1)
            ax.annotate(label + " mm", (ax.get_xlim()[1] if len(mean) else 0, y), ha="right", va="bottom", fontsize=8)
        ax.axhline(0, c="grey", lw=0.5)
        ax.set_xlabel("moyenne app / référence (mm)"); ax.set_ylabel("app − référence (mm)"); ax.set_title(title)
    return {"n": int(len(diff)), "biais_mm": bias, "limite_basse_mm": lo, "limite_haute_mm": hi}


def repeatability(df: pd.DataFrame, pred="perimetre_mm") -> pd.DataFrame:
    """Spread of repeated measures of the same object in the same condition (target ≤ 5 mm)."""
    g = df.groupby(["objet", "distance_cm", "lumiere"])[pred]
    return pd.DataFrame({"n": g.size(), "ecart_max_mm": g.max() - g.min(), "ecart_type_mm": g.std()}).reset_index()


def go_no_go(df: pd.DataFrame, threshold_mm: float, pred="perimetre_mm", ref="perimetre_ref_mm") -> dict:
    s = error_stats(df[pred], df[ref])
    mae = float(s["erreur_abs_moy_mm"])
    go = bool(mae <= threshold_mm)
    msg = (f"GO : erreur moyenne {mae:.1f} mm ≤ {threshold_mm:.0f} mm — continuer avec la profondeur ARCore."
           if go else
           f"NO-GO : erreur moyenne {mae:.1f} mm > {threshold_mm:.0f} mm — passer en priorité au mode carte (§13).")
    return {"n": int(s["n"]), "erreur_abs_moy_mm": mae, "seuil_mm": threshold_mm, "decision": "GO" if go else "NO-GO", "message": msg}


# ---------------------------------------------------------------------------------------------
# People (adults phase 1, children phase 2) — T8.3
# ---------------------------------------------------------------------------------------------
def repeatability_by_participant(df: pd.DataFrame, value: str = "muac_corrige_mm") -> pd.DataFrame:
    """Spread of the repeated app measurements of the same arm (target ≤ 5 mm)."""
    g = df.groupby("participant")[value]
    return pd.DataFrame({"n": g.size(), "ecart_max_mm": g.max() - g.min(), "ecart_type_mm": g.std()}).reset_index()


CLASSES = ["SAM", "MAM", "NORMAL"]


def who_class(mm, sam: float = 115.0, mam: float = 125.0):
    mm = np.asarray(mm, float)
    return np.where(mm < sam, "SAM", np.where(mm < mam, "MAM", "NORMAL"))


def confusion(pred_mm, ref_mm, sam: float = 115.0, mam: float = 125.0) -> pd.DataFrame:
    """3×3 confusion matrix, rows = reference (tape), columns = app."""
    p = who_class(pred_mm, sam, mam); r = who_class(ref_mm, sam, mam)
    m = pd.DataFrame(0, index=pd.Index(CLASSES, name="ruban"), columns=pd.Index(CLASSES, name="application"))
    for a, b in zip(r, p):
        m.loc[a, b] += 1
    return m


def detection_metrics(pred_mm, ref_mm, threshold: float) -> dict:
    """Sensitivity / specificity of "MUAC < threshold" (SAM: 115 mm, global acute malnutrition: 125 mm)."""
    p = np.asarray(pred_mm, float) < threshold
    r = np.asarray(ref_mm, float) < threshold
    tp = int((p & r).sum()); tn = int((~p & ~r).sum()); fp = int((p & ~r).sum()); fn = int((~p & r).sum())
    sens = tp / (tp + fn) if tp + fn else float("nan")
    spec = tn / (tn + fp) if tn + fp else float("nan")
    return {"seuil_mm": threshold, "VP": tp, "FN": fn, "VN": tn, "FP": fp, "sensibilite": sens, "specificite": spec}


def refusal_rate(n_success: int, n_rejected: int) -> float:
    total = n_success + n_rejected
    return n_rejected / total if total else float("nan")


def timing_summary(ms) -> pd.Series:
    s = pd.Series(np.asarray(ms, float)).dropna() / 1000.0
    return pd.Series({"n": len(s), "median_s": s.median(), "p90_s": s.quantile(0.9), "max_s": s.max(), "part_sous_3s": (s < 3).mean()})
