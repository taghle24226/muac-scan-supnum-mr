# Finalisation technique avant AnthroVision (mise à jour 16/12/2026)

Aucune donnée pédiatrique n'a été utilisée. **Aucun modèle n'est validé chez l'enfant. L'application n'est pas prête
pour un usage médical.** Aucun test n'a été fait sur un téléphone physique.

**Nouveau (16/12/2026)** : l'écran de capture « ArUco autonome (expérimental) », sans ARCore ni ARKit, est dans
l'app Android et iPhone. On le choisit dans **Paramètres** ; s'il n'est pas utilisable, la raison est affichée.

**Commencer par** [FINAL_TECHNICAL_READINESS.md](FINAL_TECHNICAL_READINESS.md) : état PASS / FAIL / BLOCKED / NOT TESTED
de chaque fonction, et la liste de ce qui demande une action humaine.

| Livrable | Contenu |
|---|---|
| [FINAL_TECHNICAL_READINESS.md](FINAL_TECHNICAL_READINESS.md) | bilan final, preuves, commandes, limites, tâches humaines |
| [REMAINING_BLOCKERS.md](REMAINING_BLOCKERS.md) | ce qui bloque encore, et pourquoi |
| [ANDROID_IOS_TEST_MATRIX.md](ANDROID_IOS_TEST_MATRIX.md) | ce qui a été vérifié, et comment |
| [MOBILE_MEMORY_OPTIMIZATION.md](MOBILE_MEMORY_OPTIMIZATION.md) | mémoire de MobileSAM, optimisations, protocole Instruments |
| [ORT_IOS_BUILD_GUIDE.md](ORT_IOS_BUILD_GUIDE.md) | compilation reproductible d'ONNX Runtime iOS, sans télémétrie |
| [ARUCO_STANDALONE_REPORT.md](ARUCO_STANDALONE_REPORT.md) | mode ArUco autonome sans ARCore/ARKit : méthode, écran Android et iPhone, contrôles, limites (expérimental, jamais essayé sur téléphone) |
| [REAL_DEVICE_INSTALLATION_GUIDE.md](REAL_DEVICE_INSTALLATION_GUIDE.md) | installer l'APK Android et l'app iPhone, premiers tests |
| [PHYSICAL_TEST_PROTOCOL.md](PHYSICAL_TEST_PROTOCOL.md) | essais sur objets, pilote, faisabilité (pas une validation clinique) |
| [PHYSICAL_TEST_PILOT.csv](PHYSICAL_TEST_PILOT.csv) / [PHYSICAL_TEST_CAMPAIGN.csv](PHYSICAL_TEST_CAMPAIGN.csv) | 40 et 720 lignes à remplir sur place (résultats vides) |
| [AUDIO_INVENTORY.csv](AUDIO_INVENTORY.csv) / [AUDIO_RECORDING_GUIDE.md](AUDIO_RECORDING_GUIDE.md) | 125 enregistrements attendus, guide pour les enregistreurs |
| [MODEL_SELECTION_REPORT.md](MODEL_SELECTION_REPORT.md) | références conservées, candidats, licences |
| [M7_INTEGRATION_AUDIT.md](M7_INTEGRATION_AUDIT.md) | reproduction des simulations de M7, correspondance avec le code |
| [POSE_BENCHMARK.csv](POSE_BENCHMARK.csv) / [SEGMENTATION_BENCHMARK.csv](SEGMENTATION_BENCHMARK.csv) | formats des benchmarks (précision NOT TESTED) |
| [ANTHROVISION_DATASET_REQUIREMENTS.md](ANTHROVISION_DATASET_REQUIREMENTS.md) | audit du jeu de données, paquet d'annotation |
| [PEDIATRIC_TRAINING_PIPELINE.md](PEDIATRIC_TRAINING_PIPELINE.md) | entraînement DeepLabV3 MobileNetV3, export ONNX |

Dans les CSV, les lignes `DEMO_SYNTHETIC_DO_NOT_REPORT` ne servent qu'à vérifier les calculs : ne jamais les citer.
`preuves/` contient les sorties brutes (parité MobileSAM, mémoire, Monte Carlo ArUco, captures d'écran, etc.).
