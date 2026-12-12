"""Génère docs/Modeles_MUAC-Scan.pdf : modèles utilisés, entraînement, tests, choix.

    research/.venv/bin/python docs/modeles/build_modeles.py

Modifier ce script, pas le PDF. Chiffres relevés le 2026-12-12 (voir PROGRESS / DECISIONS).
"""
from pathlib import Path

from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.pdfmetrics import registerFontFamily
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import KeepTogether, PageBreak, Paragraph, SimpleDocTemplate, Spacer, Table, TableStyle

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "docs" / "Modeles_MUAC-Scan.pdf"

GREEN = colors.HexColor("#0B5D3B")
GREEN_SOFT = colors.HexColor("#DCEFE3")
INK = colors.HexColor("#14181B")
INK_SOFT = colors.HexColor("#3D454C")
LINE = colors.HexColor("#D9D2C3")
HEAD_BG = colors.HexColor("#EFEBE1")
WARN_BG = colors.HexColor("#FDF1DC")
WARN = colors.HexColor("#E8A33D")
RED_BG = colors.HexColor("#FBE3E1")
RED = colors.HexColor("#C62828")

FONTS = Path("/System/Library/Fonts/Supplemental")
pdfmetrics.registerFont(TTFont("Arial", str(FONTS / "Arial.ttf")))
pdfmetrics.registerFont(TTFont("Arial-Bold", str(FONTS / "Arial Bold.ttf")))
pdfmetrics.registerFont(TTFont("Arial-Italic", str(FONTS / "Arial Italic.ttf")))
pdfmetrics.registerFont(TTFont("Arial-BoldItalic", str(FONTS / "Arial Bold Italic.ttf")))
pdfmetrics.registerFont(TTFont("Mono", str(FONTS / "Courier New.ttf")))
registerFontFamily("Arial", normal="Arial", bold="Arial-Bold", italic="Arial-Italic", boldItalic="Arial-BoldItalic")

body = ParagraphStyle("body", fontName="Arial", fontSize=10.5, leading=15, textColor=INK, spaceAfter=5)
small = ParagraphStyle("small", parent=body, fontSize=9, leading=12.5, textColor=INK_SOFT)
title = ParagraphStyle("title", fontName="Arial-Bold", fontSize=22, leading=27, textColor=GREEN, spaceAfter=4)
h1 = ParagraphStyle("h1", fontName="Arial-Bold", fontSize=16, leading=20, textColor=GREEN, spaceBefore=12, spaceAfter=7, keepWithNext=1)
h2 = ParagraphStyle("h2", fontName="Arial-Bold", fontSize=12.5, leading=16, textColor=INK, spaceBefore=9, spaceAfter=4, keepWithNext=1)
cell = ParagraphStyle("cell", parent=body, fontSize=9, leading=12.3, spaceAfter=0)
cell_b = ParagraphStyle("cellb", parent=cell, fontName="Arial-Bold")

W = A4[0] - 36 * mm


def p(text, style=body):
    return Paragraph(text, style)


def box(text, bg=GREEN_SOFT, border=GREEN, heading=None):
    content = ([p(f"<b>{heading}</b>", cell)] if heading else []) + [p(text, cell)]
    t = Table([[content]], colWidths=[W])
    t.setStyle(TableStyle([
        ("BACKGROUND", (0, 0), (-1, -1), bg), ("LINEBEFORE", (0, 0), (0, -1), 3, border),
        ("LEFTPADDING", (0, 0), (-1, -1), 10), ("RIGHTPADDING", (0, 0), (-1, -1), 8),
        ("TOPPADDING", (0, 0), (-1, -1), 7), ("BOTTOMPADDING", (0, 0), (-1, -1), 7),
    ]))
    return t


def table(rows, widths, header=True):
    data = [[p(str(c), cell_b if (header and i == 0) else cell) for c in r] for i, r in enumerate(rows)]
    t = Table(data, colWidths=[w * W for w in widths], repeatRows=1 if header else 0)
    style = [
        ("GRID", (0, 0), (-1, -1), 0.5, LINE), ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("LEFTPADDING", (0, 0), (-1, -1), 5), ("RIGHTPADDING", (0, 0), (-1, -1), 5),
        ("TOPPADDING", (0, 0), (-1, -1), 4), ("BOTTOMPADDING", (0, 0), (-1, -1), 4),
    ]
    if header:
        style.append(("BACKGROUND", (0, 0), (-1, 0), HEAD_BG))
    t.setStyle(TableStyle(style))
    return t


