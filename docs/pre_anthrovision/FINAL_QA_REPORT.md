# FINAL_QA_REPORT — Assurance qualité finale avant les essais sur téléphones (16/12/2026)

**L'application n'est pas validée médicalement.** Aucun modèle n'est validé chez l'enfant. Aucune mesure n'a été faite
sur un téléphone physique, un objet réel ou un enfant. Tous les résultats ci-dessous viennent d'un émulateur Android
(arm64, API 37, 1 cœur), du simulateur iPhone 18 Pro, de la JVM ou de Python. Les durées et la mémoire mesurées ainsi
**ne sont pas** des chiffres de téléphone.

Base : `feature/pre-anthrovision-readiness`, gel `5decbb5`. Rapports liés : `NAVIGATION_AUDIT.md`,
`FEATURE_COMPLETENESS_MATRIX.md`, `SECURITY_PRIVACY_AUDIT.md`, `GITHUB_RELEASE_CHECKLIST.md`,
`TOMORROW_PHYSICAL_TEST_GUIDE.md`.

## 1. Tests lancés (passage final du 16/12/2026, sur le code corrigé)

| Ensemble | Lancés | Réussis | Commande |
|---|---|---|---|
| Android core (Kotlin pur) | 232 | 232 | `./gradlew :core:test` |
| Android segmentation (MobileSAM JVM vs PyTorch) | 3 | 3 | `./gradlew :segmentation:test` |
| Android app (unitaires) | 11 | 11 | `./gradlew :app:testOfflineDebugUnitTest` |
| Android instrumentés (émulateur) | 33 (29 + **4 nouveaux**) | 33 | `./gradlew :app:connectedOfflineDebugAndroidTest` |
| Android lint | — | 0 erreur, 4 avertissements anciens | `./gradlew :app:lintOfflineDebug` |
| Swift MuacCore | 75 | 75 | `cd ios/MuacCore && swift test` |
| App iOS (MobileSAM, mémoire, ORT absent, SIMULATION) | 14 | 14 (dont 1 échec **attendu et déclaré** : CoreML) | `xcodebuild test … -only-testing:MuacScanTests` |
| UI iOS | 9 | 9 | `xcodebuild test …` |
| Python research | 65 | 65 | `research/.venv/bin/python -m pytest research/tests --ignore=research/tests/test_training.py` |
| Pipeline d'entraînement (Python 3.12) | 4 | 4 | `pytest research/tests/test_training.py` |
| Parité configuration iOS / Kotlin | 115 valeurs | identiques | `python3 ios/scripts/check_ios_config.py` |
| Parité configuration Python / Kotlin | 48 valeurs | identiques | `research/scripts/check_config_sync.py` |
| Catalogue des modèles Kotlin / Swift | 10 modèles | identiques | `research/scripts/check_model_catalog.py` |
| Textes FR / AR | 315 / 313 | 0 manquant en arabe | `python3 ios/scripts/convert_strings.py` |
| **Total des tests** | **446** | **446** | |

Les tests de parité MobileSAM (Android émulateur, JVM, iOS) et ArUco autonome (15 cas Python / Kotlin / Swift) sont
compris dans ces chiffres. Aucun test n'a été supprimé ni désactivé ; les 309 tests de référence du 15/12/2026 sont
tous présents et passent.

## 2. Anomalies trouvées et corrigées (preuve → cause → correction → après)

