# Décisions techniques : version iOS

Format : date — sujet — décision — raison. Complète `DECISIONS.md` (Android).

## 2026-12-15 — Réécrire en Swift plutôt que partager le code

- Le module `android/core` (Kotlin/JVM pur) est **porté à la main** en Swift (`ios/MuacCore`), pas partagé par Kotlin Multiplatform.
- Raison : KMP aurait changé tout l'outillage Android déjà validé. Le port est vérifiable : mêmes fixtures (`synthetic_cases.json`, images ArUco de référence) et comparaison avec les résultats Kotlin (`kotlin_synthetic_results.json`), comme pour le port Python (écart de 5×10⁻⁷ mm).
- Les seuils sont dans un seul fichier Swift ; `check_ios_config.py` vérifie qu'ils sont identiques à Kotlin.

## 2026-12-15 — Rédigé sans chaîne d'outils Swift

- Aucune compilation possible sur la machine de développement (Linux, pas de Swift ni Xcode). Le code est marqué « à valider sur Mac » ; le paquet `MuacCore` est écrit pour compiler aussi sous Linux afin de pouvoir être testé sans Xcode dès qu'une chaîne Swift est disponible.

## 2026-12-15 — Profondeur : LiDAR seulement

- ARKit `sceneDepth` exige un LiDAR. Sans LiDAR, mode carte ArUco (le détecteur est en Swift pur).
- Confiance 0/1/2 → 0/128/255 : seule la confiance « haute » passe `minConfidence = 200`. Profondeur « dense » = `smoothedSceneDepth`.
- Les poses ARKit sont en mètres : converties en millimètres (`CameraGeometry.pose`).

## 2026-12-15 — Pose du bras : framework Vision