def card(name, rows):
    """Model sheet: two-column table (topic, content)."""
    t = table([[k, v] for k, v in rows], [0.24, 0.76], header=False)
    t.setStyle(TableStyle([("BACKGROUND", (0, 0), (0, -1), HEAD_BG)]))
    return [p(name, h2), t, Spacer(1, 6)]


def footer(canvas, doc):
    canvas.saveState()
    canvas.setFont("Arial", 8)
    canvas.setFillColor(INK_SOFT)
    canvas.drawString(18 * mm, 10 * mm, "MUAC-Scan — Modèles, entraînement, tests et choix — SupNum, décembre 2026")
    canvas.drawRightString(A4[0] - 18 * mm, 10 * mm, f"Page {doc.page}")
    canvas.restoreState()


s = []

# ---------------------------------------------------------------- Title and summary
s += [
    p("MUAC-Scan", title),
    p("<b>Les modèles de l'application : rôle, entraînement, tests et raisons du choix</b>", ParagraphStyle("st", parent=body, fontSize=13, leading=17)),
    p("Institut Supérieur du Numérique (SupNum), Nouakchott · cheffe de projet : Taghle Ely Abeily · état au 12 décembre 2026", small),
    Spacer(1, 8),
    box(
        "MUAC-Scan utilise <b>quatre modèles fournis par Google et par des chercheurs</b> (ARCore, MediaPipe Pose, MediaPipe "
        "segmentation, MobileSAM) et <b>trois modèles de calcul écrits par l'équipe</b> (géométrie et ellipse, correction, "
        "classification OMS). <b>Aucun modèle d'intelligence artificielle n'a été ré-entraîné par l'équipe</b> : ils sont "
        "utilisés tels que publiés, après vérification. Le seul modèle que l'équipe doit « entraîner » est la "
        "<b>correction linéaire α, β</b>, à partir de mesures au ruban qui n'existent pas encore.<br/><br/>"
        "<b>Tests :</b> 188 tests unitaires du calcul (couverture 99,4 %), 1 test MobileSAM sur 10 images, 6 tests de "
        "synchronisation, 25 tests Python, 23 tests sur téléphone virtuel, soit plus de 240 tests automatiques, tous réussis. "
        "<b>Aucune mesure réelle n'a encore été comparée au ruban</b> : la précision sur de vrais bras reste à démontrer.",
        heading="En bref"),
    Spacer(1, 6),
]

# ---------------------------------------------------------------- 1. Chain
s += [
    p("1. Où intervient chaque modèle", h1),
    p("Une mesure passe par huit étapes, toutes sur le téléphone, sans Internet. Le tableau suit l'ordre du traitement."),
    table([
        ["Étape", "Modèle", "Rôle", "Type"],
        ["1. Caméra, profondeur, position", "<b>ARCore</b> (Google)", "Image, distance de chaque pixel en mm, position du téléphone dans l'espace", "Pré-entraîné, fourni"],
        ["2. Repères du bras", "<b>MediaPipe Pose Landmarker « full »</b> (Google)", "Trouve l'épaule et le coude gauches → point mi-bras", "Pré-entraîné, fourni"],
        ["3. Contrôles qualité", "<b>MediaPipe selfie multiclass</b> (Google) + calculs", "Détecte une manche sur le mi-bras ; lumière, distance, angle, netteté", "Pré-entraîné + règles"],
        ["4. Images clés", "Machine à états (équipe)", "Capture automatique de 8 à 12 vues quand tout est vert", "Règles"],
        ["5. Découpage du bras", "<b>MobileSAM</b> (Zhang et al., 2023)", "Masque précis du bras sur chaque image clé", "Pré-entraîné, fourni"],
        ["6. Largeur en mm", "Modèle géométrique (équipe)", "Largeur en pixels × distance / focale", "Formule"],
        ["7. Tour du bras", "Ellipse + formule de Ramanujan (équipe)", "Forme du bras à partir des vues → périmètre", "Ajustement à chaque mesure"],
        ["8. Résultat", "Correction α, β + classification OMS (équipe)", "MUAC corrigé, incertitude, rouge / jaune / vert", "À calibrer + règles"],
    ], [0.2, 0.25, 0.37, 0.18]),
]

