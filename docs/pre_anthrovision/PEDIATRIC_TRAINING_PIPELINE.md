# PEDIATRIC_TRAINING_PIPELINE — Entraînement des modèles pédiatriques

Règles :
- données synthétiques, ou données autorisées (checklist signée) seulement ;
- aucun poids pré-entraîné téléchargé ;
- aucun résultat pédiatrique inventé.

Les chiffres ci-dessous viennent de données **synthétiques** : ils prouvent que le pipeline fonctionne, pas que le
modèle marche chez l'enfant.

## 1. État par modèle

| Modèle | Fichiers | Statut | Preuve |
|---|---|---|---|
| DeepLabV3 (ASPP) + MobileNetV3-Large, torchvision, 2 classes | `research/training/train_segmentation.py`, `seg_data.py` | **PASS (pipeline)** : entraînement, évaluation, export ONNX et contrôle ONNX Runtime | `preuves/train_demo_metrics.json` ; `research/tests/test_training.py` (4 PASS) |
| RTMPose-s/m/l (fine-tuning MMPose) | `research/training/make_rtmpose_configs.py` → `rtmpose_{s,m,l}_pediatric.py` | **BLOCKED** : licence des poids non confirmée, MMPose non installé | Les configs générées sont du Python valide (test PASS) |
| PP-LiteSeg STDC1 | `research/training/configs/pp_liteseg_stdc1_arm.yml` | **BLOCKED** : environnement PaddleSeg absent | Config écrite, non exécutée |
| EdgeSAM / MobileSAM (fine-tuning) | — | **BLOCKED** : EdgeSAM sous licence non commerciale. Un fine-tuning de MobileSAM (Apache-2.0) est possible, mais n'a pas de sens sans masques autorisés | — |

## 2. Résultat du pipeline DeepLabV3 sur données synthétiques (15/12/2026)

Commande (Python 3.12 avec torch 2.15 et onnxruntime 1.32, GPU du Mac via MPS) :

```bash
python research/training/train_segmentation.py --synthetic --epochs 12 --n-train 128 --out <dossier>
```

Résultats :
- **Perte d'entraînement** : de 1,14 à 0,085 en 12 époques.
- **Validation (16 images synthétiques)** : IoU 0,89, Dice 0,94. Ce sont des données synthétiques : **ne pas
  rapporter comme une précision**.
- **Export ONNX** (opset 17, entrée 1×3×256×256) :
  - 44 Mo en fp32 ;
  - 11,0 M paramètres ;
  - comparaison ONNX Runtime et PyTorch : écart relatif max 2,1e-6, accord des masques 100 %
    (`preuves/train_demo_metrics.json`).

Bug trouvé et corrigé pendant ce travail. Le MobileNetV3 de torchvision règle la BatchNorm avec un momentum de
0,01 : après un entraînement court, ses statistiques restaient celles de l'initialisation. Résultat : IoU 0 alors
que la perte baissait. Correction : `recalibrate_bn`, qui ré-estime ces statistiques avant l'évaluation et l'export.
C'est à garder pour les vrais entraînements.

## 3. Lancer un vrai entraînement (quand les données seront autorisées)

1. `anthrovision.py prepare` (checklist signée), puis `manifest.csv` avec les colonnes `image_path`, `mask_path`
   et `split` (découpage par enfant).
2. Segmentation :
   ```bash
   python research/training/train_segmentation.py --manifest prepared/manifest.csv --checklist checklist.json \
       --epochs 60 --out research/output/seg_run1
   ```
   `--init-checkpoint` est optionnel : un fichier **local** de poids dont la licence a été vérifiée.
3. Pose :
   ```bash
   python research/training/make_rtmpose_configs.py --coco-dir prepared/coco --weights-dir weights/rtmpose
   ```
   Ensuite, dans un environnement MMPose : `tools/train.py`, puis l'export ONNX par MMDeploy. Le détecteur de
   personne fait partie du coût : il faut mesurer la latence totale.
4. Évaluer **avec nos métriques**, pas seulement l'AP COCO ni l'IoU :
   - `pose_benchmark.py` : erreur au point M en mm, impact MUAC ;
   - `segmentation_benchmark.py` : largeur à M, impact sur le périmètre.

## 4. Intégration mobile d'un modèle entraîné (checklist)

1. **Optimisation** : réduire en fp16 (onnxconverter-common) ou quantifier en int8 dynamique. Puis vérifier
   `mask_agreement` ≥ 0,99 contre le modèle fp32.
2. **Fichiers** : mettre le `.onnx` dans `android/app/src/main/assets/models/` et dans les ressources iOS.
3. **Code** : créer une classe qui implémente `ArmSegmenter` (Android `vision/VisionModels.kt`, iOS
   `Services/VisionModels.swift`) et l'ajouter à la fabrique `VisionModels.armSegmenter`.
4. **Catalogue** : mettre l'entrée `pediatric_arm_segmenter` de `ModelCatalog` (Kotlin **et** Swift) à jour :
   version, fichiers, licence. Puis lancer `python3 research/scripts/check_model_catalog.py`.
5. **Statut** : il reste `PLANNED` ou candidat tant qu'il n'a pas passé `SEGMENTATION_BENCHMARK.csv` sur le lot de
   test enfant **et** les essais physiques. Seul un statut `REFERENCE` le rend utilisable, et l'écran
   **Outils → Modèles d'IA** permet de mesurer sa vitesse sur chaque téléphone.
6. **Prétraitement** : il doit être identique sur Python, Kotlin et Swift (normalisation ImageNet, redimensionnement
   256). Ajouter un test de parité sur 3 images fixes, sur le modèle de celui de MobileSAM : Python
   (`research/scripts/sam_parity.py`), Android (`SamOnnxSegmenterTest`, `SamParityInstrumentedTest`) et iOS
   (`ios/MuacApp/Tests/SamParityTests.swift`).
7. **iOS** : ONNX Runtime 1.32.0 est disponible sur iOS depuis le 15/12/2026 (compilé depuis les sources, voir
   `REMAINING_BLOCKERS.md` §1). Un modèle exporté en ONNX tourne donc avec le même moteur sur les deux plateformes.
