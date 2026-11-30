# Avancement

Mis à jour à la fin de chaque phase (§0 règle 9). Légende : ✅ fait et vérifié · 📱 à valider sur appareil · ⏳ à faire.

## Phase 0 — Mise en place (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T0.1 Dépôt, structure, `.gitignore`, README | ✅ | `research/data/` ignoré (vérifié avec `git check-ignore`) |
| T0.2 Projet Android, modules `core` + `app`, variantes | ✅ 📱 | `assembleOfflineDebug` et `assembleSyncDebug` réussissent ; APK `offline` sans permission INTERNET (vérifié avec `aapt2`). Installation : TP-T0.2 |
| T0.3 `MeasurementConfig.kt` | ✅ | Tous les seuils du §2 et du §5 |
| T0.4 `requirements.txt` | ✅ (partiel) | Ouverture des notebooks dans Colab à vérifier quand ils existeront (phase 1/8) |
| T0.5 `PROTOCOLE_MESURE.md` | ✅ | |
| T0.6 Carte ArUco PDF | ✅ | `docs/carte_aruco_50mm.pdf` ; auto-contrôle de détection OpenCV OK. Impression à vérifier avec une règle |

## Phase 2 — Module `core` (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T2.1 Types | ✅ | `model/Types.kt` |
| T2.2 `WidthEstimator` | ✅ | Erreur < 0,25 px sur masques anti-crénelés, exacte sur rectangles binaires |
| T2.3 `ScaleConverter` | ✅ | Cylindres parfaits : erreur < 0,01 mm (forme exacte, voir DECISIONS) ; mode carte |
| T2.4 `ViewAngleEstimator` | ✅ | Poses synthétiques 0°, 30°, 60°, 90° ; obliquité |
| T2.5 `EllipseFitter` | ✅ ⚠️ | LM avec contraintes, repli circulaire. **Le CA « ±1 mm avec bruit 1 mm » n'est atteint qu'à partir de 120° de couverture** — voir DECISIONS « Limite statistique » |
| T2.6 `Perimeter.ramanujan` | ✅ | Cercle → 2πr à 10⁻⁶ |
| T2.7 `QualityChecker` | ✅ | Chaque contrôle + ordre de priorité ; `SleeveAnalyzer`, `DepthSampler` (partie pure de T3.9) |
| T2.8 `Calibration`, `UncertaintyEstimator` | ✅ | |
| T2.9 `Classifier` | ✅ | Bornes 114, 115, 117, 118, 122, 124, 125, 128 ; œdème ; zone d'incertitude |
| T2.10 `MeasurementPipeline` | ✅ | Bout en bout synthétique + 30 cas partagés Python ↔ Kotlin. **Couverture `core` : 99,6 % des lignes** (Kover, seuil 80 % vérifié par `koverVerify`) |
| T4.3 `CaptureStateMachine` (en avance) | ✅ | Transitions testées, `KeyFrameSelector` (T4.4, partie pure) |

Tests : `cd android && ./gradlew :core:test :core:koverVerify` → 125 tests, tous passent.

## Phase 1 — Faisabilité (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T1.1 Notebook MediaPipe + MobileSAM | ✅ (partiel) | `01_mediapipe_mobilesam.ipynb` s'exécute de bout en bout en local ; test de fumée MobileSAM OK (60,0 px mesurés pour 60 px). **Reste : 10 vraies photos** dans `research/data/photos_bras/` (Noura) |
| T1.2 Appli ARCore distance | 📱 | Écran « Distance » : compatibilité Depth API, caméra, distance médiane au centre. Compile, lint sans erreur. Procédure TP-T1.2 |
| T1.3 Mode test objet | 📱 | Deux touches sur les bords → diamètre, périmètre (corrigé et sténopé), journal CSV partageable ; `05_evaluation.ipynb` calcule erreur, Bland-Altman, répétabilité et **go/no-go**. Procédure TP-T1.3 |

Tests : `./gradlew :core:test` → 128 tests ; `pytest research/tests` → 9 tests ; `check_config_sync.py` → 19 valeurs identiques.

**Décision go/no-go en attente des mesures sur objets** (TP-T1.3).

