# REMAINING_BLOCKERS — Ce qui empêche d'aller plus loin (mise à jour 16/12/2026)

L'application **n'est pas prête pour un usage médical**. Aucun modèle n'est validé chez l'enfant. Aucun téléphone
physique n'a été utilisé. Le bilan fonction par fonction est dans `FINAL_TECHNICAL_READINESS.md`.

## 1. Téléphones physiques (bloque : mémoire réelle, vitesse, capture, ArUco réel, audio)

- **Aucun test sur téléphone.** Tout est vérifié sur émulateur Android, simulateur iOS, JVM ou Python.
- Prêt pour l'équipe : APK de recherche hors ligne, projet iPhone signable avec un identifiant Apple, guide pas à pas
  (`REAL_DEVICE_INSTALLATION_GUIDE.md`), protocole Instruments (`MOBILE_MEMORY_OPTIMIZATION.md` §5), pilote de
  40 lignes (`PHYSICAL_TEST_PILOT.csv`).
- Il faut fabriquer les objets du protocole (cylindres et ellipses de 115 et 125 mm, objet irrégulier) et imprimer la
  carte ArUco.

## 2. ONNX Runtime iOS — PASS sur simulateur

- Compilé depuis les sources officielles 1.32.0, télémétrie désactivée et vérifiée, guide de reproduction :
  `ORT_IOS_BUILD_GUIDE.md`. La vérification des certificats n'a jamais été désactivée.
- Les pods (98 Mo) ne sont pas dans Git : chaque Mac doit recompiler (≈ 1 h) ou recevoir `ort-build/pods` par un canal
  interne puis lancer `verify_onnxruntime_ios.sh --strict`.
- Sans ONNX Runtime, l'app refuse toute mesure par caméra (testé) ; une simulation reste étiquetée SIMULATION.
- Mac Intel : simulateur non pris en charge (arm64 seulement).

## 3. Mémoire de MobileSAM — optimisée, à mesurer sur iPhone

- Arène ONNX Runtime rendue après chaque image (iOS et Android) : sur simulateur, pic 782 → 451 Mo, empreinte au repos
  704 → 108 Mo, **masques identiques au pixel près**. Stable sur 8 captures successives (dérive 0,1 Mo).
- CoreML (Neural Engine) échoue sur l'encodeur avec ONNX Runtime 1.32.0 : à réessayer sur iPhone physique.
- Reste : mémoire et durée réelles sur iPhone d'entrée de gamme (Instruments) et sur Android (Profiler).

## 4. ArUco sans ARCore/ARKit — dans l'app, à essayer sur téléphone

- **Fait (16/12/2026)** : écran de capture autonome Android (Camera2) et iPhone (AVFoundation), choix du mode dans
  Paramètres avec la raison quand il est indisponible, refus expliqués, FR/AR (`ARUCO_STANDALONE_REPORT.md` §8).
- **Bloqué sans téléphone** : lecture des vrais étalonnages d'usine, vraie table de distorsion de l'iPhone, bruit réel
  des coins et des masques, vitesse de l'analyse en direct, taux de refus réel. La caméra arrière de l'émulateur Android ne
  publie pas d'étalonnage d'usine, le simulateur iOS n'a pas de caméra : le mode y est (correctement) indisponible.
- iPhone : il faut un iPhone avec au moins deux objectifs arrière (ou LiDAR) ; avec un seul objectif, Apple ne publie
  pas la distorsion et le mode n'est pas proposé.
- Seuils issus de simulations, **expérimentaux** : à confirmer par la série B de la campagne physique.
- Limite connue : un mouvement latéral du bras peut être en partie pris pour de la profondeur (vues proches).

## 5. Licences et autorisations

