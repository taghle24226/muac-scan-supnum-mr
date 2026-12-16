"""Metrology campaign on objects of known perimeter (BEFORE any use on children).

    python3 research/scripts/physical_campaign.py plan --out docs/pre_anthrovision/PHYSICAL_TEST_CAMPAIGN.csv
    python3 research/scripts/physical_campaign.py pilot --out docs/pre_anthrovision/PHYSICAL_TEST_PILOT.csv
    python3 research/scripts/physical_campaign.py analyze PHYSICAL_TEST_CAMPAIGN_rempli.csv --out resultats.csv

`plan` writes one row per capture to perform (empty result columns, to fill on site).
`analyze` reads the filled file and computes, per group (series, test type, phone, scale mode, object, condition):
number of captures, rejection rate, bias, MAE, RMSE, p95 of |error|, repeatability (pooled SD of the repetitions and
repeatability coefficient 2.77 x SD), Bland-Altman limits (bias +/- 1.96 SD).

Four analyses, never mixed in one statistic:
- `pipeline_complet` (rows of that type): the number shown by the app (segmentation + scale + geometry + fit);
- `geometrie_isolee` (rows of that type): perimeter recomputed offline from the research export with HAND-DRAWN
  silhouettes (research/scripts/segmentation_benchmark.py): angles and ellipse fit without segmentation errors.
  It reuses the research export of the pipeline_complet capture with the same id: no second capture is needed;
- `echelle_metrique` (columns diametre_reel_mm / largeur_estimee_mm of circular objects): median width of the keyframes
  in mm against the real diameter: tests the depth or card scale alone;
- `segmentation` (column iou_masque_median): MobileSAM masks against the hand-drawn ones of the same export.
`pilot` writes a 40-capture subset (one phone) to find practical problems before the 720 captures.
"""
from __future__ import annotations

import argparse
import csv
import math
import statistics
import sys
from collections import defaultdict
from pathlib import Path

OBJECTS = {  # code: (shape, nominal perimeter mm, description) — the real perimeter is measured with the tape on site
    "C115": ("cylindre", 115, "tube PVC ou carton, section circulaire"),
    "C125": ("cylindre", 125, "tube PVC ou carton, section circulaire"),
    "E115": ("ellipse", 115, "section elliptique, rapport des axes 0,75"),
    "E125": ("ellipse", 125, "section elliptique, rapport des axes 0,75"),
    "I125": ("irregulier", 125, "mousse ou pâte modelée sur tube, section irrégulière"),
    "C140": ("cylindre", 140, "contrôle hors seuils"),
}
PHONES = {  # code: (description, default scale mode of the app)
    "AND_LOW": ("Android entrée de gamme (Tecno ou Infinix)", "auto"),
    "AND_SAMSUNG_A": ("Samsung série A", "auto"),
    "IPHONE_NO_LIDAR": ("iPhone sans LiDAR", "auto"),
    "IPHONE_LIDAR": ("iPhone Pro avec LiDAR", "auto"),
}
REPS = 5
RESULT_COLUMNS = ["date", "operateur", "os_version", "app_version", "perimetre_ruban_mm", "perimetre_estime_mm",
                  "statut", "motif_refus", "incertitude_mm", "nb_vues", "duree_capture_s",
                  "diametre_reel_mm", "largeur_estimee_mm", "iou_masque_median", "remarques"]


