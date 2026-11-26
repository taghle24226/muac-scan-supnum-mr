"""Génère docs/Guide_equipe_MUAC-Scan.pdf (guide de test pour l'équipe).

    research/.venv/bin/python docs/guide_equipe/build_guide.py

Modifier ce script, pas le PDF.
"""
from pathlib import Path

from reportlab.lib import colors
from reportlab.lib.enums import TA_CENTER
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import (KeepTogether, PageBreak, Paragraph, SimpleDocTemplate, Spacer, Table,
                                TableStyle)

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "docs" / "Guide_equipe_MUAC-Scan.pdf"
REPO = "https://github.com/taghle24226/muac-scan-supnum-mr"

# Brand colours (android/app/.../ui/theme/Theme.kt)
GREEN = colors.HexColor("#0B5D3B")
GREEN_SOFT = colors.HexColor("#DCEFE3")
SAND = colors.HexColor("#F7F3EA")
INK = colors.HexColor("#14181B")
INK_SOFT = colors.HexColor("#3D454C")
LINE = colors.HexColor("#D9D2C3")
RED = colors.HexColor("#C62828")
YELLOW = colors.HexColor("#F9B820")
TAPE_GREEN = colors.HexColor("#2E7D32")
WARN_BG = colors.HexColor("#FDF1DC")

FONTS = Path("/System/Library/Fonts/Supplemental")
pdfmetrics.registerFont(TTFont("Arial", str(FONTS / "Arial.ttf")))
pdfmetrics.registerFont(TTFont("Arial-Bold", str(FONTS / "Arial Bold.ttf")))
pdfmetrics.registerFont(TTFont("Arial-Italic", str(FONTS / "Arial Italic.ttf")))
pdfmetrics.registerFont(TTFont("Arial-BoldItalic", str(FONTS / "Arial Bold Italic.ttf")))
pdfmetrics.registerFont(TTFont("Mono", str(FONTS / "Courier New.ttf")))
pdfmetrics.registerFont(TTFont("Uni", "/Library/Fonts/Arial Unicode.ttf"))
BOX = '<font name="Uni" size="13">\u2610</font>'
from reportlab.pdfbase.pdfmetrics import registerFontFamily  # noqa: E402

registerFontFamily("Arial", normal="Arial", bold="Arial-Bold", italic="Arial-Italic", boldItalic="Arial-BoldItalic")

body = ParagraphStyle("body", fontName="Arial", fontSize=10.5, leading=15, textColor=INK, spaceAfter=5)
small = ParagraphStyle("small", parent=body, fontSize=9, leading=12.5, textColor=INK_SOFT)
h1 = ParagraphStyle("h1", fontName="Arial-Bold", fontSize=17, leading=21, textColor=GREEN, spaceBefore=10, spaceAfter=8, keepWithNext=1)
h2 = ParagraphStyle("h2", fontName="Arial-Bold", fontSize=12.5, leading=16, textColor=INK, spaceBefore=9, spaceAfter=4, keepWithNext=1)
cell = ParagraphStyle("cell", parent=body, fontSize=9.5, leading=13, spaceAfter=0)
cell_b = ParagraphStyle("cellb", parent=cell, fontName="Arial-Bold")
code_style = ParagraphStyle("code", fontName="Mono", fontSize=9.5, leading=13, textColor=INK)
step_num = ParagraphStyle("num", fontName="Arial-Bold", fontSize=12, leading=14, textColor=colors.white, alignment=TA_CENTER)

W = A4[0] - 36 * mm


def p(text, style=body):
    return Paragraph(text, style)


def code(*lines):
    t = Table([[Paragraph("<br/>".join(l.replace(" ", "&nbsp;") for l in lines), code_style)]], colWidths=[W])
    t.setStyle(TableStyle([
        ("BACKGROUND", (0, 0), (-1, -1), colors.HexColor("#F1EEE6")),
        ("BOX", (0, 0), (-1, -1), 0.6, LINE),
        ("LEFTPADDING", (0, 0), (-1, -1), 9), ("TOPPADDING", (0, 0), (-1, -1), 7), ("BOTTOMPADDING", (0, 0), (-1, -1), 7),
    ]))
    return t


