# ANDROID_IOS_TEST_MATRIX — Ce qui a été vérifié, et comment

Date : 16/12/2026 (mise à jour après l'écran ArUco autonome), branche `feature/pre-anthrovision-readiness`. Chaque ligne PASS correspond à une commande lancée et à
un résultat vu le 16/12/2026. **Aucun téléphone physique n'a été utilisé.**

## 1. Commandes automatiques (passage final du 16/12/2026)

| Vérification | Commande | Résultat | Statut |
|---|---|---|---|
| Tests Kotlin core | `./gradlew :core:test` | 232 tests, 0 échec (dont ArUco autonome : 18 calcul + 15 session de capture + 6 modes ; aperçu : 2) | PASS |
| Tests segmentation | `./gradlew :segmentation:test` | 3 tests, 0 échec (dont arène rendue : 0 pixel différent) | PASS |
| Tests unitaires de l'app (offline) | `./gradlew :app:testOfflineDebugUnitTest` | 11 tests, 0 échec (dont étiquette SIMULATION : 3) | PASS |
| Lint Android | `./gradlew :app:lintOfflineDebug` | 0 erreur ; 5 avertissements anciens, aucun dans le nouvel écran (1 erreur trouvée dans le nouveau code et corrigée : texte lu hors Compose) | PASS |
| APK de recherche hors ligne | `./gradlew :app:assembleOfflineDebug` | 92 083 545 octets, SHA-256 `a344886d…0e94db8`, avec le mode ArUco autonome ; permissions caméra + vibration, **aucune permission Internet** | PASS (compilation) |
| Tests instrumentés Android | `./gradlew :app:connectedOfflineDebugAndroidTest` (émulateur arm64 API 37, 1 cœur, 2 Go) | 29/29 : `StandaloneUiTest` 8 (écran ArUco autonome FR et AR, refus, interruption, raisons dans Paramètres) ; parité MobileSAM sur l'appareil (IoU min 0,9989 / 0,9997), UI (dont arabe de droite à gauche, consentement, œdème), audio, migration, vision ; + `EncryptedDatabaseTest` 1/1 (base SQLCipher chiffrée) | PASS (émulateur) |
| Tests Swift MuacCore | `swift test` (ios/MuacCore) | 75 tests, 0 échec (dont ArUco autonome : 4 calcul + 12 capture, modes, étalonnage, table d'Apple) | PASS |
| Tests de l'app iOS | `xcodebuild test` (simulateur iPhone 18 Pro), `MuacScanTests` | 14 tests, 0 échec : textes ArUco autonome FR/AR et absence de caméra sur simulateur (2), parité MobileSAM, mémoire (5 variantes + captures successives ; CoreML = échec attendu et signalé), absence d'ONNX Runtime, étiquette SIMULATION | PASS (simulateur) |
| Tests UI iOS | idem, `MuacScanUITests` | 9/9 : trois modes et raisons dans Paramètres (FR et AR), parcours simulé FR et AR (droite à gauche), changement de langue, relance, mode recherche (archive chiffrée + export), échec d'enregistrement puis réessai, outils et voix, capture sans ARKit | PASS (simulateur) |
| Compilation iPhone (arm64, Release, sans signature) | `xcodebuild build -sdk iphoneos -destination generic/platform=iOS CODE_SIGNING_ALLOWED=NO` | BUILD SUCCEEDED | PASS (compilation seulement) |
| Signature conservée après régénération | `MUAC_DEVELOPMENT_TEAM=… ios/scripts/setup_ios.sh` puis `-showBuildSettings` | équipe et identifiant présents, puis retirés sans `signing.local` | PASS |
| Tests Python research | `research/.venv/bin/python -m pytest research/tests --ignore=research/tests/test_training.py` | 65 tests, 0 échec (+ 4 entraînement : 69) | PASS |
| Pipeline d'entraînement | `test_training.py` avec Python 3.12 (torch, onnxruntime) | 4 tests, 0 échec | PASS (données synthétiques) |
| Parité de configuration Swift/Kotlin | `python3 ios/scripts/check_ios_config.py` | « 115 values identical » | PASS |
| Parité de configuration Python/Kotlin | `research/scripts/check_config_sync.py` | « checked 48 values » (script corrigé : le bloc `Standalone` réutilise le nom `targetCoverageDeg`) | PASS |
| Parité des catalogues de modèles | `research/scripts/check_model_catalog.py` | « 10 models, catalogues identical » | PASS |
| Parité ArUco autonome Python/Kotlin/Swift | tests de parité sur `aruco_standalone_cases.json` | 15 cas : mêmes statuts, motifs, vues rejetées ; périmètre à 1e-3 mm | PASS (simulé) |
| Textes FR/AR vers iOS | `python3 ios/scripts/convert_strings.py` | fr 315, ar 313, **0 manquant** (`app_name`, `muac_number` non traduisibles) | PASS |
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
| ArUco autonome : capture réelle (caméra, étalonnage d'usine, vitesse) | BLOCKED | BLOCKED | la caméra arrière de l'émulateur ne publie pas d'étalonnage, le simulateur n'a pas de caméra ; écran et règles testés (§4) |
| MobileSAM sur téléphone physique (mémoire, vitesse) | NOT TESTED | NOT TESTED | protocole prêt (`MOBILE_MEMORY_OPTIMIZATION.md`) |
| Messages audio enregistrés | BLOCKED | BLOCKED | 125 fichiers à enregistrer |
| Hors ligne en mode avion | NOT TESTED | NOT TESTED | à faire sur téléphone (l'APK n'a pas la permission Internet) |
| Variante `sync` | NOT TESTED | — | hors périmètre |
| Énergie | NOT TESTED | NOT TESTED | demande un téléphone |

## 4. ArUco autonome : cas demandés (16/12/2026)

« Simulé » = scène synthétique (caméra virtuelle, carte et bras modélisés) ou état d'écran fabriqué ; « téléphone » =
ne peut être vérifié qu'avec un téléphone physique (aucun ne l'a été).

| Cas | Test(s) | Type | Statut |
|---|---|---|---|
| Téléphone sans ARCore | `CaptureModesTest` (Kotlin), `testModes` (Swift) : le mode autonome reste proposé, ARCore indisponible avec sa raison | simulé | PASS |
| Téléphone sans ARKit | idem + `testSettingsListModesWithReasons` (simulateur : ARKit absent, raison affichée FR/AR) | simulé | voir §1 |
| Intrinsèques indisponibles | `calibrationUnavailableOrChangedFails`, `testCalibrationInterruptionTimeout`, `unavailableModeExplainsWhy` (émulateur sans étalonnage : écran « ce mode ne peut pas être utilisé » + raison) | simulé + émulateur | PASS |
| Marqueur absent | `missingMarkerKeepsNothing` / `testMissingMarkerKeepsNothing`, `missingMarkerShowsNoInventedValues` (écran) | simulé | PASS |
| Marqueur déplacé | `cardMovedDuringCaptureIsRefusedThenFails` / `testCardMovedIsRefusedThenFails` | simulé | PASS |
| Bras habillé | `clothedArmIsRefused`, `clothedArmAndMotionAreExplained` (écran) | simulé | PASS |
| Bras partiellement visible | `partlyVisibleArmIsRefused`, `testClothedPartialDarkBlurredAreRefused` | simulé | PASS |
| Lumière insuffisante | `poorLightAndBlurAreRefused` | simulé | PASS |
| Couverture angulaire insuffisante | `insufficientCoverageFailsWhenNoMoreViewsAllowed`, `sameAngleIsNotCountedTwice` | simulé | PASS |
| Mouvement excessif du sujet | `subjectMotionRefusesTheView` (déplacement le long du bras ; limite latérale documentée) | simulé | PASS |
| Interruption de la caméra | `interruptionDropsViewsAndRestartStartsAgain`, `interruptionAndCancelAreHandled` (écran) | simulé | PASS ; appel/verrouillage réels : téléphone |
| Annulation de la capture | `interruptionAndCancelAreHandled` (Retour), `timeoutFails` | simulé | PASS |
| Refus de mesure | `rejectionsBecomeRefusalsWithoutNumbers` / `testRejectionsBecomeRefusals` : aucun chiffre en cas de refus ; 5 nouveaux motifs traduits (`testEveryKeyIsTranslated`) | simulé | PASS |
| Fonctionnement hors ligne | aucun appel réseau dans le mode ; APK sans permission Internet | inspection | PASS (code) ; mode avion réel : téléphone |
| Interface française | tests d'écran `StandaloneUiTest` (FR) | émulateur | PASS |
| Interface arabe RTL | `arabicOverlayIsRightToLeft`, `testSettingsListModesWithReasons` (AR) | émulateur / simulateur | voir §1 |
| Mesure complète (balayage 10 vues, périmètre retrouvé) | `fullSweepEndsWithRealCountsAndMeasures` (2π·25 mm ± 0,5) | simulé | PASS |
| Conversion de la table de distorsion d'Apple | `testLensTableConversion` | simulé | PASS ; vraie table : iPhone |

## 5. Matrice à exécuter sur téléphones (procédure : `REAL_DEVICE_INSTALLATION_GUIDE.md` partie C)

| Test | Tecno/Infinix | Samsung A | iPhone sans LiDAR | iPhone avec LiDAR |
|---|---|---|---|---|
| Installation | ☐ | ☐ | ☐ | ☐ |
| Mode avion pendant tout le parcours | ☐ | ☐ | ☐ | ☐ |
| Outils → Modèles d'IA (exporter le CSV) | ☐ | ☐ | ☐ | ☐ |
| Mémoire (Profiler / Instruments) | ☐ | ☐ | ☐ | ☐ |
| Pilote `PHYSICAL_TEST_PILOT.csv` | — | ☐ | — | — |
| ArUco autonome (guide partie D) : raison affichée ou capture complète | ☐ | ☐ | ☐ | ☐ |
| Campagne `PHYSICAL_TEST_CAMPAIGN.csv` | ☐ | ☐ | ☐ | ☐ |
| FR / AR, accessibilité | ☐ | ☐ | ☐ | ☐ |