## Phase 3 — Vision sur Android (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T3.1 Modèles dans `assets/models/` | ✅ | Tâche Gradle `downloadModels` (MediaPipe, à la compilation seulement) ; `checkModels` bloque la compilation avec les instructions si les ONNX manquent |
| T3.2 `PoseDetector` | 📱 | LIVE_STREAM et IMAGE, `close()` ; compile |
| T3.3 YUV → image redressée | ✅ 📱 | `YuvConverter` Kotlin pur testé (couleurs, rotations, sous-échantillonnage, repère inverse) ; placement des points à vérifier sur appareil |
| T3.4 Export ONNX | ✅ (partiel) | IoU ONNX Runtime ↔ PyTorch : min 0,9989 sur 10 images synthétiques ; encodeur 16,6 Mo + décodeur 8,4 Mo (poids float16). Reste : vraies photos |
| T3.5 `ArmSegmenter` | ✅ 📱 | Même masque que le notebook (IoU ≥ 0,9997 après nettoyage) ; ≈ 280 ms par image sur Mac (CPU) ; temps sur téléphone à mesurer |
| T3.6 `SleeveDetector` | 📱 | MediaPipe multiclasse + `SleeveAnalyzer` (testé) |
| T3.7 Qualité d'image | ✅ | Kotlin pur, identique à OpenCV |
| T3.8 ArUco | ✅ | Kotlin pur ; coins à 0,16 px (OpenCV : 0,22 px) |
| T3.9 `DepthSampler` | ✅ | Partie pure testée ; lecture ARCore dans `ArFrameData` |

**Écart au cahier des charges** : OpenCV retiré pour respecter l'APK < 80 Mo (voir DECISIONS). **APK release `offline` : 70,4 Mo.**

Tests : `:core:test` → 153 tests (couverture 99,6 %) ; `:segmentation:test` → MobileSAM ONNX vs PyTorch ; `pytest research/tests` → 9 ; lint : 0 avertissement.

## Phase 4 — Capture guidée (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T4.1 Session ARCore | ✅ 📱 | Profondeur brute si supportée, sinon mode carte automatique ; image CPU ≥ 1280 px ; mise au point auto |
| T4.2 Rendu + surimpression | 📱 | Cadre rouge/orange/vert, S, E, M, message + pictogramme |
| T4.3 Machine à états | ✅ | `CaptureStateMachine` + `CaptureSession` (axe figé au début de la capture), testés |
| T4.4 Images clés | ✅ 📱 | 8–12 images, ≥ 5° d'écart, couverture 60° ou 3 s ; test de bout en bout sur caméra synthétique en orbite |
| T4.5 Messages audio | ✅ 📱 | `GuidanceAnnouncer` testé (2 s, pas de répétition) ; fichiers `.ogg` sinon synthèse vocale fr/ar |
| T4.6 Vibrations + progression | 📱 | 1 vibration au début, 2 à la fin, 3 en cas d'échec ; cercle de progression |
| T4.7 Erreurs | ✅ 📱 | Perte de suivi, capture incomplète, délai dépassé → message + « Recommencer » |

Logique de chaque image en Kotlin pur et testée (`LiveFrameEvaluator` : distance, obliquité, flou, luminosité, mode carte). Procédure : TP-T4. Tests `core` : 160, couverture 99,7 %. Lint : 0. APK release : 70,4 Mo.

## Phase 5 — Calcul, résultat et données (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T5.1 `MeasurementOrchestrator` | ✅ 📱 | SAM → masque → profondeur dans le masque → largeur → pipeline ; budget 3 s avec repli automatique sur 6 images ; temps journalisés. Temps réel à mesurer (TP-T5) |
| T5.2 Écrans E5, E6, E7 | 📱 | + E2 (fiche enfant, consentement obligatoire) fait en avance ; écran « Mesure impossible » sans chiffre |
| T5.3 MUAC au ruban | ✅ 📱 | Saisie sur E7, enregistrée en base (et dans la session de recherche) |
| T5.4 Room + SQLCipher | ✅ 📱 | Passphrase chiffrée par une clé Keystore ; schéma v1 exporté |
| T5.5 Historique + CSV | ✅ 📱 | Format CSV testé (en-têtes FR, `;`, virgule décimale, BOM, anti-injection) |
| T5.6 Mode recherche | ✅ 📱 | PIN (PBKDF2), sessions chiffrées, ZIP, PNG 16 bits ; `read_session_zip.py` testé sur un ZIP écrit par Kotlin |
| T5.7 Plan B | ✅ 📱 | « Exporter la session » sur l'écran de rejet (mode recherche) |

