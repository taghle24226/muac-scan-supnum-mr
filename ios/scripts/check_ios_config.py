"""Checks that ios/MuacCore Config.swift has the same thresholds as android/core MeasurementConfig.kt.

    python3 ios/scripts/check_ios_config.py

Every (section, name) declared in the Swift config must exist in Kotlin with the same value.
Kotlin-only sections (Sync) are ignored: they belong to the optional synchronisation, not ported.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
KOTLIN = ROOT / "android/core/src/main/kotlin/mr/supnum/muacscan/core/config/MeasurementConfig.kt"
SWIFT = ROOT / "ios/MuacCore/Sources/MuacCore/Config.swift"


def norm(v: str) -> str:
    v = v.strip().rstrip(",").replace("_", "")
    v = re.sub(r"listOf\((.*)\)", r"[\1]", v)
    v = re.sub(r"(?<=\d)L\b", "", v)
    v = re.sub(r"\s+", "", v)
    if re.fullmatch(r"-?\d+\.0", v):
        v = v[:-2]
    return v.replace(".0,", ",").replace(".0]", "]")


def parse_kotlin(text):
    out, section = {}, None
    for line in text.splitlines():
        m = re.match(r"\s*data class (\w+)\(", line)
        if m and m.group(1) != "MeasurementConfig":
            section = m.group(1)
            continue
        m = re.match(r"\s*val (\w+): [\w<>]+ = (.+)", line)
        if m and section:
            out[(section, m.group(1))] = norm(m.group(2))
        if re.match(r"\s*\)\s*\{?\s*$", line):
            pass
    return out


def parse_swift(text):
    out, section = {}, None
    for line in text.splitlines():
        m = re.match(r"\s*public struct (\w+): Equatable", line)
        if m and m.group(1) != "MeasurementConfig":
            section = m.group(1)
            continue
        m = re.match(r"\s*public var (\w+)(?:: [\w<>]+)? = (.+)", line)
        if m and section:
            out[(section, m.group(1))] = norm(m.group(2))
    return out


def main():
    kt = parse_kotlin(KOTLIN.read_text())
    sw = parse_swift(SWIFT.read_text())
    bad = []
    for key, value in sw.items():
        if key not in kt:
            bad.append(f"{key}: missing in Kotlin")
        elif kt[key] != value:
            bad.append(f"{key}: Kotlin {kt[key]} != Swift {value}")
    missing = [k for k in kt if k not in sw and k[0] != "Sync"]
    for k in missing:
        bad.append(f"{k}: in Kotlin but not in Swift")
    if bad:
        print("\n".join(bad))
        sys.exit(1)
    print(f"{len(sw)} values identical (Swift = Kotlin)")


main()
