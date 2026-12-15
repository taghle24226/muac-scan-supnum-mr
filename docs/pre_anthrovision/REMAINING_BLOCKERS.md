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
| 5b | ONNX Runtime iOS, sans désactiver la vérification des certificats | **BLOCKED** | §1 ci-dessous |
| 6 | Protocole d'essais physiques | PASS (rédigé) ; NOT TESTED (essais) | `PHYSICAL_TEST_PROTOCOL.md` |
| 7 | Préparation AnthroVision | PASS (outils et tests) | `ANTHROVISION_DATASET_REQUIREMENTS.md` |
| 8 | Pipelines d'entraînement | DeepLabV3 PASS (synthétique) ; RTMPose, PP-LiteSeg et EdgeSAM BLOCKED | `PEDIATRIC_TRAINING_PIPELINE.md` |
| 9 | Finalisation Android/iOS | partiel | `ANDROID_IOS_TEST_MATRIX.md` ; capture réelle NOT TESTED |
| 10 | 9 livrables | PASS | ce dossier |

Tests Python (`research/.venv`, Python 3.15) : 41 PASS. `test_training.py` a aussi été lancé avec Python 3.12 et
onnxruntime : 4 PASS. Sous Python 3.15, onnxruntime n'existe pas encore, donc la comparaison ONNX y est sautée.

## 1. ONNX Runtime iOS (segmentation sur iPhone) — BLOCKED

Constats du 15/12/2026 :
- Le pod officiel `onnxruntime-objc` 1.30.0 télécharge
  `https://download.onnxruntime.ai/pod-archive-onnxruntime-objc-1.30.0.zip`.
- Ce serveur présente un certificat TLS pour `CN=*.azureedge.net`, qui ne correspond pas au nom du site. Le
  téléchargement est donc refusé, à juste titre.
- L'origine Azure répond 404. La version v1.32.0 sur GitHub ne publie aucun fichier iOS, et le dépôt
  `microsoft/onnxruntime-swift-package-manager` répond 404.
- **Nous n'avons pas désactivé la vérification des certificats.**

Solution officielle préparée, **pas encore exécutée** car elle demande l'accord de l'équipe : compiler les pods
depuis les sources (plus d'une heure) avec
`tools/ci_build/github/apple/build_and_assemble_apple_pods.py`. Ce qui est en place :
- sources v1.32.0 dans `~/Documents/ort-build/src` ;
- réglages `~/Documents/ort-build/muac_ios_settings.json` : iphoneos arm64 et simulateur arm64, CoreML, XNNPACK,
  iOS 16 minimum ;
- cmake 4.5.1 installé.

Ensuite, dans le Podfile : `pod 'onnxruntime-objc', :path => '…/pods/onnxruntime-objc'` et
`pod 'onnxruntime-c', :path => '…/pods/onnxruntime-c'`. Puis `pod install` et `xcodebuild`, et l'écran **Modèles
d'IA** doit afficher une durée pour MobileSAM.

Autre piste : exporter MobileSAM en Core ML, sans ONNX Runtime. Le modèle reste le même, mais c'est un autre
moteur d'exécution : il faudrait refaire le test de parité des masques.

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
