#!/bin/sh
# Downloads the MediaPipe sleeve model used by the iOS app (same file as Android: selfie_multiclass_256x256).
# The pose detector is Apple's Vision framework (no model file). MobileSAM ONNX files come from android/app/src/main/assets/models.
set -eu
DEST="$(cd "$(dirname "$0")/.." && pwd)/MuacApp/Resources/models"
mkdir -p "$DEST"
curl -L -o "$DEST/selfie_multiclass_256x256.tflite" \
  "https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/latest/selfie_multiclass_256x256.tflite"
echo "OK: $DEST/selfie_multiclass_256x256.tflite"
