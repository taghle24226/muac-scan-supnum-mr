#!/usr/bin/env python3
"""Builds the research notebooks from plain Python source, so they stay reviewable in git.

    python research/scripts/build_notebooks.py

Each notebook is a list of ("md" | "code", source) cells. Edit this file, not the .ipynb.
"""
from pathlib import Path

import nbformat as nbf

NB_DIR = Path(__file__).resolve().parents[1] / "notebooks"

# --------------------------------------------------------------------------------------------
# Shared first cells: locate research/, install on Colab.
# --------------------------------------------------------------------------------------------
SETUP = r'''
import sys
from pathlib import Path

IN_COLAB = "google.colab" in sys.modules
if IN_COLAB:
    %pip install -q mediapipe timm git+https://github.com/ChaoningZhang/MobileSAM.git

# Locate the research/ folder (local clone, Colab clone, or Google Drive copy).
CANDIDATES = [
    Path.cwd().parent, Path.cwd(),
    Path("/content/muac-scan/research"),
    Path("/content/drive/MyDrive/muac-scan/research"),
]
RESEARCH = next((p for p in CANDIDATES if (p / "muac" / "config.py").exists()), None)
if RESEARCH is None:
    raise RuntimeError(
        "Dossier research/ introuvable. Sur Colab : copiez le dossier muac-scan/research dans "
        "Google Drive (MyDrive/muac-scan/research) puis exécutez : from google.colab import drive; drive.mount('/content/drive')"
    )
sys.path.insert(0, str(RESEARCH))
print("research =", RESEARCH)
'''

