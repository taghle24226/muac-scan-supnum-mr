#!/usr/bin/env python3
"""Licence audit of the APK's runtime dependencies (§7: no AGPL, GPL or non-commercial).

    cd android && ./gradlew :app:dependencies --configuration offlineReleaseRuntimeClasspath -q > /tmp/deps.txt
    python research/scripts/license_audit.py /tmp/deps.txt

Reads each POM from the Gradle cache (following parent POMs) and groups dependencies by licence.
Exit code 1 if a dependency has an unknown licence or a GPL-family licence that is not reviewed
in REVIEWED below.
"""
import collections
import glob
import os
import re
import sys

CACHE = os.path.expanduser("~/.gradle/caches/modules-2/files-2.1")

# Manually reviewed exceptions (see docs/THIRD_PARTY_LICENSES.md).
REVIEWED = {
    "net.zetetic:sqlcipher-android": "BSD-3-Clause (LICENSE in github.com/sqlcipher/sqlcipher-android; POM has no licence name)",
    "org.checkerframework:checker-compat-qual": "dual GPL2+CPE / MIT → used under MIT (annotations only)",
}


def pom(g, a, v):
    f = glob.glob(f"{CACHE}/{g}/{a}/{v}/*/{a}-{v}.pom")
    return open(f[0], encoding="utf-8", errors="ignore").read() if f else None


def licence(g, a, v, depth=0):
    p = pom(g, a, v)
    if p is None:
        return "NO-POM-IN-CACHE"
    names = re.findall(r"<license>\s*<name>([^<]+)</name>", p)
    if names:
        return "; ".join(n.strip() for n in names)
    m = re.search(r"<parent>.*?<groupId>([^<]+)</groupId>.*?<artifactId>([^<]+)</artifactId>.*?<version>([^<]+)</version>.*?</parent>", p, re.S)
    return licence(*m.groups(), depth + 1) if m and depth < 4 else "UNKNOWN"


def main(path):
    text = open(path).read()
    deps = set()
    for m in re.finditer(r"([\w.\-]+):([\w.\-]+):([0-9][\w.\-]*)(?: -> ([0-9][\w.\-]*))?", text):
        deps.add((m.group(1), m.group(2), m.group(4) or m.group(3)))
    groups = collections.defaultdict(list)
    problems = []
    for g, a, v in sorted(deps):
        key = f"{g}:{a}"
        lic = REVIEWED.get(key) or licence(g, a, v)
        groups[lic].append(f"{key}:{v}")
        if key not in REVIEWED and (re.search(r"GPL|General Public|UNKNOWN|NO-POM|Non-?Commercial", lic, re.I) and not re.search(r"Lesser|LGPL", lic)):
            problems.append(f"{key}:{v} — {lic}")
    for lic, items in sorted(groups.items(), key=lambda x: -len(x[1])):
        print(f"{len(items):4d}  {lic}")
    print(f"\n{len(deps)} dependencies")
    for p in problems:
        print("TO REVIEW:", p)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