def plan_rows():
    rows = []

    def add(series, obj, distance, coverage, light, phone, mode="auto"):
        shape, nominal, desc = OBJECTS[obj]
        for test_type in ("pipeline_complet", "geometrie_isolee"):
            for rep in range(1, REPS + 1):
                rows.append(dict(id=f"{series}-{obj}-{distance}-{coverage}-{light}-{phone}-{mode}-{test_type[:3]}-{rep}",
                                 serie=series, type_test=test_type, objet=obj, forme=shape, perimetre_nominal_mm=nominal,
                                 description_objet=desc, distance_cm=distance, couverture_deg=coverage, eclairage=light,
                                 telephone=phone, mode_echelle=mode, repetition=rep, **{c: "" for c in RESULT_COLUMNS}))

    for phone in PHONES:
        for obj in OBJECTS:                              # S1: bias and repeatability, reference conditions
            add("S1_reference", obj, 60, 60, "interieur_neon", phone)
        for obj in ("C125", "E125"):                     # S2: distance
            for d in (50, 70):
                add("S2_distance", obj, d, 60, "interieur_neon", phone)
        for obj in ("E125", "I125"):                     # S3: angular coverage
            for cov in (30, 90):
                add("S3_couverture", obj, 60, cov, "interieur_neon", phone)
        for light in ("exterieur_ombre", "faible_lumiere"):  # S4: lighting
            add("S4_eclairage", "C125", 60, 60, light, phone)
        for obj in ("C115", "C125"):                     # S5: card mode (scale from the ArUco card)
            add("S5_carte", obj, 60, 60, "interieur_neon", phone, mode="carte_aruco")
    return rows


def pilot_rows():
    """40 captures on ONE phone: reference conditions, one distance change, card mode; 5 repetitions each.
    Goal: find practical problems (time per capture, research export, refusals, mask drawing) before the campaign."""
    keep = {("S1_reference", "C125"), ("S1_reference", "E125"), ("S2_distance", "C125"), ("S5_carte", "C125")}
    rows = []
    for r in plan_rows():
        if r["telephone"] != "AND_SAMSUNG_A" or (r["serie"], r["objet"]) not in keep:
            continue
        if r["serie"] == "S2_distance" and r["distance_cm"] != 50:
            continue
        rows.append({**r, "id": "PILOT-" + r["id"], "serie": "P_" + r["serie"]})
    return rows


def _write(rows, out):
    out.parent.mkdir(parents=True, exist_ok=True)
    with out.open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)


def cmd_pilot(a):
    rows = pilot_rows()
    _write(rows, a.out)
    physical = sum(r["type_test"] == "pipeline_complet" for r in rows)
    print(f"pilote : {len(rows)} lignes, dont {physical} captures physiques (les lignes geometrie_isolee réutilisent leur export)")
    return 0


def cmd_plan(a):
    rows = plan_rows()
    _write(rows, a.out)
    by = defaultdict(int)
    for r in rows:
        by[r["serie"]] += 1
    physical = sum(r["type_test"] == "pipeline_complet" for r in rows)
    print(f"{len(rows)} lignes ({physical} captures physiques) : " + ", ".join(f"{k} {v}" for k, v in sorted(by.items())))
    return 0


def _num(v):
    try:
        return float(str(v).replace(",", "."))
    except ValueError:
        return None


def summarize(rows, keys):
    groups = defaultdict(list)
    for r in rows:
        groups[tuple(r[k] for k in keys)].append(r)
    out = []
    for g, rs in sorted(groups.items()):
        done = [r for r in rs if r["statut"].strip()]
        if not done:
            continue
        ok = [r for r in done if r["statut"].strip().upper() == "OK"
              and _num(r["perimetre_estime_mm"]) is not None and _num(r["perimetre_ruban_mm"]) is not None]
        errs = [_num(r["perimetre_estime_mm"]) - _num(r["perimetre_ruban_mm"]) for r in ok]
        # Repeatability: SD of the repetitions of one identical condition (same id without the repetition number).
        reps = defaultdict(list)
        for r, e in zip(ok, errs):
            reps[r["id"].rsplit("-", 1)[0]].append(e)
        within = [(len(v) - 1, statistics.variance(v)) for v in reps.values() if len(v) >= 2]
        dof = sum(d for d, _ in within)
        sd_rep = math.sqrt(sum(d * v for d, v in within) / dof) if dof else None
        row = dict(zip(keys, g))
        row.update(n_captures=len(done), n_acceptees=len(ok),
                   taux_rejet_pct=round(100 * (len(done) - len(ok)) / len(done), 1))
        if errs:
            bias = statistics.fmean(errs)
            sd = statistics.stdev(errs) if len(errs) > 1 else 0.0
            row.update(biais_mm=round(bias, 2), mae_mm=round(statistics.fmean(abs(e) for e in errs), 2),
                       rmse_mm=round(math.sqrt(statistics.fmean(e * e for e in errs)), 2),
                       p95_abs_mm=round(sorted(abs(e) for e in errs)[max(0, math.ceil(0.95 * len(errs)) - 1)], 2),
                       sd_repetabilite_mm=round(sd_rep, 2) if sd_rep is not None else "",
                       coef_repetabilite_mm=round(2.77 * sd_rep, 2) if sd_rep is not None else "",
                       bland_altman_bas_mm=round(bias - 1.96 * sd, 2), bland_altman_haut_mm=round(bias + 1.96 * sd, 2))
        out.append(row)
    return out