def box(text, bg=GREEN_SOFT, border=GREEN, title=None):
    content = ([p(f"<b>{title}</b>", cell)] if title else []) + [p(text, cell)]
    t = Table([[content]], colWidths=[W])
    t.setStyle(TableStyle([
        ("BACKGROUND", (0, 0), (-1, -1), bg),
        ("LINEBEFORE", (0, 0), (0, -1), 3, border),
        ("LEFTPADDING", (0, 0), (-1, -1), 10), ("RIGHTPADDING", (0, 0), (-1, -1), 8),
        ("TOPPADDING", (0, 0), (-1, -1), 7), ("BOTTOMPADDING", (0, 0), (-1, -1), 7),
    ]))
    return t


def steps(items):
    """Numbered steps: green circle-like badge + text."""
    rows = [[p(str(i), step_num), p(t, cell)] for i, t in enumerate(items, 1)]
    t = Table(rows, colWidths=[8 * mm, W - 8 * mm])
    style = [("VALIGN", (0, 0), (-1, -1), "TOP"), ("LEFTPADDING", (1, 0), (1, -1), 8),
             ("TOPPADDING", (0, 0), (-1, -1), 4), ("BOTTOMPADDING", (0, 0), (-1, -1), 4)]
    for r in range(len(rows)):
        style += [("BACKGROUND", (0, r), (0, r), GREEN)]
    t.setStyle(TableStyle(style))
    return t


def table(header, rows, widths, check=False):
    data = [[p(h, cell_b) for h in header]] + [[p(c, cell) for c in r] for r in rows]
    t = Table(data, colWidths=widths, repeatRows=1)
    style = [
        ("BACKGROUND", (0, 0), (-1, 0), GREEN_SOFT),
        ("GRID", (0, 0), (-1, -1), 0.5, LINE),
        ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("LEFTPADDING", (0, 0), (-1, -1), 6), ("RIGHTPADDING", (0, 0), (-1, -1), 6),
        ("TOPPADDING", (0, 0), (-1, -1), 4), ("BOTTOMPADDING", (0, 0), (-1, -1), 4),
    ]
    for r in range(2, len(data), 2):
        style.append(("BACKGROUND", (0, r), (-1, r), colors.HexColor("#FBF9F4")))
    t.setStyle(TableStyle(style))
    return t


def decorate(canvas, doc):
    canvas.saveState()
    w, h = A4
    # MUAC tape band at the top of each page
    seg = [(RED, 0.30), (YELLOW, 0.22), (TAPE_GREEN, 0.48)]
    x = 0
    for c, frac in seg:
        canvas.setFillColor(c)
        canvas.rect(x, h - 5 * mm, w * frac, 5 * mm, stroke=0, fill=1)
        x += w * frac
    canvas.setStrokeColor(colors.white)
    canvas.setLineWidth(0.6)
    for i in range(0, int(w), 12):
        canvas.line(i, h - 5 * mm, i, h - (3.2 if i % 60 else 1.8) * mm)
    canvas.setFont("Arial", 8.5)
    canvas.setFillColor(INK_SOFT)
    canvas.drawString(18 * mm, 10 * mm, "MUAC-Scan — Guide de test pour l'équipe — SupNum")
    canvas.drawRightString(w - 18 * mm, 10 * mm, f"Page {doc.page}")
    canvas.restoreState()


def cover(canvas, doc):
    canvas.saveState()
    w, h = A4
    canvas.setFillColor(GREEN)
    canvas.rect(0, h - 105 * mm, w, 105 * mm, stroke=0, fill=1)
    x = 0
    for c, frac in [(RED, 0.30), (YELLOW, 0.22), (TAPE_GREEN, 0.48)]:
        canvas.setFillColor(c)
        canvas.rect(x, h - 112 * mm, w * frac, 7 * mm, stroke=0, fill=1)
        x += w * frac
    canvas.setStrokeColor(colors.white)
    for i in range(0, int(w), 12):
        canvas.line(i, h - 112 * mm, i, h - (109.5 if i % 60 else 107.5) * mm)
    canvas.setFillColor(colors.white)
    canvas.setFont("Arial-Bold", 34)
    canvas.drawString(20 * mm, h - 50 * mm, "MUAC-Scan")
    canvas.setFont("Arial", 15)
    canvas.drawString(20 * mm, h - 62 * mm, "Guide de test pour l'équipe")
    canvas.setFont("Arial", 11.5)
    canvas.drawString(20 * mm, h - 75 * mm, "Récupérer le projet, l'ouvrir, l'installer sur un téléphone Samsung")
    canvas.drawString(20 * mm, h - 82 * mm, "et vérifier que toutes les fonctionnalités marchent.")
    canvas.setFont("Arial", 9)
    canvas.drawString(20 * mm, h - 96 * mm, "Institut Supérieur du Numérique (SupNum) — Nouakchott — version 0.1.0 — novembre 2026")
    canvas.restoreState()
    decorate_footer_only(canvas, doc)