# --------------------------------------------------------------------------------------------
# 01 — MediaPipe + MobileSAM on photos (T1.1)
# --------------------------------------------------------------------------------------------
NB01 = [
    ("md", r"""
# 01 — MediaPipe + MobileSAM sur photos (T1.1)

**But** : vérifier sur des photos que l'on sait (1) trouver l'épaule **S**, le coude **E** et le poignet **W** gauches avec MediaPipe Pose, (2) segmenter le bras avec MobileSAM guidé par ces points (§5.2), (3) placer le point mi-bras **M** et mesurer la largeur en pixels perpendiculairement à l'axe (§5.3).

**Critère d'acceptation** : fonctionne sur **10 photos** de bras de test ; les masques s'affichent.

**Données** : mettre les photos (JPEG/PNG, bras **gauche** découvert, personne entière ou buste) dans `research/data/photos_bras/`. Ce dossier n'est **jamais** commité (données personnelles). Sur Colab, si le dossier est vide, une fenêtre d'envoi de fichiers s'ouvre.

« Gauche » = gauche **de la personne** (indices MediaPipe 11, 13, 15).

Les paramètres (seuils de visibilité, invites, morphologie) viennent de `research/muac/config.py`, copie de `MeasurementConfig.kt` (vérifiée par `scripts/check_config_sync.py`).
"""),
    ("code", SETUP),
    ("code", r'''
import urllib.request

import cv2
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd

from muac import geometry
from muac.config import DEFAULT, LEFT_ELBOW, LEFT_SHOULDER, LEFT_WRIST

MODELS = RESEARCH / "models"
MODELS.mkdir(exist_ok=True)
POSE_MODEL = MODELS / "pose_landmarker_full.task"
SAM_WEIGHTS = MODELS / "mobile_sam.pt"
URLS = {
    POSE_MODEL: "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/latest/pose_landmarker_full.task",
    SAM_WEIGHTS: "https://raw.githubusercontent.com/ChaoningZhang/MobileSAM/master/weights/mobile_sam.pt",
}
for path, url in URLS.items():
    if not path.exists():
        print("téléchargement", path.name)
        urllib.request.urlretrieve(url, path)
    print(path.name, f"{path.stat().st_size / 1e6:.1f} Mo")

# Overlays show people: they stay in research/data/ (ignored by git).
OUT = RESEARCH / "data" / "output_01"
OUT.mkdir(parents=True, exist_ok=True)
'''),
    ("md", "## Modèles"),
    ("code", r'''
import mediapipe as mp
from mediapipe.tasks import python as mp_tasks
from mediapipe.tasks.python import vision
import torch
from mobile_sam import SamPredictor, sam_model_registry

pose = vision.PoseLandmarker.create_from_options(
    vision.PoseLandmarkerOptions(
        base_options=mp_tasks.BaseOptions(model_asset_path=str(POSE_MODEL)),
        running_mode=vision.RunningMode.IMAGE,
        num_poses=1,
    )
)
device = "cuda" if torch.cuda.is_available() else "cpu"
sam = sam_model_registry["vit_t"](checkpoint=str(SAM_WEIGHTS)).to(device).eval()
predictor = SamPredictor(sam)
print("MediaPipe", mp.__version__, "| torch", torch.__version__, "|", device)
'''),
    ("md", r"""
## Fonctions

- `detect_arm` : MediaPipe → S, E, W + visibilité ; rejet si visibilité < 0,6 ou |E − S| < 15 % de la hauteur (§5.1).
- `segment_arm` : invites MobileSAM (§5.2) — points positifs à 30/50/70 % de S→E, points négatifs à ±1,5 × largeur estimée le long de **n**, boîte autour de S–E élargie ; meilleur des 3 masques ; ouverture/fermeture ; composante connexe contenant M.
- `measure` : largeur du masque à M le long de **n**, 5 lignes, médiane, sous-pixel (§5.3).

Sur une photo il n'y a pas d'échelle (mm) : l'écart des 5 lignes est fixé à `SPREAD_FRACTION` × |E − S| (paramètre d'affichage de ce notebook uniquement).
"""),
    ("code", r'''
SPREAD_FRACTION = 0.05  # notebook-only: ±5 % of the arm length for the 5 scan lines (no mm scale on photos)
L = DEFAULT.landmarks


def detect_arm(rgb):
    h, w = rgb.shape[:2]
    res = pose.detect(mp.Image(image_format=mp.ImageFormat.SRGB, data=np.ascontiguousarray(rgb)))
    if not res.pose_landmarks:
        return None, "no_person"
    lm = res.pose_landmarks[0]
    pts = {i: (np.array([lm[i].x * w, lm[i].y * h]), float(lm[i].visibility)) for i in (LEFT_SHOULDER, LEFT_ELBOW, LEFT_WRIST)}
    (s, sv), (e, ev) = pts[LEFT_SHOULDER], pts[LEFT_ELBOW]
    frame = geometry.arm_frame(s, sv, e, ev, h, L)
    return {"frame": frame, "points": pts}, (frame if isinstance(frame, str) else "ok")


def sam_prompts(frame):
    est_w = L.initial_width_fraction_of_arm_length * frame.length_px
    pos = frame.points_along(L.positive_prompt_fractions)
    neg = frame.negative_prompts(est_w, L.negative_prompt_width_factor)
    coords = np.array(pos + neg, dtype=np.float32)
    labels = np.array([1] * len(pos) + [0] * len(neg))
    return coords, labels, frame.bounding_box(L.box_margin_fraction).astype(np.float32)


def segment_arm(rgb, frame):
    predictor.set_image(rgb)
    coords, labels, box = sam_prompts(frame)
    masks, scores, _ = predictor.predict(point_coords=coords, point_labels=labels, box=box, multimask_output=True)
    best = int(np.argmax(scores))
    clean = geometry.clean_mask(masks[best], frame.mid, DEFAULT.segmentation.morph_kernel_px)
    return clean, float(scores[best]), (coords, labels, box)


def measure(mask, frame):
    return geometry.measure_width(mask.astype(float), frame.mid, frame.axis, frame.normal, SPREAD_FRACTION * frame.length_px)


def show(rgb, name, frame=None, mask=None, prompts=None, width=None, status="", ax=None):
    ax = ax or plt.gca()
    ax.imshow(rgb)
    if mask is not None:
        overlay = np.zeros((*mask.shape, 4)); overlay[mask] = (0.1, 0.6, 1.0, 0.45)
        ax.imshow(overlay)
    if prompts is not None:
        coords, labels, box = prompts
        ax.scatter(*coords[labels == 1].T, c="lime", marker="+", s=120)
        ax.scatter(*coords[labels == 0].T, c="red", marker="x", s=120)
        x0, y0, x1, y1 = box
        ax.add_patch(plt.Rectangle((x0, y0), x1 - x0, y1 - y0, fill=False, ec="yellow", lw=1))
    if frame is not None and not isinstance(frame, str):
        for p, c, t in [(frame.shoulder, "orange", "S"), (frame.elbow, "magenta", "E"), (frame.mid, "white", "M")]:
            ax.scatter(*p, c=c, s=50, edgecolors="black"); ax.annotate(t, p, color=c, fontsize=12, xytext=(5, 5), textcoords="offset points")
    if width is not None:
        for line in width["lines"]:
            if line is not None:
                _, a, b = line
                ax.plot([a[0], b[0]], [a[1], b[1]], c="red", lw=1)
    title = f"{name} — {status}" + (f" — largeur {width['width_px']:.1f} px" if width else "")
    ax.set_title(title, fontsize=9); ax.axis("off")
'''),
    ("md", "## Test de fumée sur une image synthétique (vérifie l'installation sans photo)"),
    ("code", r'''
# A vertical "arm" band on a textured background; S/E are given by hand (no person → MediaPipe finds nothing).
rng = np.random.default_rng(0)
synth = (rng.integers(60, 120, (480, 360, 3))).astype(np.uint8)
cv2.rectangle(synth, (150, 60), (209, 420), (190, 140, 110), -1)  # 60 px wide band
res, status = detect_arm(synth)
print("MediaPipe sur image synthétique :", status)
frame = geometry.arm_frame((180, 80), 1.0, (180, 400), 1.0, synth.shape[0])
mask, score, prompts = segment_arm(synth, frame)
width = measure(mask, frame)
print(f"score SAM {score:.3f}, largeur mesurée {width['width_px']:.1f} px (attendu ≈ 60 px)")
show(synth, "synthétique", frame, mask, prompts, width, "smoke test")
plt.show()
'''),
    ("md", "## Photos"),
    ("code", r'''
PHOTO_DIR = RESEARCH / "data" / "photos_bras"
PHOTO_DIR.mkdir(parents=True, exist_ok=True)
photos = sorted(p for p in PHOTO_DIR.iterdir() if p.suffix.lower() in {".jpg", ".jpeg", ".png"})
if not photos and IN_COLAB:
    from google.colab import files
    for name, data in files.upload().items():
        (PHOTO_DIR / name).write_bytes(data)
    photos = sorted(p for p in PHOTO_DIR.iterdir() if p.suffix.lower() in {".jpg", ".jpeg", ".png"})
print(len(photos), "photo(s) dans", PHOTO_DIR)
if len(photos) < 10:
    print("⚠️ Le critère d'acceptation demande 10 photos.")
'''),
    ("code", r'''
MAX_SIDE = 1280  # downscale large phone photos for speed; widths are reported at this resolution
rows = []
n = len(photos)
if n:
    cols = 2
    fig, axes = plt.subplots((n + cols - 1) // cols, cols, figsize=(12, 6 * ((n + cols - 1) // cols)), squeeze=False)
for i, path in enumerate(photos):
    bgr = cv2.imread(str(path))
    scale = min(1.0, MAX_SIDE / max(bgr.shape[:2]))
    if scale < 1:
        bgr = cv2.resize(bgr, None, fx=scale, fy=scale, interpolation=cv2.INTER_AREA)
    rgb = cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)
    det, status = detect_arm(rgb)
    row = {"photo": path.name, "statut": status, "hauteur_px": rgb.shape[0]}
    mask = prompts = width = None
    frame = det["frame"] if det else None
    if det:
        row.update({"vis_epaule": det["points"][LEFT_SHOULDER][1], "vis_coude": det["points"][LEFT_ELBOW][1]})
    if status == "ok":
        mask, score, prompts = segment_arm(rgb, frame)
        width = measure(mask, frame)
        row.update({
            "longueur_bras_px": frame.length_px, "score_sam": score, "aire_masque_px": int(mask.sum()),
            "largeur_px": width["width_px"] if width else np.nan,
            "largeur_sur_longueur": (width["width_px"] / frame.length_px) if width else np.nan,
        })
        if width is None:
            row["statut"] = "largeur_impossible"
    ax = axes[i // 2][i % 2]
    show(rgb, path.name, frame, mask, prompts, width, row["statut"], ax=ax)
    single = plt.figure(figsize=(6, 8)); show(rgb, path.name, frame, mask, prompts, width, row["statut"]); single.savefig(OUT / f"{path.stem}_overlay.png", dpi=110, bbox_inches="tight"); plt.close(single)
    rows.append(row)
if n:
    for j in range(n, len(axes.flat)):
        axes.flat[j].axis("off")
    plt.tight_layout(); plt.show()
'''),
    ("md", "## Résumé"),
    ("code", r'''
summary = pd.DataFrame(rows)
if len(summary):
    summary.to_csv(OUT / "resume_01.csv", index=False, sep=";", encoding="utf-8-sig")
    print(summary["statut"].value_counts().to_string())
    ok = (summary["statut"] == "ok").sum()
    print(f"\n{ok}/{len(summary)} photos avec masque et largeur — critère : 10 photos.")
summary
'''),
    ("md", r"""
## Contrôle qualité des masques (Noura)

Pour chaque image `data/output_01/*_overlay.png`, noter dans `resume_01.csv` (colonne à ajouter `masque_ok` = 1/0) :
- le masque couvre le bras nu entre l'épaule et le coude, sans le tronc ni le fond ;
- les manches, bracelets et la main ne sont pas inclus ;
- la ligne rouge à M traverse le bras perpendiculairement.

Noter aussi la **teinte de peau** (catégorie) et la **lumière** pour repérer les cas difficiles (§13).
"""),
]