# ---------------------------------------------------------------- 2. Model sheets
s += [PageBreak(), p("2. Fiche de chaque modèle", h1)]

s += card("2.1 ARCore — caméra, profondeur et position (Google)", [
    ["Rôle", "Fournit l'image, la <b>profondeur</b> (distance de chaque point en millimètres) et la <b>position du téléphone</b> à chaque image. Sans la profondeur, impossible de passer des pixels aux millimètres sans carte."],
    ["Version, licence", "ARCore 1.57, gratuit, conditions Google (seule exception propriétaire autorisée par le cahier des charges)."],
    ["Entraînement", "Fait par Google. La profondeur est calculée à partir du mouvement du téléphone (« depth from motion ») et, sur certains appareils, d'un capteur de profondeur. Rien à entraîner pour l'équipe."],
    ["Ce que nous faisons", "Profondeur brute avec sa confiance (≥ 200/255) ; si elle est trop éparse autour du bras, repli sur la profondeur lissée, avec 1,5 mm d'incertitude en plus. Au moins 30 pixels fiables exigés."],
    ["Limite", "Seuls certains téléphones ont la profondeur (ex. Galaxy S23 FE : oui ; Galaxy A23 : non, vérifié le 30/11). Sans elle : mode carte."],
])
s += card("2.2 MediaPipe Pose Landmarker « full » — repères du corps (Google)", [
    ["Rôle", "Trouve 33 points du corps ; l'application utilise l'épaule (11), le coude (13) et le poignet (15) gauches, et l'épaule (12) et le coude (14) droits pour dire « c'est le bras droit »."],
    ["Taille, licence", "9,4 Mo, Apache 2.0. Exécuté sur la carte graphique (GPU) du téléphone, sinon sur le processeur."],
    ["Entraînement", "Fait par Google (famille BlazePose) sur des images de personnes annotées. Non ré-entraîné par l'équipe. Les jeunes enfants y sont probablement peu représentés : c'est pourquoi les seuils de détection ont été assouplis (0,3) et la visibilité minimale fixée à 0,5."],
    ["Pourquoi « full »", "La spécification prévoyait « lite » (5,8 Mo). Après le premier essai sur un enfant (capture jamais démarrée), passage à « full », plus fiable pour une personne vue de près ou en partie (27/11)."],
])
s += card("2.3 MediaPipe selfie multiclass — détection de la manche (Google)", [
    ["Rôle", "Classe chaque pixel en 6 catégories (fond, cheveux, peau du corps, peau du visage, vêtements, autres). L'application mesure la part de « vêtements » dans une bande de ± 2 cm autour du mi-bras : au-delà de 20 %, « Découvrez le bras »."],
    ["Taille, licence", "16,4 Mo, entrée 256 × 256, Apache 2.0."],
    ["Entraînement", "Fait par Google. Non ré-entraîné."],
    ["Pourquoi", "Léger, hors ligne, et sait distinguer peau et vêtement ; trop grossier (256 × 256) pour mesurer la largeur du bras, d'où MobileSAM pour le découpage."],
])
s += card("2.4 MobileSAM — découpage précis du bras (Zhang et al., 2023)", [
    ["Rôle", "Dessine le contour exact du bras sur chaque image clé, guidé par trois points sur le segment épaule–coude, un cadre et, pour les enfants seulement, deux points « pas le bras » de part et d'autre (retirés pour les adultes le 12/12, voir 4.2)."],
    ["Taille, licence", "Encodeur 16,6 Mo + décodeur 8,4 Mo, en ONNX, poids réduits en float16 (44,5 → 25 Mo) sans perte mesurable. Apache 2.0. Exécuté par ONNX Runtime (MIT) avec XNNPACK."],
    ["Entraînement", "Fait par les auteurs. MobileSAM est une version allégée de <i>Segment Anything</i> (SAM, Meta, entraîné sur 11 millions d'images et 1,1 milliard de masques). Les auteurs ont « distillé » le gros encodeur de SAM dans un petit encodeur TinyViT, sur environ 1 % de ces images, en gardant le décodeur de SAM. Non ré-entraîné par l'équipe."],
    ["Ce que nous avons fait", "Export vers ONNX (script <font name='Arial-Italic'>export_mobilesam_onnx.py</font>), réduction des poids en float16, vérification contre l'original PyTorch, nettoyage du masque (ouverture, fermeture, plus grande zone contenant le mi-bras)."],
    ["Prévu (phase 2)", "Ajustement sur des photos locales d'enfants (notebook 06), après avis éthique : teintes de peau, vêtements, lumière."],
])
s += card("2.5 Modèle géométrique — de la largeur au tour du bras (équipe)", [
    ["Largeur", "Mesurée sur 5 lignes parallèles autour du mi-bras, perpendiculaires au bras, au sous-pixel ; on garde la médiane."],
    ["Pixels → mm", "Modèle sténopé : largeur_mm = largeur_px × distance / focale, avec la forme exacte pour un cylindre vu en perspective (la formule simple sous-estime d'environ 1,3 mm)."],
    ["Tour du bras", "La section du bras est modélisée par une ellipse (demi-axes a, b, orientation φ), ajustée sur les largeurs vues sous plusieurs angles (Levenberg–Marquardt). Périmètre par la formule de Ramanujan. Moins de 3 images ou moins de 30° de rotation : repli sur un cercle (π × largeur médiane), avec une incertitude plus grande."],
    ["Entraînement", "Aucun : l'ellipse est ajustée à chaque mesure, sur les images de cette mesure."],
])
s += card("2.6 Correction α, β et incertitude (équipe) — le seul modèle à entraîner", [
    ["Rôle", "MUAC corrigé = α × périmètre + β : corrige les écarts systématiques entre l'application et le ruban."],
    ["Entraînement", "Régression linéaire (moindres carrés) dans <font name='Arial-Italic'>04_calibration.ipynb</font>, sur les paires (mesure de l'application, mesure au ruban). Séparation par personne : 2/3 pour l'entraînement, 1/3 pour le test, erreurs rapportées seulement sur le test."],
    ["État", "<b>Pas encore entraîné</b> : aucune mesure réelle. Valeurs par défaut α = 1, β = 0 (pas de correction)."],
    ["Incertitude", "Combine le résidu de l'ellipse, la dispersion de la profondeur et l'angle couvert ; au-delà de 5 mm, ou à 3 mm d'un seuil OMS : « Vérifier au ruban »."],
])
s += card("2.7 Classification OMS (règles)", [
    ["Règle", "&lt; 115 mm : rouge (malnutrition aiguë sévère) ; 115 à 124 mm : jaune (modérée) ; ≥ 125 mm : vert. Œdème des deux pieds : rouge quel que soit le MUAC. Valable de 6 à 59 mois seulement (pas pour le Test sur adulte)."],
    ["Entraînement", "Aucun : seuils officiels de l'OMS, tous dans <font name='Arial-Italic'>MeasurementConfig.kt</font>."],
])

