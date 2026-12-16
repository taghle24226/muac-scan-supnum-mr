"""Inventory of the local audio messages (Android .ogg, iOS .m4a) and what each one still needs.

    python3 research/scripts/audio_inventory.py --out docs/pre_anthrovision/AUDIO_INVENTORY.csv \
        --guide docs/pre_anthrovision/AUDIO_RECORDING_GUIDE.md

One row per message and language: expected file names, whether a non-empty recording exists on Android and on iOS,
the French source text, whether the text is MEDICAL (result and referral advice), and who must validate it.
No translation is written here: hassaniya, pulaar, soninké and wolof texts must come from native speakers, and the
medical messages must also be checked by a health professional (back-translation).
"""
from __future__ import annotations

import argparse
import csv
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "research/scripts"))
from make_audio_placeholders import LANGUAGES, MESSAGES  # noqa: E402

STRINGS = ROOT / "android/app/src/main/res/values/strings.xml"
RAW = ROOT / "android/app/src/main/res/raw"
IOS_AUDIO = ROOT / "ios/MuacApp/Resources/audio"
TTS_FALLBACK = {"fr": "voix française du téléphone", "mey": "voix arabe du téléphone (pas du hassaniya)",
                "fuc": "voix française du téléphone", "snk": "voix française du téléphone", "wo": "voix française du téléphone"}


def french_texts() -> dict[str, str]:
    out = {}
    for el in ET.parse(STRINGS).getroot():
        if el.tag == "string":
            out[el.get("name")] = re.sub(r"\s+", " ", "".join(el.itertext())).replace("\\'", "'").strip()
    return out


CONTEXT = {
    "Guidage (E4, §2.2)": "dit PENDANT la capture, quand l'agent filme le bras : phrase courte, ton calme, 4 s au plus",
    "Consignes (E3)": "dit AVANT la capture, à la mère ou à l'agent, pour préparer l'enfant",
    "Résultat (E7)": "dit APRÈS la mesure : résultat de dépistage et conduite à tenir (message MÉDICAL)",
}


