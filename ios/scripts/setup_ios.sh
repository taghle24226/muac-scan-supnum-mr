#!/usr/bin/env bash
# Prepares the iOS project: xcodegen generate, then pod install (always both, in this order: pod install after xcodegen,
# otherwise MediaPipe disappears from the project). Says clearly whether ONNX Runtime (MobileSAM) is present.
#
#   ios/scripts/setup_ios.sh
#   MUAC_ORT_PODS=/path/to/pods ios/scripts/setup_ios.sh
#   MUAC_DEVELOPMENT_TEAM=ABCDE12345 MUAC_BUNDLE_ID=mr.supnum.muacscan.monnom ios/scripts/setup_ios.sh   # iPhone physique
# The team and bundle id are remembered in ios/signing.local (not committed) for the next runs.
set -euo pipefail
IOS="$(cd "$(dirname "$0")/.." && pwd)"
cd "$IOS"
export LANG=en_US.UTF-8 LC_ALL=en_US.UTF-8   # CocoaPods refuses a non-UTF-8 terminal

command -v xcodegen >/dev/null || { echo "ERREUR : xcodegen manque : brew install xcodegen" >&2; exit 1; }
command -v pod >/dev/null || { echo "ERREUR : CocoaPods manque : brew install cocoapods" >&2; exit 1; }

SIGNING="$IOS/signing.local"
TEAM_ARG="${MUAC_DEVELOPMENT_TEAM:-}"
BUNDLE_ARG="${MUAC_BUNDLE_ID:-}"
if [ -f "$SIGNING" ]; then
  # shellcheck disable=SC1090
  . "$SIGNING"
fi
# Values given on the command line win over the remembered ones.
export MUAC_DEVELOPMENT_TEAM="${TEAM_ARG:-${MUAC_DEVELOPMENT_TEAM:-}}"
export MUAC_BUNDLE_ID="${BUNDLE_ARG:-${MUAC_BUNDLE_ID:-mr.supnum.muacscan}}"
if [ -n "$MUAC_DEVELOPMENT_TEAM" ]; then
  printf 'MUAC_DEVELOPMENT_TEAM=%q\nMUAC_BUNDLE_ID=%q\n' "$MUAC_DEVELOPMENT_TEAM" "$MUAC_BUNDLE_ID" > "$SIGNING"
  echo "Signature : équipe $MUAC_DEVELOPMENT_TEAM, identifiant $MUAC_BUNDLE_ID (gardés dans ios/signing.local)"
else
  echo "Signature : aucune équipe Apple (simulateur seulement). Pour un iPhone : voir REAL_DEVICE_INSTALLATION_GUIDE.md"
fi

echo "== xcodegen generate"
xcodegen generate
echo "== pod install"
LOG="$(mktemp)"
pod install | tee "$LOG" | grep -vE '^\s*$' | tail -6
if grep -q "ONNX Runtime: local pods" "$LOG"; then
  echo
  echo "ONNX Runtime : PRÉSENT. MobileSAM est disponible (vérifier avec ios/scripts/ort/verify_onnxruntime_ios.sh)."
else
  echo
  echo "ATTENTION : ONNX Runtime ABSENT. MobileSAM est désactivé : l'app refuse toute mesure par caméra"
  echo "(message « Le modèle n’a pas pu traiter la capture. ») et l’écran Outils → Modèles d’IA l’indique."
  echo "Pour l'ajouter : ios/scripts/ort/build_onnxruntime_ios.sh, puis relancer ce script."
fi
rm -f "$LOG"
echo
echo "Ouvrir : open $IOS/MuacScan.xcworkspace   (jamais le .xcodeproj seul)"