# --------------------------------------------------------------------------------------------
# 02 — MobileSAM → ONNX export and verification (T3.4)
# --------------------------------------------------------------------------------------------
NB02 = [
    ("md", r"""
# 02 — Export de MobileSAM en ONNX et vérification (T3.4)

Exporte l'encodeur et le décodeur MobileSAM (Apache 2.0) en ONNX (opset 17) pour ONNX Runtime Android, avec les poids stockés en float16 (calcul en float32) pour tenir sous 80 Mo, puis vérifie que **ONNX Runtime reproduit PyTorch** (IoU > 0,99) sur 10 images synthétiques et, si présentes, sur les photos de `research/data/photos_bras/`.

Le code est dans `research/scripts/export_mobilesam_onnx.py` (même code que la ligne de commande). La même vérification est faite côté Kotlin par `SamOnnxSegmenterTest` avec ONNX Runtime Java 1.32 (la version utilisée sur Android).

> ⚠️ Toujours exporter avec un modèle **fraîchement chargé** : `torch.onnx.export` modifie l'état interne du modèle tracé (voir `docs/DECISIONS.md`).
"""),
    ("code", SETUP.replace('%pip install -q mediapipe timm git+https://github.com/ChaoningZhang/MobileSAM.git', '%pip install -q onnx onnxruntime timm git+https://github.com/ChaoningZhang/MobileSAM.git')),
    ("code", r'''
import importlib.util
import json
import urllib.request

import cv2
import numpy as np

spec = importlib.util.spec_from_file_location("export_mobilesam_onnx", RESEARCH / "scripts" / "export_mobilesam_onnx.py")
exp = importlib.util.module_from_spec(spec); spec.loader.exec_module(exp)

WEIGHTS = RESEARCH / "models" / "mobile_sam.pt"
WEIGHTS.parent.mkdir(exist_ok=True)
if not WEIGHTS.exists():
    urllib.request.urlretrieve("https://raw.githubusercontent.com/ChaoningZhang/MobileSAM/master/weights/mobile_sam.pt", WEIGHTS)
OUT = RESEARCH / "models" / "onnx"
REF = RESEARCH / "models" / "sam_reference"
load = lambda: exp.sam_model_registry["vit_t"](checkpoint=str(WEIGHTS)).eval()
exp.write_reference(load(), REF)
exp.export(load(), OUT)
for p in sorted(OUT.glob("*.onnx")):
    print(p.name, f"{p.stat().st_size / 1e6:.1f} Mo")
'''),
    ("md", "## ONNX Runtime vs PyTorch"),
    ("code", r'''
try:
    import onnxruntime as ort
except ImportError:
    ort = None
    print("onnxruntime non disponible ici (ex. Python 3.15) : la vérification est faite par SamOnnxSegmenterTest (Kotlin).")

def onnx_mask(enc, dec, rgb, case):
    h, w = rgb.shape[:2]
    scale = 1024 / max(h, w); nh, nw = int(h * scale + 0.5), int(w * scale + 0.5)
    x = cv2.resize(rgb, (nw, nh), interpolation=cv2.INTER_LINEAR).astype(np.float32) if (nh, nw) != (h, w) else rgb.astype(np.float32)
    x = (x - exp.PIXEL_MEAN) / exp.PIXEL_STD
    t = np.zeros((1, 3, 1024, 1024), np.float32); t[0, :, :nh, :nw] = x.transpose(2, 0, 1)
    emb = enc.run(None, {"image": t})[0]
    pts = np.array(case["points"] + [case["box"][:2], case["box"][2:]], np.float32) * [nw / w, nh / h]
    lab = np.array(case["labels"] + [2, 3], np.float32)
    masks, iou, _ = dec.run(None, {"image_embeddings": emb, "point_coords": pts[None].astype(np.float32), "point_labels": lab[None],
                                   "mask_input": np.zeros((1, 1, 256, 256), np.float32), "has_mask_input": np.zeros(1, np.float32),
                                   "orig_im_size": np.array([h, w], np.float32)})
    best = 1 + int(np.argmax(iou[0, 1:]))
    return masks[0, best] > 0

if ort is not None:
    enc = ort.InferenceSession(str(OUT / "mobile_sam_encoder.onnx"))
    dec = ort.InferenceSession(str(OUT / "mobile_sam_decoder.onnx"))
    ious = []
    for case in json.loads((REF / "index.json").read_text())["cases"]:
        rgb = cv2.cvtColor(cv2.imread(str(REF / f"{case['name']}.png")), cv2.COLOR_BGR2RGB)
        ref = cv2.imread(str(REF / f"{case['name']}_mask.png"), 0) > 127
        m = onnx_mask(enc, dec, rgb, case)
        ious.append((m & ref).sum() / max((m | ref).sum(), 1))
        print(case["name"], round(ious[-1], 4))
    print("IoU min", round(min(ious), 4), "— critère T3.4 : > 0,99 →", "OK" if min(ious) > 0.99 else "ÉCHEC")
'''),
    ("md", r"""
## Copier dans l'application

```bash
python research/scripts/export_mobilesam_onnx.py --weights research/models/mobile_sam.pt \
    --out android/app/src/main/assets/models \
    --reference android/segmentation/src/test/resources/sam_reference
cd android && ./gradlew :segmentation:test   # ONNX Runtime Java vs PyTorch
```
"""),
]

