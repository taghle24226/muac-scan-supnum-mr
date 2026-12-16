# FINAL_TECHNICAL_READINESS — État technique avant AnthroVision (16/12/2026, mise à jour : assurance qualité finale)

> **Mise à jour QA finale (16/12/2026)** : 446 tests lancés, 446 réussis ; 5 anomalies corrigées avec tests
> (retour système Android, fiche enfant iOS, test mémoire iOS, étiquette SIMULATION sur le résultat).
> Détail : `FINAL_QA_REPORT.md`, `NAVIGATION_AUDIT.md`, `FEATURE_COMPLETENESS_MATRIX.md`, `SECURITY_PRIVACY_AUDIT.md`.
> Les chiffres de la §1 ci-dessous sont ceux du passage précédent (gel 5decbb5).

**L'application n'est pas prête pour un usage médical.** Aucun modèle n'est validé chez l'enfant. Aucune mesure n'a
été faite sur un téléphone physique, sur un objet réel ou sur un enfant. Les PASS ci-dessous veulent dire : « la
commande a été lancée et le résultat a été vu », sur émulateur Android, simulateur iOS, JVM ou Python.

Légende : **PASS** vérifié ; **FAIL** vérifié et en échec ; **BLOCKED** impossible sans une action extérieure
(téléphone, autorisation, données) ; **NOT TESTED** possible mais pas encore fait.

## 1. Tests automatiques (passage final du 16/12/2026)

