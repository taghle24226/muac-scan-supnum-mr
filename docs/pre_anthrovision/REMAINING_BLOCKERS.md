# REMAINING_BLOCKERS — Ce qui empêche d'aller plus loin

L'application **n'est pas prête pour un usage médical**. Aucun modèle n'est validé chez l'enfant.

## 0. Bilan des tâches demandées

| # | Tâche | Statut | Preuve ou raison |
|---|---|---|---|
| 1 | Décisions scientifiques appliquées (références conservées, candidats préparés) | PASS | `MODEL_SELECTION_REPORT.md`, `ModelCatalog` Kotlin et Swift |
| 2 | Analyse M7 et reproduction des simulations | PASS | `M7_INTEGRATION_AUDIT.md`, `preuves/m7_reproduction_comparaison.txt` |
| 3 | Interfaces IA interchangeables et écran de diagnostic | PASS (Android et iOS) | tests, captures dans `preuves/` |
| 4 | Benchmark pose : scripts et format | PASS (scripts) ; NOT TESTED (données) | `research/scripts/pose_benchmark.py`, `POSE_BENCHMARK.csv` |
| 5 | Benchmark segmentation : scripts et format | PASS (scripts) ; NOT TESTED (données) ; EdgeSAM BLOCKED | `SEGMENTATION_BENCHMARK.csv` |
| 5b | ONNX Runtime iOS, sans désactiver la vérification des certificats | **PASS sur simulateur** ; iPhone physique NOT TESTED | §1 ci-dessous, `preuves/sam_parity_*` |
| 6 | Protocole d'essais physiques | PASS (rédigé) ; NOT TESTED (essais) | `PHYSICAL_TEST_PROTOCOL.md` |
| 7 | Préparation AnthroVision | PASS (outils et tests) | `ANTHROVISION_DATASET_REQUIREMENTS.md` |
| 8 | Pipelines d'entraînement | DeepLabV3 PASS (synthétique) ; RTMPose, PP-LiteSeg et EdgeSAM BLOCKED | `PEDIATRIC_TRAINING_PIPELINE.md` |
| 9 | Finalisation Android/iOS | partiel | `ANDROID_IOS_TEST_MATRIX.md` ; capture réelle NOT TESTED |
| 10 | 9 livrables | PASS | ce dossier |

Tests Python (`research/.venv`, Python 3.15) : 41 PASS. `test_training.py` a aussi été lancé avec Python 3.12 et
onnxruntime : 4 PASS. Sous Python 3.15, onnxruntime n'existe pas encore, donc la comparaison ONNX y est sautée.
Parité MobileSAM (`research/scripts/sam_parity.py`, Python 3.12) : PASS, 10 images.

Non-régression (15/12/2026, après l'intégration d'ONNX Runtime iOS) : **les 309 tests de référence passent**
(Android 191 + 2 + 8, Swift MuacCore 59, UI iOS 8, Python 41). S'y ajoutent : parité MobileSAM iOS (1),
tests instrumentés Android sur émulateur (20, dont la parité MobileSAM), `test_training.py` sous Python 3.12 (4).

## 1. ONNX Runtime iOS (segmentation sur iPhone) — PASS sur simulateur, iPhone physique NOT TESTED

**Pourquoi il a fallu compiler.** Le pod officiel `onnxruntime-objc` télécharge
`https://download.onnxruntime.ai/pod-archive-onnxruntime-objc-1.30.0.zip`. Le 15/12/2026, ce serveur présentait un
certificat TLS pour `CN=*.azureedge.net` (mauvais nom) : le téléchargement est refusé, à juste titre. **La
vérification des certificats n'a jamais été désactivée.**

**Ce qui a été fait (15/12/2026).**
- Compilation d'ONNX Runtime **1.32.0** depuis les sources officielles (tag v1.32.0, sources non modifiées) avec
  `tools/ci_build/github/apple/build_and_assemble_apple_pods.py`. Réglages versionnés dans
  `ios/scripts/ort/ort_ios_build_settings.json` : iPhone arm64 et simulateur arm64, CoreML, XNNPACK, iOS 16 minimum,
  `--no_telemetry`, `CMAKE_POLICY_VERSION_MINIMUM=3.5` (exigé par cmake 4 pour une dépendance, psimd).