Tests : `core` 169 (couverture 99,4 %), `segmentation` OK, `pytest research/tests` 11. Lint 0. **APK release 71,8 Mo**, permissions CAMERA + VIBRATE uniquement. Audit des licences : 134 dépendances, aucune GPL/AGPL (voir DECISIONS).

## Phase 6 — Interface, langues, accessibilité (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T6.1 Écrans E0–E4, E9, navigation, thème | ✅ | Navigation Compose ; E0 (langues, 3 images, compatibilité → mode carte automatique), E1, E3, E9 ; thème fort contraste, texte ≥ 18 sp, boutons ≥ 56 dp. Vérifié sur émulateur |
| T6.2 Français / arabe, RTL | ✅ | 162 textes dans les deux langues ; droite à gauche vérifié (test + captures) ; langue choisie dans l'application |
| T6.3 Messages audio | ✅ | `docs/AUDIO_MESSAGES.md` + 100 fichiers vides à remplacer (20 messages × 5 langues) |
| T6.4 Pictogrammes | ✅ | 12 pictogrammes vectoriels ; à affiner par Noura (le pictogramme « bras découvert » est peu lisible) |
| T6.5 À propos | ✅ | Version, équipe, licences (avec notice SQLCipher), avertissement |

Tests d'interface : 8 tests Compose instrumentés, tous OK sur l'émulateur Android 37. Lint : 0. APK release : 71,7 Mo.

## Phase 7 — Synchronisation optionnelle (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T7.1 Variante `sync` : WorkManager, HTTPS, « synchronisé » | ✅ 📱 | Code réseau uniquement dans `src/sync` ; uploader testé contre un vrai serveur TLS local (6 tests) ; base v2 + migration testée sur émulateur ; contrat serveur `docs/SYNC.md` |
| T7.2 Désactivée par défaut, activation explicite | ✅ | Interrupteur dans E9 (variante `sync` seulement), HTTPS obligatoire |