# --------------------------------------------------------------------------------------------
# 03 — Geometry (§5) in Python, compared with Kotlin (T8.1)
# --------------------------------------------------------------------------------------------
NB03 = [
    ("md", r"""
# 03 — Géométrie du §5 en Python et comparaison avec Kotlin (T8.1)

Le même algorithme que le module Kotlin `core` (`research/muac/pipeline.py` : conversion px → mm avec correction surface → axe, ajustement d'ellipse Levenberg–Marquardt, Ramanujan, incertitude, classification).

1. **Cas synthétiques partagés** (`android/core/src/test/resources/synthetic_cases.json`) : Python vs vérité, et Python vs résultats Kotlin (`research/tests/fixtures/kotlin_synthetic_results.json`). Critère : écart < 0,5 mm.
2. **Sessions du mode recherche** (`research/data/sessions/*.zip`) : recalcul complet hors téléphone (plan B) — MobileSAM sur chaque image clé, profondeur dans le masque, largeur, ellipse — et comparaison avec la valeur calculée sur le téléphone.
"""),
    ("code", SETUP),
    ("code", r'''
import json
import math

import matplotlib.pyplot as plt
import numpy as np
import pandas as pd

from muac import geometry, pipeline

ROOT = RESEARCH.parent
cases = json.loads((ROOT / "android/core/src/test/resources/synthetic_cases.json").read_text())["cases"]
kotlin = json.loads((RESEARCH / "tests/fixtures/kotlin_synthetic_results.json").read_text())
rows = []
for c in cases:
    kfs = [pipeline.KeyFrame(k["width_px"], k["theta_rad"], k["z_surface_mm"], k["focal_px"], k["reliable_pixels"]) for k in c["keyframes"]]
    r = pipeline.run_pipeline(kfs)
    rows.append({"cas": c["id"], "verite_mm": c["true_perimeter_mm"], "python_mm": r["raw_perimeter_mm"],
                 "kotlin_mm": kotlin[c["id"]]["raw_perimeter_mm"], "modele": r["model"], "incertitude_mm": r["uncertainty_mm"]})
synth = pd.DataFrame(rows)
synth["ecart_python_kotlin_mm"] = (synth.python_mm - synth.kotlin_mm).abs()
synth["erreur_python_mm"] = synth.python_mm - synth.verite_mm
print("écart max Python ↔ Kotlin : %.2e mm (critère < 0,5 mm)" % synth.ecart_python_kotlin_mm.max())
synth.round(4)
'''),
    ("code", r'''
c = next(c for c in cases if c["id"].startswith("ell_noisy"))
kfs = [pipeline.KeyFrame(k["width_px"], k["theta_rad"], k["z_surface_mm"], k["focal_px"], k["reliable_pixels"]) for k in c["keyframes"]]
r = pipeline.run_pipeline(kfs)
th = np.array([k.theta_rad for k in kfs])
fit = pipeline.fit_ellipse(list(zip(th, r["widths_mm"])))
grid = np.linspace(th.min() - 0.3, th.max() + 0.3, 200)
plt.figure(figsize=(7, 4))
plt.plot(np.degrees(th), r["widths_mm"], "o", label="largeurs mesurées")
plt.plot(np.degrees(grid), [pipeline._model(t, [fit.a, fit.b, fit.phi]) for t in grid], label=f"ellipse a={fit.a:.1f} b={fit.b:.1f} mm")
plt.xlabel("angle de vue θ (°)"); plt.ylabel("largeur (mm)"); plt.legend(); plt.title(c["id"]); plt.show()
'''),
    ("md", "## Sessions du mode recherche (recalcul complet, plan B)"),
    ("code", r'''
import importlib.util
spec = importlib.util.spec_from_file_location("read_session_zip", RESEARCH / "scripts" / "read_session_zip.py")
rs = importlib.util.module_from_spec(spec); spec.loader.exec_module(rs)

SESSIONS = RESEARCH / "data" / "sessions"
zips = sorted(SESSIONS.glob("*.zip")) if SESSIONS.exists() else []
sessions = [s for z in zips for s in rs.load_sessions(z)]
print(len(sessions), "session(s) trouvée(s) dans", SESSIONS)
'''),
    ("code", r'''
predictor = None
if sessions:
    import torch
    from mobile_sam import SamPredictor, sam_model_registry
    weights = RESEARCH / "models" / "mobile_sam.pt"
    if not weights.exists():
        import urllib.request
        weights.parent.mkdir(exist_ok=True)
        urllib.request.urlretrieve("https://raw.githubusercontent.com/ChaoningZhang/MobileSAM/master/weights/mobile_sam.pt", weights)
    predictor = SamPredictor(sam_model_registry["vit_t"](checkpoint=str(weights)).eval())

def sam_mask(rgb, arm):
    L = geometry.DEFAULT.landmarks
    pos = arm.points_along(L.positive_prompt_fractions)
    neg = arm.negative_prompts(L.initial_width_fraction_of_arm_length * arm.length_px, L.negative_prompt_width_factor)
    predictor.set_image(rgb)
    masks, scores, _ = predictor.predict(point_coords=np.array(pos + neg, np.float32), point_labels=np.array([1] * len(pos) + [0] * len(neg)),
                                         box=arm.bounding_box(L.box_margin_fraction).astype(np.float32), multimask_output=True)
    return geometry.clean_mask(masks[int(np.argmax(scores))], arm.mid)

results = []
for s in sessions:
    kfs = []
    for f in s.frames:
        lm = f.meta["landmarks_px"]
        if f.image is None or not lm.get("left_shoulder") or not lm.get("left_elbow") or f.meta.get("theta_rad") is None:
            continue
        arm = geometry.arm_frame((lm["left_shoulder"]["x"], lm["left_shoulder"]["y"]), 1, (lm["left_elbow"]["x"], lm["left_elbow"]["y"]), 1, f.image.shape[0])
        if isinstance(arm, str):
            continue
        k = f.intrinsics
        kf = pipeline.measure_keyframe(sam_mask(f.image, arm).astype(float), arm, k["fx"], k["fy"], f.meta["theta_rad"],
                                       f.depth_mm, f.confidence, f.meta["extra"].get("z_surface_live_mm"),
                                       depth_uv=f.meta["extra"].get("depth_uv") or pipeline.IDENTITY_UV)
        if kf is not None:
            kfs.append(kf)
    r = pipeline.run_pipeline(kfs, s.meta.get("mode", "ARCORE"))
    phone = (s.meta.get("result") or {}).get("raw_perimeter_mm")
    results.append({"session": s.session_id, "images": len(kfs), "python_mm": r.get("raw_perimeter_mm"), "telephone_mm": phone,
                    "ruban_mm": s.meta.get("tape_muac_mm"), "statut": r["status"]})
pd.DataFrame(results) if results else print("Aucune session : copier les ZIP exportés du mode recherche dans research/data/sessions/.")
'''),
    ("md", r"""
**Lecture** : un écart Python ↔ téléphone de quelques millimètres sur les sessions réelles est attendu (redimensionnement de l'image avant MobileSAM différent sur Android, nombre d'images clés limité par le budget de 3 s). Sur les cas synthétiques, où les entrées sont identiques, l'écart doit être < 0,5 mm.
"""),
]