def write_guide(rows, path: Path) -> None:
    langs = []
    for r in rows:
        if (r["code"], r["langue"]) not in langs:
            langs.append((r["code"], r["langue"]))
    L = ["# Guide pour les personnes qui enregistrent les messages audio", "",
         "Généré par `research/scripts/audio_inventory.py` à partir de `AUDIO_INVENTORY.csv` (ne pas modifier à la main).", "",
         "## À lire avant de commencer", "",
         "- **Aucune traduction n'est fournie** pour le hassaniya, le pulaar, le soninké et le wolof : elles doivent être faites "
         "par un locuteur natif, puis relues par un second locuteur. L'équipe technique n'en a écrit aucune.",
         "- Les **30 lignes marquées MÉDICAL** (6 messages de résultat × 5 langues) disent le résultat du dépistage et quoi faire. "
         "Elles doivent être validées par un **professionnel de santé** : traduction, puis **rétro-traduction** en français par une "
         "autre personne, comparée au texte source. Ne pas enregistrer avant cette validation.",
         "- Traduire le **sens**, avec des mots simples. « Gauche » = gauche **de l'enfant**.",
         "- Ne rien ajouter (pas de chiffre, pas de diagnostic, pas de nom de maladie qui n'est pas dans le texte source).", "",
         "## Comment enregistrer", "",
         "1. Pièce calme, téléphone ou micro à 20 cm de la bouche, voix calme et claire, sans musique.",
         "2. Un fichier par ligne du tableau, **nom exact** de la colonne « Fichier » (minuscules, sans espace).",
         "3. Couper les silences au début et à la fin ; 4 secondes au plus pour le guidage.",
         "4. Garder un original en WAV (mono, 48 kHz). L'équipe technique produit ensuite :",
         "   - Android : `android/app/src/main/res/raw/<fichier>.ogg` (OGG Vorbis ou Opus, mono) — remplace le fichier vide existant ;",
         "   - iPhone : `ios/MuacApp/Resources/audio/<fichier>.m4a` (AAC). Sur Mac : "
         "`afconvert -f m4af -d aac original.wav <fichier>.m4a`, puis `./ios/scripts/setup_ios.sh`.",
         "5. Vérifier dans l'application : **Paramètres → Langue des messages audio → Tester la voix**.",
         "6. Mettre à jour l'inventaire : `python3 research/scripts/audio_inventory.py --out docs/pre_anthrovision/AUDIO_INVENTORY.csv "
         "--guide docs/pre_anthrovision/AUDIO_RECORDING_GUIDE.md`.", "",
         "En attendant un enregistrement, l'application lit le texte avec la voix du téléphone : arabe pour le hassaniya "
         "(ce n'est **pas** du hassaniya), français pour le pulaar, le soninké et le wolof.", "",
         "## Contextes", ""]
    L += [f"- **{k}** : {v}." for k, v in CONTEXT.items()]
    for code, name in langs:
        sel = [r for r in rows if r["code"] == code]
        L += ["", f"## {name} (`{code}`) — {len(sel)} fichiers", "",
              "| Message | Contexte | Texte source (français) | Médical | Fichier | Validation | Traduction (à écrire) | Fait |",
              "| --- | --- | --- | --- | --- | --- | --- | --- |"]
        for r in sel:
            text = r["texte_source_fr"].replace("|", "/")
            L.append(f"| `{r['message']}` | {r['ecran']} | {text} | {r['medical']} | `{code}_{r['message']}` | "
                     f"{r['validation_requise']} | | ☐ |")
    path.write_text("\n".join(L) + "\n", encoding="utf-8")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--guide", type=Path, help="also write the guide for the people who record (Markdown)")
    a = ap.parse_args()
    fr = french_texts()
    rows = []
    for msg_id, keys, screen in MESSAGES:
        text = " ".join(fr.get(k, f"<{k} absent>") for k in keys)
        medical = msg_id.startswith("result_")
        for code, name in LANGUAGES:
            ogg = RAW / f"{code}_{msg_id}.ogg"
            m4a = IOS_AUDIO / f"{code}_{msg_id}.m4a"
            android = "enregistré" if ogg.exists() and ogg.stat().st_size > 0 else ("vide" if ogg.exists() else "absent")
            ios = "enregistré" if m4a.exists() and m4a.stat().st_size > 0 else ("vide" if m4a.exists() else "absent")
            if code == "fr":
                validation = "relecture par l'équipe" + (" + professionnel de santé" if medical else "")
            else:
                validation = "traduction ET enregistrement par un locuteur natif" + (
                    " + rétro-traduction validée par un professionnel de santé" if medical else " + relecture par un 2e locuteur")
            rows.append(dict(message=msg_id, ecran=screen, langue=name, code=code, texte_source_fr=text,
                             medical="OUI" if medical else "non", fichier_android=f"android/app/src/main/res/raw/{ogg.name}",
                             statut_android=android, fichier_ios=f"ios/MuacApp/Resources/audio/{m4a.name}", statut_ios=ios,
                             en_attendant=TTS_FALLBACK[code], validation_requise=validation))
    a.out.parent.mkdir(parents=True, exist_ok=True)
    with a.out.open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)
    if a.guide:
        write_guide(rows, a.guide)
    missing_android = sum(r["statut_android"] != "enregistré" for r in rows)
    missing_ios = sum(r["statut_ios"] != "enregistré" for r in rows)
    medical = sum(r["medical"] == "OUI" for r in rows)
    print(f"{len(MESSAGES)} messages x {len(LANGUAGES)} langues = {len(rows)} enregistrements attendus")
    print(f"manquants : Android {missing_android}, iOS {missing_ios} ; messages médicaux : {medical} lignes")
    return 0


if __name__ == "__main__":
    sys.exit(main())
