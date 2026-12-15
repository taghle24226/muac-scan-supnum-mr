#!/usr/bin/env python3
"""T6.3 — audio message list and placeholder files.

Writes docs/AUDIO_MESSAGES.md (id, French text, file names) from the French strings.xml, and
creates an EMPTY placeholder android/app/src/main/res/raw/<lang>_<id>.ogg for every message and
recorded language — never overwriting an existing (recorded) file.

    python research/scripts/make_audio_placeholders.py

An empty or missing file is skipped by the app (French and Arabic fall back to the phone's
text-to-speech; the other languages stay silent).
"""
import re
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
STRINGS = ROOT / "android/app/src/main/res/values/strings.xml"
RAW = ROOT / "android/app/src/main/res/raw"
DOC = ROOT / "docs/AUDIO_MESSAGES.md"

# Languages with recordings (§2.7). Codes: ISO 639 (fr, mey = hassaniya, fuc = pulaar, snk = soninké, wo = wolof).
LANGUAGES = [("fr", "Français"), ("mey", "Hassaniya"), ("fuc", "Pulaar"), ("snk", "Soninké"), ("wo", "Wolof")]

# (audio id, string resources read aloud) — ids match GuidanceAudio / the app code.
GUIDANCE = ["not_tracking", "more_light", "go_to_shade", "show_left_arm", "wrong_arm", "show_elbow", "show_shoulder", "uncover_arm", "no_depth", "show_card",
            "move_closer", "move_back", "face_arm", "hold_still", "perfect"]
MESSAGES = (
    [(g, [f"guidance_{g}"], "Guidage (E4, §2.2)") for g in GUIDANCE]
    + [(i, [i], "Consignes (E3)") for i in ["instr_uncover", "instr_along_body", "instr_calm", "instr_shade"]]
    + [
        ("result_sam", ["result_sam", "advice_sam"], "Résultat (E7)"),
        ("result_mam", ["result_mam", "advice_mam"], "Résultat (E7)"),
        ("result_normal", ["result_normal", "advice_normal"], "Résultat (E7)"),
        ("result_oedema", ["result_oedema", "advice_sam"], "Résultat (E7)"),
        ("result_incomplete", ["result_incomplete", "advice_incomplete"], "Résultat (E7)"),
        ("result_out_of_range", ["result_out_of_range", "advice_out_of_range"], "Résultat (E7)"),
    ]
)


def french_strings():
    out = {}
    for s in ET.parse(STRINGS).getroot().findall("string"):
        out[s.get("name")] = re.sub(r"\\(.)", r"\1", "".join(s.itertext())).strip()
    return out


def main():
    fr = french_strings()
    RAW.mkdir(parents=True, exist_ok=True)
    created = 0
    for mid, _, _ in MESSAGES:
        for code, _ in LANGUAGES:
            f = RAW / f"{code}_{mid}.ogg"
            if not f.exists():
                f.write_bytes(b"")
                created += 1
    lines = [
        "# Messages audio (T6.3)",
        "",
        "Généré par `research/scripts/make_audio_placeholders.py` à partir de `res/values/strings.xml` — ne pas modifier à la main.",
        "",
        "## Enregistrement (tâche humaine, §10)",
        "",
        "- Un fichier par message et par langue : `android/app/src/main/res/raw/<langue>_<identifiant>.ogg`.",
        "- Langues : " + ", ".join(f"`{c}` = {n}" for c, n in LANGUAGES) + ".",
        "- Format : **OGG (Vorbis ou Opus), mono, 16 à 48 kHz**, ≤ 4 s, voix calme et claire, sans musique ; couper les silences au début et à la fin.",
        "- Les fichiers présents sont **vides** : remplacer chacun par l'enregistrement correspondant (même nom). Un fichier vide est ignoré : l'application lit alors le texte avec la voix du téléphone (synthèse vocale hors ligne) — en **arabe** pour le hassaniya, en **français** pour le pulaar, le soninké et le wolof, en attendant les enregistrements. L'arabe n'a pas de fichiers : il utilise toujours la voix du téléphone.",
        "- **Paramètres → Langue des messages audio → Tester la voix** : vérifie la voix sur le téléphone ; si la voix française ou arabe n'est pas installée, le bouton « Installer la voix » ouvre l'installation (Internet nécessaire une seule fois).",
        "- Traduire le **sens** du texte français, avec des mots simples ; « gauche » = gauche de l'enfant.",
        f"- Total : {len(MESSAGES)} messages × {len(LANGUAGES)} langues = {len(MESSAGES) * len(LANGUAGES)} fichiers.",
        "",
        "| Identifiant | Écran | Texte français | Fichiers |",
        "| --- | --- | --- | --- |",
    ]
    for mid, keys, screen in MESSAGES:
        text = " ".join(fr[k].rstrip(".") + "." for k in keys)
        files = " ".join(f"`{c}_{mid}`" for c, _ in LANGUAGES)
        lines.append(f"| `{mid}` | {screen} | {text} | {files} |")
    DOC.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"{len(MESSAGES)} messages, {created} placeholder files created, {DOC.relative_to(ROOT)} written")


if __name__ == "__main__":
    main()