# ---------------------------------------------------------------- 3. Choices
s += [
    PageBreak(), p("3. Pourquoi ces modèles et pas d'autres", h1),
    p("Quatre critères imposés par le cahier des charges : <b>licence libre</b> (Apache 2.0, MIT ou BSD), <b>fonctionnement "
      "hors ligne</b> sur un téléphone de milieu de gamme, <b>application de moins de 80 Mo</b> (actuellement 75,5 Mo) et "
      "<b>calcul en moins de 3 secondes</b>."),
    table([
        ["Besoin", "Choisi", "Écarté", "Raison"],
        ["Distance en mm sans carte", "ARCore Depth", "Depth Anything V2 Base/Large", "Licence non commerciale (interdite) ; ces modèles donnent une profondeur relative, pas des millimètres"],
        ["", "", "Carte de référence seule", "Gardée en secours (mode carte) mais demande d'imprimer et poser une carte"],
        ["Épaule et coude", "MediaPipe Pose (full)", "YOLO-Pose (Ultralytics)", "Licence AGPL-3.0 (interdite)"],
        ["", "", "OpenPose", "Licence non commerciale ; trop lourd pour un téléphone"],
        ["", "", "MediaPipe Pose « lite »", "Prévu au départ ; moins fiable sur un enfant vu de près (essai du 27/11)"],
        ["Contour du bras", "MobileSAM", "SAM d'origine (ViT-H)", "Environ 2,5 Go : impossible dans un APK de 80 Mo ni en moins de 3 s"],
        ["", "", "FastSAM", "Basé sur YOLOv8 (Ultralytics), licence AGPL-3.0"],
        ["", "", "Segmenteur selfie seul", "Masque 256 × 256 trop grossier pour une largeur au millimètre ; gardé pour les manches"],
        ["Forme du bras", "Ellipse + Ramanujan", "Modèles de corps BodyM, SMIL", "Licences non commerciales (interdites)"],
        ["Flou, lumière, ArUco", "Code Kotlin de l'équipe", "OpenCV", "Ajoutait 32,7 Mo ; réécrit et vérifié identique à OpenCV"],
    ], [0.17, 0.18, 0.22, 0.43]),
    Spacer(1, 6),
    box("Chaque modèle choisi est gratuit, utilisable commercialement, fonctionne sans Internet et tient dans le téléphone. "
        "Un audit automatique des licences (142 dépendances) ne trouve aucune licence GPL, AGPL ou non commerciale.",
        heading="En résumé"),
]

