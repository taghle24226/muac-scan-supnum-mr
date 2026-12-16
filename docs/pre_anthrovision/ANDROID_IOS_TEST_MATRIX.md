# ANDROID_IOS_TEST_MATRIX — Ce qui a été vérifié, et comment

Date : 16/12/2026, branche `feature/pre-anthrovision-readiness`. Chaque ligne PASS correspond à une commande lancée et à
un résultat vu le 16/12/2026. **Aucun téléphone physique n'a été utilisé.**

## 1. Commandes automatiques (passage final du 16/12/2026)

| Vérification | Commande | Résultat | Statut |
|---|---|---|---|
| Tests Kotlin core | `./gradlew :core:test` | 209 tests, 0 échec (dont ArUco autonome : 18) | PASS |
| Tests segmentation | `./gradlew :segmentation:test` | 3 tests, 0 échec (dont arène rendue : 0 pixel différent) | PASS |
| Tests unitaires de l'app (offline) | `./gradlew :app:testOfflineDebugUnitTest` | 11 tests, 0 échec (dont étiquette SIMULATION : 3) | PASS |
| Lint Android | `./gradlew :app:lintOfflineDebug` | 0 erreur ; 4 avertissements anciens, aucun dans le nouveau code ni dans les traductions | PASS |
| APK de recherche hors ligne | `./gradlew :app:assembleOfflineDebug` | 92 Mo ; permissions caméra + vibration, **aucune permission Internet** (`aapt2`) | PASS (compilation) |
| Tests instrumentés Android | `./gradlew :app:connectedOfflineDebugAndroidTest` (émulateur arm64 API 37, 1 cœur, 2 Go) | 20/20 : parité MobileSAM sur l'appareil (IoU min 0,9989 / 0,9997), UI (dont arabe de droite à gauche, consentement, œdème), audio, migration, vision ; + `EncryptedDatabaseTest` 1/1 (base SQLCipher chiffrée) | PASS (émulateur) |
| Tests Swift MuacCore | `swift test` (ios/MuacCore) | 63 tests, 0 échec (dont ArUco autonome : 4) | PASS |
| Tests de l'app iOS | `xcodebuild test` (simulateur iPhone 18 Pro), `MuacScanTests` | 12 tests, 0 échec : parité MobileSAM, mémoire (5 variantes + captures successives ; CoreML = échec attendu et signalé), absence d'ONNX Runtime, étiquette SIMULATION | PASS (simulateur) |
| Tests UI iOS | idem, `MuacScanUITests` | 8/8 : parcours simulé FR et AR (droite à gauche), changement de langue, relance, mode recherche (archive chiffrée + export), échec d'enregistrement puis réessai, outils et voix, capture sans ARKit | PASS (simulateur) |
| Compilation iPhone (arm64, Release, sans signature) | `xcodebuild build -sdk iphoneos -destination generic/platform=iOS CODE_SIGNING_ALLOWED=NO` | BUILD SUCCEEDED | PASS (compilation seulement) |
| Signature conservée après régénération | `MUAC_DEVELOPMENT_TEAM=… ios/scripts/setup_ios.sh` puis `-showBuildSettings` | équipe et identifiant présents, puis retirés sans `signing.local` | PASS |
| Tests Python research | `research/.venv/bin/python -m pytest research/tests --ignore=research/tests/test_training.py` | 65 tests, 0 échec | PASS |
| Pipeline d'entraînement | `test_training.py` avec Python 3.12 (torch, onnxruntime) | 4 tests, 0 échec | PASS (données synthétiques) |
| Parité de configuration Swift/Kotlin | `python3 ios/scripts/check_ios_config.py` | « 100 values identical » | PASS |
| Parité de configuration Python/Kotlin | `research/scripts/check_config_sync.py` | « checked 48 values » | PASS |
| Parité des catalogues de modèles | `research/scripts/check_model_catalog.py` | « 10 models, catalogues identical » | PASS |
| Parité ArUco autonome Python/Kotlin/Swift | tests de parité sur `aruco_standalone_cases.json` | 15 cas : mêmes statuts, motifs, vues rejetées ; périmètre à 1e-3 mm | PASS (simulé) |
| Textes FR/AR vers iOS | `python3 ios/scripts/convert_strings.py` | fr 251, ar 249, **0 manquant** (`app_name`, `muac_number` non traduisibles) | PASS |
| ONNX Runtime iOS : intégrité et télémétrie | `ios/scripts/ort/verify_onnxruntime_ios.sh --strict` | 9 PASS, SHA-256 identiques (91 fichiers), télémétrie OFF | PASS |

Non-régression : les **309 tests de référence** du 15/12/2026 (Android 191 + 2 + 8, Swift 59, UI iOS 8, Python 41)
sont toujours présents et passent ; aucun n'a été supprimé ni assoupli. Les comptes ont augmenté avec les nouveaux tests.

## 2. Vérifications manuelles faites (émulateur et simulateur, phases précédentes)

| Fonction | Android (émulateur API 37) | iOS (simulateur iPhone 18 Pro) |
|---|---|---|
| Écran Outils → Modèles d'IA | PASS (`preuves/android_ecran_modeles.png`) | PASS (`preuves/ios_ecran_modeles.png`) |
| Les candidats (RTMPose, EdgeSAM) ne sont pas sélectionnables | PASS | PASS |
| Design conservé | PASS | PASS |

## 3. Non vérifié

| Fonction | Android | iOS | Pourquoi |
|---|---|---|---|
| Capture caméra réelle, ARCore / ARKit, profondeur | NOT TESTED | NOT TESTED | pas de téléphone physique |
| Mode carte ArUco (avec ARCore/ARKit) | NOT TESTED | NOT TESTED | demande la caméra |
| ArUco autonome dans l'app | BLOCKED | BLOCKED | calcul prêt ; capture sans ARCore/ARKit non écrite (`ARUCO_STANDALONE_REPORT.md` §8) |
| MobileSAM sur téléphone physique (mémoire, vitesse) | NOT TESTED | NOT TESTED | protocole prêt (`MOBILE_MEMORY_OPTIMIZATION.md`) |
| Messages audio enregistrés | BLOCKED | BLOCKED | 125 fichiers à enregistrer |
| Hors ligne en mode avion | NOT TESTED | NOT TESTED | à faire sur téléphone (l'APK n'a pas la permission Internet) |
| Variante `sync` | NOT TESTED | — | hors périmètre |
| Énergie | NOT TESTED | NOT TESTED | demande un téléphone |

## 4. Matrice à exécuter sur téléphones (procédure : `REAL_DEVICE_INSTALLATION_GUIDE.md` partie C)

| Test | Tecno/Infinix | Samsung A | iPhone sans LiDAR | iPhone avec LiDAR |
|---|---|---|---|---|
| Installation | ☐ | ☐ | ☐ | ☐ |
| Mode avion pendant tout le parcours | ☐ | ☐ | ☐ | ☐ |
| Outils → Modèles d'IA (exporter le CSV) | ☐ | ☐ | ☐ | ☐ |
| Mémoire (Profiler / Instruments) | ☐ | ☐ | ☐ | ☐ |
| Pilote `PHYSICAL_TEST_PILOT.csv` | — | ☐ | — | — |
| Campagne `PHYSICAL_TEST_CAMPAIGN.csv` | ☐ | ☐ | ☐ | ☐ |
| FR / AR, accessibilité | ☐ | ☐ | ☐ | ☐ |
