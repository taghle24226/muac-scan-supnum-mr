# MODEL_SELECTION_REPORT — Modèles de vision : références, candidats, décision provisoire

Date : 15/12/2026. **Aucun modèle n'est validé chez l'enfant.** L'application n'est pas prête pour un usage
médical. Rien n'a été remplacé : les références restent celles du parcours normal.

## 1. Décision provisoire

| Rôle | Référence (parcours normal) | Candidats | Décision |
|---|---|---|---|
| Épaule / coude | **BlazePose Full** (Android), **Apple Vision** (iOS) | RTMPose-s/m/l Body8 | On garde les références. RTMPose est **CANDIDATE_LICENCE_PENDING** : licence des poids non publiée, rien de téléchargé. Le choix se fera sur `POSE_BENCHMARK.csv` (images enfants autorisées), pas sur l'AP COCO. |
| Contour du bras | **MobileSAM** (ONNX fp16) | EdgeSAM ; modèle pédiatrique à entraîner | On garde MobileSAM. EdgeSAM est **CANDIDATE_LICENCE_BLOCKED** : S-Lab License 1.0, non commerciale sans permission écrite des auteurs. |
| Manche / vêtements | **MediaPipe Selfie Multiclass 256** | détecteur pédiatrique à entraîner | On garde la référence. |
| Géométrie | Ellipse multivue de MuacCore | — | Géométrie principale provisoire, inchangée (voir `M7_INTEGRATION_AUDIT.md`). |

Le catalogue de code reprend exactement ces statuts :
- `android/core/.../models/ModelCatalog.kt` et `ios/MuacCore/.../ModelCatalog.swift` ;
- la parité est vérifiée par `research/scripts/check_model_catalog.py` : « 10 models, catalogues identical » ;
- un modèle qui n'est pas **REFERENCE** ne peut pas être instancié : `runnable = false`, vérifié par des tests sur
  les deux plateformes.

## 2. Licences — état vérifié

| Modèle | Code | Poids | Statut |
|---|---|---|---|
| BlazePose (MediaPipe) | Apache-2.0 | Apache-2.0 (model card) | OK |
| Apple Vision | SDK système | — | OK |
| MobileSAM | Apache-2.0 | Apache-2.0 | OK (déjà dans le dépôt) |
| Selfie Multiclass | Apache-2.0 | Apache-2.0 | OK |
| RTMPose (MMPose) | Apache-2.0 | **non indiqué** dans le README MMPose | BLOCKED (M5) |
| EdgeSAM | S-Lab License 1.0 (non commerciale) | non indiqué | BLOCKED (permission écrite requise) |
| DeepLabV3 MobileNetV3 (torchvision) | BSD-3 | nos propres poids, entraînés sans pré-entraînement téléchargé | OK |
| PP-LiteSeg (PaddleSeg) | Apache-2.0 | aucun poids téléchargé | OK, mais environnement Paddle absent |

## 3. Mesures disponibles aujourd'hui (vitesse et mémoire seulement)

Elles viennent de l'écran **Outils → Modèles d'IA (diagnostic)**, sur une image synthétique 720×960 :
- pose et vêtements : médiane de 5 essais ;
- SAM : médiane de 3 essais.

Ce ne sont **pas** des téléphones réels.

| Plateforme | Modèle | Médiane | Mémoire | Remarque |
|---|---|---|---|---|
| Émulateur Android (Medium Phone API 37, Mac Apple Silicon) | BlazePose Full | 8 ms | +61 Mo | sous-estimé : pas de personne dans l'image |
| idem | Selfie Multiclass | 127 ms | +79 Mo | |
| idem | MobileSAM | 1614 ms (encodeur ≈ 1200, décodeur 72, post-traitement ≈ 300) | +770 Mo | à mesurer sur Tecno, Infinix ou Samsung A |
| Simulateur iOS (iPhone 18 Pro) | Apple Vision | 36 ms | +1 Mo | |
| idem | Selfie Multiclass | 390 ms | +20 Mo | simulateur, pas de Neural Engine |
| idem | MobileSAM | ≈ 470 ms (encodeur ≈ 440, décodeur ≈ 33) | ≈ 720 Mo (total) | ONNX Runtime compilé depuis les sources ; parité avec Android et Python : IoU identiques (`REMAINING_BLOCKERS.md` §1) |

## 4. Règles pour décider plus tard (à appliquer sur données autorisées)

**Pose.** RTMPose ne remplace BlazePose ou Apple Vision que si tout ceci est vrai sur le jeu de test enfant
(découpage par enfant) :
- (a) l'erreur absolue au point M (p95, en mm) baisse d'au moins 20 % ;
- (b) l'impact MUAC p95 baisse ;
- (c) le taux de refus n'augmente pas de plus de 2 points ;
- (d) la latence totale (détecteur + RTMPose) reste sous 150 ms sur le téléphone le moins cher de la matrice ;
- (e) la licence des poids est confirmée par écrit.

**Segmentation.** EdgeSAM n'est adopté provisoirement que :
- si le gain est significatif : IoU +0,02 avec un intervalle de confiance bootstrap 95 % au-dessus de 0, **et**
  impact périmètre p95 en baisse, **et** latence au moins 30 % plus courte ;
- **et** si la permission écrite des auteurs est obtenue.

Sinon, MobileSAM reste. Le modèle pédiatrique entraîné doit passer les mêmes critères que MobileSAM.

**Statistiques.** Tests appariés (mêmes images) : Wilcoxon sur les erreurs absolues, et bootstrap par enfant
(pas par image).

## 5. Ce qui est prêt

- Interfaces interchangeables `PoseEstimator`, `ArmSegmenter` et `ClothingDetector` sur Android et iOS. Le
  parcours normal utilise `VisionModels.reference`.
- Écran de diagnostic réservé à l'équipe, sur les deux plateformes : versions, licences, fichiers, test de vitesse,
  export CSV.
- Scripts de benchmark : `research/scripts/pose_benchmark.py` et `segmentation_benchmark.py`.
- Pipeline d'entraînement : `research/training/` (voir `PEDIATRIC_TRAINING_PIPELINE.md`).