| # | Anomalie | Preuve avant | Correction | Après |
|---|---|---|---|---|
| N1 | Android : le bouton système Retour quittait toute la mesure depuis Consignes et Capture (fiche perdue) et depuis Calcul / Œdème (**mesure calculée perdue sans être enregistrée**) | `FlowBackTest` : 2 échecs (`expected:<0> but was:<1>`) | `MeasurementFlow.kt` : `BackHandler` (Consignes, Capture → fiche ; Calcul, Œdème → ignoré) | 3/3 ; la mesure est enregistrée après « Non » |
| N2 | Android : Retour système fermait le premier lancement | `backOnOnboardingGoesToThePreviousPage` en échec | `HomeScreens.kt` : `BackHandler(page > 0)` | passe |
| N3 | iOS : sexe « Fille » coché d'avance ; âge sans limite ; code ménage sans limite (différent d'Android) | lecture du code (`ChildInfo(…, sex: .f)`, `valid = age > 0 && consent`) | `FlowScreens.swift` `ChildForm` : sexe à choisir, âge 0–120 (3 chiffres), code ≤ 40 caractères | `testCaptureWithoutArKitShowsMessage` vérifie « rien de coché » et « Continuer » désactivé sans sexe ; 9/9 tests UI |
| N4 | iOS : test de stabilité mémoire MobileSAM instable selon l'ordre des tests (« dérive » 55,5 Mo > 40 Mo) | échec lors d'un passage complet ; seul, dérive 0,1 Mo (`preuves/sam_memory_repeated_captures_ios_simulator.log`) | le test gardait la 1re session vivante pendant les « nouvelles sessions » (deux sessions comptées) ; elle est maintenant libérée comme dans l'app, et la dérive est mesurée **dans chaque série** ; **seuil de 40 Mo inchangé** | passe : dérive 9,6 Mo (même session) et −1,6 Mo (nouvelles sessions) |
| N5 | Android et iOS : l'écran de résultat d'une **mesure simulée** ne disait pas « simulation » (seul l'historique le disait) : une capture d'écran pouvait passer pour une vraie mesure | capture `preuves/qa_final/android_14_resultat.jpg` (avant correction) ; iOS `ios_09_resultat_110.jpg` | bandeau « SIMULATION : bras synthétique, ce n'est pas une mesure réelle. » en haut du résultat (FR/AR), jamais sur une vraie mesure | `UiTest.simulatedResultIsLabelled` (nouveau) ; `severeResultWithTapeCheck` vérifie l'absence sur une vraie mesure ; parcours iOS FR/AR vérifient le bandeau |

Aucun seuil médical, paramètre scientifique, modèle ni `MuacCore` n'a été modifié.

## 3. Fonctions non vérifiées

Tout ce qui demande une caméra ou un téléphone réel : capture guidée, ARCore, ARKit, mode carte, **ArUco autonome
réel**, pose réelle (BlazePose, Apple Vision), Selfie Multiclass sur vraies images, mémoire et vitesse réelles, énergie,
mode avion réel, voix hors ligne sur téléphone, installation de l'APK et signature Apple. Aussi : écran du mode
recherche Android (logique testée en JVM), changement de langue Android (code lu), CoreML (échoue sur simulateur),
125 enregistrements audio absents. Détail : `FEATURE_COMPLETENESS_MATRIX.md`.

## 4. Audit de navigation

14 routes Android et 12 routes iOS : toutes atteignables, aucune impasse, aucun bouton mort, aucune boucle sans
sortie. 3 anomalies de navigation corrigées (N1–N3). Deux observations laissées à l'équipe (pas de perte de mesure) : revenir à la
fiche la vide ; Retour depuis la capture mène à la fiche (Android) ou aux consignes (iOS). Détail : `NAVIGATION_AUDIT.md`.

## 5. Interface (sans refonte)

- Captures des écrans principaux : `preuves/qa_final/` (Android émulateur et iPhone simulateur, FR et AR).
- Arabe de droite à gauche : PASS (tests et captures). Contraste : texte sombre sur fond clair, boutons verts à texte
  blanc ; pas d'outil de mesure de contraste lancé (NOT TESTED).
- Thème : clair imposé sur Android (`lightColorScheme`) ; iOS : mode sombre NOT TESTED (voir §7).
- Petit défaut vu : sur iPhone, l'indication du champ « MUAC mesuré au ruban (mm) » est coupée sur l'écran de résultat
  (texte d'aide seulement, la saisie fonctionne).
- Refus de la caméra (Android, émulateur) : message « L'application a besoin de la caméra… », retour à l'accueil,
  aucune mesure lancée — capture `android_05_camera_refusee.jpg`.

## 6. Fiabilité et pipeline scientifique

- Mesure jamais perdue : vérifié (N1) ; échec d'enregistrement → « Réessayer » (iOS testé ; Android lu).
- Aucune mesure fictive enregistrée comme réelle : simulation toujours étiquetée SIMULATION ; menu de simulation absent
  de l'APK release Android.
- Mesure refusée jamais affichée comme valide ; erreur de modèle (ORT absent, modèle manquant) → refus, jamais
  d'estimation (`MissingRuntimeTests`, `everyFailureHasItsMessage`).
- Unités et coordonnées : parité Python / Kotlin / Swift (configuration 115 + 48 valeurs, MobileSAM, ArUco 15 cas).
- M7 préservé (`M7_INTEGRATION_AUDIT.md`). Optimisations mémoire MobileSAM préservées (masques identiques).

## 7. Stabilité et performance (émulateur / simulateur seulement)

- Android émulateur (1 cœur logiciel) : encodeur MobileSAM ≈ 10,4 s par image, budget de temps atteint après 6 images
  (≈ 86 s de calcul). **Ce n'est pas un chiffre de téléphone.**
- iOS simulateur : pic 451 Mo, repos ≈ 93–200 Mo selon l'ordre des tests ; aucune croissance sur 8 captures.
- Mode sombre : thème clair imposé sur Android ; sur iOS, aucun thème imposé et l'affichage en mode sombre n'a pas été vérifié (NOT TESTED).

## 7 bis. Builds installables

| Build | Chemin | Détail |
|---|---|---|
| APK Android hors ligne (recherche, clé de débogage) | `android/app/build/outputs/apk/offline/debug/app-offline-debug.apk` | 92 084 245 octets ; SHA-256 `3ce13484e952b3b04feea66c5249135ab9af05e5713d51992c057a6e8db2d8ae` ; arm64-v8a ; permissions : CAMERA, VIBRATE seulement |
| Projet iPhone | `ios/MuacScan.xcworkspace` (après `ios/scripts/setup_ios.sh`) | compilation arm64 sans signature vérifiée ; signature avec **votre** identifiant Apple (`REAL_DEVICE_INSTALLATION_GUIDE.md` partie B) |

L'APK n'est pas dans Git (dossier `build/` ignoré) : le partager à l'équipe par un canal interne.

## 8. Publication

Voir `GITHUB_RELEASE_CHECKLIST.md` et `SECURITY_PRIVACY_AUDIT.md` : aucun secret, aucune donnée sensible, aucun nouveau
poids ; `origin/main` inchangé depuis la base de la branche (pas de conflit).

## 9. Risques restants

1. Aucun test sur téléphone : la précision, la mémoire et la vitesse réelles sont inconnues.
2. Aucun modèle validé chez l'enfant ; seuils ArUco autonome issus de simulations.
3. Pas de suppression d'une mesure dans l'app (désinstallation seulement).
4. Audio enregistré absent (voix du téléphone en attendant) ; traductions locales et validation médicale à faire.
5. Émulateur Android lent et parfois instable (`REMAINING_BLOCKERS.md` §8).
6. Licence du code (Apache 2.0) à confirmer par l'encadreur ; RTMPose et EdgeSAM bloqués par leurs licences.