# --------------------------------------------------------------------------------------------
# 04 — Calibration α, β (T8.2)
# --------------------------------------------------------------------------------------------
NB04 = [
    ("md", r"""
# 04 — Calibration de la correction MUAC = α × P + β (T8.2)

**Données** : exports CSV de l'application (Historique → Exporter) avec la **mesure au ruban** saisie sur l'écran résultat, copiés dans `research/data/mesures/`. L'**identifiant de participant** est le champ « code ménage » (V01, V02… pour les volontaires).

**Méthode** : séparation **par participant** (2/3 entraînement, 1/3 test, graine fixe) ; régression linéaire sur l'entraînement seulement ; erreurs rapportées **uniquement sur le test**. Le résultat (α, β) est à recopier dans `MeasurementConfig.kt` (`Calibration`) et dans `research/muac/config.py`.

Sans fichier réel, des données **simulées** (DÉMO) sont utilisées pour vérifier le notebook : ne jamais rapporter ces chiffres.
"""),
    ("code", SETUP.replace('%pip install -q mediapipe timm git+https://github.com/ChaoningZhang/MobileSAM.git', '%pip install -q pandas matplotlib')),
    ("code", r'''
import json
import matplotlib.pyplot as plt
from muac import calibration

df, is_demo = calibration.load_app_csv(RESEARCH / "data" / "mesures")
suffix = "_DEMO" if is_demo else ""
if is_demo:
    print("⚠️ DONNÉES DE DÉMONSTRATION SIMULÉES — ne pas rapporter.")
d = df.dropna(subset=["muac_ruban_mm"])
print(len(d), "mesures avec ruban,", d.participant.nunique(), "participants")
out = calibration.calibrate(d)
fit = out["fit"]
print("α = %.4f, β = %.2f mm, R² = %.3f (n entraînement = %d)" % (fit["alpha"], fit["beta_mm"], fit["r2"], fit["n"]))
print("participants test :", ", ".join(out["test_ids"]))
out["report"].round(2)
'''),
    ("code", r'''
train = d[d.participant.astype(str).isin(out["train_ids"])]
test = out["test"]
import numpy as np
x = np.linspace(d.muac_brut_mm.min(), d.muac_brut_mm.max(), 2)
fig, ax = plt.subplots(figsize=(6, 6))
ax.scatter(train.muac_brut_mm, train.muac_ruban_mm, s=14, label="entraînement")
ax.scatter(test.muac_brut_mm, test.muac_ruban_mm, s=14, label="test")
ax.plot(x, fit["alpha"] * x + fit["beta_mm"], "k-", label="correction α·P + β")
ax.plot(x, x, "k:", lw=1, label="identité")
ax.set_xlabel("périmètre application, brut (mm)"); ax.set_ylabel("MUAC ruban (mm)"); ax.legend()
ax.set_title("Calibration" + (" (DÉMO)" if is_demo else ""))
OUTPUT = RESEARCH / "output"; OUTPUT.mkdir(exist_ok=True)
fig.savefig(OUTPUT / f"04_calibration{suffix}.png", dpi=130); plt.show()
'''),
    ("code", r'''
(OUTPUT / f"04_calibration{suffix}.json").write_text(json.dumps(
    {"alpha": fit["alpha"], "beta_mm": fit["beta_mm"], "r2": fit["r2"], "n_train": fit["n"],
     "train_participants": out["train_ids"], "test_participants": out["test_ids"], "demo": is_demo}, indent=1))
out["report"].round(2).to_csv(OUTPUT / f"04_calibration_test{suffix}.csv", sep=";", encoding="utf-8-sig")
print(calibration.kotlin_snippet(fit["alpha"], fit["beta_mm"]))
'''),
]

