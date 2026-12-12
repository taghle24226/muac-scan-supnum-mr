# Décisions techniques

Format : date — sujet — décision — raison.

## 2026-11-26 — Outils de compilation

- **Gradle 9.9.2**, **Android Gradle Plugin 9.5.3**, **Kotlin 2.4.21** : dernières versions stables au moment de la mise en place (vérifiées sur services.gradle.org, Google Maven et Maven Central).
- Le module `core` est un module **Kotlin/JVM pur** (plugin `org.jetbrains.kotlin.jvm`), sans aucune dépendance Android, testé avec **JUnit 5**. Couverture mesurée avec **Kover** (Apache 2.0).

## 2026-11-26 — Convention d'angle de l'ellipse

- `largeur(θ) = 2·sqrt(a²cos²(θ−φ) + b²sin²(θ−φ))` (§5.5). Avec cette forme, la largeur vue est maximale (2a) quand θ = φ. On interprète donc θ comme la direction **dans laquelle on mesure la largeur** (direction perpendiculaire au rayon de vue, dans le plan de section). `ViewAngleEstimator` renvoie l'angle de la direction de vue ; le changement de repère (+90°) est sans effet sur le périmètre puisque φ est libre. Documenté ici pour que le notebook Python utilise la même convention.

## 2026-11-26 — Contraintes de l'ajustement d'ellipse

- Contraintes 15 mm ≤ b ≤ a ≤ 60 mm (§5.5) appliquées par **projection** après chaque pas de Gauss–Newton amorti (Levenberg–Marquardt). Si b > a après un pas, on échange a et b et on tourne φ de 90° (même ellipse).
- Sans au moins 3 images et ≥ 30° de couverture, on se replie sur le modèle circulaire (P = π·médiane(w)).

## 2026-11-26 — Seuils

- Tous les seuils sont dans `core/src/main/kotlin/.../config/MeasurementConfig.kt` (règle 5). Le module `app` lit cette configuration ; il ne définit aucun seuil.

## 2026-11-26 — Conversion px → mm : forme exacte de la correction Z_surface → Z_axe

- Le §5.4 propose « Z_axe ≈ Z_surface + épaisseur/2 » itéré. `ScaleConverter.depthWidthMm` utilise la forme exacte pour une section circulaire vue en perspective : demi-largeur image = f·r / sqrt(Z_s² + 2·Z_s·r), résolue par point fixe (3 itérations, `axisDepthIterations`). Sur cylindres synthétiques parfaits l'erreur est < 0,01 mm (CA T2.3 : < 0,5 mm). La formule naïve w·Z_s/f sous-estime d'environ d²/(2·Z) ≈ 1,3 mm pour d = 40 mm à 600 mm.

## 2026-11-26 — Limite statistique de l'ajustement d'ellipse (constat important)

Mesuré sur 300 tirages, 12 images, bruit gaussien sur les largeurs (`EllipseFitterTest`) :

| Couverture | bruit 0,5 mm | bruit 1 mm |
| --- | --- | --- |
| 60° | 1,75 mm | 3,30 mm |
| 90° | 0,74 mm | 1,46 mm |
| 120° | 0,46 mm | 0,91 mm |
| 180° | 0,38 mm | 0,75 mm |

(erreur absolue moyenne sur le périmètre ; biais ≈ 0 dans tous les cas ; l'incertitude estimée par l'ajusteur est cohérente avec l'erreur observée.)

Conséquences :
- Le CA de T2.5 (« ±1 mm avec bruit 1 mm ») n'est **pas atteignable** avec un arc de 60–90° : c'est une limite d'identifiabilité (on ne voit qu'une partie de la section), pas un défaut du code. Le test vérifie donc ±1 mm à 120° (bruit 1 mm) et à 90° (bruit 0,5 mm), et < 2 mm à 90° (bruit 1 mm).
- À 60° de couverture, le modèle circulaire n'est pas meilleur (erreur ≈ 6 mm si la section est elliptique).
- **Recommandation à valider par l'équipe** : viser un arc de 90° minimum (idéalement 120°) et réduire le bruit des largeurs (masques de qualité, médiane sur 5 lignes). `targetCoverageDeg` reste à 60° (valeur du cahier des charges) en attendant les essais T1.3 ; à ajuster dans `MeasurementConfig`.

## 2026-11-26 — Unités et repères

