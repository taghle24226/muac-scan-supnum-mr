# MUAC-Scan

Application Android de **dépistage de la malnutrition aiguë** chez l'enfant de 6 à 59 mois : elle mesure le périmètre brachial (MUAC) du bras gauche **sans contact et sans carte de référence**, grâce aux capteurs du téléphone (ARCore Depth API), à MediaPipe et à MobileSAM, puis classe l'enfant selon les seuils de l'OMS (rouge < 115 mm, jaune 115–124 mm, vert ≥ 125 mm ; œdème bilatéral = rouge). Elle fonctionne **entièrement hors ligne**.

Projet de l'Institut Supérieur du Numérique (SupNum), Nouakchott, Mauritanie.

> ⚠️ **Outil de dépistage en cours de validation.** Il ne remplace ni le jugement d'un professionnel de santé ni le ruban MUAC officiel. Aucun résultat de validation n'est encore disponible (voir [docs/PROGRESS.md](docs/PROGRESS.md)).

## Fonctionnement

1. **Fiche enfant** (âge, sexe, accord du parent obligatoire) → **consignes** (bras gauche découvert, le long du corps, enfant calme, à l'ombre).
2. **Capture guidée** : le téléphone guide l'agent (messages écrits, pictogrammes et audio) jusqu'à la bonne position (50–70 cm, face au bras, image nette, manche relevée). Quand tout est vert, la capture démarre seule : l'agent tourne lentement autour du bras pendant 2–3 s ; 8 à 12 images clés sont gardées.
3. **Calcul** (< 3 s visé) : MobileSAM détoure le bras, la profondeur ARCore donne l'échelle, une ellipse est ajustée sur les largeurs vues sous différents angles, son périmètre est le MUAC.
4. **Œdème** (question) → **résultat** : MUAC en mm, couleur, conseil d'orientation, lecture audio ; « Vérifier au ruban » près des seuils ou si l'incertitude dépasse 5 mm. Une mesure douteuse n'est jamais affichée.
5. **Historique** chiffré et **export CSV** (Bluetooth, câble, messagerie — sans Internet).

## Téléphones compatibles

- Android 7.0 (API 24) ou plus récent, processeur **ARM 64 bits**.
- **Mode sans carte** : téléphone de la [liste ARCore](https://developers.google.com/ar/devices) avec la **Depth API**, et « Google Play Services for AR » installé (le premier lancement le propose ; connexion nécessaire une seule fois).
- **Mode carte** (téléphone ARCore sans Depth API, ou choix dans les paramètres) : imprimer [docs/carte_aruco_50mm.pdf](docs/carte_aruco_50mm.pdf) **à 100 %**, vérifier la règle de contrôle (10 cm), poser la carte à plat contre le bras pendant la mesure.
- **Mode ArUco autonome (expérimental)** : un téléphone **sans ARCore** peut mesurer avec la carte ArUco si sa caméra arrière publie son étalonnage d'usine (Paramètres → mode de mesure ; la raison s'affiche s'il est indisponible). Seuils issus de simulations, jamais validé : [docs/pre_anthrovision/ARUCO_STANDALONE_REPORT.md](docs/pre_anthrovision/ARUCO_STANDALONE_REPORT.md).

L'écran de premier lancement vérifie la compatibilité et choisit le mode automatiquement.

## Installer

APK fournis par l'équipe : `app-offline-release.apk` (recommandé, **sans aucune permission réseau**) ou `app-sync-release.apk` (synchronisation optionnelle, désactivée par défaut, voir [docs/SYNC.md](docs/SYNC.md)). Autoriser l'installation depuis la source, installer, ouvrir.

## Compiler

Prérequis : JDK 17+ ; Android SDK ; Python 3.10+ (une fois, pour générer les modèles).

```bash
# 1. Modèles MobileSAM (une seule fois ; MediaPipe est téléchargé automatiquement à la compilation)
python3 -m venv research/.venv && research/.venv/bin/pip install -r research/requirements.txt
mkdir -p research/models
curl -L -o research/models/mobile_sam.pt https://raw.githubusercontent.com/ChaoningZhang/MobileSAM/master/weights/mobile_sam.pt
research/.venv/bin/python research/scripts/export_mobilesam_onnx.py --weights research/models/mobile_sam.pt \
    --out android/app/src/main/assets/models --reference android/segmentation/src/test/resources/sam_reference

# 2. Application
cd android
./gradlew assembleOfflineDebug          # APK de test
./gradlew installOfflineDebug           # sur le téléphone branché (débogage USB)
```

### APK de diffusion signé (T9.1)

La clé de signature n'est **jamais** dans le dépôt. Une seule personne la crée et la sauvegarde :

```bash
android/scripts/create_release_key.sh   # → ~/.muac-scan/muac-release.p12 et ~/.muac-scan/keystore.properties
cd android && ./gradlew assembleOfflineRelease
# → app/build/outputs/apk/offline/release/app-offline-release.apk
$ANDROID_HOME/build-tools/<version>/apksigner verify --print-certs app/build/outputs/apk/offline/release/app-offline-release.apk
```

Sans clé, Gradle produit `app-offline-release-unsigned.apk`. Autre emplacement du fichier de paramètres : variable `MUAC_KEYSTORE_PROPERTIES`. **Perdre la clé empêche toute mise à jour** de l'application déjà installée : en garder une copie chiffrée hors ligne.

## Tests

```bash
cd android
./gradlew :core:test :core:koverVerify   # logique de mesure (Kotlin pur), couverture ≥ 80 %
./gradlew :segmentation:test             # MobileSAM ONNX Runtime contre PyTorch
./gradlew :app:testSyncDebugUnitTest     # synchronisation HTTPS contre un serveur TLS local
./gradlew :app:lintOfflineDebug :app:lintSyncDebug
./gradlew connectedOfflineDebugAndroidTest connectedSyncDebugAndroidTest   # téléphone ou émulateur branché
cd .. && research/.venv/bin/python -m pytest research/tests              # port Python, calibration, évaluation
research/.venv/bin/python research/scripts/check_config_sync.py          # seuils Python = Kotlin
```

iPhone (Mac Apple Silicon, Xcode) :

```bash
ios/scripts/setup_ios.sh                  # xcodegen + pod install ; dit si ONNX Runtime (MobileSAM) est présent
cd ios/MuacCore && swift test             # logique de mesure en Swift
cd ios && xcodebuild test -workspace MuacScan.xcworkspace -scheme MuacScan -destination 'platform=iOS Simulator,name=iPhone 18 Pro'
```

ONNX Runtime iOS se compile depuis les sources : [docs/pre_anthrovision/ORT_IOS_BUILD_GUIDE.md](docs/pre_anthrovision/ORT_IOS_BUILD_GUIDE.md).
Installer sur un vrai téléphone (APK de recherche, iPhone avec votre identifiant Apple) :
[docs/pre_anthrovision/REAL_DEVICE_INSTALLATION_GUIDE.md](docs/pre_anthrovision/REAL_DEVICE_INSTALLATION_GUIDE.md).
État technique avant AnthroVision (PASS / FAIL / BLOCKED / NOT TESTED) :
[docs/pre_anthrovision/FINAL_TECHNICAL_READINESS.md](docs/pre_anthrovision/FINAL_TECHNICAL_READINESS.md).

Bilan qualité final (tests, navigation, sécurité, publication) : [docs/pre_anthrovision/FINAL_QA_REPORT.md](docs/pre_anthrovision/FINAL_QA_REPORT.md) ;
premiers essais sur téléphones (objets seulement) : [docs/pre_anthrovision/TOMORROW_PHYSICAL_TEST_GUIDE.md](docs/pre_anthrovision/TOMORROW_PHYSICAL_TEST_GUIDE.md).

**Guide pour l'équipe** (installer sur un Samsung, ouvrir le projet, quoi tester) : [docs/Guide_equipe_MUAC-Scan.pdf](docs/Guide_equipe_MUAC-Scan.pdf).

Tests sur téléphone (humains) : [docs/TEST_PROCEDURES.md](docs/TEST_PROCEDURES.md) ; protocole de mesure : [docs/PROTOCOLE_MESURE.md](docs/PROTOCOLE_MESURE.md).

## Mode recherche

Pour l'équipe uniquement, désactivé par défaut. **Paramètres → Mode recherche** : créer un code PIN, activer. Une session n'est enregistrée que si la case « accord spécifique » est cochée sur la fiche enfant. Chaque session (images clés, profondeur 16 bits, poses, points MediaPipe, mesure au ruban) est **chiffrée** sur le téléphone ; « Exporter » (avec le PIN) produit un ZIP à copier dans `research/data/sessions/`. Lecture : `research/scripts/read_session_zip.py`. En cas d'échec du calcul, « Exporter la session » permet le calcul hors téléphone (plan B, notebook 03).

## Reproduire les résultats

1. Copier dans `research/data/` (jamais commité) : `mesures/` (exports CSV de l'historique, identifiant du volontaire dans « Code ménage »), `sessions/` (ZIP du mode recherche), `objets/` (CSV du mode « test objet »), `photos_bras/` (photos du notebook 01).
2. Exécuter dans l'ordre (localement ou sur Google Colab) :
   - `01_mediapipe_mobilesam` — points et masques sur photos ;
   - `02_export_mobilesam_onnx` — export et vérification ONNX ;
   - `03_geometrie` — algorithme en Python, comparaison avec Kotlin, recalcul des sessions ;
   - `04_calibration` — correction α, β (séparation par participant ; à recopier dans `MeasurementConfig.kt` et `research/muac/config.py`) ;
   - `05_evaluation` — erreur, Bland-Altman, répétabilité, temps, refus, classes OMS.
3. Tableaux et figures du rapport : `research/output/`. Sans données réelles, les notebooks tournent sur des données **simulées** marquées `DEMO`, à ne jamais rapporter.

Les notebooks sont générés par `research/scripts/build_notebooks.py` (modifier ce script, pas les `.ipynb`).

## Organisation du dépôt

| Dossier | Contenu |
| --- | --- |
| `android/core` | Kotlin pur, sans Android : géométrie, échelle, ellipse, qualité, classification, capture, ArUco, CSV, sessions. Tous les seuils sont dans `MeasurementConfig.kt`. |
| `android/segmentation` | Inférence MobileSAM via ONNX Runtime (JVM, testée contre PyTorch). |
| `android/app` | Application (Compose, ARCore, MediaPipe, ONNX Runtime, Room + SQLCipher). `src/offline` : aucun code réseau ; `src/sync` : synchronisation optionnelle. |
| `ios/` | Application iPhone (SwiftUI, ARKit, Apple Vision, MediaPipe, ONNX Runtime) et `MuacCore`, port Swift de `android/core`. |
| `research/` | Paquet Python `muac` (port du §5, calibration, évaluation), notebooks, scripts, tests. |
| `docs/` | Cahier des charges, avancement, décisions techniques, procédures de test, protocole, messages audio, synchronisation, licences. |

## Confidentialité

Aucune donnée ne quitte le téléphone sans action explicite : variante `offline` sans permission réseau ; base chiffrée (SQLCipher, clé protégée par Android Keystore) ; aucune photo hors mode recherche ; sauvegarde cloud Android désactivée ; télémétrie d'ONNX Runtime et de MediaPipe neutralisée (voir [docs/DECISIONS.md](docs/DECISIONS.md)).

## Licences

Code proposé sous Apache 2.0 (à confirmer par l'encadreur). Dépendances uniquement Apache 2.0 / MIT / BSD + ARCore : [docs/THIRD_PARTY_LICENSES.md](docs/THIRD_PARTY_LICENSES.md), audit automatique `research/scripts/license_audit.py`.