- `VNDetectHumanBodyPoseRequest` à la place de MediaPipe Pose : aucun modèle à embarquer, aucune dépendance. Épaule, coude, poignet gauches (et droits pour le message « c'est le bras droit »).
- Risque identique à Android : modèles entraînés surtout sur des adultes. À mesurer sur enfants avant toute conclusion.

## 2026-12-15 — Manche : MediaPipe via CocoaPods

- Seul le segmenteur multiclasse (`selfie_multiclass_256x256`) reste en MediaPipe, car Vision n'a pas de classe « vêtement ». Sans le pod, la manche est inconnue et la capture ne démarre pas : on ne suppose jamais qu'un contrôle est bon.

## 2026-12-15 — Stockage chiffré sans SQLCipher

- Historique = un document JSON chiffré en **AES-256-GCM** (CryptoKit), clé de 256 bits dans le **Trousseau** (`AfterFirstUnlockThisDeviceOnly`, jamais synchronisée iCloud), fichier exclu des sauvegardes et protégé (`completeFileProtection`).
- Raison : évite une dépendance (SQLCipher) pour quelques centaines d'enregistrements. Limite : tout le fichier est réécrit à chaque ajout ; à revoir au-delà de quelques milliers de mesures.
- Le format CSV d'export est identique à Android (même en-têtes, `;`, virgule décimale, BOM).

## 2026-12-15 — Audio

- Les `.ogg` d'Android ne sont pas lisibles par `AVAudioPlayer`. L'application cherche `<code>_<message>.m4a` dans le bundle, sinon lit le texte avec `AVSpeechSynthesizer` (arabe pour l'arabe et le hassaniya, français pour les autres langues), comme Android.

## 2026-12-15 — Périmètre de la première version

- Porté : parcours complet, mode carte, historique, export, simulation.
- Non porté : synchronisation HTTPS (mode recherche et outils portés depuis, voir plus bas).

## 2026-12-15 — Retrait du mode « Test sur adulte »

- Retiré d'iOS comme il l'a été d'Android (commit `c2c3e53` de `main`, repris sur la branche `ios`) : tuile d'accueil, écrans, journal `adultes_test.csv`, configuration `adultTestConfig`, option `useNegativePrompts` (les points « pas le bras » de MobileSAM sont toujours envoyés), tests et textes `adult_*`.
- Raison : décision de l'équipe ; iOS garde le même périmètre qu'Android.


## 2026-12-15 — Calcul Kotlin de `main` porté en Swift

- `android/core`, `kotlin_synthetic_results.json` et les `strings.xml` repris de `main` sur la branche `ios`, puis portés en Swift : borne minimale du demi-axe 11 mm (`boundActive` + pénalité), couverture effective des vues de poids ≥ 0,5, tolérance relative du solveur 3×3, transformation UV de la profondeur, largeur refusée au bord de l'image, minimum `max(reducedKeyframes, minFramesForEllipse)` vues, classes `INCOMPLETE` / `OUT_OF_RANGE` et couleur neutre.
- Les tests Kotlin ajoutés sur `main` sont portés tels quels (attendus inchangés) ; `FixtureTests` compare aussi `bound_active`.
- Profondeur ARKit : `sceneDepth` couvre la même image que `capturedImage` (même rapport 4:3), donc l'app garde la transformation UV identité (origine 0, échelle 1).
- L'app passe l'âge et `limitedFit = boundActive || couverture < minCoverageDeg` au classifieur, comme `MeasurementFlow.kt`. Valeur affichée au dixième.

## 2026-12-15 — Enregistrement : rien n'est montré comme enregistré s'il ne l'est pas

- Comme `MeasurementFlow.kt` (`Step.Saving`) : le résultat ne s'affiche qu'après l'écriture de l'historique chiffré. En cas d'erreur, écran « Échec de l'enregistrement » avec « Réessayer » ; même identifiant et même heure à chaque essai, donc jamais de doublon.
- L'erreur d'export CSV est affichée au lieu de partager un fichier vide ou ancien.
- Test : argument de lancement `-fail_next_save` (compilé seulement en Debug) qui fait échouer la première écriture.

## 2026-12-15 — Textes : ARKit et non ARCore sur iPhone

- Les textes viennent des `strings.xml` Android. `convert_strings.py` remplace à la génération les noms propres à Android (`ARCore` → `ARKit`, « paramètres Android » → « Réglages de l'iPhone », MediaPipe → Vision pour la détection de la personne). Les textes Android ne changent pas.
- L'écran de capture sans ARKit affiche donc « Ce téléphone n'est pas compatible ARKit » (le test UI vérifie ce texte).

## 2026-12-15 — Voix et outils d'équipe

- Voix : comme Android, une voix absente n'est jamais remplacée par la voix d'une autre langue : le message n'est pas lu et Réglages affiche « Aucune voix … installée ». Les voix iOS fonctionnent toujours sans Internet.
- Enregistrements : les `.ogg` Android sont encore vides ; l'app iOS lira `<langue>_<message>.m4a` quand ils existeront (un fichier vide est ignoré).
- Outils : Distance (profondeur médiane au centre, fenêtre `centerWindowHalfPx`), Test objet (deux touches sur les bords du tube, `ObjectTestCalculator`, journal CSV identique à Android, téléphone = modèle matériel, jamais le nom donné par l'utilisateur), capture guidée seule et en mode carte, diagnostic de capture traduit (`diag_*`).

## 2026-12-15 — Mode recherche porté, photos comprises (décision de l'utilisateur)

- La consigne iOS « aucune photo enregistrée » reste vraie hors mode recherche. En mode recherche (désactivé par défaut, PIN, réservé à l'équipe) et seulement avec l'accord spécifique du parent, chaque image clé est gardée en JPEG pleine résolution, avec la profondeur, comme sur Android. Choix validé par l'utilisateur le 15/12/2026.
- Session = ZIP au format Android (`SessionArchive`, format_version 1), chiffré AES-256-GCM ; clé dans le trousseau de ce téléphone (jamais synchronisée ni sauvegardée), dossier exclu des sauvegardes. Clé « platform »: "iOS" ajoutée aux métadonnées ; convention de pose « ARKit camera->world » (mêmes axes qu'ARCore).
- ZIP non compressé et PNG en blocs deflate non compressés : pas de dépendance ; le JPEG est déjà compressé.
- PIN : PBKDF2-HMAC-SHA256, 120 000 itérations, même format de hash que Kotlin.
- Les exports déchiffrés sont temporaires : effacés à la fermeture de l'écran et au lancement suivant de l'app.
- La mesure simulée passe maintenant par la fiche enfant (comme Android), ce qui permet de tester le consentement recherche dans le simulateur.