def summarize_scale_and_segmentation(rows):
    """echelle_metrique: width error (mm) on circular objects; segmentation: IoU of the MobileSAM masks."""
    out = []
    groups = defaultdict(list)
    for r in rows:
        if r.get("type_test") == "pipeline_complet":
            groups[(r["telephone"], r["mode_echelle"])].append(r)
    for (phone, mode), rs in sorted(groups.items()):
        w = [(_num(r.get("largeur_estimee_mm", "")), _num(r.get("diametre_reel_mm", ""))) for r in rs]
        errs = [e - t for e, t in w if e is not None and t is not None]
        ious = [x for x in (_num(r.get("iou_masque_median", "")) for r in rs) if x is not None]
        if errs:
            out.append(dict(analyse="echelle_metrique", telephone=phone, mode_echelle=mode, n=len(errs),
                            biais_mm=round(statistics.fmean(errs), 2), mae_mm=round(statistics.fmean(abs(e) for e in errs), 2),
                            rmse_mm=round(math.sqrt(statistics.fmean(e * e for e in errs)), 2)))
        if ious:
            out.append(dict(analyse="segmentation", telephone=phone, mode_echelle=mode, n=len(ious),
                            iou_median=round(statistics.median(ious), 4), iou_min=round(min(ious), 4)))
    return out


def cmd_analyze(a):
    with a.csv.open(encoding="utf-8") as f:
        rows = list(csv.DictReader(f))
    keys = ["type_test", "serie", "telephone", "mode_echelle", "objet", "distance_cm", "couverture_deg", "eclairage"]
    detail = summarize(rows, keys)
    overall = summarize(rows, ["type_test", "telephone"])
    for r in overall:
        print(r)
    extra = summarize_scale_and_segmentation(rows)
    for r in extra:
        print(r)
    if a.out and extra:
        with a.out.with_name(a.out.stem + "_echelle_segmentation.csv").open("w", newline="", encoding="utf-8") as f:
            fields = ["analyse", "telephone", "mode_echelle", "n", "biais_mm", "mae_mm", "rmse_mm", "iou_median", "iou_min"]
            w = csv.DictWriter(f, fieldnames=fields)
            w.writeheader()
            w.writerows(extra)
    if a.out:
        fields = keys + ["n_captures", "n_acceptees", "taux_rejet_pct", "biais_mm", "mae_mm", "rmse_mm", "p95_abs_mm",
                         "sd_repetabilite_mm", "coef_repetabilite_mm", "bland_altman_bas_mm", "bland_altman_haut_mm"]
        with a.out.open("w", newline="", encoding="utf-8") as f:
            w = csv.DictWriter(f, fieldnames=fields, extrasaction="ignore")
            w.writeheader()
            for r in overall:
                w.writerow({**{k: "TOUS" for k in keys}, **r})
            w.writerows(detail)
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(required=True)
    p = sub.add_parser("plan")
    p.add_argument("--out", type=Path, required=True)
    p.set_defaults(f=cmd_plan)
    p = sub.add_parser("pilot")
    p.add_argument("--out", required=True, type=Path)
    p.set_defaults(f=cmd_pilot)
    p = sub.add_parser("analyze")
    p.add_argument("csv", type=Path)
    p.add_argument("--out", type=Path)
    p.set_defaults(f=cmd_analyze)
    a = ap.parse_args()
    return a.f(a)


if __name__ == "__main__":
    sys.exit(main())
