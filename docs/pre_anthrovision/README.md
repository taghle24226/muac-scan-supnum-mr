# Finalisation technique avant AnthroVision (15/12/2026)

Aucune donnée pédiatrique n'a été utilisée. **Aucun modèle n'est validé chez l'enfant. L'application n'est pas prête
pour un usage médical.**

| Livrable | Contenu |
|---|---|
| [MODEL_SELECTION_REPORT.md](MODEL_SELECTION_REPORT.md) | références conservées, candidats, licences, règles de décision |
| [M7_INTEGRATION_AUDIT.md](M7_INTEGRATION_AUDIT.md) | reproduction des simulations de Noura, correspondance avec le code |
| [POSE_BENCHMARK.csv](POSE_BENCHMARK.csv) | état du benchmark pose (vitesse seulement ; précision NOT TESTED) |
| [SEGMENTATION_BENCHMARK.csv](SEGMENTATION_BENCHMARK.csv) | état du benchmark segmentation |
| [PHYSICAL_TEST_PROTOCOL.md](PHYSICAL_TEST_PROTOCOL.md) | essais sur objets 100–160 mm (pas une validation clinique) |
| [ANTHROVISION_DATASET_REQUIREMENTS.md](ANTHROVISION_DATASET_REQUIREMENTS.md) | audit du jeu de données et outils prêts |
| [PEDIATRIC_TRAINING_PIPELINE.md](PEDIATRIC_TRAINING_PIPELINE.md) | entraînement, export ONNX, intégration mobile |
| [ANDROID_IOS_TEST_MATRIX.md](ANDROID_IOS_TEST_MATRIX.md) | ce qui a été vérifié, et comment |
| [REMAINING_BLOCKERS.md](REMAINING_BLOCKERS.md) | bilan PASS / FAIL / BLOCKED / NOT TESTED et blocages |

Dans les CSV, les lignes `DEMO_SYNTHETIC_DO_NOT_REPORT` ne servent qu'à vérifier les calculs : ne jamais les citer.
`preuves/` contient les sorties brutes (comparaison M7, démos, métriques d'entraînement, captures d'écran, parité
MobileSAM Python / Android / iOS).

Mise à jour du 15/12/2026 : ONNX Runtime iOS est intégré (compilé depuis les sources officielles, télémétrie
désactivée). MobileSAM fonctionne sur le **simulateur** iOS avec les mêmes masques qu'Android et Python. Rien n'a
été testé sur un iPhone physique. Détails : `REMAINING_BLOCKERS.md` §1.
