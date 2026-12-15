#!/usr/bin/env python3
"""Checks that the model catalogues of Android (Kotlin) and iOS (Swift) list the same models with the
same role, status and platforms. Run: python3 research/scripts/check_model_catalog.py"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
KT = ROOT / "android/core/src/main/kotlin/mr/supnum/muacscan/core/models/ModelCatalog.kt"
SW = ROOT / "ios/MuacCore/Sources/MuacCore/ModelCatalog.swift"


def camel_to_upper(s):
    return re.sub(r"(?<!^)(?=[A-Z])", "_", s).upper()


def kotlin():
    src = KT.read_text(encoding="utf-8")
    consts = dict(re.findall(r'const val (\w+) = "([^"]+)"', src))
    out = {}
    for m in re.finditer(r"ModelDescriptor\(\s*(\w+),\s*ModelRole\.(\w+),.*?(setOf\([^)]*\)|both),\s*ModelStatus\.(\w+),", src, re.S):
        name, role, plat, status = m.groups()
        plats = {"ANDROID", "IOS"} if plat == "both" else set(re.findall(r"Platform\.(\w+)", plat))
        out[consts[name]] = (role, status, frozenset(plats))
    return out


def swift():
    src = SW.read_text(encoding="utf-8")
    consts = dict(re.findall(r'public static let (\w+) = "([^"]+)"', src))
    out = {}
    for m in re.finditer(r"ModelDescriptor\(id: (\w+), role: \.(\w+),.*?platforms: (\[[^\]]*\]|both), status: \.(\w+),", src, re.S):
        name, role, plat, status = m.groups()
        plats = {"ANDROID", "IOS"} if plat == "both" else {p.upper() for p in re.findall(r"\.(\w+)", plat)}
        out[consts[name]] = (camel_to_upper(role), camel_to_upper(status), frozenset(plats))
    return out


def main():
    k, s = kotlin(), swift()
    ok = True
    if not k or not s:
        print("could not parse a catalogue"); return 1
    for i in sorted(set(k) | set(s)):
        if k.get(i) != s.get(i):
            ok = False
            print(f"DIFF {i}: kotlin={k.get(i)} swift={s.get(i)}")
    print(f"{len(k)} models, catalogues {'identical' if ok else 'DIFFER'} (Kotlin = Swift)")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
