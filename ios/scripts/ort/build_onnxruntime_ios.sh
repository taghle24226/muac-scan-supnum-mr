#!/usr/bin/env bash
# Builds the ONNX Runtime 1.32.0 iOS pods (onnxruntime-c, onnxruntime-objc) from the official sources, without telemetry.
# Guide: docs/pre_anthrovision/ORT_IOS_BUILD_GUIDE.md. Takes about 1 hour on an Apple Silicon Mac.
#
#   ios/scripts/ort/build_onnxruntime_ios.sh            # build into ../ort-build (next to the repository)
#   MUAC_ORT_WORK=/path/to/dir ios/scripts/ort/build_onnxruntime_ios.sh
#   ios/scripts/ort/build_onnxruntime_ios.sh --force    # rebuild even if pods already exist
#
# Rules kept by this script: official sources only (tag + commit checked, no local change), TLS certificate checks never
# disabled, --no_telemetry, one build at a time (lock), iPhone arm64 + simulator arm64.
set -euo pipefail

ORT_VERSION="1.32.0"
ORT_COMMIT="fab30a46491a40f5e4c968b80e8a59acbbb91b53"
ORT_REPO="https://github.com/microsoft/onnxruntime.git"
MIN_CMAKE="3.28"

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../.." && pwd)"
WORK="${MUAC_ORT_WORK:-$REPO/../ort-build}"
SETTINGS="$HERE/ort_ios_build_settings.json"
FORCE=0
[ "${1:-}" = "--force" ] && FORCE=1

say() { printf '\n== %s\n' "$*"; }
die() { printf '\nERREUR : %s\n' "$*" >&2; exit 1; }
version_ge() { [ "$(printf '%s\n%s\n' "$2" "$1" | sort -V | head -1)" = "$2" ]; }

say "Vérification de la machine"
[ "$(uname -s)" = "Darwin" ] || die "il faut un Mac."
[ "$(uname -m)" = "arm64" ] || die "il faut un Mac Apple Silicon (M1 ou plus récent) : la tranche simulateur est arm64."
command -v xcodebuild >/dev/null || die "Xcode n'est pas installé (App Store)."
xcodebuild -version | head -2
command -v git >/dev/null || die "git manque : xcode-select --install"
command -v cmake >/dev/null || die "cmake manque : brew install cmake"
CMAKE_V="$(cmake --version | head -1 | awk '{print $3}')"
version_ge "$CMAKE_V" "$MIN_CMAKE" || die "cmake $CMAKE_V trop ancien (>= $MIN_CMAKE)."
echo "cmake $CMAKE_V"
command -v python3 >/dev/null || die "python3 manque (python.org ou brew install python)."
python3 -c 'import sys; sys.exit(0 if sys.version_info >= (3, 10) else 1)' || die "python3 >= 3.10 requis."
python3 --version

mkdir -p "$WORK"
WORK="$(cd "$WORK" && pwd)"
echo "Dossier de travail : $WORK"
PODS="$WORK/pods"
if [ -f "$PODS/onnxruntime-objc/onnxruntime-objc.podspec" ] && [ "$FORCE" = 0 ]; then
  say "Les pods existent déjà dans $PODS : rien à compiler."
  echo "Vérification : ios/scripts/ort/verify_onnxruntime_ios.sh   (pour recompiler : --force)"
  exit 0
fi

# One build at a time: a second launch stops here instead of competing for the same folders.
LOCK="$WORK/.build.lock"
mkdir "$LOCK" 2>/dev/null || die "une compilation est déjà en cours ($LOCK). Si ce n'est pas le cas, supprimez ce dossier."
trap 'rmdir "$LOCK" 2>/dev/null || true' EXIT

say "Sources officielles ONNX Runtime v$ORT_VERSION"
if [ ! -d "$WORK/src/.git" ]; then
  git clone --branch "v$ORT_VERSION" --depth 1 --recurse-submodules --shallow-submodules "$ORT_REPO" "$WORK/src"
fi
HEAD_COMMIT="$(git -C "$WORK/src" rev-parse HEAD)"
[ "$HEAD_COMMIT" = "$ORT_COMMIT" ] || die "commit $HEAD_COMMIT au lieu de $ORT_COMMIT (tag v$ORT_VERSION)."
[ -z "$(git -C "$WORK/src" status --porcelain --untracked-files=no)" ] || die "les sources ont été modifiées : git -C $WORK/src status"
echo "commit $HEAD_COMMIT (v$ORT_VERSION), sources non modifiées"

say "Environnement Python de compilation"
[ -x "$WORK/venv/bin/python" ] || python3 -m venv "$WORK/venv"
"$WORK/venv/bin/python" -m pip install --quiet --upgrade pip
"$WORK/venv/bin/python" -m pip install --quiet -r "$HERE/requirements.txt"

say "Compilation (environ 1 heure). Journal : $WORK/build.log"
echo "Réglages : $SETTINGS"
cat "$SETTINGS"
grep -q -- '--no_telemetry' "$SETTINGS" || die "--no_telemetry absent des réglages."
rm -rf "$PODS"
cd "$WORK/src"
set +e
"$WORK/venv/bin/python" tools/ci_build/github/apple/build_and_assemble_apple_pods.py \
  --staging-dir "$PODS" --build-settings-file "$SETTINGS" > "$WORK/build.log" 2>&1
STATUS=$?
set -e
echo "exit=$STATUS" >> "$WORK/build.log"
[ "$STATUS" = 0 ] || { tail -40 "$WORK/build.log"; die "la compilation a échoué (exit $STATUS). Voir $WORK/build.log"; }

say "Empreintes SHA-256 des pods"
(cd "$PODS" && find . -type f ! -name ".DS_Store" | LC_ALL=C sort | xargs shasum -a 256) > "$PODS/SHA256SUMS"
echo "$PODS/SHA256SUMS"

say "Vérification"
"$HERE/verify_onnxruntime_ios.sh" "$PODS"
echo
echo "Étape suivante : ios/scripts/setup_ios.sh"