# ---------------------------------------------------------------- 4. Tests
s += [
    PageBreak(), p("4. Tests réalisés", h1),
    p("4.1 Tests automatiques (relancés le 12 décembre 2026)", h2),
    table([
        ["Groupe de tests", "Nombre", "Ce qui est vérifié", "Résultat"],
        ["Calcul (module <i>core</i>)", "188", "Géométrie, largeur, profondeur, ellipse, contrôles qualité, capture, correction, classification, réglages adulte", "188 réussis ; 99,4 % des lignes testées (minimum exigé 80 %)"],
        ["MobileSAM (ONNX ↔ PyTorch)", "1 test, 10 images", "Le modèle exporté donne le même masque que l'original", "Recouvrement (IoU) ≥ 0,9989"],
        ["Synchronisation", "6", "Envoi sécurisé HTTPS vers un serveur local", "6 réussis"],
        ["Recherche (Python)", "25", "Même algorithme en Python, calibration, évaluation", "25 réussis ; écart Python ↔ Kotlin &lt; 0,0001 mm sur 30 cas"],
        ["Téléphone virtuel (Android)", "23", "Écrans, consentement, résultats, arabe de droite à gauche, voix, Test sur adulte, MediaPipe et MobileSAM sur Android, précision adulte", "23 réussis"],
        ["Seuils Kotlin = Python", "48 valeurs", "Les deux versions utilisent les mêmes seuils", "Identiques"],
        ["Qualité du code (lint)", "2 variantes", "Erreurs Android", "0 problème"],
    ], [0.22, 0.12, 0.4, 0.26]),
    p("Autres vérifications ponctuelles : flou, morphologie et ArUco réécrits sans OpenCV et comparés à OpenCV "
      "(identiques ; ArUco : 12/12 cartes trouvées, coins à 0,16 px) ; étude statistique de l'ellipse sur 300 tirages.", small),

    p("4.2 Précision sur bras de synthèse (chaîne complète sur Android)", h2),
    p("Des bras de tour connu sont dessinés comme les verrait la caméra à 62 cm, puis passent par MobileSAM, la profondeur "
      "et l'ellipse. Cela teste les modèles, pas la caméra."),
    table([
        ["Tour réel", "Écart avant", "Mesuré maintenant", "Écart maintenant"],
        ["110 mm (enfant)", "−1,9 mm", "108,1 mm", "−1,9 mm"],
        ["120 mm (enfant)", "+0,6 mm", "120,6 mm", "+0,6 mm"],
        ["138 mm (enfant)", "+0,2 mm", "138,2 mm", "+0,2 mm"],
        ["220 mm (adulte)", "−4,3 mm", "218,4 mm", "<b>−1,6 mm</b>"],
        ["260 mm (adulte)", "−6,2 mm", "258,3 mm", "<b>−1,7 mm</b>"],
        ["300 mm (adulte)", "−2,6 mm", "298,6 mm", "<b>−1,4 mm</b>"],
        ["340 mm (adulte)", "−168,3 mm", "337,8 mm", "<b>−2,2 mm</b>"],
        ["380 mm (adulte)", "−5,0 mm", "377,8 mm", "<b>−2,2 mm</b>"],
    ], [0.25, 0.25, 0.25, 0.25]),
    Spacer(1, 5),
    box("« Avant » : avec les deux points « pas le bras » donnés à MobileSAM, qui faisaient couper une partie des bras larges. "
        "Ils sont maintenant retirés <b>pour les adultes seulement</b>.<br/>"
        "Comparaison sur 90 images de synthèse (5 décors, 2 teintes de peau, 9 tailles) : chez l'adulte (220 à 380 mm), l'écart maximal passe "
        "de 151 mm à 5,3 mm sans ces points. Chez l'enfant (110 à 138 mm), quand le corps touche le bras, les retirer augmenterait la "
        "surestimation (+6,4 mm au lieu de +3,4 mm) et pourrait faire manquer une malnutrition : ils sont donc gardés.<br/>"
        "Limites : à confirmer sur de vrais bras ; le calcul dure environ 8 s sur le téléphone virtuel (objectif : 3 s), à mesurer sur un vrai téléphone.",
        bg=WARN_BG, border=WARN, heading="Correction du 12 décembre"),

    p("4.3 Essais sur de vrais téléphones", h2),
    table([
        ["Date", "Téléphone", "Essai", "Résultat"],
        ["27/11", "Samsung (non noté)", "Bras d'un enfant", "La capture ne démarre pas ; cause non visible → ajout du panneau Diagnostic"],
        ["30/11", "Galaxy S23 FE", "Diagnostic sur enfant", "Enfant de face : bras gauche caché (coude visible à 13 %) → messages précis ajoutés"],
        ["30/11", "Galaxy S23 FE", "Journal de 30 s", "Suivi correct, mais aucune distance tirée de la profondeur → lecture de la profondeur corrigée, <b>pas encore réessayée</b>"],
        ["30/11", "Galaxy A23", "Bras d'un adulte", "Pas de profondeur ARCore sur ce modèle ; ARCore ne se repère pas (téléphone trop lent) → scan impossible sans carte"],
    ], [0.1, 0.18, 0.2, 0.52]),
    Spacer(1, 5),
    box("<b>Aucune mesure réelle n'a encore été comparée au ruban</b> : ni sur objets, ni sur adultes, ni sur enfants. Les objectifs "
        "(≤ 5 mm sur objets, ≤ 10 mm sur adultes, écart ≤ 5 mm entre 3 mesures) ne sont donc pas encore démontrés.",
        bg=RED_BG, border=RED, heading="Ce qui n'est pas encore prouvé"),
]