**Télémétrie des bibliothèques neutralisée** (ONNX Runtime et MediaPipe envoyaient des statistiques d'usage) : composants retirés, domaine bloqué en `sync`, vérification Gradle — voir DECISIONS.

Tests instrumentés sur émulateur : `offline` 11/11, `sync` 12/12 (interface, migration, MediaPipe + MobileSAM sur Android, blocage de googleapis.com). APK release : offline 71,8 Mo (CAMERA, VIBRATE), sync 71,9 Mo. Lint 0/0. Audit des licences (sync) : 149 dépendances, 0 à revoir.

## Phase 8 — Recherche, calibration, évaluation (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T8.1 `03_geometrie` | ✅ | Port Python du §5 ; écart Python ↔ Kotlin 4,9 × 10⁻⁷ mm sur 30 cas (critère < 0,5 mm) ; recalcul complet des sessions de recherche (MobileSAM + profondeur) prêt, à exécuter sur de vraies sessions |
| T8.2 `04_calibration` | ✅ | Séparation par participant, α β sur l'entraînement, erreurs sur le test seulement, code Kotlin généré |
| T8.3 `05_evaluation` | ✅ | Objets, personnes, répétabilité, temps, refus, classes OMS (phase 2) |
| T8.4 Sorties rapport | ✅ | `research/output/` (CSV + PNG) |

Les trois notebooks s'exécutent de bout en bout en local ; sans données réelles ils utilisent des données **simulées** (suffixe `_DEMO`, jamais commitées). **Aucun résultat réel n'existe encore.** Tests Python : 19.

## Phase 9 — Livraison (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T9.1 APK `offline` signé | ✅ (outil) / 👤 (clé) | Signature lue depuis `~/.muac-scan/keystore.properties` (hors dépôt) ; `android/scripts/create_release_key.sh` crée la clé. Vérifié avec une clé de test jetable (`apksigner verify`). **La vraie clé reste à créer et sauvegarder par l'équipe** ; sans elle, l'APK produit est `app-offline-release-unsigned.apk` |
| T9.2 README complet | ✅ | Présentation, installation, téléphones compatibles, mode carte, mode recherche, compilation, signature, tests, reproduction des résultats, confidentialité |
| T9.3 PROGRESS final et limites | ✅ | Ce document |
| T9.4 Vérification du §12 | ✅ | Ci-dessous |

### Dernière vérification automatique (2026-11-26)

| Contrôle | Résultat |
| --- | --- |
| `:core:test` + Kover | 171 tests, 0 échec, couverture **99,4 %** des lignes (exigé ≥ 80 %) |
| `:segmentation:test` | MobileSAM ONNX Runtime Java ↔ PyTorch : IoU ≥ 0,9989 sur 10 images synthétiques |
| `:app:testSyncDebugUnitTest` | 6/6 (HTTPS contre serveur TLS local) |
| Tests instrumentés (émulateur Android 37, phase 7) | `offline` 11/11, `sync` 12/12 |
| `pytest research/tests` | 19/19 ; Python ↔ Kotlin : écart max 4,9 × 10⁻⁷ mm |
| `check_config_sync.py` | 46 seuils identiques Python / Kotlin |
| Lint | 0 / 0 (offline / sync) |
| APK release | offline 71,8 Mo (CAMERA, VIBRATE ; 0 classe réseau) ; sync 71,9 Mo |
| Audit des licences | offline 142, sync 149 dépendances : 0 à revoir |

### §12 — Définition de « terminé » (phase 1)

| Critère | État | Commentaire |
| --- | --- | --- |
| L'APK `offline` s'installe et fonctionne en mode avion sur ≥ 1 téléphone Depth API | ❌ **non vérifié** | Installé et parcouru sur émulateur seulement ; procédures TP-T0.2 → TP-T6 |
| Parcours E0 → E7 de bout en bout (guidage, capture auto, calcul, résultat) | ⚠️ partiel | E0–E3, E5–E8 vérifiés sur émulateur ; E4 (capture) et le calcul réel nécessitent un téléphone ARCore (TP-T4, TP-T5) |
| Mode carte sur un téléphone non compatible | ⚠️ limite | Fonctionne sur un téléphone ARCore **sans** Depth API (non vérifié sur appareil) ; **impossible sur un téléphone sans ARCore** (poses ARCore nécessaires) |
| Consentement obligatoire ; aucune photo hors mode recherche | ✅ | Test d'interface ; aucune image dans la base ni dans le CSV ; images seulement dans les sessions de recherche chiffrées |
| Données chiffrées ; export CSV | ✅ / 📱 | SQLCipher + Keystore, sessions AES-GCM ; format CSV testé ; export réel sur téléphone : TP-T5 |
| Tests unitaires OK ; couverture `core` ≥ 80 % | ✅ | 99,4 % |
| Notebooks 01 à 05 exécutés sur Colab | ⚠️ partiel | Exécutés de bout en bout en local (Python 3.15) ; pas encore sur Colab ; 01 et 02 sans vraies photos |
| Résultats d'évaluation calculés sur l'ensemble de test et documentés | ❌ **pas de données** | Notebooks prêts ; aucune mesure réelle n'a encore été faite |
| README, PROGRESS, DECISIONS, TEST_PROCEDURES, THIRD_PARTY_LICENSES à jour | ✅ | |
| Aucune dépendance interdite | ✅ | Audit automatique ; `desugar_jdk_libs` (GPL) écarté |

**Conclusion honnête** : le logiciel est complet et vérifié autant que possible sans téléphone ; la phase 1 n'est **pas terminée** au sens du §12 tant que les essais sur téléphone, sur objets et sur volontaires n'ont pas été faits et rapportés.

## Refonte de l'interface et vérification sur émulateur (2026-11-26)

- Nouvelle identité visuelle (ruban MUAC, en-têtes dégradés, tuiles, jauge animée du résultat), en français et en arabe, accessibilité conservée.
- **Tous les écrans parcourus sur l'émulateur** : premier lancement, accueil, fiche enfant, consignes, calcul, œdème, résultat (vert et rouge), saisie au ruban, historique, export CSV, paramètres, mode recherche, à propos, outils, arabe de droite à gauche, écran de démarrage.
- **Chaîne de calcul complète exécutée sur Android** grâce à la mesure simulée (versions de test) : 138,0 → 138,2 mm ; 110,0 → 108,9 mm.
- XNNPACK : MobileSAM ≈ 5 fois plus rapide sur l'émulateur.
- Tests instrumentés : 11/11 ; lint 0/0 ; APK release 71,8 Mo.
- Seule la capture caméra (E4) reste impossible à tester sans téléphone ARCore.

## Voix et vérification complète avant le test sur téléphone (2026-11-26)

- **Défaut corrigé : aucune voix sur Android 11+** — le manifeste ne déclarait pas le service de synthèse vocale (`<queries>` TTS_SERVICE) ; sans lui l'application ne peut pas joindre la voix du téléphone (cas des Samsung).
- **Défaut corrigé : mauvaise langue** — le texte lu venait de la langue de l'interface ; il vient maintenant de la langue de la voix (interface FR + voix AR → texte arabe lu en arabe).
- **Défaut corrigé : silence en hassaniya, pulaar, soninké, wolof** (fichiers encore vides) — en attendant les enregistrements : hassaniya lu par la voix arabe, les autres par la voix française, avec explication affichée dans les paramètres.
- Premier message jamais perdu pendant le démarrage de la voix ; voix hors ligne choisie en priorité ; consignes lues une fois en entier (plus coupées toutes les 4 s) ; bouton « Écouter » sur les consignes et le résultat ; « Tester la voix » et « Installer la voix » dans les paramètres ; la voix suit la langue de l'interface (FR ↔ AR) par défaut.
- Vérifié sur l'émulateur : voix française et arabe hors ligne (« embedded ») jouées pour les 6 langues ; consignes et résultat (mesure simulée 120 → 121 mm, jaune) lus en arabe avec interface en français.
- Tests : 4 nouveaux tests instrumentés `AudioTest` (moteur joignable, message complet, textes traduits FR/AR, 100 emplacements d'enregistrement) ; instrumentés 16/16 (offline) et 15/15 (sync) ; tests unitaires core/segmentation/sync OK ; lint 0/0 ; APK release 71,9 Mo, toujours sans permission Internet.

## Premier essai sur un enfant : la capture ne démarre pas (2026-11-27)

- Retour terrain : sur un Samsung (modèle non noté), la capture automatique ne démarre jamais sur le bras d'un enfant. Message affiché et journaux non disponibles : cause non identifiée.
- Ajouté : **panneau Diagnostic** sur l'écran de capture (versions de test) et ligne `MuacDiag` par seconde dans les journaux (`adb logcat -s MuacDiag`), avec chaque condition, sa valeur et son seuil ; signalement si les modèles MediaPipe ne se chargent pas. Procédure dans TEST_PROCEDURES (« Diagnostic »). Aucun seuil modifié : ils seront ajustés à partir des valeurs relevées (§0 règle 5).
- Causes suspectées à vérifier : MediaPipe Pose (modèle entraîné surtout sur des adultes, besoin de voir le haut du corps) ; pixels de profondeur fiables (≥ 30 à confiance ≥ 200) sur un bras fin ; netteté (> 100) sur une peau lisse.
- **Corrections (2026-11-27, détail dans DECISIONS)** : profondeur ARCore AUTOMATIC avec repli sur la profondeur lissée quand la brute est trop éparse (cause la plus probable du blocage, téléphone tenu immobile) ; MediaPipe Pose `full` sur GPU ; seuils de détection assouplis pour les enfants ; une image ratée tolérée avant capture. Tests : core (nouveaux tests de repli profondeur, diagnostic, tolérance), Python 19/19, config Python = Kotlin (47 valeurs), instrumentés 17/17 offline et 16/16 sync, lint 0/0, APK release 75,5 Mo.
- **Guide de placement du bras (2026-11-27)** : sur l'écran de capture, zone en pointillés au centre (taille d'un bras d'enfant de 15 cm vu à 60 cm, calculée depuis la focale ARCore) avec les repères Épaule / Milieu (MUAC) / Coude ; message « Placez le bras gauche ici », « Amenez le bras dans le cadre » (flèche du bras détecté vers la zone), « Bras le long du corps » (bras penché > 25°) ou « Bras bien placé ✓ » (zone verte) ; en mode carte, un carré montre où poser la carte. Indication seulement : la capture dépend toujours des contrôles de qualité. Aperçu : `docs/apercu/guide_bras.png`. Logique testée dans `ArmTargetGuideTest`, rendu dans `UiTest`.
- **Deuxième essai terrain (2026-11-30, capture d'écran du Diagnostic)** : suivi ARCore OK, lumière 129, analyse 18 images/s (GPU), **épaule gauche visible 0,99 mais coude gauche 0,13** → bras refusé, message générique « Montrez le bras gauche ». L'enfant était de face : son bras gauche (à droite de l'image) était sous la manche et la main du parent, et le bras présenté dans la zone était le bras droit. Corrigé : messages précis « C'est le bras droit : tournez l'enfant… » (bras droit nettement visible), « Montrez le bras jusqu'au coude », « Montrez l'épaule », « Rapprochez-vous » si le bras est trop petit dans l'image ; panneau Diagnostic compact (seulement les erreurs). 3 nouveaux messages × 5 langues ajoutés aux enregistrements à faire.
- **Non vérifié sur téléphone** : ces corrections n'ont pas pu être essayées sur un vrai bras (l'émulateur n'a pas ARCore). Prochain essai : panneau Diagnostic, téléphone branché (`adb logcat -s MuacDiag`).

## Limites connues

1. **Rien n'a été testé sur un vrai téléphone ARCore** : placement des points (rotation de l'image), profondeur, capture, temps de calcul (< 3 s non vérifié ; ≈ 4 s pour l'encodeur MobileSAM sur l'émulateur, non représentatif), lisibilité au soleil.
2. **Précision non démontrée** : les objectifs (≤ 5 mm sur objets, ≤ 10 mm sur adultes) sont des objectifs ; la correction α, β vaut 1 et 0 tant que la calibration n'est pas faite.
3. **Couverture angulaire** : avec un arc de 60–90°, l'ajustement d'ellipse ne peut pas atteindre ± 1 mm si les largeurs ont 1 mm de bruit (limite statistique, voir DECISIONS) ; viser 90–120°.
4. **Téléphones sans ARCore** : aucune mesure possible, même avec la carte.
5. **Audio** : les 100 fichiers sont vides ; synthèse vocale en français et en arabe seulement, en attendant les enregistrements.
6. **Pictogrammes** simples, à améliorer (notamment « bras découvert »).
7. **Peaux foncées / lumière dure** : MobileSAM n'a été vérifié que sur images synthétiques ; risque à mesurer séparément par teinte de peau (§13), ajustement prévu en phase 2 (T10).
8. **Taux de refus** : seules les sessions de recherche enregistrent les refus ; sinon les noter à la main.
9. **Clé de signature** : à créer et sauvegarder par l'équipe (une clé perdue empêche toute mise à jour).
10. Phase 10 (ajustement de MobileSAM sur données d'enfants) : non commencée, dépend de l'avis éthique.

## Tâches que seuls les humains peuvent faire (§10)

- [ ] Vérifier chaque téléphone sur la liste officielle ARCore et installer « Google Play Services for AR ».
- [ ] Installer l'APK, tester sur appareil (TP-T0.2), remonter les erreurs (captures d'écran, `adb logcat`).
- [ ] Imprimer `docs/carte_aruco_50mm.pdf` à 100 % et vérifier l'échelle avec une règle (10 cm / 5 cm).
- [ ] Rassembler 10 objets de périmètre connu (110–160 mm), mesurer leur périmètre au ruban.
- [ ] Obtenir le consentement écrit des volontaires adultes et faire les mesures au ruban.
- [ ] Enregistrer les messages audio en hassaniya, pulaar, soninké, wolof (et français).
- [ ] Obtenir l'avis du comité d'éthique et un partenaire de santé avant toute mesure sur des enfants (phase 2).
- [ ] Faire valider le choix de licence du code (Apache 2.0 proposé) par l'encadreur — et l'usage de JUnit (EPL 2.0, tests uniquement).
- [ ] **Décider de l'arc de capture** (60° prévu vs 90–120° recommandé, voir DECISIONS).

## Limites connues

- Aucune validation sur appareil à ce stade.
- Le module `app` ne contient que les outils de faisabilité de la phase 1 (pas encore le parcours E0–E9).
- La correction α, β vaut encore 1 et 0 (pas de données de calibration) : les MUAC affichés sont les périmètres géométriques bruts.
- Sur un téléphone **non ARCore**, la capture guidée ne fonctionne pas (ARCore fournit les poses même en mode carte).
- Messages audio : fichiers vides tant que l'équipe n'a pas enregistré les voix ; synthèse vocale en français et en arabe en attendant.
- Le pointage manuel des bords en T1.3 ajoute environ ±3 mm d'erreur de périmètre (1 px par bord).
