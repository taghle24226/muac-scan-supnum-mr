# Licences des dépendances

Règle §0.3 : uniquement Apache 2.0, MIT, BSD, plus ARCore (gratuit, conditions Google). **Interdits** : Ultralytics YOLO (AGPL-3.0), BodyM, SMIL, Depth Anything V2 Base/Large, tout modèle non commercial.

Statut : ✅ utilisé actuellement · ⏳ prévu (déclaré dans `libs.versions.toml`, pas encore lié)

## Application Android

| Dépendance | Version | Licence | Statut |
| --- | --- | --- | --- |
| AndroidX Core KTX | 1.19.1 | Apache 2.0 | ✅ |
| AndroidX Activity Compose | 1.13.0 | Apache 2.0 | ✅ |
| AndroidX Lifecycle | 2.11.1 | Apache 2.0 | ✅ |
| Jetpack Compose (BOM) | 2026.11.01 | Apache 2.0 | ✅ |
| Navigation Compose | 2.10.2 | Apache 2.0 | ⏳ |
| Room | 2.8.5 | Apache 2.0 | ⏳ |
| WorkManager | 2.12.0 | Apache 2.0 | ⏳ (variante sync) |
| SQLCipher for Android (`net.zetetic:sqlcipher-android`) | 4.20.0 | BSD-style (Zetetic) — à revérifier à l'intégration | ⏳ |
| ARCore (`com.google.ar:core`) | 1.57.0 | Google APIs Terms of Service (propriétaire, gratuit) | ✅ |
| MediaPipe Tasks Vision | 1.2.3 | Apache 2.0 | ✅ |
| Google datatransport (dépendance de MediaPipe, télémétrie ; permissions réseau retirées en `offline`) | 3.1.0 | Apache 2.0 | ✅ |
| ONNX Runtime Android | 1.32.0 | MIT | ✅ |
| ONNX Runtime (JVM, tests et compilation de `:segmentation` uniquement, non embarqué) | 1.32.0 | MIT | ✅ |
| ~~OpenCV~~ | — | Apache 2.0 | ❌ retiré (taille de l'APK) ; fonctions réimplémentées dans `core`, dictionnaire ArUco DICT_4X4_50 extrait d'OpenCV (Apache 2.0) |
| Kotlin stdlib / Coroutines | 2.4.21 / 1.11.0 | Apache 2.0 | ✅ |

## Modèles

| Modèle | Licence | Statut |
| --- | --- | --- |
| MediaPipe `pose_landmarker_lite.task` | Apache 2.0 | ✅ |
| MediaPipe `selfie_multiclass_256x256.tflite` | Apache 2.0 | ✅ |
| MobileSAM (`mobile_sam.pt` → ONNX, poids float16) | Apache 2.0 (licence du dépôt vérifiée) | ✅ |

## Tests et outils

| Outil | Licence |
| --- | --- |
| JUnit 5 | EPL 2.0 (outil de test, non distribué dans l'APK) |
| kotlinx-serialization-json (tests uniquement) | Apache 2.0 |
| Kover | Apache 2.0 |
| Gradle, Android Gradle Plugin | Apache 2.0 |

## Python (recherche)

numpy (BSD), scipy (BSD), pandas (BSD), scikit-learn (BSD), matplotlib (PSF/BSD-style), opencv-python (Apache 2.0 / MIT pour l'emballage), mediapipe (Apache 2.0), onnx (Apache 2.0), onnxruntime (MIT), torch (BSD), torchvision (BSD), timm (Apache 2.0), reportlab (BSD), nbformat / nbclient / ipykernel (BSD), pytest (MIT).

> Note : JUnit est sous EPL 2.0, licence non listée au §0.3. Il ne sert qu'à exécuter les tests et n'est pas embarqué dans l'application ; à confirmer avec l'encadreur.
