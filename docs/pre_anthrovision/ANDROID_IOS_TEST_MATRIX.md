# ANDROID_IOS_TEST_MATRIX — Ce qui a été vérifié, et comment

Date : 15/12/2026, branche `feature/pre-anthrovision-readiness` (mise à jour après l'intégration d'ONNX Runtime iOS). Chaque ligne PASS
correspond à une commande lancée et à un résultat vu. « Appareil réel » veut dire un téléphone physique : **aucun
n'a été utilisé dans cette session**.

## 1. Commandes automatiques

| Vérification | Commande | Résultat | Statut |
|---|---|---|---|
| Tests Kotlin core | `./gradlew :core:test` | 191 tests, 0 échec (dont `ModelCatalogTest` : 4) | PASS |
| Tests segmentation | `./gradlew :segmentation:test` | 2 tests, 0 échec | PASS |
| Tests unitaires de l'app (offline) | `./gradlew :app:testOfflineDebugUnitTest` | 8 tests, 0 échec | PASS |
| Compilation de l'APK offline | `./gradlew :app:assembleOfflineDebug` | BUILD SUCCESSFUL | PASS |
| Lint Android | `./gradlew :app:lintOfflineDebug` | 0 erreur ; 4 avertissements déjà présents avant cette session, aucun dans les nouveaux fichiers | PASS |
| Tests Swift MuacCore | `swift test` (ios/MuacCore) | 59 tests, 0 échec (dont `ModelCatalogTests` : 4) | PASS |
| Compilation iOS (simulateur) | `xcodebuild … build` | BUILD SUCCEEDED, avec ONNX Runtime | PASS |
| Compilation iOS (iPhone arm64, sans signature) | `xcodebuild -destination generic/platform=iOS CODE_SIGNING_ALLOWED=NO build` | BUILD SUCCEEDED ; binaire arm64 | PASS (compilation seulement) |
| Parité MobileSAM iOS | `xcodebuild test -only-testing:MuacScanTests` (simulateur) | 10 images : IoU brut min 0,9989, nettoyé min 0,9997 | PASS (simulateur) |
| Parité MobileSAM Python | `research/scripts/sam_parity.py` (Python 3.12) | idem, IoU identiques | PASS |
| Parité MobileSAM Android (JVM) | `./gradlew :segmentation:test` | idem | PASS |
| Tests instrumentés Android | `./gradlew :app:connectedOfflineDebugAndroidTest` (émulateur arm64 API 37) | 20 tests : parité MobileSAM, modèles, audio, migration, UI. 1 échec isolé de `UiTest` (émulateur saturé), puis 12/12 en relance | PASS (voir les blocages §4) |
| Télémétrie ONNX Runtime iOS | journal de compilation, `CMakeCache.txt`, `strings` sur les binaires | `onnxruntime_USE_TELEMETRY=OFF` ; 0 adresse de télémétrie | PASS |
| Tests UI iOS | `xcodebuild test` sur le simulateur iPhone 18 Pro | 8/8 : parcours simulé FR et AR, changement de langue, relance, mode recherche (archive chiffrée + export), échec d'enregistrement puis réessai, outils et voix, capture sans ARKit | PASS |
| Parité de configuration Swift/Kotlin | `python3 ios/scripts/check_ios_config.py` | « 100 values identical » | PASS |
| Parité de configuration Python/Kotlin | `research/scripts/check_config_sync.py` | « checked 48 values » | PASS |
| Parité des catalogues de modèles | `python3 research/scripts/check_model_catalog.py` | « 10 models, catalogues identical » | PASS |
| Textes FR/AR vers iOS | `python3 ios/scripts/convert_strings.py` | fr : 251, ar : 232. Il manque 19 traductions arabes, déjà manquantes avant (`app_name`, `diag_*`…) ; tous les nouveaux textes `models_*` sont traduits | PASS (alerte, voir les blocages) |
| Tests Python research | `pytest research/tests` | voir `REMAINING_BLOCKERS.md` §0 pour le dernier comptage | PASS |

## 2. Vérifications manuelles faites (émulateur et simulateur)

| Fonction | Android (émulateur API 37) | iOS (simulateur iPhone 18 Pro) |
|---|---|---|
| Écran Outils → Modèles d'IA : catalogue, statuts, licences, fichiers | PASS (capture `preuves/android_ecran_modeles.png`) | PASS (`preuves/ios_ecran_modeles.png`) |
| Test de vitesse des modèles de référence | PASS : BlazePose 8 ms, Selfie 127 ms, MobileSAM 1614 ms | PASS : Vision 36 ms, Selfie 390 ms ; MobileSAM : encodeur ≈ 440 ms, décodeur ≈ 33 ms (test de parité, simulateur) |
| Les candidats (RTMPose, EdgeSAM) ne sont pas sélectionnables | PASS | PASS |
| Le parcours normal reste sur les références | PASS (code : `VisionModels.reference` dans `CaptureController` et `AppContainer`) | PASS (code : `CaptureController` et `MeasurementOrchestrator`) |
| Design conservé (couleurs, bandeau ruban, cartes, boutons) | PASS (capture) | PASS (capture) |

## 3. Non vérifié dans cette session

| Fonction | Android | iOS | Pourquoi |
|---|---|---|---|
| Capture caméra réelle, ARCore / ARKit, profondeur | NOT TESTED | NOT TESTED | pas de téléphone physique ; le simulateur iOS n'a pas de caméra |
| Mode carte ArUco | NOT TESTED | NOT TESTED | demande la caméra |
| Segmentation MobileSAM sur iPhone **physique** | — | NOT TESTED | fonctionne sur simulateur (parité PASS) ; pas d'iPhone disponible |
| ArUco sans ARCore/ARKit | NOT DONE | NOT DONE | analyse dans `REMAINING_BLOCKERS.md` |
| Messages audio dans les 6 langues | NOT TESTED | partiel (test UI « voix ») | écoute humaine nécessaire |
| Fonctionnement hors ligne (mode avion) | NOT TESTED dans cette session | NOT TESTED | à refaire sur téléphone |
| Variante `sync` | NOT TESTED | — | hors du périmètre de cette session |
| Énergie (mJ) par modèle | NOT TESTED | NOT TESTED | demande Battery Historian / Instruments sur un téléphone réel |

## 4. Matrice à exécuter sur téléphones (procédure : `docs/TEST_PROCEDURES.md`)

| Test | Tecno/Infinix (entrée de gamme) | Samsung A | iPhone sans LiDAR | iPhone avec LiDAR |
|---|---|---|---|---|
| TP-T0.2 installation | ☐ | ☐ | ☐ | ☐ |
| TP-T1.2 distance | ☐ | ☐ | — | ☐ |
| TP-T1.3 test objet | ☐ | ☐ | ☐ | ☐ |
| Outils → Modèles d'IA (exporter le CSV) | ☐ | ☐ | ☐ | ☐ |
| `PHYSICAL_TEST_PROTOCOL.md` séries A à F | ☐ | ☐ | ☐ | ☐ |
| TP-T5 mesure complète + recherche | ☐ | ☐ | ☐ | ☐ |
| TP-T6 FR/AR, accessibilité | ☐ | ☐ | ☐ | ☐ |
| Mode avion pendant toute la mesure | ☐ | ☐ | ☐ | ☐ |