- **RTMPose** : licence des poids non publiée. Rien de téléchargé tant que les auteurs (OpenMMLab) n'ont pas confirmé.
- **EdgeSAM** : licence S-Lab 1.0, non commerciale : permission écrite des auteurs nécessaire. Sinon MobileSAM reste.
- **AnthroVision** : jeu non reçu ; checklist (licence, accord d'utilisation, éthique, consentement, stockage chiffré)
  non signée. Les outils refusent de préparer ou d'annoter sans elle.

## 6. Données et validation scientifique

- Sans AnthroVision : pas de précision de pose ni de segmentation chez l'enfant, pas d'entraînement réel
  (DeepLabV3 MobileNetV3 prêt, testé sur données synthétiques), pas de calibration α/β.
- `Contrat_M5_provisoire.json` : tolérances et définition de la largeur toujours à `null`.
- Validation pédiatrique (comparaison au ruban par du personnel formé, comité d'éthique) : entièrement à faire.

## 7. Langues et audio

- Les 17 textes de l'écran Diagnostic sont traduits en arabe (16/12/2026) ; `app_name` et `muac_number` restent
  volontairement non traduits. **Relecture par un arabophone recommandée.**
- **125 enregistrements audio manquent** (25 messages × 5 langues), sur Android et sur iPhone. Aucune traduction en
  hassaniya, pulaar, soninké ou wolof n'a été écrite par l'équipe technique. Les **30 lignes médicales** (résultats)
  doivent être validées par un professionnel de santé, avec rétro-traduction. Guide : `AUDIO_RECORDING_GUIDE.md`.

## 8. Test Android instable sur émulateur — cause système, origine exacte inconnue

Faits (journaux de la session du 15/12/2026) :
- `UiTest.normalResultWithoutTapeCheck` a échoué une fois : « Activity never becomes requested state [DESTROYED]
  (last lifecycle transition = PAUSED) », après 300 s, pendant un passage complet de 20 tests qui a duré 19 min 59 s.
- Au même moment, un encodage MobileSAM a pris 128 s (contre 1,2 à 3 s habituellement sur cet émulateur).
- À la fin du même passage, Gradle n'a pas pu lire le stockage de l'émulateur (« Transport endpoint is not
  connected ») ni désinstaller l'app (« cmd: Can't find service: package ») : **le service système des paquets
  d'Android n'était plus joignable**. L'émulateur lui-même était donc en panne, au-delà de l'app.
- L'émulateur a 1 cœur et 2 Go de RAM (`hw.cpu.ncore=1`, `hw.ramSize=2048`) ; MobileSAM y occupe ≈ 620 Mo de PSS.
- Relancés : `UiTest` seul 12/12 ; deux passages complets le 16/12/2026 : 20/20, aucun échec.
- Pendant le passage complet du 16/12/2026, journal système complet gardé (`adb logcat -b all`,
  extrait : `preuves/android_instrumented_logcat_extract.txt`) : **deux applications système de l'émulateur se sont
  bloquées** (« ANR ») et ont été tuées par Android, juste avant et juste après le test MobileSAM :
  `com.google.android.as` (aucune réponse à une tâche planifiée) et `com.google.android.tts` (service de synthèse
  vocale bloqué 20 s). Ce sont des blocages « en arrière-plan », sans fenêtre affichée : nos tests ont passé.

Ce qu'on peut conclure : le test n'a pas échoué sur une vérification de l'app (aucune assertion fausse), mais parce
que l'activité de test n'a pas pu être détruite pendant que le système Android de l'émulateur se dégradait.
Ce qu'on **ne peut pas** prouver : pourquoi le système s'est dégradé lors de l'échec (le journal système complet de
ce passage-là n'a pas été conservé). Les blocages d'applications système observés le 16/12 montrent que cet émulateur
(1 cœur, 2 Go) est à la limite pendant MobileSAM ; si un tel blocage touche une application au premier plan, Android
affiche une fenêtre « ne répond pas » par-dessus l'activité de test, qui passe alors en PAUSED — c'est exactement l'état
de l'échec. C'est une explication **plausible, pas démontrée** : la cause exacte reste inconnue. Le test n'a été ni supprimé ni ralenti. À faire : relancer la suite complète sur un émulateur 4 cœurs /
4 Go et sur un vrai téléphone, en gardant `adb logcat -b all` ; si l'échec revient sur téléphone, c'est un vrai défaut.

## 9. Assurance qualité finale (16/12/2026) — limites restantes

- Pas de bouton « supprimer une mesure » (Android et iOS) : seule la désinstallation efface les données. À ajouter
  avant une campagne avec de vraies personnes.
- Revenir à la fiche enfant (Retour depuis consignes ou capture) la vide : âge, sexe et accord à ressaisir.
- Retour depuis la capture : fiche sur Android, consignes sur iOS (sûr dans les deux cas, à harmoniser).
- Mode sombre iOS non vérifié (aucun thème imposé) ; Android impose le thème clair.
- Écran du mode recherche Android et changement de langue Android sans test d'écran (logique testée).
- Sur iPhone, l'indication du champ « MUAC mesuré au ruban (mm) » est coupée sur l'écran de résultat.

## 10. Divers

- Les pods MediaPipe CocoaPods sont « deprecated » au profit de Swift Package Manager : migration à prévoir.
- Toujours préparer le projet iOS avec `ios/scripts/setup_ios.sh` (xcodegen puis pod install, signature conservée).
- L'APK de recherche est signé avec la clé de débogage : une clé de publication sera nécessaire pour Google Play.
- 4 avertissements lint Android anciens (aucun dans le nouveau code) : `ApplySharedPref`, `UnusedResources`
  (`research_write_failed`), `UsableSpace`, `UseKtx`.
