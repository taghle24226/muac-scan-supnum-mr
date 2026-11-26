# MUAC-Scan

Application Android de mesure du périmètre brachial (MUAC) des enfants de 6 à 59 mois, sans contact et sans carte de référence, grâce aux capteurs du téléphone (ARCore Depth), à MediaPipe et à MobileSAM. Fonctionne entièrement hors ligne.

Projet de l'Institut Supérieur du Numérique (SupNum), Nouakchott, Mauritanie.

> ⚠️ Outil de dépistage **en cours de validation**. Il ne remplace pas le jugement d'un professionnel de santé ni la mesure au ruban MUAC officiel.

## Contenu du dépôt

| Dossier | Contenu |
| --- | --- |
| `android/core` | Module Kotlin pur : géométrie, conversion d'échelle, ajustement d'ellipse, contrôle qualité, correction, classification OMS, machine à états de capture. Testé avec JUnit 5. |
| `android/app` | Application Android (Jetpack Compose, ARCore, MediaPipe, ONNX Runtime, OpenCV, Room + SQLCipher). |
| `research/` | Notebooks Python (prototypes, export ONNX, calibration, évaluation) et scripts. |
| `docs/` | Cahier des charges (`SPEC.md`), avancement, décisions, procédures de test, protocole de mesure, licences. |

## Prérequis

- JDK 17 ou plus récent ; Android SDK (plateforme récente) ; `ANDROID_HOME` défini ou `android/local.properties` avec `sdk.dir=...`.
- Python 3.10+ pour `research/`.

## Compiler et tester

```bash
cd android
./gradlew :core:test            # tests unitaires du module core
./gradlew :core:koverHtmlReport # couverture (rapport dans core/build/reports/kover)
./gradlew assembleOfflineDebug  # APK hors ligne (sans permission INTERNET)
```

## Carte ArUco (mode de secours)

```bash
pip install -r research/requirements.txt
python research/scripts/generate_aruco_card.py --out docs/carte_aruco_50mm.pdf
```

Imprimer **à 100 %** (sans « ajuster à la page ») et vérifier la règle de contrôle avec une vraie règle.

## Licences

Code proposé sous Apache 2.0 (à confirmer par l'encadreur). Dépendances : voir `docs/THIRD_PARTY_LICENSES.md`. Aucune dépendance AGPL, GPL ou non commerciale.