- Une seule compilation à la fois. Résultat : `BUILD SUCCEEDED` pour les deux architectures, `exit=0`.
- **Télémétrie : désactivée et vérifiée.** Le journal contient `-Donnxruntime_USE_TELEMETRY=OFF`. Les deux
  `CMakeCache.txt` (iphoneos et iphonesimulator) contiennent `onnxruntime_USE_TELEMETRY:BOOL=OFF`. Les binaires
  ne contiennent aucune adresse de télémétrie Microsoft (`events.data.microsoft.com`, `vortex`, `aria`, 1DS : 0).
  Sans `--no_telemetry`, la compilation par défaut active la télémétrie 1DS.
- Intégration : `ios/Podfile` pointe vers les pods compilés (`MUAC_ORT_PODS`, par défaut `../../ort-build/pods`,
  chemin relatif). L'app compile pour le simulateur **et** pour l'iPhone (arm64, sans signature).
- Corrections faites à cette occasion, sans toucher aux modèles, seuils ou design :
  - `SamSegmenter.swift` : conflit de nom (`tensor`) ; recherche des `.onnx` dans le dossier `models/` de l'app
    (ils n'étaient jamais trouvés) ; `autoreleasepool` autour de chaque segmentation (sans lui, +32 Mo par image) ;
  - `ModelDiagnosticScreen.swift` : même correction pour la taille des fichiers ;
  - simulateur x86_64 exclu (la tranche simulateur d'ONNX Runtime est arm64 : Mac Apple Silicon requis) ;
  - cible de tests unitaires iOS `MuacScanTests` (sans charger MediaPipe deux fois).

**Preuves : mêmes 10 images de référence, mêmes points et boîte, mêmes seuils que les tests Android.**

| Plateforme | Exécution | IoU brut min vs PyTorch | IoU nettoyé min | Encodeur (médiane) | Décodeur | Mémoire |
|---|---|---|---|---|---|---|
| Python (Mac) | onnxruntime 1.32.0 CPU | 0,9989 | 0,9997 | 281 ms | 21 ms | ≈ 1 Go (pic du processus) |
| Android, JVM du Mac | onnxruntime-java 1.32.0 | 0,9989 | 0,9997 | 218 ms | 17 ms | — |
| Android, **émulateur** arm64 | onnxruntime-android 1.32.0, XNNPACK | 0,9989 | 0,9997 | 5562 ms | 430 ms | — |
| iOS, **simulateur** iPhone 18 Pro | ONNX Runtime compilé, CPU | 0,9989 | 0,9997 | 439 ms | 33 ms | ≈ 720 Mo, stable |

- Les quatre exécutions donnent le même IoU, image par image, à 4 décimales. Écart maximal de score entre
  plateformes : 0,0005. Seuils des tests : IoU brut > 0,99 (T3.4), nettoyé > 0,95 (T3.5).
- Tenseurs vérifiés : encodeur `image` [1,3,1024,1024] → `image_embeddings` [1,256,64,64] ; décodeur
  `point_coords` [1,N,2], `point_labels` [1,N], `mask_input` [1,1,256,256], `has_mask_input` [1],
  `orig_im_size` [2] → `masks` [1,4,H,W], `iou_predictions` [1,4].
- Fichiers : `preuves/sam_parity_cross_platform.csv` (tableau complet) et les journaux
  `sam_parity_python.csv`, `sam_parity_android_jvm.log`, `sam_parity_android_emulator.log`,
  `sam_parity_ios_simulator.log`.
- Les durées sur émulateur et simulateur **ne disent rien** de la vitesse sur téléphone (l'émulateur Android est
  très lent et irrégulier ; le simulateur iOS utilise le processeur du Mac).

**Ce qui reste.**
- **iPhone physique : NOT TESTED** (aucun iPhone disponible). À faire : installer l'app, écran **Outils → Modèles
  d'IA**, exporter le CSV ; une mesure complète ; noter la latence et la mémoire.
- **Mémoire** : environ 720 Mo pendant la segmentation sur le simulateur (même ordre de grandeur en Python : la
  mémoire de travail de l'encodeur 1024×1024). C'est beaucoup pour un iPhone d'entrée de gamme : à mesurer sur
  appareil (Instruments). Pistes si nécessaire : désactiver l'arène mémoire, ou fermer les sessions après la mesure.
- **Pods non versionnés** (98 Mo) : chaque Mac de l'équipe doit recompiler (environ 1 h) avec
  `ios/scripts/ort/ort_ios_build_settings.json`, ou récupérer le dossier `ort-build/pods` par un canal interne. Quand le
  pod officiel sera de nouveau téléchargeable, on pourra y revenir ; il faudra alors revérifier la télémétrie.
- Mac Intel : le simulateur n'est plus supporté (arm64 seulement).

## 2. Licences

- **RTMPose** : la licence des poids n'est pas publiée. M5 doit écrire aux auteurs d'OpenMMLab, ou trouver une
  mention officielle. Tant que ce n'est pas fait : rien de téléchargé, statut CANDIDATE_LICENCE_PENDING.
- **EdgeSAM** : S-Lab License 1.0, non commerciale. MUAC-Scan est gratuit, mais destiné à un déploiement par des
  ONG ou l'État : il faut une **permission écrite** des auteurs. Sinon EdgeSAM est abandonné et MobileSAM reste.

## 3. Données

- AnthroVision n'est pas reçu. La checklist (licence, DUA, éthique, consentement) n'est pas signée.
- `Contrat_M5_provisoire.json` : tous les champs sont à `null` (tolérances, définition de la largeur).
- Sans ces deux éléments : pas de benchmark de précision, pas d'entraînement réel, pas de calibration α/β.

## 4. Matériel

- Aucun téléphone physique dans cette session. Restent à faire : capture réelle, ARCore/ARKit, carte ArUco, hors
  ligne, audio, énergie et latence réelle. Matrice dans `ANDROID_IOS_TEST_MATRIX.md` §4.
- Il faut fabriquer les objets du protocole physique.

## 5. ArUco sans ARCore/ARKit — NOT DONE (analyse)

Aujourd'hui, le mode carte utilise ARCore/ARKit pour deux choses :
- les images de la caméra et leurs intrinsèques ;
- l'angle θ de chaque vue autour du bras, nécessaire à l'ellipse multivue.

Pour s'en passer, il faudrait :
1. la caméra par CameraX / AVFoundation, avec les intrinsèques (`LENS_INTRINSIC_CALIBRATION`, et sur iOS
   `cameraIntrinsicMatrixDeliveryEnabled`) ;
2. la pose de la carte par `solvePnP` sur les 4 coins du marqueur à chaque image, d'où θ ;
3. de nouveaux tests de parité, puis la série B du protocole physique.

C'est un nouveau chemin de capture, qui ne peut pas être validé sans téléphone et sans caméra : il n'a pas été
écrit, pour ne pas livrer du code jamais vérifié. Ce serait utile pour les téléphones sans ARCore.

## 6. Traductions

19 textes n'ont pas de traduction arabe (`app_name`, `diag_*`, …). Ils l'étaient déjà avant cette session ; ils
s'affichent en français. Il faut une relecture par un arabophone de l'équipe.

## 7. Divers

- Les pods MediaPipe CocoaPods sont marqués « deprecated » au profit de Swift Package Manager. Ils fonctionnent
  aujourd'hui ; il faudra prévoir la migration.
- Après chaque `xcodegen generate`, il faut relancer `pod install` (avec `LANG=en_US.UTF-8`). Sinon MediaPipe
  disparaît du projet : l'écran de diagnostic l'affiche alors comme absent.

## 4. Point d'attention tests Android sur émulateur

Lors du passage complet des tests instrumentés (20 tests), `UiTest.normalResultWithoutTapeCheck` a échoué une fois :
l'activité ne s'est pas fermée en 300 s, pendant que l'émulateur était saturé (un encodage MobileSAM a pris 128 s au
même moment). Relancé seul, `UiTest` passe 12/12. Probablement une lenteur de l'émulateur, pas un défaut de
l'app ; à surveiller sur téléphone réel.