# --------------------------------------------------------------------------------------------
# 05 — Evaluation (T1.3 objects first; adults and children later, T8.3)
# --------------------------------------------------------------------------------------------
NB05 = [
    ("md", r"""
# 05 — Évaluation

Ce notebook rassemble les analyses du §9.3 / T8.3. **Partie 1 (disponible)** : objets de périmètre connu, mesurés avec le mode « Test objet » de l'application (T1.3), et **décision go/no-go**.

**Données** : sur le téléphone, écran « Test objet » → *Partager* → envoyer `objets_T1.3.csv` (Bluetooth, câble…). Copier le ou les fichiers dans `research/data/objets/` (jamais commité). Plusieurs téléphones → plusieurs fichiers, ils sont concaténés.

Si aucun fichier n'est présent, le notebook s'exécute sur des **données de démonstration simulées** (clairement marquées) pour vérifier qu'il fonctionne. **Ne jamais rapporter ces chiffres.**

Les résultats sont rapportés tels quels, bons ou mauvais (§9.3).
"""),
    ("code", SETUP.replace('%pip install -q mediapipe timm git+https://github.com/ChaoningZhang/MobileSAM.git', '%pip install -q pandas matplotlib')),
    ("code", r'''
import matplotlib.pyplot as plt
import pandas as pd

from muac import evaluation
from muac.config import OBJECT_TEST

DATA = RESEARCH / "data" / "objets"
OUTPUT = RESEARCH / "output"
OUTPUT.mkdir(exist_ok=True)
df, is_demo = evaluation.load_object_tests(DATA)
if is_demo:
    print("⚠️ AUCUN FICHIER RÉEL — DONNÉES DE DÉMONSTRATION SIMULÉES. Ne pas rapporter ces chiffres.")
print(len(df), "mesures,", df["objet"].nunique(), "objets,", df["telephone"].nunique(), "téléphone(s)")
df.head()
'''),
    ("md", "## Erreur globale (périmètre corrigé et formule sténopé simple)"),
    ("code", r'''
valid = df.dropna(subset=["perimetre_ref_mm"])
summary = pd.DataFrame({
    "corrigé (Z axe)": evaluation.error_stats(valid["perimetre_mm"], valid["perimetre_ref_mm"]),
    "sténopé (Z surface)": evaluation.error_stats(valid["perimetre_stenope_mm"], valid["perimetre_ref_mm"]),
}).T
summary.round(2)
'''),
    ("md", "## Par objet, par distance, par lumière"),
    ("code", r'''
by = {k: evaluation.grouped_errors(valid, k) for k in ["objet", "distance_cm", "lumiere"]}
for k, t in by.items():
    print("—", k); display(t.round(2))
'''),
    ("md", "## Bland-Altman et répétabilité"),
    ("code", r'''
fig, ax = plt.subplots(1, 2, figsize=(13, 5))
ba = evaluation.bland_altman(valid["perimetre_mm"], valid["perimetre_ref_mm"], ax=ax[0],
                             title="Objets — app vs référence" + (" (DÉMO)" if is_demo else ""))
rep = evaluation.repeatability(valid)
ax[1].hist(rep["ecart_max_mm"].dropna(), bins=15, color="#4C72B0")
ax[1].set_xlabel("écart max entre répétitions (mm)"); ax[1].set_ylabel("conditions")
ax[1].set_title("Répétabilité (même objet, distance, lumière)")
plt.tight_layout()
fig.savefig(OUTPUT / ("05_objets_bland_altman" + ("_DEMO" if is_demo else "") + ".png"), dpi=130)
plt.show()
print({k: round(v, 2) for k, v in ba.items()})
print("répétabilité : écart max médian", round(rep["ecart_max_mm"].median(), 2), "mm")
'''),
    ("md", r"""
## Décision go/no-go (T1.3)

Règle du cahier des charges : si l'erreur moyenne sur objets dépasse **10 mm** (`goNoGoMaxMeanErrorMm`), passer en priorité au **mode carte** (§13).
"""),
    ("code", r'''
decision = evaluation.go_no_go(valid, OBJECT_TEST["go_no_go_max_mean_error_mm"])
print(("[DÉMO] " if is_demo else "") + decision["message"])
pd.Series(decision).drop("message")
'''),
    ("code", r'''
# Tables for the report (T8.4).
suffix = "_DEMO" if is_demo else ""
summary.round(2).to_csv(OUTPUT / f"05_objets_resume{suffix}.csv", sep=";", encoding="utf-8-sig")
for k, t in by.items():
    t.round(2).to_csv(OUTPUT / f"05_objets_par_{k}{suffix}.csv", sep=";", encoding="utf-8-sig")
print("écrit dans", OUTPUT)
'''),
    ("md", r"""
## Partie 2 — Personnes (adultes en phase 1, enfants en phase 2)

Exports CSV de l'application dans `research/data/mesures/` (comme le notebook 04). La correction α, β de `output/04_calibration.json` est appliquée et **seuls les participants de test** sont évalués.
"""),
    ("code", r'''
import json
from muac import calibration

people, people_demo = calibration.load_app_csv(RESEARCH / "data" / "mesures")
cal_file = OUTPUT / ("04_calibration" + ("_DEMO" if people_demo else "") + ".json")
if cal_file.exists():
    cal = json.loads(cal_file.read_text())
else:
    out04 = calibration.calibrate(people.dropna(subset=["muac_ruban_mm"]))
    cal = {"alpha": out04["fit"]["alpha"], "beta_mm": out04["fit"]["beta_mm"], "test_participants": out04["test_ids"]}
    print("(calibration recalculée : exécuter 04_calibration pour la fixer)")
if people_demo:
    print("⚠️ DONNÉES DE DÉMONSTRATION SIMULÉES — ne pas rapporter.")
people["muac_calibre_mm"] = cal["alpha"] * people.muac_brut_mm + cal["beta_mm"]
test = people[people.participant.astype(str).isin(cal["test_participants"])].dropna(subset=["muac_ruban_mm"])
psuffix = "_DEMO" if people_demo else ""
print(len(test), "mesures de test,", test.participant.nunique(), "participants de test")
pd.DataFrame({"test": evaluation.error_stats(test.muac_calibre_mm, test.muac_ruban_mm)}).T.round(2)
'''),
    ("code", r'''
fig, ax = plt.subplots(1, 2, figsize=(13, 5))
ba_p = evaluation.bland_altman(test.muac_calibre_mm, test.muac_ruban_mm, ax=ax[0], title="Participants de test" + (" (DÉMO)" if people_demo else ""))
rep_p = evaluation.repeatability_by_participant(people, "muac_calibre_mm")
ax[1].hist(rep_p.ecart_max_mm.dropna(), bins=12, color="#55A868"); ax[1].axvline(5, c="k", ls="--", label="objectif 5 mm")
ax[1].set_xlabel("écart max entre mesures répétées (mm)"); ax[1].legend(); ax[1].set_title("Répétabilité par participant")
plt.tight_layout(); fig.savefig(OUTPUT / f"05_personnes_bland_altman{psuffix}.png", dpi=130); plt.show()
print({k: round(v, 2) for k, v in ba_p.items()})
print("répétabilité : écart max médian %.1f mm, %.0f %% des participants ≤ 5 mm" % (rep_p.ecart_max_mm.median(), 100 * (rep_p.ecart_max_mm <= 5).mean()))
'''),
    ("code", r'''
timing = evaluation.timing_summary(people.temps_calcul_ms)
print("temps de calcul :", timing.round(2).to_dict())
# Refusals: research sessions record rejected measurements (session.json "rejection").
import importlib.util
spec = importlib.util.spec_from_file_location("read_session_zip", RESEARCH / "scripts" / "read_session_zip.py")
rs = importlib.util.module_from_spec(spec); spec.loader.exec_module(rs)
zips = sorted((RESEARCH / "data" / "sessions").glob("*.zip")) if (RESEARCH / "data" / "sessions").exists() else []
metas = [s.meta for z in zips for s in rs.load_sessions(z, load_images=False)]
if metas:
    rej = sum(1 for m in metas if m.get("rejection")); ok = len(metas) - rej
    print("captures refusées : %d / %d = %.0f %% (objectif < 10 %%)" % (rej, len(metas), 100 * evaluation.refusal_rate(ok, rej)))
else:
    print("Taux de refus : aucune session de recherche (noter les refus à la main pendant les essais, voir TP-T5).")
'''),
    ("md", r"""
## Partie 3 — Classes OMS (phase 2, enfants de 6 à 59 mois)

Sensibilité et spécificité pour la MAS (< 115 mm) et la malnutrition aiguë globale (MAG, < 125 mm), matrice de confusion (référence = ruban). Calculées seulement sur des enfants de 6 à 59 mois de l'ensemble de test.
"""),
    ("code", r'''
kids = test[(test.age_mois >= 6) & (test.age_mois <= 59)]
if len(kids) == 0:
    print("Pas encore de mesures d'enfants (phase 2, après avis éthique).")
else:
    det = pd.DataFrame([evaluation.detection_metrics(kids.muac_calibre_mm, kids.muac_ruban_mm, 115),
                        evaluation.detection_metrics(kids.muac_calibre_mm, kids.muac_ruban_mm, 125)], index=["MAS (<115)", "MAG (<125)"])
    conf = evaluation.confusion(kids.muac_calibre_mm, kids.muac_ruban_mm)
    det.round(3).to_csv(OUTPUT / f"05_enfants_detection{psuffix}.csv", sep=";", encoding="utf-8-sig")
    conf.to_csv(OUTPUT / f"05_enfants_confusion{psuffix}.csv", sep=";", encoding="utf-8-sig")
    display(det.round(3)); display(conf)
'''),
    ("code", r'''
# Report tables (T8.4).
pd.DataFrame({"test": evaluation.error_stats(test.muac_calibre_mm, test.muac_ruban_mm)}).T.round(2).to_csv(OUTPUT / f"05_personnes_erreur{psuffix}.csv", sep=";", encoding="utf-8-sig")
rep_p.round(2).to_csv(OUTPUT / f"05_personnes_repetabilite{psuffix}.csv", sep=";", encoding="utf-8-sig")
timing.round(3).to_frame("valeur").to_csv(OUTPUT / f"05_temps_calcul{psuffix}.csv", sep=";", encoding="utf-8-sig")
print("tableaux et figures dans", OUTPUT)
'''),
]


def build(name, cells):
    nb = nbf.v4.new_notebook()
    nb.metadata = {
        "kernelspec": {"display_name": "Python 3", "language": "python", "name": "python3"},
        "language_info": {"name": "python"},
        "colab": {"provenance": []},
    }
    nb.cells = [nbf.v4.new_markdown_cell(src.strip()) if kind == "md" else nbf.v4.new_code_cell(src.strip()) for kind, src in cells]
    for i, cell in enumerate(nb.cells):
        cell.id = f"{name[:2]}-{i:02d}"  # deterministic ids: rebuilding does not change the files
    path = NB_DIR / name
    nbf.write(nb, path)
    print("wrote", path)


if __name__ == "__main__":
    NB_DIR.mkdir(parents=True, exist_ok=True)
    build("01_mediapipe_mobilesam.ipynb", NB01)
    build("02_export_mobilesam_onnx.ipynb", NB02)
    build("03_geometrie.ipynb", NB03)
    build("04_calibration.ipynb", NB04)
    build("05_evaluation.ipynb", NB05)