def decorate_footer_only(canvas, doc):
    canvas.saveState()
    canvas.setFont("Arial", 8.5)
    canvas.setFillColor(INK_SOFT)
    canvas.drawString(18 * mm, 10 * mm, "MUAC-Scan — Guide de test pour l'équipe — SupNum")
    canvas.restoreState()


def build():
    s = []
    s.append(Spacer(1, 108 * mm))
    s.append(p("<b>Ce guide en un coup d'œil</b>", h2))
    s.append(table(["Étape", "Ce que vous faites", "Temps"], [
        ["1", "Installer Android Studio sur l'ordinateur", "20 min"],
        ["2", "Télécharger le projet depuis GitHub", "2 min"],
        ["3", "Ouvrir le projet (Android Studio, ou un éditeur de texte pour lire le code)", "5–10 min"],
        ["4", "Préparer le Samsung (mode développeur, débogage USB)", "3 min"],
        ["5", "Installer et lancer l'application (bouton Run)", "2 min"],
        ["6", "Tester : écrans, voix, mesure simulée, vraie mesure", "30–60 min"],
        ["7", "Envoyer le compte rendu au chef de projet", "5 min"],
    ], [16 * mm, W - 40 * mm, 24 * mm]))
    s.append(Spacer(1, 8))
    s.append(box(
        f"Dépôt du projet : <b>{REPO}</b><br/>"
        "Le dépôt est public : aucun compte GitHub n'est nécessaire pour le télécharger.",
        title="Lien à retenir"))
    s.append(Spacer(1, 6))
    s.append(box(
        "MUAC-Scan est un <b>outil de dépistage en cours de validation</b>. Pendant les tests, ne prenez "
        "<b>aucune décision médicale</b> à partir de l'application : mesurez toujours aussi au ruban MUAC officiel. "
        "Tester sur un enfant demande l'<b>accord du parent</b> (case obligatoire dans l'application).",
        bg=WARN_BG, border=colors.HexColor("#E8A33D"), title="Important"))
    s.append(PageBreak())

    # 1
    s.append(p("1. Installer Android Studio", h1))
    s.append(p("Android Studio est le logiciel gratuit de Google qui compile l'application et l'installe sur le téléphone. "
               "Il fonctionne sur Windows, macOS et Linux."))
    s.append(steps([
        "Télécharger Android Studio sur <b>developer.android.com/studio</b> et l'installer avec les options par défaut. "
        "Prendre la <b>dernière version stable</b> (le projet utilise des outils récents ; une ancienne version refusera de l'ouvrir).",
        "Au premier lancement, laisser l'assistant installer le <b>SDK Android</b> (prévoir une bonne connexion : environ 3 Go).",
        "Ordinateur conseillé : 16 Go de mémoire, 15 Go d'espace libre.",
        "<b>Windows uniquement</b> : installer aussi le pilote USB Samsung (« Samsung Android USB Driver », sur le site développeurs de Samsung), "
        "sinon le téléphone ne sera pas reconnu.",
    ]))

    # 2
    s.append(p("2. Télécharger le projet", h1))
    s.append(p("<b>Méthode A — avec Git</b> (recommandée : on récupère facilement les mises à jour). Dans un terminal :"))
    s.append(code(f"git clone {REPO}.git", "cd muac-scan-supnum-mr"))
    s.append(p("Pour récupérer plus tard la dernière version :", small))
    s.append(code("git pull"))
    s.append(Spacer(1, 4))
    s.append(p("<b>Méthode B — sans Git</b> : ouvrir le lien du dépôt dans un navigateur, bouton vert <b>Code</b> &gt; "
               "<b>Download ZIP</b>, puis décompresser le fichier. Éviter les dossiers dont le chemin contient des accents ou des espaces "
               "(ex. préférer <i>C:\\dev\\muac-scan</i> à <i>C:\\Users\\Élève\\Mes Documents</i>)."))
    s.append(p("<b>Contenu du dossier téléchargé</b>", h2))
    s.append(table(["Dossier", "Contenu"], [
        ["<b>android/</b>", "L'application Android. <b>C'est ce dossier qu'on ouvre dans Android Studio.</b>"],
        ["android/core/", "Le calcul de la mesure (Kotlin pur, testé)."],
        ["android/app/", "Les écrans, la caméra, la voix, la base de données chiffrée."],
        ["research/", "Partie recherche en Python : calibration, évaluation, notebooks."],
        ["docs/", "Documentation : avancement, décisions, procédures de test, messages audio, ce guide."],
        ["README.md", "Présentation générale du projet."],
    ], [38 * mm, W - 38 * mm]))
    s.append(PageBreak())

    # 3
    s.append(p("3. Ouvrir le projet", h1))
    s.append(p("3.1 Dans Android Studio (pour compiler et installer)", h2))
    s.append(steps([
        "Android Studio &gt; <b>File &gt; Open</b> (ou « Open » sur l'écran d'accueil).",
        "Choisir le dossier <b>muac-scan-supnum-mr/android</b> — <b>pas</b> le dossier racine — puis <b>Open</b>. "
        "Si une question « Trust project ? » apparaît, répondre <b>Trust Project</b>.",
        "Attendre la fin de la <b>synchronisation Gradle</b> (barre de progression en bas, 5 à 10 minutes la première fois : "
        "Android Studio télécharge les bibliothèques et deux modèles MediaPipe). Une connexion Internet est nécessaire à cette étape seulement.",
        "Si Android Studio propose d'installer un composant manquant (ex. <b>Android SDK Platform 37</b>), cliquer sur le lien proposé et accepter.",
        "Vérifier la version de Java utilisée : <b>Settings</b> (macOS : Android Studio &gt; Settings) &gt; Build, Execution, Deployment &gt; "
        "Build Tools &gt; Gradle &gt; <b>Gradle JDK</b> = <b>jbr-21</b> (« Embedded JDK »). Puis <b>File &gt; Sync Project with Gradle Files</b>.",
        "Choisir la variante de test : <b>Build &gt; Select Build Variant…</b> &gt; pour le module <b>app</b>, choisir <b>offlineDebug</b>.",
    ]))
    s.append(Spacer(1, 4))
    s.append(box("Si le menu <b>Build Variants</b> ou le bouton <b>Run</b> n'apparaissent pas, c'est que la synchronisation Gradle n'a pas "
                 "abouti : regarder l'onglet <b>Build</b> en bas pour le message d'erreur, puis relancer "
                 "<b>File &gt; Sync Project with Gradle Files</b>.", title="Astuce"))
    s.append(p("3.2 Dans un éditeur de texte (pour lire ou modifier le code)", h2))
    s.append(p("Pour simplement lire le code, la documentation ou modifier un texte, un éditeur comme <b>Visual Studio Code</b> "
               "(gratuit, code.visualstudio.com) suffit. <b>Il ne remplace pas Android Studio pour installer l'application.</b>"))
    s.append(steps([
        "VS Code &gt; <b>File &gt; Open Folder…</b> &gt; choisir le dossier <b>muac-scan-supnum-mr</b> (cette fois le dossier racine, pour tout voir).",
        "Extensions utiles (onglet Extensions, à gauche) : <b>Kotlin</b> (coloration du code Android), <b>Python</b> et <b>Jupyter</b> (partie recherche), "
        "<b>Markdown Preview</b> intégré (Ctrl/Cmd + Maj + V sur un fichier .md).",
        "Après une modification, recompiler et installer depuis Android Studio (bouton Run) ou en ligne de commande (ci-dessous).",
    ]))
    s.append(p("<b>Fichiers les plus utiles</b>", h2))
    s.append(table(["Fichier", "À quoi il sert"], [
        ["android/core/src/main/kotlin/.../config/MeasurementConfig.kt", "<b>Tous les seuils</b> (OMS, distance, qualité). Ne jamais mettre un seuil ailleurs."],
        ["android/app/src/main/res/values/strings.xml", "Tous les textes en <b>français</b>."],
        ["android/app/src/main/res/values-ar/strings.xml", "Tous les textes en <b>arabe</b>."],
        ["android/app/src/main/res/raw/", "Les messages audio enregistrés (fichiers .ogg, voir docs/AUDIO_MESSAGES.md)."],
        ["docs/TEST_PROCEDURES.md", "Les procédures de test détaillées (TP-T1 à TP-T7)."],
        ["docs/PROGRESS.md", "Ce qui est fait, ce qui reste, les limites connues."],
    ], [78 * mm, W - 78 * mm]))
    s.append(p("<b>Compiler sans ouvrir Android Studio</b> (terminal, téléphone branché) :", ParagraphStyle("kw", parent=body, keepWithNext=1)))
    s.append(code("cd muac-scan-supnum-mr/android",
                  "./gradlew installOfflineDebug          # macOS / Linux",
                  "gradlew.bat installOfflineDebug        # Windows"))
    s.append(Spacer(1, 6))

    # 4
    s.append(p("4. Préparer le téléphone Samsung", h1))
    s.append(p("<b>Téléphones compatibles.</b> Android 7 ou plus récent, et présent dans la liste ARCore de Google "
               "(<b>developers.google.com/ar/devices</b>). Pour la mesure <b>sans carte</b>, le modèle doit avoir la mention "
               "« Supports Depth API » ; sinon l'application passe d'elle-même en <b>mode carte</b> (imprimer "
               "<i>docs/carte_aruco_50mm.pdf</i> à 100 %). La plupart des Galaxy S récents et de nombreux Galaxy A5x/A7x conviennent."))
    s.append(steps([
        "Activer le mode développeur : <b>Paramètres &gt; À propos du téléphone &gt; Informations sur le logiciel</b> &gt; "
        "toucher <b>7 fois</b> « <b>Numéro de version</b> » (saisir le code du téléphone si demandé). Le message « Mode développeur activé » apparaît.",
        "<b>Paramètres &gt; Options de développement</b> (tout en bas de la liste) &gt; activer <b>Débogage USB</b>.",
        "<b>One UI 6 ou plus récent</b> : <b>Paramètres &gt; Sécurité et confidentialité &gt; Blocage automatique</b> (Auto Blocker) &gt; "
        "<b>désactiver</b> pendant les tests. Sinon l'installation par câble est bloquée.",
        "Brancher le téléphone à l'ordinateur avec un câble USB <b>qui transmet les données</b> (certains câbles ne font que charger).",
        "Sur le téléphone : « <b>Autoriser le débogage USB ?</b> » &gt; cocher « Toujours autoriser depuis cet ordinateur » &gt; <b>Autoriser</b>. "
        "Si rien n'apparaît : déverrouiller l'écran, débrancher et rebrancher.",
        "Monter le <b>volume média</b> (les conseils sont lus à voix haute).",
    ]))
    s.append(Spacer(1, 4))
    s.append(box("<b>Sans câble</b> (Android 11+) : Options de développement &gt; <b>Débogage sans fil</b> ; dans Android Studio, "
                 "liste des appareils &gt; <b>Pair Devices Using Wi-Fi</b> &gt; scanner le QR code. L'ordinateur et le téléphone "
                 "doivent être sur le même Wi-Fi.", title="Variante"))

    # 5
    s.append(p("5. Installer et lancer l'application", h1))
    s.append(steps([
        "En haut d'Android Studio, dans la liste des appareils, choisir le <b>Samsung</b> (ex. « Samsung SM-A546B »), pas un émulateur.",
        "Vérifier que la variante est <b>offlineDebug</b> (étape 3.1).",
        "Cliquer sur <b>Run <font name='Uni'>\u25B6</font></b> (triangle vert). La première compilation prend quelques minutes ; l'application s'ouvre ensuite toute seule sur le téléphone.",
        "Au premier lancement, accepter l'installation de « <b>Google Play Services for AR</b> » (Internet nécessaire une seule fois) "
        "et autoriser la <b>caméra</b>.",
    ]))
    s.append(Spacer(1, 4))
    s.append(box("<b>Installer sur d'autres téléphones sans Android Studio</b> : après une compilation, le fichier "
                 "<i>android/app/build/outputs/apk/offline/debug/app-offline-debug.apk</i> peut être envoyé (câble, Bluetooth, WhatsApp). "
                 "Sur le téléphone : ouvrir le fichier, autoriser « installer des applications inconnues » pour l'application utilisée, installer. "
                 "Si le Blocage automatique Samsung est actif, il faut le désactiver.", title="Partager l'application"))
    s.append(PageBreak())

    # 6
    s.append(p("6. Ce qu'il faut tester", h1))
    s.append(p("Cocher chaque ligne et noter tout ce qui est faux, lent, difficile à lire ou à comprendre. "
               "Les procédures complètes sont dans <i>docs/TEST_PROCEDURES.md</i>."))
    s.append(p("6.1 Premier lancement et écrans", h2))
    s.append(table(["", "Test", "Résultat attendu"], [
        [BOX, "Premier lancement", "Choix de la langue (Français / Arabe) et de la voix, 3 images de présentation, vérification de compatibilité du téléphone."],
        [BOX, "Accueil", "3 grandes tuiles : Nouvelle mesure, Historique, Paramètres ; badge « Hors ligne OK »."],
        [BOX, "Arabe", "Paramètres &gt; Arabe : tout le texte en arabe, aligné à droite. Noter tout texte resté en français."],
        [BOX, "Fiche enfant", "Impossible de continuer sans cocher l'accord du parent ; âge 6–59 mois."],
        [BOX, "Mode avion", "Activer le mode avion : toute l'application marche (mesure, historique, export)."],
    ], [8 * mm, 34 * mm, W - 42 * mm]))
    s.append(p("6.2 Voix (à faire en premier, en mode avion)", h2))
    s.append(table(["", "Test", "Résultat attendu"], [
        [BOX, "Tester la voix", "Paramètres &gt; Langue des messages audio &gt; choisir chaque langue puis <b>Tester la voix</b> : on entend « Parfait ! Tournez doucement autour du bras »."],
        [BOX, "Français, Arabe", "Texte « Voix prête sur ce téléphone, même sans Internet » et voix dans la bonne langue."],
        [BOX, "Hassaniya", "Lu en arabe en attendant les enregistrements (texte explicatif affiché)."],
        [BOX, "Pulaar, Soninké, Wolof", "Lus en français en attendant les enregistrements (texte explicatif affiché)."],
        [BOX, "Voix absente", "Si « Aucune voix … n'est installée » : bouton <b>Installer la voix</b> (Internet une fois), puis retester. "
                             "Sur Samsung, choisir si besoin « Synthèse vocale Google » : Paramètres Android &gt; Gestion globale &gt; Synthèse vocale."],
        [BOX, "Consignes", "Les 4 consignes sont lues une fois chacune, en entier ; « Écouter » les relit."],
        [BOX, "Langues croisées", "Interface en français + voix en arabe : la voix lit le texte arabe (et l'inverse)."],
    ], [8 * mm, 34 * mm, W - 42 * mm]))
    s.append(p("6.3 Mesure simulée (sans enfant, version de test uniquement)", h2))
    s.append(p("<b>Paramètres &gt; Outils de test (équipe) &gt; Mesure simulée</b> : un bras virtuel passe par tout le calcul."))
    s.append(table(["", "Cas", "Résultat attendu"], [
        [BOX, "Bras fin (≈ 110 mm)", "Environ 108–112 mm, écran <b>rouge</b> (MAS), lu à voix haute."],
        [BOX, "Bras moyen (≈ 120 mm)", "Environ 118–122 mm, écran <b>jaune</b> (MAM)."],
        [BOX, "Bras normal (≈ 138 mm)", "Environ 136–140 mm, écran <b>vert</b>. Noter le temps de calcul."],
        [BOX, "Historique et export", "Les mesures apparaissent (code « SIMULATION ») ; « Exporter CSV » ouvre le partage."],
    ], [8 * mm, 40 * mm, W - 48 * mm]))
    s.append(p("6.4 Vraie mesure (sur un adulte volontaire d'abord)", h2))
    s.append(table(["", "Test", "Résultat attendu"], [
        [BOX, "Guidage", "Messages écrits + pictogrammes + voix : « Rapprochez-vous », « Reculez », « Plus de lumière »… jusqu'au cadre vert (50–70 cm)."],
        [BOX, "Capture", "Quand tout est vert, la capture démarre seule ; tourner lentement autour du bras pendant 2–3 s."],
        [BOX, "Résultat", "MUAC en mm, couleur OMS, conseil, lecture audio. Mesure douteuse = message d'échec, jamais de chiffre."],
        [BOX, "Comparaison", "Mesurer au ruban et saisir la valeur dans « Validation au ruban ». Noter l'écart app / ruban."],
        [BOX, "Temps", "Noter le temps entre la fin de la capture et le résultat (objectif : moins de 3 s)."],
        [BOX, "Conditions", "Refaire à l'ombre, au soleil, bras clair et bras foncé, manche relevée."],
    ], [8 * mm, 28 * mm, W - 36 * mm]))
    s.append(PageBreak())

    # 7
    s.append(p("7. Compte rendu à envoyer", h1))
    s.append(p("Remplir une fiche par téléphone et l'envoyer au chef de projet avec des <b>captures d'écran</b> "
               "(Samsung : bouton Volume bas + bouton latéral) de tout problème."))
    s.append(table(["Information", "À remplir"], [
        ["Testeur / date", ""],
        ["Modèle du téléphone (Paramètres &gt; À propos)", ""],
        ["Version d'Android / One UI", ""],
        ["Mode affiché à l'accueil (sans carte / carte)", ""],
        ["Voix : langues entendues correctement", ""],
        ["Mesure simulée : 110 / 120 / 138 mm → valeurs obtenues", ""],
        ["Temps de calcul (s)", ""],
        ["Vraies mesures : app / ruban (mm), 3 essais", ""],
        ["Problèmes rencontrés (écran, message exact, étapes)", "<br/><br/><br/>"],
        ["Textes difficiles à comprendre ou mal traduits", "<br/><br/>"],
    ], [80 * mm, W - 80 * mm]))

    # 8
    s.append(p("8. Problèmes fréquents", h1))
    s.append(table(["Problème", "Solution"], [
        ["Le Samsung n'apparaît pas dans Android Studio",
         "Câble de données ; autoriser le débogage USB sur le téléphone ; désactiver le Blocage automatique ; Windows : pilote USB Samsung. "
         "Vérifier dans un terminal : <i>adb devices</i> (le téléphone doit être « device », pas « unauthorized »)."],
        ["« INSTALL_FAILED » ou installation bloquée", "Désactiver le Blocage automatique (One UI 6+) ; désinstaller une ancienne version de MUAC-Scan."],
        ["Erreur pendant la synchronisation Gradle", "Connexion Internet ; Gradle JDK = jbr-21 ; installer le SDK proposé ; "
                                                   "File &gt; Invalidate Caches… &gt; Invalidate and Restart."],
        ["« Ce téléphone n'est pas compatible ARCore »", "Le modèle n'est pas dans la liste ARCore : la mesure est impossible sur ce téléphone (limite connue)."],
        ["Le Play Store s'ouvre à la mesure", "Installer « Google Play Services for AR », puis revenir dans l'application."],
        ["Pas de son", "Volume média ; Paramètres &gt; Tester la voix ; installer la voix proposée ; mode « Ne pas déranger » désactivé."],
        ["La capture ne démarre jamais", "Suivre les messages : 50–70 cm, face au bras, à l'ombre, bras découvert, bras gauche visible en entier."],
    ], [58 * mm, W - 58 * mm]))
    s.append(Spacer(1, 10))
    s.append(p("Pour toute question : ouvrir une <b>Issue</b> sur le dépôt GitHub (onglet Issues &gt; New issue) avec le compte rendu "
               "et les captures d'écran, ou contacter le chef de projet.", small))

    doc = SimpleDocTemplate(str(OUT), pagesize=A4, leftMargin=18 * mm, rightMargin=18 * mm, topMargin=16 * mm,
                            bottomMargin=18 * mm, title="MUAC-Scan — Guide de test pour l'équipe",
                            author="SupNum — équipe MUAC-Scan", subject="Installer et tester MUAC-Scan sur un téléphone Samsung")
    doc.build(s, onFirstPage=cover, onLaterPages=decorate)
    print(f"written {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    build()
