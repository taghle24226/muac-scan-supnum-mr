"""Inventory of the local audio messages (Android .ogg, iOS .m4a) and what each one still needs.

    python3 research/scripts/audio_inventory.py --out docs/pre_anthrovision/AUDIO_INVENTORY.csv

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


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", type=Path, required=True)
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
    missing_android = sum(r["statut_android"] != "enregistré" for r in rows)
    missing_ios = sum(r["statut_ios"] != "enregistré" for r in rows)
    medical = sum(r["medical"] == "OUI" for r in rows)
    print(f"{len(MESSAGES)} messages x {len(LANGUAGES)} langues = {len(rows)} enregistrements attendus")
    print(f"manquants : Android {missing_android}, iOS {missing_ios} ; messages médicaux : {medical} lignes")
    return 0


if __name__ == "__main__":
    sys.exit(main())