- Tout le module `core` travaille en **millimètres**. ARCore fournit des poses en **mètres** : la couche `ar/` de l'application doit multiplier les translations par 1000 avant de construire `Pose`.
- `Pose` suit la convention ARCore (caméra regardant vers −Z, +Y en haut) et doit provenir de `Camera.getPose()` (pose du capteur physique, alignée avec l'image CPU), **pas** de `getDisplayOrientedPose()`. À vérifier sur appareil (T3.3).
- `DepthSampler` associe les pixels de profondeur aux pixels de l'image CPU par simple rapport de tailles (§5.4). Si l'image CPU et l'image de profondeur n'ont pas le même rapport d'aspect sur un appareil donné, il faudra utiliser `Frame.transformCoordinates2d` ; à vérifier sur appareil (T3.9).

## 2026-11-26 — Fichiers de test partagés Python ↔ Kotlin

- `research/scripts/synthetic_cylinders.py` (bibliothèque standard uniquement) génère `android/core/src/test/resources/synthetic_cases.json`. `SharedFixtureTest` (Kotlin) l'exécute ; `03_geometrie.ipynb` lira le même fichier. Lecture JSON côté tests avec `kotlinx-serialization-json` (Apache 2.0), dépendance de test uniquement.

## 2026-11-26 — Outils de build

- JUnit **5.14** (et non JUnit 6, sorti entre-temps) pour respecter le §9.1.
- Pas de `jvmToolchain` (aucun JDK 17 installé sur la machine de développement) : `jvmTarget = 17` avec le JDK disponible (21).
- AGP 9 intègre Kotlin : le plugin `org.jetbrains.kotlin.android` n'est plus appliqué au module `app`.
- Compose 1.13 (BOM 2026.11.01) impose `compileSdk 37.1` (version mineure du SDK).
- Le module `app` ne déclare pour l'instant que Compose + `core` ; ARCore, MediaPipe, ONNX Runtime, OpenCV, Room/SQLCipher sont déclarés dans `libs.versions.toml` et seront ajoutés aux phases 3–5.

## 2026-11-26 — Phase 1 : outils de faisabilité

- **Mode de mise à jour ARCore** : `UpdateMode.LATEST_CAMERA_IMAGE` (le rendu ne bloque pas sur la caméra). Configuration caméra : la plus petite image CPU de largeur ≥ 1280 px (`minCpuImageWidthPx`), sinon la plus grande (T4.1).
- **Profondeur** : `DepthMode.RAW_DEPTH_ONLY` si supporté, sinon `DISABLED` (le mode carte prendra le relais). API vérifiées à la compilation avec ARCore 1.57 : `Frame.acquireRawDepthImage16Bits`, `acquireRawDepthConfidenceImage`, `Camera.getImageIntrinsics`, `Frame.transformCoordinates2d(VIEW → IMAGE_PIXELS)`.
- **Test objet (T1.3)** : la profondeur est la médiane des pixels fiables dans un rectangle centré sur le milieu des deux bords touchés : ±25 % de la largeur en travers, ±100 % le long du tube (`MeasurementConfig.ObjectTest`). Le résultat est calculé dans `core` (`ObjectTestCalculator`, testé). On enregistre **les deux** périmètres : formule simple du cahier des charges (w × Z_surface / f) et forme corrigée (Z_axe), pour les comparer dans `05_evaluation`.
- **Journal CSV T1.3** : stocké en clair dans le stockage privé de l'application. Acceptable car il ne contient **que des objets** (aucune donnée personnelle) ; les mesures de personnes passeront par Room + SQLCipher (T5.4).
- **Navigation provisoire** : un menu « Phase 1 » remplace l'accueil jusqu'à la phase 6.

## 2026-11-26 — Notebooks

- Les notebooks sont **générés** par `research/scripts/build_notebooks.py` (source Python lisible dans git) ; modifier ce script, pas le `.ipynb`.
- La logique est dans le paquet `research/muac/` (port Python de `core`, testé par `pytest research/tests`), réutilisé par 03_geometrie. `scripts/check_config_sync.py` vérifie que `muac/config.py` a les mêmes valeurs que `MeasurementConfig.kt`.
- `01_mediapipe_mobilesam` : sur une photo il n'y a pas d'échelle en mm ; les 5 lignes de mesure sont écartées de ±5 % de |E − S| (`SPREAD_FRACTION`, paramètre d'affichage propre au notebook). Les images annotées montrent des personnes : elles sont écrites dans `research/data/output_01/` (ignoré par git).
- Nouvelles valeurs dans `MeasurementConfig` : `initialWidthFractionOfArmLength = 0.4` (largeur supposée avant le masque, pour placer les invites négatives), `Segmentation(samInputSize = 1024, morphKernelPx = 5, maskLogitThreshold = 0)`.
- Les deux notebooks s'exécutent en local (Python 3.15, MediaPipe 1.2.3, torch 2.15, MobileSAM) : test de fumée MobileSAM sur image synthétique (bande de 60 px mesurée à 60,0 px) ; 05 sur données de démonstration simulées. **Pas encore exécutés sur Colab ni sur de vraies photos.**

## 2026-11-26 — Phase 3 : vision sur Android

### Export MobileSAM → ONNX (T3.4)
- Deux fichiers : encodeur (`image` [1,3,1024,1024] normalisée et complétée → `image_embeddings`) et décodeur `SamOnnxModel(return_single_mask=False)` (4 masques ; l'application garde le meilleur des masques 1 à 3 selon `iou_predictions`, comme `SamPredictor(multimask_output=True)`). Opset 17. La boîte est passée comme deux points étiquetés 2 et 3.
- **Bogue évité** : après `torch.onnx.export`, le même objet PyTorch ne donne plus les mêmes masques (IoU jusqu'à 0,72 avec le graphe exporté et avec un modèle rechargé). Les références et l'export utilisent donc chacun un modèle **fraîchement chargé**. Avec cette correction, ONNX Runtime reproduit PyTorch exactement (écart des logits 0,0).
- **Poids en float16, calcul en float32** : chaque grand initialiseur devient float16 + nœud `Cast` vers float32. Taille 44,5 → 25,0 Mo ; IoU minimale contre PyTorch 0,9989 (10 images), même vitesse. Nécessaire pour l'APK < 80 Mo.
- `onnxruntime` n'a pas de paquet pour Python 3.15 (machine de développement) : la vérification ONNX ↔ PyTorch est faite en Kotlin par `SamOnnxSegmenterTest` avec **ONNX Runtime Java 1.32, la même version que sur Android** ; le notebook 02 la refait en Python quand `onnxruntime` est disponible (Colab).
- Les images de vérification sont **synthétiques** (bandes « bras » sur fond avec objets parasites) : aucune donnée personnelle dans le dépôt. La vérification sur 10 vraies photos reste à faire (notebook 02 sur Colab).

### Module `:segmentation` (JVM pur)
- `SamOnnxSegmenter` utilise l'API Java d'ONNX Runtime, identique sur Android et sur ordinateur : `compileOnly` sur l'artefact JVM, l'application fournit `onnxruntime-android`. Cela permet de tester l'inférence réelle en test unitaire JVM.

### Abandon d'OpenCV (écart au §4.2)
- Mesure : APK release sans OpenCV = 89,9 Mo (poids SAM en float32) ; la seule bibliothèque native d'OpenCV pour arm64 fait 32,7 Mo (≈ 12,5 Mo compressée). Avec OpenCV, l'APK dépasserait nettement 80 Mo (§3).
- OpenCV ne servait qu'à : flou (laplacien), luminosité, morphologie / composantes connexes, ArUco. Ces quatre fonctions sont réimplémentées en **Kotlin pur dans `core`** et **vérifiées contre OpenCV** :
  - laplacien `ksize = 1` : identique à `cv2.Laplacian` (écart < 1e-6) ;
  - ouverture/fermeture avec noyau elliptique + composante connexe : **0 pixel de différence** avec `cv2` sur 8 cas ;
  - ArUco DICT_4X4_50 (`core/card/ArucoDetector`) : 12/12 marqueurs détectés sur rendus en perspective, erreur moyenne des coins **0,16 px** contre 0,22 px pour OpenCV `CORNER_REFINE_SUBPIX` (vérité terrain exacte), erreur d'échelle max 0,1 %. Aucun faux positif sur un carré noir.
- Bénéfice secondaire : ces fonctions sont maintenant testées unitairement et partagées avec le notebook (mêmes conventions).

### Taille de l'APK
- Uniquement `arm64-v8a` (tous les téléphones compatibles Depth API sont en ARM 64 bits). Bibliothèques natives compressées dans l'APK (`useLegacyPackaging`). R8 activé en release.
- **APK release `offline` : 70,4 Mo** (objectif < 80 Mo). Plus gros éléments : ONNX Runtime 13,7 Mo compressé, modèles 47,4 Mo (SAM 25,0 + selfie multiclasse 16,4 + pose 5,8), MediaPipe 7,3 Mo.
- La version release est temporairement signée avec la clé de débogage pour mesurer la taille ; la vraie clé arrive en T9.1.

### Permissions réseau ajoutées par les bibliothèques
- ONNX Runtime Android déclare INTERNET ; MediaPipe Tasks embarque `com.google.android.datatransport` (télémétrie d'usage) qui déclare INTERNET et ACCESS_NETWORK_STATE.
- La variante `offline` les **retire** (`src/offline/AndroidManifest.xml`, `tools:node="remove"`) et une vérification Gradle fait **échouer la compilation** si l'une d'elles réapparaît dans le manifeste fusionné (testé en la cassant volontairement).
- À vérifier sur appareil : que la télémétrie MediaPipe échoue silencieusement sans permission (pas de plantage) — voir TP-T3.

### Orientation des images (T3.3)
- Toute la géométrie de `core` reste dans le repère de l'image CPU ARCore (orientation du capteur), où vivent les intrinsèques et la profondeur. MediaPipe reçoit une image **redressée** (rotation = orientation du capteur − rotation de l'écran) et ses points sont ramenés dans le repère capteur par `YuvConverter.outputToSource`. MobileSAM travaille directement dans le repère capteur. À valider sur appareil.
- Conversion YUV_420_888 → ARGB en Kotlin pur (BT.601 pleine échelle), avec sous-échantillonnage entier pour le guidage en direct (`liveDownsample = 2`).

## 2026-11-26 — Phase 4 : capture guidée

- **MediaPipe en mode IMAGE (et non LIVE_STREAM) pour le guidage** : en LIVE_STREAM les points arrivent de façon asynchrone et MediaPipe peut sauter des images sans appeler le rappel ; il faudrait alors réassocier chaque résultat à la profondeur et à la pose de la même image ARCore. En mode IMAGE, sur un fil d'analyse unique qui ne prend une nouvelle image que lorsqu'il est libre (les autres sont abandonnées), les points, la profondeur, la pose et la luminance viennent **toujours de la même image** — indispensable pour la géométrie. La cadence visée (≥ 10 analyses/s) reste à mesurer sur appareil ; `PoseDetector.live` reste disponible.
- **Fils** : le fil GL copie l'image CPU (YUV), la profondeur brute, la pose et les intrinsèques dans un `FrameSnapshot` puis ferme immédiatement les images ARCore ; le fil d'analyse fait MediaPipe, le segmenteur de manches (1 image sur 3, `sleeveEveryNFrames`), la carte ArUco (mode carte, sur la luminance sous-échantillonnée), puis la logique pure de `core` (`LiveFrameEvaluator` → `QualityChecker` → `CaptureSession`).
- **Axe du bras figé au début de la capture** : avant la capture, l'axe 3D (S et E dé-projetés avec la profondeur) est recalculé à chaque image ; à l'image qui démarre la capture il est figé, et tous les angles θ des images clés sont mesurés dans ce même repère (`CaptureSession`).
- **Mode carte** : sans profondeur, l'axe 3D est obtenu en supposant le bras dans le plan de la carte, Z = f × (mm/px).
- **Surimpression** : segment S–E, points S, E, M et trait perpendiculaire à M (là où le MUAC est mesuré). Le contour du bras (masque MobileSAM) n'est pas affiché en direct : MobileSAM coûte ≈ 0,3 s par image et n'est exécuté que sur les images clés (phase 5).
- **Audio** : fichier `res/raw/<langue>_<message>.ogg` s'il existe ; sinon synthèse vocale Android pour le français et l'arabe uniquement (voix hors ligne). Limitation : 1 message / 2 s, pas de répétition du même message avant 6 s (`GuidanceAnnouncer`, testé).
- **Fin de phase 4** : l'état `Processing` affiche le nombre d'images clés ; le calcul est branché en phase 5 (`MeasurementOrchestrator`).

## 2026-11-26 — Phase 5 : calcul, résultat, données

### Calcul (T5.1)
- `MeasurementOrchestrator` (Dispatchers.Default) : pour chaque image clé, YUV pleine résolution → MobileSAM (repère capteur) → masque nettoyé → profondeur **ré-échantillonnée dans le masque** autour de M → largeur (5 lignes, médiane) → `KeyFrame` → `MeasurementPipeline` (core). Logique pure dans `core` (`KeyframeMeasurer`, `KeyframeSubset`), testée.
- **Budget de 3 s** : les 6 images clés les plus réparties en angle (`reducedKeyframes`) sont traitées d'abord ; les suivantes seulement tant que le temps écoulé + le temps moyen par image reste sous `processingBudgetMs`. Un téléphone lent se limite donc tout seul à 6 images ; un téléphone rapide les utilise toutes.
- Mode carte : le marqueur est recherché en pleine résolution sur chaque image clé ; une image clé où il est caché est ignorée (pas d'échec global).
- Temps par étape (conversion, segmentation, largeur, ajustement, total) journalisés (`adb logcat -s MuacScan`) et enregistrés (colonne `temps_calcul_ms`, et détail dans les sessions de recherche).

### Parcours et écrans
- E2 (fiche enfant) est fait dès la phase 5 parce que l'enregistrement en a besoin (âge, sexe, consentement obligatoire) ; E3 (consignes) viendra en phase 6. Ordre : E2 → E4 → E5 → E6 → E7.
- Un résultat n'est **jamais** affiché si le pipeline rejette la mesure (§0 règle 7) : écran « Mesure impossible » avec « Recommencer » et le conseil de mesurer au ruban.
- E7 : le MUAC est toujours affiché, même si l'œdème décide la classe ; « Vérifier au ruban » selon le classeur (bornes ± 3 mm, incertitude > 5 mm). Lecture audio : `res/raw/<langue>_result_<classe>.ogg`, sinon synthèse vocale fr/ar.

### Stockage (T5.4)
- Room 2.8 (KSP) + **SQLCipher for Android 4.20** (`SupportOpenHelperFactory`). Schéma v1 exporté dans `app/schemas/` (base des futures migrations).
- Passphrase aléatoire de 32 octets, **chiffrée par une clé AES-256-GCM de l'Android Keystore** (jamais extractible) et stockée dans les préférences privées. Désinstaller l'application rend les données illisibles (voulu).
- Aucune photo n'est stockée hors mode recherche (§2.4). La sauvegarde Android (cloud/transfert) est désactivée (`allowBackup=false`, règles d'extraction).

### Export CSV (T5.5)
- En-têtes français, séparateur `;`, **virgule décimale** (Excel en français), UTF-8 avec BOM, fin de ligne CRLF. Les textes libres sont neutralisés contre l'injection de formules (`=`, `+`, `-`, `@` préfixés d'une apostrophe). Lecture Python : `pd.read_csv(f, sep=";", decimal=",", encoding="utf-8-sig")`.

### Mode recherche (T5.6, T5.7)
- Désactivé par défaut ; code PIN (≥ 4 chiffres, haché PBKDF2-HMAC-SHA256 120 000 itérations, sel aléatoire) requis pour l'activer, le désactiver et exporter.
- Une session n'est enregistrée que si le mode est actif **et** que la case « accord spécifique » est cochée sur E2.
- Format : `SessionArchive` (ZIP : `session.json`, JPEG pleine résolution, profondeur et confiance en **PNG 16 bits** — encodeur Kotlin pur, Android ne sait pas écrire de PNG 16 bits —, JSON par image avec intrinsèques, pose en mm + quaternion, θ, points MediaPipe). Le code ménage n'est **pas** mis dans les sessions (seulement âge et sexe).
- Chaque session est chiffrée (AES-GCM, clé Keystore) ; l'export déchiffre dans le cache vers un ZIP partagé par la feuille de partage, et les exports précédents sont effacés à chaque ouverture de l'écran recherche.
- Plan B (T5.7) : sur l'écran « Mesure impossible », bouton « Exporter la session » (avec PIN) si la session a été enregistrée.
- `research/scripts/read_session_zip.py` lit ces ZIP ; son test lit un ZIP **écrit par le code Kotlin** (`research/tests/fixtures/session_v1.zip`, régénéré par `./gradlew :core:test -Pmuac.writeFixtures=true` ; le test Kotlin échoue si le format change sans régénération).

### Compatibilité API 24 et licences
- `java.util.Base64` et `java.time` exigent l'API 26 : remplacés par `kotlin.io.encoding.Base64` et `SimpleDateFormat`. La désucrage (`desugar_jdk_libs`) a été **écarté** : sa licence est GPL v2 + Classpath Exception (§0 règle 3).
- Audit des 134 dépendances d'exécution (`research/scripts/license_audit.py`) : Apache 2.0 / MIT / BSD + ARCore ; deux cas revus à la main : SQLCipher (BSD 3 clauses, notice à afficher dans l'écran Licences) et `checker-compat-qual` (double licence GPL2+CPE / **MIT**, utilisée sous MIT ; annotations uniquement).

## 2026-11-26 — Phase 6 : interface, langues, accessibilité

- **Navigation** : Navigation Compose (Apache 2.0), écrans E0 (premier lancement), E1 (accueil), E2→E3→E4→E5→E6→E7 (parcours), E8, E9, « À propos et licences », « Mode recherche » et « Outils de l'équipe » (outils de faisabilité de la phase 1, accessibles uniquement depuis E9).
- **Langue de l'interface** choisie dans l'application (E0, E9), indépendamment de la langue du téléphone : `AppSettings.wrap` applique la locale et la direction de mise en page (droite à gauche pour l'arabe) dans `attachBaseContext` ; un changement recrée l'activité. Pas de dépendance AppCompat.
- **Langue audio** séparée de la langue de l'interface (ex. interface en arabe, audio en hassaniya). Codes ISO 639 : `fr`, `mey` (hassaniya), `fuc` (pulaar), `snk` (soninké), `wo` (wolof) ; `ar` en plus, par synthèse vocale.
- **Fichiers audio** : 20 messages × 5 langues = 100 fichiers `res/raw/<langue>_<message>.ogg` **vides**, générés avec `docs/AUDIO_MESSAGES.md` par `research/scripts/make_audio_placeholders.py` (n'écrase jamais un enregistrement). Un fichier vide est ignoré (synthèse vocale fr/ar, sinon silence).
- **Pictogrammes** (T6.4) : 12 dessins vectoriels simples (48×48, traits), teintés par Compose ; **jamais retournés** en droite à gauche (`autoMirrored=false`) puisque « bras gauche » désigne l'anatomie de l'enfant.
- **Accessibilité** (§3) : thème clair à fort contraste (texte noir sur blanc, vert foncé ≥ 7:1), typographie par défaut ≥ 18 sp, boutons ≥ 56 dp (72–96 dp sur l'accueil).
- **E0 — compatibilité** : `ArCoreApk.checkAvailability` puis une session ARCore éphémère pour `isDepthModeSupported(RAW_DEPTH_ONLY)`. Sans profondeur (ou téléphone non ARCore) → mode carte enregistré dans les paramètres. Limite : la capture guidée utilise ARCore pour les poses même en mode carte ; un téléphone **non ARCore** ne peut donc pas mesurer avec la version actuelle (à traiter si l'équipe n'a pas de téléphone ARCore, cf. §13).
- **Synchronisation** : le réglage n'apparaît que dans la variante `sync`, désactivé par défaut, adresse HTTPS obligatoire ; l'envoi lui-même est la phase 7.
- **Tests d'interface** : Compose UI Test **instrumentés** (`app/src/androidTest`, `./gradlew connectedOfflineDebugAndroidTest`), exécutés sur l'émulateur Android 37 de la machine de développement : consentement obligatoire, avertissement d'âge, affichage des classes et de « Vérifier au ruban », œdème prioritaire, saisie au ruban, boutons de l'accueil, arabe en droite à gauche. Robolectric (tests sur la JVM) a été essayé puis écarté : il télécharge un environnement Android de plusieurs centaines de Mo, trop lourd sur la connexion mobile de l'équipe.
- Ces tests ont trouvé un vrai défaut : sur E2, toucher la phrase de consentement ne cochait pas la case (seule la petite case réagissait). Toute la ligne est maintenant cliquable (cible ≥ 56 dp).
- Vérification visuelle sur l'émulateur (captures d'écran) : E0 (langues, 3 images, compatibilité), E1, E9, E2 et E3 en arabe (droite à gauche correcte, pictogrammes non retournés), « À propos ». La capture (E4) n'est pas testable sur l'émulateur sans ARCore.

## 2026-11-26 — Phase 7 : synchronisation et télémétrie des bibliothèques

### Synchronisation (T7.1, T7.2)
- Tout le code réseau est dans le jeu de sources **`src/sync`** (WorkManager, `HttpsUploader`, `SyncWorker`) ; la variante `offline` reçoit un `SyncScheduler` vide. Vérifié dans les APK release (`dexdump`) : 0 classe WorkManager et 0 classe de synchronisation dans `offline`.
- `HttpsUploader` utilise `java.net` (aucune bibliothèque HTTP en plus) : HTTPS obligatoire, redirections refusées, certificats vérifiés par le système, configuration réseau `cleartextTrafficPermitted=false`. Testé sur la JVM contre un vrai serveur TLS local (certificat auto-signé) : succès, nouvel essai (5xx, 429, réseau absent), refus (4xx, HTTP, adresse invalide), certificat non reconnu refusé.
- Données envoyées : mesures seulement ; **pas le code ménage** (identifiant) ni d'identifiant matériel (identifiant d'installation aléatoire). Contrat du serveur : `docs/SYNC.md`.
- Base de données en version 2 (colonne `syncedAtMs`), migration 1 → 2 testée sur l'émulateur (`MigrationTest`). Une mesure au ruban ajoutée après l'envoi remet la mesure « à envoyer ».

### Télémétrie cachée dans les bibliothèques (constat important)
En vérifiant les APK, deux bibliothèques se sont révélées émettrices de données d'usage :
1. **ONNX Runtime Android 1.32** contient un module `ai.onnxruntime.telemetry` (client HTTP, informations sur l'appareil, l'alimentation et la connectivité) démarré **à chaque lancement** par un `ContentProvider` (`TelemetryInitializer`), qui charge aussi la bibliothèque native de 36 Mo au démarrage.
2. **MediaPipe Tasks** crée toujours un `RemoteLoggingClient` qui envoie des statistiques d'usage à Google via `datatransport` (Firebase logging), sans option pour le désactiver.

Mesures prises (dans les deux variantes) :
- le fournisseur `TelemetryInitializer` est **retiré** du manifeste, et `OrtEnvironment.setTelemetry(false)` est appelé ;
- les composants d'envoi de `datatransport` (`TransportBackendDiscovery`, `JobInfoSchedulerService`, `AlarmManagerSchedulerBroadcastReceiver`) sont **retirés** : les événements ne peuvent jamais être téléversés ;
- variante `sync` : la configuration de sécurité réseau n'accorde **aucune autorité de confiance à `googleapis.com`** : toute connexion TLS y échoue (vérifié sur l'émulateur avec un vrai réseau : « Trust anchor for certification path not found ») ;
- une vérification Gradle fait échouer la compilation si l'un de ces composants revient ; un test instrumenté (`VisionSmokeTest`) vérifie que MediaPipe et MobileSAM fonctionnent sans eux.
- Variante `offline` : de toute façon aucune permission INTERNET, donc aucun envoi possible.

### Divers
- `room-testing` exige kotlinx-serialization ≥ 1.8 : contrainte de version ajoutée (bibliothèque Apache 2.0 déjà présente).
- Sur l'émulateur (processeur ARM émulé, non représentatif), l'encodeur MobileSAM prend ≈ 4 s ; le temps réel sur téléphone reste à mesurer (TP-T5).

## 2026-11-26 — Phase 8 : recherche, calibration, évaluation

- **Port Python du §5** (`research/muac/pipeline.py`) : même algorithme et mêmes constantes que `core` (`check_config_sync.py` vérifie maintenant 46 valeurs). Les tests Kotlin écrivent leurs résultats sur les 30 cas synthétiques partagés (`research/tests/fixtures/kotlin_synthetic_results.json`, régénérés par `./gradlew :core:test -Pmuac.writeFixtures=true`) ; `pytest` compare : **écart max 4,9 × 10⁻⁷ mm** (critère T8.1 : < 0,5 mm).
- **Identifiant de participant** : la calibration et l'évaluation séparent par personne grâce au champ « code ménage » de l'application. Pour les volontaires adultes, l'équipe y saisit `V01`, `V02`… (protocole mis à jour). Les sessions de recherche ne contiennent pas ce code ; le lien se fait par la colonne `session_recherche` de l'export CSV.
- **Calibration (04)** : séparation déterministe par participant (graine 2026, 1/3 en test), moindres carrés sur l'entraînement, erreurs **uniquement sur le test**, avant et après correction ; α, β écrits dans `research/output/04_calibration.json` et sous forme de code Kotlin à recopier dans `MeasurementConfig`. Le notebook 05 applique ce α, β au périmètre **brut** et n'évalue que les participants de test.
- **Évaluation (05)** : objets (erreur, Bland-Altman, répétabilité, par objet / distance / lumière, go/no-go) ; personnes (erreur, Bland-Altman, répétabilité par participant, temps de calcul, taux de refus à partir des sessions de recherche) ; enfants en phase 2 (sensibilité / spécificité MAS < 115 et MAG < 125, matrice de confusion 3 × 3, référence = ruban).
- **Sorties pour le rapport (T8.4)** : tableaux CSV (`;`, UTF-8 BOM) et figures PNG dans `research/output/`. Les sorties de démonstration portent le suffixe `_DEMO` et ne sont jamais commitées (`.gitignore`).

## 2026-11-26 — Refonte de l'interface et vérification complète sur émulateur

### Identité visuelle (`ui/theme/Theme.kt`, `ui/design/Design.kt`)
- Vert « santé » profond (#0B5D3B) comme couleur de marque, fond sable (#F7F3EA : moins éblouissant que le blanc pur au soleil, contraste ≥ 15:1 avec le texte), cartes blanches arrondies.
- **Motif signature : le ruban MUAC** (rouge | jaune | vert avec graduations) sous chaque en-tête. Les trois couleurs OMS sont réservées au sens (classes, cadre de capture, ruban).
- Composants réutilisables : en-tête dégradé avec retour (flèche inversée en arabe), tuiles d'action avec pictogramme, cartes de section, choix larges (≥ 56 dp, coche visible), cases de consentement cliquables sur toute la ligne, points d'étape E2→E7, avis colorés.
- **Écran résultat** : en-tête entièrement à la couleur de la classe OMS, MUAC en 76 sp, et **jauge « ruban MUAC »** 95–155 mm avec zones OMS, aiguille animée et bande ± incertitude (dessinée de gauche à droite même en arabe, comme un vrai ruban).
- Historique : compteurs par couleur (qui servent aussi de filtre), cartes avec pastille MUAC colorée, état vide explicite.
- Écran de démarrage Android 12+ aux couleurs de l'application ; pictogramme « bras » redessiné (bras gauche avec bande MUAC à mi-bras).
- Accessibilité conservée : texte ≥ 18 sp, boutons ≥ 60 dp, contraste fort ; 0 avertissement lint.

### Mesure simulée (versions de test uniquement)
- `measure/SimulatedCapture.kt` : 10 images synthétiques exactes (cylindre de périmètre connu, sténopé f = 1000 px, profondeur constante) passées dans **toute la chaîne réelle** : MobileSAM sur Android, profondeur dans le masque, largeurs, ellipse, œdème, résultat, base SQLCipher, historique, CSV, session de recherche.
- Accessible seulement via Paramètres → Outils de test, si `BuildConfig.DEBUG` ; **absente de l'APK release** (vérifié dans le fichier de correspondance R8). Les mesures simulées portent le code ménage « SIMULATION ».
- Résultats sur l'émulateur : périmètre vrai 138,0 mm → mesuré **138,2 mm** (± 1,6) ; 110,0 mm → **108,9 mm** (MAS, rouge). Le budget de 3 s a correctement réduit à 6 images clés quand l'inférence était lente.

### Vitesse : XNNPACK
- ONNX Runtime utilise maintenant le fournisseur **XNNPACK** (noyaux optimisés ARM, inclus dans onnxruntime-android) avec repli CPU. Sur l'émulateur : encodeur MobileSAM **10 s → 2,0 s**, décodeur 830 → 89 ms. Le temps réel sur téléphone reste à mesurer (TP-T5).

## 2026-11-26 — Voix : fiabilité et langues

- **`<queries>` TTS_SERVICE** dans le manifeste : obligatoire depuis Android 11 (visibilité des paquets) pour se lier au moteur de synthèse vocale. Ne donne aucun accès réseau.
- **Texte lu dans la langue de la voix**, pas de l'interface : ressources FR/AR chargées par `createConfigurationContext`.
- **Repli en attendant les enregistrements** (`AudioLanguage.ttsFallback`) : hassaniya → voix arabe (dialecte arabe, compris), pulaar / soninké / wolof → voix française (langue de l'administration et des formations en santé). Un enregistrement non vide `res/raw/<code>_<message>.ogg` est toujours prioritaire. Choix à valider avec les agents de terrain.
- **Voix hors ligne en priorité** : parmi les voix installées, celles qui ne demandent pas Internet ; le texte envoyé au moteur est un message générique, jamais une donnée de l'enfant.
- Attributs audio `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` / `CONTENT_TYPE_SPEECH` ; débit 0,9 (écoute en extérieur, personnes non francophones natives).
- Consignes : chacune lue une fois en entier (attente de la fin réelle du message, au plus 12 s), puis défilement silencieux ; « Écouter » pour relire.

## 2026-11-27 — Capture sur enfant : profondeur, modèle de pose, tolérance

Retour terrain : sur le bras d'un enfant, la capture automatique ne démarrait jamais. Corrections faites sans données de terrain (aucun journal disponible) ; à vérifier avec le panneau Diagnostic / `MuacDiag`.

- **Profondeur ARCore `AUTOMATIC` au lieu de `RAW_DEPTH_ONLY`** (écart à la spec §5.4). La profondeur brute n'a de pixels confiants que là où le téléphone a bougé ; quand l'agent tient le téléphone immobile (ce que le guidage demande) sur un bras fin, il reste rarement 30 pixels de confiance ≥ 200 autour de M → « Bougez doucement le téléphone » sans fin. La profondeur brute reste prioritaire ; si elle est trop éparse dans la zone, la **profondeur lissée** d'ARCore (même résolution, dense) est utilisée (`DepthSampler`, drapeau `dense`). Dans ce cas l'incertitude reçoit un terme `denseDepthPenaltyMm` = 1,5 mm (initial, à calibrer). Le mode recherche enregistre toujours la profondeur brute seule.
- **MediaPipe Pose `full` au lieu de `lite`** (écart à la spec §4) : plus fiable pour une personne vue de près ou partiellement (enfant sur les genoux). 9,4 Mo au lieu de 5,8 Mo. Exécution sur le **GPU** du téléphone si possible, sinon CPU (repli automatique ; vérifié sur l'émulateur : GPU).
- **Seuils de détection MediaPipe 0,3** (défaut 0,5) et **visibilité minimale épaule/coude 0,5** (au lieu de 0,6) : un petit enfant obtient des scores plus bas. Sans risque pour la mesure : la largeur vient de MobileSAM et de la profondeur, et les contrôles finaux (résidu de l'ellipse, incertitude, refus) sont inchangés. Valeurs initiales, à ajuster avec les relevés `MuacDiag`.
- **Une image non verte tolérée** pendant la demi-seconde d'attente avant capture (`greenGraceFrames` = 1) : un enfant bouge, un détecteur rate une image. La capture ne démarre que sur une image verte et ne garde que des images entièrement vertes.

## Mode « Test sur adulte » (2026-11-30)

Pour la démonstration au jury et les essais de phase 1 sur volontaires, sans enfant. Ajout sans modification du parcours enfant : `MeasurementConfig.ADULT_TEST` dérive de `DEFAULT` et ne change que la taille du bras et, depuis le 2026-12-12, les points MobileSAM (voir la section suivante) (guide 300 mm au lieu de 150 mm, demi-axe maximal de l'ellipse 90 mm au lieu de 60 mm — un bras adulte de 380 mm serait sinon tronqué, voir `AdultTestConfigTest`). Contrôles qualité, distances, profondeur, formules et correction α, β identiques. Pas de classification OMS (valable seulement de 6 à 59 mois). Résultats dans `adultes_test.csv` (code volontaire seulement), jamais dans l'historique chiffré des enfants. Les messages vocaux restent ceux de l'enfant (« bras gauche de l'enfant »).

## Points « pas le bras » de MobileSAM retirés pour les adultes seulement (2026-12-12)

Constat : `AdultAccuracyTest` échouait (bras de synthèse de 340 mm mesuré à 171,7 mm, incertitude affichée ± 1,6 mm). Les deux points négatifs placés à côté du bras font couper une partie des bras larges.

Comparaison avec et sans ces points sur 90 images de synthèse (5 décors, dont un corps collé au bras ; 2 teintes de peau ; 9 tours de 110 à 380 mm), écart de largeur ramené au tour du bras :

- **Adultes (220 à 380 mm)** : écart maximal 5,3 mm sans les points, 151 mm avec.
- **Enfants (110 à 138 mm)**, corps collé au bras : surestimation jusqu'à +6,4 mm sans les points, +3,4 mm avec. Surestimer peut faire manquer une malnutrition.

Décision : `Landmarks.useNegativePrompts` vaut `true` par défaut (enfant, inchangé) et `false` dans `MeasurementConfig.ADULT_TEST`. Le modèle MobileSAM étant partagé, `MeasurementOrchestrator` transmet le réglage du mode en cours à `ArmSegmenter.segment`.

Résultat sur l'émulateur (chaîne complète) : 220 → 218,4 ; 260 → 258,3 ; 300 → 298,6 ; 340 → 337,8 ; 380 → 377,8 mm. Mode enfant identique. Tous les tests passent.

Limites : images de synthèse seulement, à confirmer au ruban sur de vrais bras (TP-Adulte). Consigne utile : écarter légèrement le bras du corps.
