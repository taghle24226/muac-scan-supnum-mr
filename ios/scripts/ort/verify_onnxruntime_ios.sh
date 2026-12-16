#!/usr/bin/env bash
# Checks the ONNX Runtime iOS pods before using them (docs/pre_anthrovision/ORT_IOS_BUILD_GUIDE.md):
#   1. both pods present, version 1.32.0;
#   2. xcframework slices: iPhone arm64 and simulator arm64;
#   3. no telemetry: CMake cache (if the build folder is there) and no Microsoft telemetry address in the binaries;
#   4. SHA-256: compared with the reference manifest of the team's build (ios/scripts/ort/onnxruntime_ios_1.32.0.sha256).
#      A different hash after a rebuild on another Mac is expected (paths and dates in the binaries); it is reported,
#      not an error. Pods copied from a teammate MUST match the manifest exactly.
#
#   ios/scripts/ort/verify_onnxruntime_ios.sh [--strict] [pods_dir]   (default: $MUAC_ORT_PODS or ../ort-build/pods)
#   --strict: pods received from a teammate; any SHA-256 difference with the manifest is a FAIL.
set -uo pipefail
STRICT=0
[ "${1:-}" = "--strict" ] && { STRICT=1; shift; }

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../.." && pwd)"
PODS="${1:-${MUAC_ORT_PODS:-$REPO/../ort-build/pods}}"
MANIFEST="$HERE/onnxruntime_ios_1.32.0.sha256"
FAIL=0
ok() { echo "PASS  $*"; }
ko() { echo "FAIL  $*"; FAIL=1; }
info() { echo "INFO  $*"; }

[ -d "$PODS" ] || { echo "FAIL  dossier introuvable : $PODS"; exit 1; }
PODS="$(cd "$PODS" && pwd)"
echo "Pods : $PODS"

for p in onnxruntime-c onnxruntime-objc; do
  if [ -f "$PODS/$p/$p.podspec" ] && grep -q '1.32.0' "$PODS/$p/$p.podspec"; then ok "$p 1.32.0"; else ko "$p absent ou mauvaise version"; fi
done

XC="$PODS/onnxruntime-c/onnxruntime.xcframework"
for slice in ios-arm64 ios-arm64-simulator; do
  BIN="$XC/$slice/onnxruntime.framework/onnxruntime"
  if [ -f "$BIN" ] && lipo -archs "$BIN" | grep -qx arm64; then ok "tranche $slice : arm64"; else ko "tranche $slice absente ou pas arm64"; fi
  if [ -f "$BIN" ]; then
    HITS="$(strings -a "$BIN" | grep -ciE 'events\.data\.microsoft\.com|vortex\.data\.microsoft|aria\.microsoft|mobile\.events\.data' || true)"
    if [ "$HITS" = 0 ]; then ok "$slice : aucune adresse de télémétrie"; else ko "$slice : $HITS adresse(s) de télémétrie"; fi
  fi
done

CACHES="$(find "$PODS/../src/build/apple_framework/intermediates" -maxdepth 3 -name CMakeCache.txt 2>/dev/null || true)"
if [ -n "$CACHES" ]; then
  while read -r c; do
    if grep -q '^onnxruntime_USE_TELEMETRY:BOOL=OFF' "$c"; then ok "CMake : onnxruntime_USE_TELEMETRY=OFF ($(basename "$(dirname "$(dirname "$c")")"))"
    else ko "CMake : télémétrie non désactivée dans $c"; fi
  done <<< "$CACHES"
else
  info "dossier de compilation absent : télémétrie vérifiée seulement dans les binaires"
fi

if [ -f "$MANIFEST" ]; then
  if (cd "$PODS" && shasum -a 256 -c --quiet "$MANIFEST" >/dev/null 2>&1); then
    ok "SHA-256 identiques au manifeste de référence ($(wc -l < "$MANIFEST" | tr -d ' ') fichiers)"
  else
    N="$(cd "$PODS" && shasum -a 256 -c "$MANIFEST" 2>/dev/null | grep -c 'FAILED' || true)"
    if [ "$STRICT" = 1 ]; then
      ko "SHA-256 : $N fichier(s) différent(s) du manifeste : copie incomplète ou modifiée, ne pas utiliser"
    else
      info "SHA-256 : $N fichier(s) différent(s) du manifeste de référence. Normal après une compilation sur un autre Mac ;"
      info "          pour des pods copiés depuis un collègue, relancer avec --strict."
    fi
  fi
fi

echo
if [ "$FAIL" = 0 ]; then echo "Résultat : PASS"; else echo "Résultat : FAIL"; fi
exit "$FAIL"
