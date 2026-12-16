# FEATURE_COMPLETENESS_MATRIX — Chaque fonction, chaque plateforme (16/12/2026)

**PASS** vérifié par un test ou une exécution (émulateur Android API 37, simulateur iPhone 18 Pro, JVM, Python) ;
**FAIL** vérifié en échec ; **BLOCKED** impossible sans téléphone, matériel ou autorisation ; **NOT TESTED** possible
mais pas fait. **Aucune ligne n'a été vérifiée sur un téléphone physique.** Aucun modèle n'est validé chez l'enfant.

## A. Interface et navigation

| Fonction | Android | iOS | Preuve |
|---|---|---|---|
| Premier lancement (langue, présentation, compatibilité) | PASS | PASS | `FlowBackTest`, tests UI iOS |
| Accueil (3 boutons) | PASS | PASS | `homeButtonsNavigate`, parcours UI iOS |
| Bouton système Retour sûr dans la mesure | PASS (**corrigé**) | sans objet | `FlowBackTest` 3/3 ; `NAVIGATION_AUDIT.md` N1, N2 |
| Fiche enfant : âge 0–120, sexe choisi, accord obligatoire | PASS | PASS (**corrigé**) | `consentIsMandatory`, `ageOutsideRangeWarns` ; `testCaptureWithoutArKitShowsMessage` (N3) |
| Consignes | PASS | PASS | parcours |
| Historique, compteurs-filtres | PASS (code) | PASS | `testRelaunchKeepsState` |
| Paramètres : langues, voix, mode de mesure | PASS | PASS | `settingsListTheModesWithReasons`, `testSettingsListModesWithReasons` |
| Mode recherche (PIN, activation, export) | PASS (code + JVM) ; écran NOT TESTED | PASS | `testResearchModeArchivesAndExports` |
| À propos | PASS (code) | PASS (code) | lecture |
| Outils : distance, test objet, captures de test | PASS (code) ; caméra BLOCKED | PASS (code) ; caméra BLOCKED | message « non compatible » testé |
| Diagnostic des modèles d'IA | PASS | PASS | `preuves/*_ecran_modeles*.png` |
| Mesure simulée (étiquette SIMULATION dans l'historique **et sur le résultat**, absente en release Android) | PASS (**corrigé**) | PASS (**corrigé**) | `SimulationLabelTest`, `SimulationLabelTests`, `simulatedResultIsLabelled`, parcours iOS |
| Français | PASS | PASS | parcours FR |
| Arabe, droite à gauche | PASS | PASS | `arabicIsRightToLeft`, `testFullSimulatedFlowArabic` ; relecture arabophone à faire |
| Mode sombre | sans objet : thème clair imposé | NOT TESTED (aucun thème imposé) | à vérifier sur iPhone |
| Orientation | portrait imposé | portrait imposé | manifeste, Info.plist |

## B. Mesure

| Fonction | Android | iOS | Preuve / limite |
|---|---|---|---|
| Capture guidée caméra réelle | BLOCKED | BLOCKED | téléphone requis ; logique testée (`CaptureStateMachine`) |
| ARCore / ARKit (profondeur, poses) | BLOCKED | BLOCKED | compatibilité détectée et expliquée (PASS) |
| Mode carte ArUco | BLOCKED | BLOCKED | détecteur testé sur rendus synthétiques |
| ArUco autonome : calcul et refus | PASS (simulé) | PASS (simulé) | parité 15 cas Python / Kotlin / Swift |
| ArUco autonome : écran | PASS (émul., états simulés) | NOT TESTED (pas de caméra au simulateur) | `StandaloneUiTest` 8/8 |
| ArUco autonome : capture réelle | BLOCKED | BLOCKED | émulateur sans étalonnage, simulateur sans caméra |
| BlazePose Full (Android) / Apple Vision (iOS) | PASS (image vide) ; réel BLOCKED | PASS (code) ; réel BLOCKED | `mediapipeRunsAndFindsNobodyInAnEmptyImage` |
| MobileSAM (ONNX Runtime) | PASS (parité PyTorch) | PASS (parité) | `onDeviceOnnxRuntimeReproducesPyTorchMasks`, tests app iOS |
| Selfie Multiclass (manche) | PASS (code) ; réel BLOCKED | PASS (code) ; réel BLOCKED | `clothedArmIsRefused` |
| Multivue, ellipse, MuacCore, incertitude | PASS | PASS | 232 tests core, 75 tests Swift, 65 tests Python |
| Contrôle qualité : mesure douteuse jamais affichée | PASS | PASS | tests de refus du pipeline |
| Erreur de modèle → refus, jamais d'estimation | PASS | PASS | `MissingRuntimeTests`, `everyFailureHasItsMessage` |
| Œdème prioritaire sur le MUAC | PASS | PASS | `oedemaOverridesMuac` |
| M7 (contrat d'intégration) préservé | PASS | PASS | `M7_INTEGRATION_AUDIT.md` |
| CoreML (Neural Engine) | — | FAIL (simulateur, ORT 1.32.0) | non utilisé ; à réessayer sur iPhone |

## C. Données et fiabilité

| Fonction | Android | iOS | Preuve |
|---|---|---|---|
| Enregistrement de la mesure (jamais perdue au Retour) | PASS | PASS | `FlowBackTest` (historique + 1), `testSaveFailureOffersRetry` |
| Échec d'enregistrement → Réessayer | PASS (code) | PASS | `testSaveFailureOffersRetry` |
| Base chiffrée | PASS | PASS | `databaseFileIsEncrypted` ; `completeFileProtection` |
| Export CSV | PASS (JVM) | PASS | `ExportCacheTest`, test UI recherche |
| Relance de l'app | PASS (base) | PASS | `MigrationTest`, `testRelaunchKeepsState` |
| Interruption de la caméra, annulation | PASS | PASS (code) | `interruptionAndCancelAreHandled` |
| Permission caméra refusée | PASS (code) : message, pas de mesure | PASS (code) | lecture |
| Mode avion | PASS (code) ; réel NOT TESTED | PASS (code) ; réel NOT TESTED | APK : caméra + vibration seulement |
| Suppression d'une mesure | absente (limite connue) | absente | désinstallation seulement |
| Audio enregistré | BLOCKED | BLOCKED | 125 fichiers à enregistrer (`AUDIO_INVENTORY.csv`) |
| Synthèse vocale de secours | PASS | PASS | `AudioTest`, `testToolsAndVoiceCheck` |

## D. Performance et mémoire

| Mesure | Résultat | Statut |
|---|---|---|
| MobileSAM, simulateur iOS : pic 451 Mo, repos 108 Mo, masques identiques | `MOBILE_MEMORY_OPTIMIZATION.md` | PASS (simulateur, **pas un chiffre de téléphone**) |
| MobileSAM, émulateur Android : encodeur ≈ 10,4 s / image, budget de temps atteint après 6 images (≈ 86 s) | journal de `FlowBackTest` | émulateur à 1 cœur logiciel, **pas un chiffre de téléphone** |
| Mémoire, vitesse, énergie sur téléphone | — | BLOCKED (`TOMORROW_PHYSICAL_TEST_GUIDE.md` §5-6) |