# ---------------------------------------------------------------- 5. Next steps
s += [
    p("5. Prochaines étapes", h1),
    table([
        ["#", "Étape", "Pour quoi"],
        ["1", "Essai sur le Galaxy S23 FE avec le Test sur adulte, 3 scans par personne, comparaison au ruban", "Vérifier la profondeur corrigée et la précision réelle"],
        ["2", "Confirmer sur de vrais bras le retrait des points « pas le bras » (adultes) et mesurer le temps de calcul", "Valider la correction vue en 4.2 et l'objectif de 3 s"],
        ["3", "Mesures sur 10 objets de tour connu (protocole T1.3)", "Décision go / no-go : erreur moyenne ≤ 10 mm"],
        ["4", "Mesures sur adultes volontaires puis calibration α, β (notebook 04)", "Entraîner le seul modèle propre à l'équipe"],
        ["5", "Avis éthique, puis données d'enfants et ajustement de MobileSAM (notebook 06)", "Phase 2 : validation sur la population visée"],
    ], [0.05, 0.6, 0.35]),
    Spacer(1, 8),
    p("Sources internes : <font name='Arial-Italic'>docs/SPEC.md</font>, <font name='Arial-Italic'>docs/DECISIONS.md</font>, "
      "<font name='Arial-Italic'>docs/PROGRESS.md</font>, <font name='Arial-Italic'>docs/THIRD_PARTY_LICENSES.md</font>. "
      "Référence MobileSAM : C. Zhang et al., <i>Faster Segment Anything: Towards Lightweight SAM for Mobile Applications</i>, 2023.", small),
]

doc = SimpleDocTemplate(str(OUT), pagesize=A4, leftMargin=18 * mm, rightMargin=18 * mm, topMargin=16 * mm, bottomMargin=17 * mm,
                        title="MUAC-Scan — Modèles, entraînement, tests et choix", author="Équipe MUAC-Scan, SupNum")
doc.build(s, onFirstPage=footer, onLaterPages=footer)
print(OUT)