| Ensemble | Résultat | Statut |
|---|---|---|
| Android core / segmentation / app (unitaires) | 232 / 3 / 11 tests, 0 échec | PASS |
| Android instrumentés (émulateur arm64 API 37) | 29 tests, 0 échec (dont 8 pour l'écran ArUco autonome ; parité MobileSAM, UI, audio, migration, vision, base chiffrée) | PASS (émulateur) |
| Android lint | 0 erreur, 5 avertissements anciens | PASS |
| Swift MuacCore | 75 tests, 0 échec | PASS |
| App iOS (MobileSAM, mémoire, absence ORT, SIMULATION) | 14 tests, 0 échec | PASS (simulateur) |
| UI iOS | 9 tests, 0 échec | PASS (simulateur) |
| Python research | 65 tests, 0 échec | PASS |
| Pipeline d'entraînement (Python 3.12) | 4 tests, 0 échec | PASS (synthétique) |
| Parité de configuration et de catalogue | 115 / 48 valeurs, 10 modèles identiques | PASS |
| Parité ArUco autonome Python / Kotlin / Swift | 15 cas identiques | PASS (simulé) |
| Les 309 tests de référence du 15/12/2026 | tous présents, tous passent | PASS |

Commandes exactes : `ANDROID_IOS_TEST_MATRIX.md` §1.

## 2. Fonctions de l'application

| Fonction | Android | iOS | Preuve / limite |
|---|---|---|---|
| Français | PASS (émul.) | PASS (simul.) | `UiTest`, `testFullSimulatedFlowFrench` |
| Arabe, de droite à gauche | PASS (émul.) | PASS (simul.) | `arabicIsRightToLeft`, `testFullSimulatedFlowArabic` ; 0 texte arabe manquant ; relecture arabophone recommandée |
| Fiche enfant | PASS (émul.) | PASS (simul.) | `ageOutsideRangeWarns`, parcours simulé |
| Consentement obligatoire | PASS (émul.) | PASS (simul.) | `consentIsMandatory`, parcours simulé |
| Capture guidée (caméra réelle) | NOT TESTED | NOT TESTED | logique testée dans core (`CaptureStateMachine`, `ArmTargetGuide`) ; caméra : téléphone requis |
| Contrôle qualité | PASS (code) ; réel NOT TESTED | PASS (code) ; réel NOT TESTED | tests core qualité, `diagnosticPanelShowsBlockingCheck` |
| ARCore (profondeur, Android) | NOT TESTED | — | détection de compatibilité et raison affichée (PASS émul.) ; profondeur réelle : téléphone |
| ARKit (iPhone) | — | NOT TESTED | absence d'ARKit gérée (`testCaptureWithoutArKitShowsMessage`, PASS simul.) ; capture réelle : iPhone |
| Mode carte ArUco (avec ARCore/ARKit) | NOT TESTED | NOT TESTED | détecteur testé sur rendus synthétiques ; caméra requise |
| ArUco autonome : choix du mode et raisons | PASS (émul.) | PASS (simul.) | `settingsListTheModesWithReasons`, `testSettingsListModesWithReasons` (FR/AR) ; jamais choisi automatiquement |
| ArUco autonome : écran (consignes, compteurs, refus, interruption, FR/AR) | PASS (émul., états simulés) | NOT TESTED (compile ; pas de caméra au simulateur) | `StandaloneUiTest` 8/8 ; iOS : écran « indisponible » et textes testés |
| ArUco autonome : règles de capture et mesure | PASS (simulé) | PASS (simulé) | 15 tests Kotlin + 12 Swift (`ARUCO_STANDALONE_REPORT.md` §8) |
| ArUco autonome : capture réelle | BLOCKED | BLOCKED | caméra arrière de l'émulateur sans étalonnage, simulateur sans caméra : téléphone requis |
| Détection des vêtements (manche) | PASS (code) ; réel NOT TESTED | PASS (code) ; réel NOT TESTED | refus testés (`clothedArmIsRefused`) ; Selfie Multiclass sur vraies images : téléphone |
| Segmentation (MobileSAM) | PASS (émul.) | PASS (simul.) | parité MobileSAM sur l'appareil ; vitesse/mémoire réelles : téléphone |
| Œdème prioritaire sur le MUAC | PASS (émul.) | PASS (simul.) | `oedemaOverridesMuac` |
| Résultats expérimentaux, mesure douteuse jamais affichée | PASS (code) | PASS (code) | tests du pipeline (refus), `incompleteAssessment…` |
| Étiquette SIMULATION | PASS | PASS | `SimulationLabelTest` (3), `SimulationLabelTests` |
| Historique | PASS (émul.) | PASS (simul.) | `tapeEntryIsSaved`, `MigrationTest` (mesures gardées), `testRelaunchKeepsState` (historique après relance) |
| Export CSV | PASS (JVM) | PASS (simul.) | `ExportCacheTest`, `testResearchModeArchivesAndExports` |
| Export ZIP (recherche) | PASS (core) | PASS (simul.) | `IoTest` / `IoTests`, test UI recherche |
| Stockage chiffré | PASS (émul.) | PASS (simul.) | Android : `EncryptedDatabaseTest` (nouveau : fichier sans en-tête SQLite, valeur écrite introuvable en clair) ; iOS : archive de recherche chiffrée (test UI recherche) |
| Mode recherche | PASS (émul./JVM) | PASS (simul.) | test UI recherche |
| Écran diagnostic IA (Outils → Modèles d'IA) | PASS (émul.) | PASS (simul.) | captures `preuves/*_ecran_modeles*.png` |
| Permissions (caméra seule, pas d'Internet) | PASS (APK inspecté) | PASS (Info.plist) | `aapt2 dump permissions` |
| Hors ligne (mode avion) | PASS (code) ; mode avion NOT TESTED | PASS (code) ; mode avion NOT TESTED | APK reconstruit : caméra + vibration seulement (`aapt2`) ; aucun appel réseau dans la mesure ; vrai mode avion : téléphone |
| Gestion des erreurs (caméra, modèles, enregistrement) | PASS (émul.) | PASS (simul.) | interruption caméra, modèle absent (`MissingRuntimeTests`), échec d'enregistrement (`testSaveFailureOffersRetry`) |
| Messages audio enregistrés | BLOCKED | BLOCKED | 125 fichiers vides/absents (`AUDIO_INVENTORY.csv`) ; voix du téléphone en attendant |
| Synthèse vocale de secours | PASS (émul.) | PASS (simul.) | `AudioTest`, `testToolsAndVoiceCheck` |

## 3. Travaux techniques de cette phase

| Travail | Statut | Preuve |
|---|---|---|
| MobileSAM : mémoire de l'arène rendue (pic 782 → 451 Mo, repos 704 → 108 Mo, masques identiques) | PASS (simulateur) | `MOBILE_MEMORY_OPTIMIZATION.md`, `preuves/sam_memory_*` |
| MobileSAM : stabilité sur 8 captures (dérive 0,1 Mo) | PASS (simulateur) | `preuves/sam_memory_repeated_captures_ios_simulator.log` |
| MobileSAM : mémoire sur iPhone / Android physiques | NOT TESTED | protocole Instruments §5 |
| CoreML (Neural Engine) | FAIL (simulateur, ORT 1.32.0) | erreur de forme sur l'encodeur ; non utilisé |
| ONNX Runtime iOS reproductible, sans télémétrie, SHA-256 | PASS | `ORT_IOS_BUILD_GUIDE.md` |
| Absence d'ONNX Runtime signalée, mesure refusée | PASS | `MissingRuntimeTests`, `preuves/ios_sans_onnxruntime.log` |
| ArUco autonome : calcul, refus, parité 3 plateformes | PASS (simulé) | `ARUCO_STANDALONE_REPORT.md` |
| ArUco autonome : précision réelle | NOT TESTED | série B de la campagne |
| ArUco autonome : écran Android (Camera2) et iPhone (AVFoundation), choix du mode | PASS (émul./simul., compilation iPhone arm64) ; caméra réelle BLOCKED | `ARUCO_STANDALONE_REPORT.md` §8 |
| Traductions arabes manquantes (17) | PASS (ajoutées, lint OK) | relecture humaine à faire |
| Inventaire audio (125) et guide d'enregistrement | PASS | `AUDIO_INVENTORY.csv`, `AUDIO_RECORDING_GUIDE.md` |
| Test Android instable | analysé : panne du système de l'émulateur (service des paquets injoignable) ; blocages d'apps système observés sous charge ; cause exacte inconnue | `REMAINING_BLOCKERS.md` §8 |
| APK de recherche hors ligne | PASS (compilé, inspecté) ; installation NOT TESTED | `REAL_DEVICE_INSTALLATION_GUIDE.md` |
| Projet iPhone signable (équipe conservée), compilation arm64 | PASS ; signature réelle et installation NOT TESTED | idem |
| AnthroVision : préparation, paquet d'annotation, contrôle, blocage sans checklist | PASS (jeu synthétique) | `ANTHROVISION_DATASET_REQUIREMENTS.md` |
| Campagne métrologique : 720 lignes, pilote de 40, 4 analyses séparées | PASS (outils) ; mesures NOT TESTED | `PHYSICAL_TEST_PROTOCOL.md` §7 |
| DeepLabV3 MobileNetV3 (entraînement) | PASS (synthétique) ; réel BLOCKED | `PEDIATRIC_TRAINING_PIPELINE.md` |
| RTMPose, EdgeSAM | BLOCKED (licences) | rien téléchargé |

## 4. Ce qui demande une action humaine

### A. Terminé et réellement vérifié (logiciel)
Tout ce qui est PASS dans les §1 à §3 : tests automatiques Android, iOS, Swift, Python ; optimisation mémoire avec
masques identiques ; ORT iOS reproductible ; calcul ArUco autonome identique sur 3 plateformes ; traductions arabes ;
outils AnthroVision et campagne ; écran ArUco autonome Android et iPhone (tests d'écran, règles simulées) ; APK et projet iPhone compilés.

### B. Demande un téléphone physique ou du matériel
1. Installer l'APK sur un Android et l'app sur votre iPhone (`REAL_DEVICE_INSTALLATION_GUIDE.md`).
2. Mesurer la mémoire et la vitesse réelles de MobileSAM (Instruments, Android Profiler) ; réessayer CoreML.
3. Capture caméra réelle, ARCore/ARKit, mode carte, **ArUco autonome** (guide partie D), mode avion, audio, énergie.
4. Fabriquer les objets (115 / 125 mm, cylindres, ellipses, irrégulier), imprimer la carte, faire le **pilote** puis
   la campagne.
5. Relancer les tests instrumentés sur un vrai téléphone en gardant `adb logcat -b all` (test instable).

### C. Demande une autorisation, une licence ou une intervention humaine
1. (Fait : l'écran sans ARCore/ARKit est écrit, avec votre autorisation du 16/12/2026.)
2. Signature Apple : votre identifiant Apple dans Xcode (vous seul).
3. Licence RTMPose (auteurs OpenMMLab) ; permission écrite EdgeSAM.
4. Relecture arabe des 17 textes Diagnostic.
5. Traductions et enregistrements en hassaniya, pulaar, soninké, wolof par des locuteurs natifs ; validation des
   30 messages médicaux par un professionnel de santé (rétro-traduction).
6. Clé de signature de publication Android (si diffusion au-delà de l'équipe).

### D. Dépend d'AnthroVision, de l'entraînement et de la validation pédiatrique
1. Recevoir le jeu, signer la checklist (licence, accord d'utilisation, éthique, consentement, stockage).
2. `prepare`, puis `annotate` (repères, masques, MUAC de référence) et `check-annotations`.
3. Benchmarks de précision pose et segmentation ; entraînement DeepLabV3 MobileNetV3 réel.
4. Calibration α/β ; remplir `Contrat_M5_provisoire.json`.
5. Validation pédiatrique contre le ruban (personnel formé, comité d'éthique). Sans elle, aucun usage médical.
