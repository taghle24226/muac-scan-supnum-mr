# MUAC-Scan — Cahier des charges technique et liste complète des tâches

> **Destinataire : Claude Code.** Ce document décrit absolument tout ce qu'il faut construire pour l'application MUAC-Scan. Lis-le en entier avant d'écrire du code. Suis l'ordre des phases. Coche chaque tâche (`- [x]`) quand elle est terminée **et** que ses critères d'acceptation sont vérifiés.
>
> **Projet** : Institut Supérieur du Numérique (SupNum), Nouakchott, Mauritanie — groupe de 9 étudiants.
> **Cheffe de projet** : Taghle Ely Abeily (24226).
> **Date** : novembre 2026.

---

## Sommaire

0. [Règles pour Claude Code](#0-règles-pour-claude-code)
1. [Contexte et objectif](#1-contexte-et-objectif)
2. [Exigences fonctionnelles](#2-exigences-fonctionnelles)
3. [Exigences non fonctionnelles](#3-exigences-non-fonctionnelles)
4. [Architecture technique](#4-architecture-technique)
5. [Algorithme de mesure (cœur du projet)](#5-algorithme-de-mesure-cœur-du-projet)
6. [Structure du dépôt](#6-structure-du-dépôt)
7. [Dépendances et licences](#7-dépendances-et-licences)
8. [Liste des tâches par phase](#8-liste-des-tâches-par-phase)
9. [Tests et validation](#9-tests-et-validation)
10. [Tâches que seuls les humains peuvent faire](#10-tâches-que-seuls-les-humains-peuvent-faire)
11. [Répartition dans l'équipe](#11-répartition-dans-léquipe)
12. [Définition de « terminé »](#12-définition-de--terminé-)
13. [Risques connus et plans B](#13-risques-connus-et-plans-b)
14. [Références techniques](#14-références-techniques)

---

## 0. Règles pour Claude Code

1. **Langage** : Kotlin pour l'application Android, Python 3.10+ pour les notebooks et scripts d'analyse.
2. **Aucun appel réseau** dans le parcours de mesure. L'application doit fonctionner **entièrement en mode avion**. Le seul code réseau autorisé est le module de synchronisation optionnel (phase 7), désactivé par défaut.
3. **Licences** : n'utilise **que** des bibliothèques sous Apache 2.0, MIT ou BSD, plus ARCore (gratuit, propriétaire Google). **Interdit** : Ultralytics YOLO (AGPL-3.0), tout modèle sous licence non commerciale (BodyM, SMIL, Depth Anything V2 Base/Large).
4. **Vérifie les API** : les noms de classes et de méthodes de ce document sont donnés à titre indicatif. Vérifie-les dans la documentation officielle de la version que tu installes (ARCore, MediaPipe Tasks, ONNX Runtime, OpenCV). Si une API a changé, adapte le code et note-le dans `docs/DECISIONS.md`.
5. **Pas de valeurs magiques** : tous les seuils (distances, flou, luminosité, seuils OMS, zone d'incertitude) sont dans un seul fichier de configuration `MeasurementConfig.kt`.
6. **Testable** : toute la logique de calcul (géométrie, correction, classification, contrôle qualité) est en **Kotlin pur**, sans dépendance Android, dans le module `core`, avec des tests unitaires.
7. **Honnêteté des résultats** : ne jamais afficher un résultat si les contrôles qualité échouent. En cas de doute, l'application affiche « Vérifier au ruban ».
8. **Langue du code** : noms de variables et commentaires en anglais ; textes affichés à l'utilisateur dans les fichiers de ressources (`strings.xml`), jamais en dur.
9. **Commits** : petits commits clairs, un par tâche ou sous-tâche. Mettre à jour `docs/PROGRESS.md` à la fin de chaque phase.
10. **Tu ne peux pas tester sur un vrai téléphone.** Pour chaque tâche qui demande un test sur appareil, écris la procédure de test dans `docs/TEST_PROCEDURES.md` et marque la tâche « à valider sur appareil ».

---

## 1. Contexte et objectif

**Problème.** En Mauritanie, près de 179 000 enfants de 6 à 59 mois souffrent ou risquent de souffrir de malnutrition aiguë entre novembre 2025 et octobre 2026, dont plus de 42 000 cas sévères (IPC, janvier 2026). Le dépistage se fait avec un ruban MUAC (périmètre brachial) manuel, source d'erreurs : point mi-bras mal placé, ruban trop ou pas assez serré, erreur de lecture, absence d'enregistrement.

**Objectif.** Une application Android qui :
- guide l'agent de santé jusqu'à la bonne position ;
- capture automatiquement un court balayage (2 à 3 s) du bras gauche de l'enfant ;
- calcule le MUAC en millimètres **sans carte de référence** grâce aux capteurs du téléphone (ARCore) ;
- classe l'enfant selon les seuils de l'OMS (rouge / jaune / vert) ;
- fonctionne **100 % hors ligne** ;
- enregistre les résultats de façon chiffrée et permet de les exporter.

**Phase 1 (prototype, 4 jours)** : tests sur objets de périmètre connu et sur adultes volontaires.
**Phase 2 (après avis éthique)** : collecte sur des enfants avec un centre de santé partenaire, ajustement des modèles et validation.

---

## 2. Exigences fonctionnelles

### 2.1 Parcours de l'agent (écrans)

| # | Écran | Contenu | Règles |
| --- | --- | --- | --- |
| E0 | Premier lancement | Choix de la langue ; présentation en 3 images ; vérification de compatibilité ARCore | Si ARCore Depth n'est pas supporté → activer automatiquement le mode carte (§2.5) et l'expliquer |
| E1 | Accueil | Boutons : « Nouvelle mesure », « Historique », « Paramètres » ; indicateur « Hors ligne OK » | Gros boutons, pictogrammes |
| E2 | Fiche enfant | Âge (mois, 6–59), sexe, identifiant optionnel (code ménage), consentement du parent (case obligatoire) | Bloquer la suite sans consentement. Avertir si âge hors 6–59 mois (seuils non valides) |
| E3 | Consignes | Animation : bras gauche découvert, le long du corps, enfant calme, à l'ombre si soleil fort | Lecture audio dans la langue choisie |
| E4 | Capture guidée | Vue caméra ARCore + tracé du bras (épaule, coude, point mi-bras) + messages en direct + cadre rouge/orange/vert | Capture automatique quand tout est vert (§2.2) |
| E5 | Calcul | Animation d'attente | Objectif < 3 s |
| E6 | Question œdèmes | « L'enfant a-t-il un gonflement des deux pieds (œdème) ? » Oui / Non / Je ne sais pas | Oui → classe rouge (MAS) quel que soit le MUAC |
| E7 | Résultat | MUAC en mm (grand), couleur, texte (« Malnutrition aiguë sévère », etc.), conseil d'orientation, lecture audio | Si zone d'incertitude → « Vérifier au ruban » + champ pour saisir la mesure au ruban |
| E8 | Historique | Liste des mesures (date, âge, MUAC, couleur) ; filtre ; export CSV | Données chiffrées |
| E9 | Paramètres | Langue, mode (ARCore / carte), mode recherche (enregistrement des sessions brutes), synchronisation (désactivée par défaut), à propos et licences | Mode recherche protégé par un code PIN |

### 2.2 Guidage en direct (écran E4)

Messages affichés **et** lus en audio, un seul à la fois, par ordre de priorité :

1. « Le téléphone n'arrive pas à se repérer, bougez-le doucement » — ARCore pas en état `TRACKING`.
2. « Plus de lumière » / « Mettez-vous à l'ombre » — luminosité hors plage.
3. « Montrez le bras gauche de l'enfant » — épaule ou coude gauche non détectés.
4. « Découvrez le bras » — manche détectée sur la zone mi-bras (§5.6).
5. « Rapprochez-vous » / « Reculez » — distance hors 50–70 cm.
6. « Tenez le téléphone face au bras » — angle trop oblique.
7. « Ne bougez plus » — image floue.
8. « Parfait ! Tournez doucement autour du bras » — tout est vert, capture en cours.

**Capture automatique** : quand toutes les conditions sont vertes pendant 0,5 s, l'application enregistre pendant 2 à 3 s. L'agent déplace le téléphone en arc (environ 60° à 90°) autour du bras. Elle garde **8 à 12 images clés** couvrant des angles différents (au moins 30° d'écart entre la première et la dernière). Barre de progression circulaire. Vibration courte à la fin.

### 2.3 Classification (OMS, enfants de 6 à 59 mois)

| MUAC | Classe | Couleur | Texte |
| --- | --- | --- | --- |
| < 115 mm | Malnutrition aiguë sévère (MAS) | Rouge | « Référer immédiatement au centre de santé » |
| 115 à < 125 mm | Malnutrition aiguë modérée (MAM) | Jaune | « Référer pour prise en charge » |
| ≥ 125 mm | Normal | Vert | « Pas de malnutrition aiguë détectée par le MUAC » |
| Œdème bilatéral = Oui | MAS | Rouge | Prioritaire sur le MUAC |

**Zone d'incertitude** : si |MUAC − 115| ≤ 3 mm ou |MUAC − 125| ≤ 3 mm (valeur configurable), ou si l'incertitude estimée de la mesure (§5.7) dépasse 5 mm → afficher la classe la plus probable **et** « Vérifier au ruban ».

### 2.4 Enregistrement et export

- Chaque mesure enregistrée : identifiant, date/heure, âge, sexe, code ménage optionnel, MUAC brut, MUAC corrigé, incertitude, classe, œdème, mode (ARCore/carte), indicateurs qualité, version de l'application, MUAC au ruban si saisi.
- **Aucune photo conservée par défaut.** En mode recherche (avec consentement spécifique), la session brute est enregistrée (§2.6).
- Export CSV via la feuille de partage Android (Bluetooth, câble, messagerie) — fonctionne sans Internet.

### 2.5 Mode de secours avec carte

Si le téléphone ne supporte pas la Depth API d'ARCore, ou si l'utilisateur le choisit :
- une carte ArUco imprimée (dictionnaire `DICT_4X4_50`, marqueur de 50 mm de côté) est posée à côté du bras, dans le même plan ;
- l'échelle (mm/pixel) est calculée à partir des 4 coins du marqueur détecté par OpenCV ;
- un fichier PDF imprimable de la carte est fourni dans `docs/carte_aruco_50mm.pdf` (généré par script Python).

### 2.6 Mode recherche (pour l'équipe)

Enregistre pour chaque session, dans un dossier chiffré exportable en ZIP :
- les images clés (JPEG) ;
- les cartes de profondeur brutes et de confiance (PNG 16 bits) ;
- les paramètres intrinsèques de la caméra et la pose ARCore de chaque image (JSON) ;
- les points MediaPipe (JSON) ;
- la mesure au ruban saisie par l'équipe.

C'est ce qui permet le **plan B** (calcul sur Google Colab) et l'entraînement de la correction.

### 2.7 Langues

Français et arabe (interface complète, arabe en mise en page de droite à gauche). Audio : français, hassaniya, pulaar, soninké, wolof.
- La synthèse vocale d'Android ne couvre pas le hassaniya, le pulaar, le soninké ni le wolof → utiliser des **fichiers audio pré-enregistrés** (`res/raw/<langue>_<message>.ogg`), un par message. Claude Code crée la liste des messages et des fichiers audio vides à remplacer (voir §10).
- Tous les textes affichés sont accompagnés d'un pictogramme.

---

## 3. Exigences non fonctionnelles

| Exigence | Valeur cible |
| --- | --- |
| Fonctionnement hors ligne | 100 % du parcours de mesure en mode avion |
| Temps de calcul après capture | < 3 s sur un Android de milieu de gamme compatible Depth API |
| Taille de l'APK | < 80 Mo (modèles inclus) |
| Android minimum | API 24 (exigence ARCore) ; cible : dernière API stable |
| Erreur moyenne sur objets de périmètre connu | ≤ 5 mm (objectif phase 1) |
| Erreur moyenne sur adultes volontaires | ≤ 10 mm (objectif phase 1) |
| Répétabilité (3 mesures du même bras) | écart ≤ 5 mm |
| Taux de captures refusées | < 10 % |
| Sécurité | Base de données chiffrée (SQLCipher), mode recherche protégé par PIN, aucune donnée envoyée sans action explicite |
| Accessibilité | Textes ≥ 18 sp, contraste fort (lisible au soleil), boutons ≥ 56 dp |
| Batterie | Caméra et ARCore arrêtés dès que l'écran de capture est quitté |

---

## 4. Architecture technique

### 4.1 Vue d'ensemble

```
[ARCore Session] --> image caméra (YUV) + profondeur brute + confiance + intrinsèques + pose
        |
        v
[Contrôle qualité en direct] -- flou, luminosité, tracking, distance, angle
        |
        v
[MediaPipe Pose Landmarker] --> épaule gauche (11), coude gauche (13), poignet gauche (15)
        |
        v
[Sélection des images clés] (8 à 12 images, angles différents)
        |
        v
[MobileSAM (ONNX Runtime)] --> masque du bras sur chaque image clé
        |
        v
[Géométrie (module core, Kotlin pur)]
   largeur du bras au point mi-bras, perpendiculaire à l'axe
   -> conversion en mm avec la profondeur et la focale
   -> ajustement d'une ellipse sur les largeurs vues sous différents angles
   -> périmètre (Ramanujan)
        |
        v
[Correction (régression)] --> MUAC corrigé + incertitude
        |
        v
[Classification OMS + œdèmes + zone d'incertitude] --> résultat
        |
        v
[Room + SQLCipher] --> historique, export CSV
```

### 4.2 Choix techniques

| Sujet | Choix | Raison |
| --- | --- | --- |
| Interface | Jetpack Compose (Material 3) | Moderne, rapide à développer |
| Caméra | **ARCore uniquement** (pas CameraX en même temps) | ARCore possède la caméra ; on récupère l'image CPU avec `frame.acquireCameraImage()` |
| Rendu de la caméra | `GLSurfaceView` + rendu de l'arrière-plan ARCore (repris des exemples officiels Google) | Méthode standard ARCore |
| Pose | MediaPipe Tasks Vision `PoseLandmarker`, modèle `pose_landmarker_lite.task`, mode `LIVE_STREAM` pour le guidage, `IMAGE` pour les images clés | Gratuit, rapide, hors ligne |
| Segmentation | MobileSAM (encodeur + décodeur) exporté en ONNX, exécuté par ONNX Runtime Android | Apache 2.0, guidé par des points |
| Segmentation de secours et détection des manches | MediaPipe `ImageSegmenter` avec le modèle `selfie_multiclass_256x256` (classes peau du corps / vêtements) | Léger ; sert à détecter une manche |
| Vision classique | OpenCV Android (flou, contours, ArUco) | Apache 2.0 |
| Stockage | Room + SQLCipher | Chiffrement |
| Tâches de fond | WorkManager (synchronisation optionnelle) | Contraintes réseau |
| Concurrence | Coroutines Kotlin ; calculs lourds sur `Dispatchers.Default` | Interface fluide |
| Injection de dépendances | Manuelle (`AppContainer`) | Simple pour un prototype |

### 4.3 Manifeste

- Permission `CAMERA` ; fonctionnalité `android.hardware.camera.ar` avec `required="false"`.
- Méta-donnée `com.google.ar.core` = `optional` (pour permettre le mode carte sur les téléphones non compatibles).
- **Pas** de permission `INTERNET` dans la variante `offline` (voir variantes §6). La variante `sync` l'ajoute.
- Orientation verrouillée en portrait.

---

## 5. Algorithme de mesure (cœur du projet)

Tout ce chapitre est implémenté dans le module `core` en Kotlin pur, et **d'abord** prototypé en Python dans `research/notebooks/03_geometrie.ipynb`, pour comparer les deux versions sur les mêmes données.

### 5.1 Points anatomiques

- MediaPipe donne, en coordonnées image : épaule gauche **S** (indice 11), coude gauche **E** (indice 13), poignet gauche **W** (indice 15). « Gauche » = gauche de l'enfant.
- Point mi-bras : **M = (S + E) / 2** (milieu acromion–olécrane, approximé par les points MediaPipe).
- Axe du bras : vecteur unitaire **u = (E − S) / |E − S|** ; direction perpendiculaire **n** (rotation de 90°).
- Rejeter l'image si la visibilité MediaPipe de S ou E < 0,6, ou si |E − S| < 15 % de la hauteur de l'image.

### 5.2 Masque du bras (MobileSAM)

- Indices donnés à MobileSAM : points positifs sur le segment S–E (par exemple à 30 %, 50 %, 70 %) ; points négatifs à ±(1,5 × largeur estimée) le long de **n** depuis M ; boîte englobante autour de S–E élargie.
- Garder le masque de meilleur score ; nettoyer avec une ouverture/fermeture morphologique (OpenCV) ; garder la plus grande composante connexe qui contient M.

### 5.3 Largeur en pixels

- Tracer la ligne passant par M dans la direction **n** ; trouver les deux bords du masque ; largeur **w_px** = distance entre les deux bords, en sous-pixel (interpolation).
- Pour la robustesse : mesurer sur 5 lignes parallèles réparties sur ±1 cm autour de M le long de **u**, prendre la **médiane**.

### 5.4 Conversion en millimètres (sans carte)

Modèle sténopé (pinhole) :

```
w_mm = w_px × Z / f
```

- **f** : focale en pixels de l'image CPU, donnée par `frame.getCamera().getImageIntrinsics()` (à vérifier selon la version d'ARCore). Si la largeur est mesurée perpendiculairement à un axe incliné, utiliser la focale correspondant à la direction **n** (f_x et f_y sont en général presque égaux ; sinon combiner selon n).
- **Z** : distance entre la caméra et l'**axe** du bras, pas sa surface.
  - Prendre la profondeur brute (`acquireRawDepthImage16Bits`, millimètres) dans la zone du masque autour de M, uniquement les pixels de confiance élevée (`acquireRawDepthConfidenceImage`, seuil configurable, par exemple ≥ 200/255).
  - Les cartes de profondeur ont une **résolution bien plus faible** que l'image caméra : convertir les coordonnées en tenant compte du rapport de taille entre les deux images.
  - **Z_surface** = médiane de ces profondeurs.
  - **Z_axe ≈ Z_surface + (épaisseur estimée / 2)**, résolu par 2 ou 3 itérations : on commence avec Z = Z_surface, on calcule la largeur, puis on ajoute la moitié de la largeur à Z, et on recommence.
- Si moins de 30 pixels de profondeur fiables → image clé rejetée.
- En mode carte : `w_mm = w_px × (50 mm / côté du marqueur en px)`, avec une correction si le marqueur n'est pas dans le même plan.

### 5.5 Du multi-vues au périmètre

- Pour chaque image clé *i*, l'angle de vue **θᵢ** autour de l'axe du bras est calculé à partir des poses caméra ARCore (`frame.getCamera().getPose()`), projetées sur le plan perpendiculaire à l'axe du bras (axe estimé en 3D à partir de S et E avec leur profondeur).
- La section du bras est modélisée par une ellipse de demi-axes **a**, **b** et d'orientation **φ**. La largeur vue sous l'angle θ vaut :

```
largeur(θ) = 2 × sqrt( a² cos²(θ − φ) + b² sin²(θ − φ) )
```

- Ajuster **a, b, φ** aux mesures (θᵢ, w_mm,ᵢ) par moindres carrés non linéaires (Levenberg–Marquardt ou Gauss–Newton, implémenté en Kotlin pur). Contraintes : 15 mm ≤ b ≤ a ≤ 60 mm.
- Si les angles couvrent moins de 30° → repli sur le modèle circulaire : P = π × médiane(w_mm), avec une incertitude plus grande.
- Périmètre (formule de Ramanujan) :

```
P ≈ π × [ 3(a + b) − sqrt( (3a + b)(a + 3b) ) ]
```

### 5.6 Contrôles qualité

| Contrôle | Méthode | Seuil initial (configurable) |
| --- | --- | --- |
| Suivi ARCore | `camera.trackingState == TRACKING` | obligatoire |
| Flou | Variance du laplacien (OpenCV) sur la zone du bras | > 100 |
| Luminosité | Moyenne de luminance Y dans la zone du bras | entre 60 et 220 |
| Distance | Z_surface | 500 à 700 mm |
| Angle | Angle entre l'axe optique et la normale au bras | < 30° |
| Manche | Part des pixels « vêtements » (segmenteur MediaPipe multiclasse) dans une bande de ±2 cm autour de M | < 20 % |
| Profondeur fiable | Nombre de pixels de profondeur de confiance dans le masque | ≥ 30 |
| Cohérence | Écart-type des largeurs des images clés après ajustement de l'ellipse | résidu < 3 mm |

### 5.7 Correction et incertitude

- **Correction** : `MUAC_corrigé = α × P + β`. α et β sont appris dans `research/notebooks/04_calibration.ipynb` (régression linéaire sur les mesures au ruban), puis copiés dans `MeasurementConfig.kt`. Valeurs par défaut : α = 1, β = 0.
- **Incertitude** (écart-type estimé, en mm) : combiner le résidu de l'ajustement de l'ellipse, la dispersion de Z et la couverture angulaire. Afficher « Vérifier au ruban » si elle dépasse 5 mm.

### 5.8 Classification

Fonction pure `classify(muacMm, oedema, uncertaintyMm, config) → Result(classe, couleur, needsTapeCheck)`, conforme au §2.3.

---

## 6. Structure du dépôt

```
muac-scan/
├── README.md                    # présentation, installation, licences
├── LICENSE                      # Apache 2.0 (proposition, à confirmer par l'encadreur)
├── docs/
│   ├── SPEC.md                  # ce document
│   ├── PROGRESS.md              # avancement par phase
│   ├── DECISIONS.md             # décisions techniques et changements d'API
│   ├── TEST_PROCEDURES.md       # procédures de test sur appareil
│   ├── PROTOCOLE_MESURE.md      # protocole terrain (objets, volontaires)
│   ├── THIRD_PARTY_LICENSES.md  # licences de toutes les dépendances
│   └── carte_aruco_50mm.pdf     # carte de secours imprimable
├── android/
│   ├── settings.gradle.kts
│   ├── build.gradle.kts
│   ├── gradle/libs.versions.toml
│   ├── core/                    # Kotlin pur : géométrie, qualité, correction, classification
│   │   └── src/{main,test}/kotlin/...
│   └── app/
│       ├── build.gradle.kts     # variantes : offline (par défaut), sync
│       └── src/main/
│           ├── AndroidManifest.xml
│           ├── assets/models/   # pose_landmarker_lite.task, selfie_multiclass_256x256.tflite,
│           │                    # mobile_sam_encoder.onnx, mobile_sam_decoder.onnx
│           ├── res/raw/         # fichiers audio par langue
│           ├── res/values*/     # strings.xml (fr, ar)
│           └── kotlin/.../
│               ├── ar/          # session ARCore, rendu, extraction des images et profondeurs
│               ├── vision/      # MediaPipe, MobileSAM (ONNX), OpenCV, ArUco
│               ├── capture/     # machine à états du guidage et de la capture
│               ├── measure/     # orchestration du calcul (appelle core)
│               ├── data/        # Room, SQLCipher, export CSV, sessions de recherche
│               ├── audio/       # lecture des messages audio
│               ├── sync/        # WorkManager (variante sync uniquement)
│               └── ui/          # écrans Compose E0 à E9, thème, navigation
├── research/
│   ├── requirements.txt
│   ├── notebooks/
│   │   ├── 01_mediapipe_mobilesam.ipynb   # test sur photos
│   │   ├── 02_export_mobilesam_onnx.ipynb # export et vérification ONNX
│   │   ├── 03_geometrie.ipynb             # prototype Python de l'algorithme §5
│   │   ├── 04_calibration.ipynb           # régression α, β
│   │   ├── 05_evaluation.ipynb            # erreur, Bland-Altman, répétabilité, classes
│   │   └── 06_finetune_mobilesam.ipynb    # phase 2 : ajustement sur photos locales
│   ├── scripts/
│   │   ├── generate_aruco_card.py
│   │   ├── read_session_zip.py            # lit les sessions du mode recherche
│   │   └── synthetic_cylinders.py         # données synthétiques pour les tests
│   └── data/                              # ignoré par git (données personnelles)
└── .gitignore                             # exclut research/data, clés, fichiers de session
```

---

## 7. Dépendances et licences

Utiliser les **dernières versions stables** au moment du développement et les inscrire dans `libs.versions.toml`.

| Dépendance | Usage | Licence |
| --- | --- | --- |
| `com.google.ar:core` | Profondeur, poses, image caméra | Gratuite, conditions Google (propriétaire) |
| `com.google.mediapipe:tasks-vision` | Pose, segmentation multiclasse | Apache 2.0 |
| `com.microsoft.onnxruntime:onnxruntime-android` | Exécution de MobileSAM | MIT |
| MobileSAM (poids `mobile_sam.pt` → ONNX) | Segmentation du bras | Apache 2.0 |
| `org.opencv:opencv` (Android) | Flou, contours, ArUco | Apache 2.0 |
| AndroidX Compose, Room, WorkManager, Lifecycle | Interface, stockage, tâches | Apache 2.0 |
| `net.zetetic:sqlcipher-android` | Chiffrement de la base | Licence de type BSD (vérifier la version) |
| Kotlin Coroutines | Concurrence | Apache 2.0 |
| Python : mediapipe, onnx, onnxruntime, torch, opencv-python, numpy, scipy, pandas, scikit-learn, matplotlib | Recherche et analyse | Apache 2.0 / BSD / MIT |

- [x] Générer `docs/THIRD_PARTY_LICENSES.md` et un écran « Licences » dans les paramètres.
- [x] Vérifier qu'aucune dépendance AGPL, GPL ou non commerciale n'est présente. *(`research/scripts/license_audit.py`, 2026-11-26)*

---

## 8. Liste des tâches par phase

Chaque tâche a un identifiant. **CA** = critère d'acceptation.

### Phase 0 — Mise en place (jour 1, matin)

- [x] **T0.1** Créer le dépôt avec la structure du §6, le `.gitignore`, le `README.md` et `docs/`.
  - CA : la structure existe ; `research/data/` est ignoré par git.
- [x] **T0.2** *(compilation vérifiée ; installation à valider sur appareil)* Créer le projet Android (Gradle Kotlin DSL, modules `core` et `app`, Compose, minSdk 24, variantes `offline` et `sync`).
  - CA : `./gradlew assembleOfflineDebug` réussit ; l'APK s'installe et affiche un écran vide.
- [x] **T0.3** Créer `MeasurementConfig.kt` avec tous les seuils des §2 et §5.
  - CA : aucun seuil numérique ailleurs dans le code.
- [ ] **T0.4** Créer `research/requirements.txt` et vérifier que les notebooks s'ouvrent dans Google Colab.
- [x] **T0.5** Écrire `docs/PROTOCOLE_MESURE.md` : objets (tubes ou bouteilles de 110 à 160 mm), distances (50, 60, 70 cm), lumière (ombre, soleil, intérieur), volontaires adultes (consentement, bras gauche découvert, 2 mesures au ruban par un même mesureur, ruban MUAC officiel).
- [x] **T0.6** Script `generate_aruco_card.py` → `docs/carte_aruco_50mm.pdf` (marqueur 50 mm, règle de contrôle imprimée pour vérifier l'échelle d'impression).

### Phase 1 — Faisabilité (jour 1)

- [ ] **T1.1** *(notebook prêt et exécuté sur image synthétique ; reste : 10 vraies photos)* Notebook `01_mediapipe_mobilesam.ipynb` : charger une photo, détecter S, E, W avec MediaPipe, segmenter le bras avec MobileSAM guidé par ces points, afficher le masque et le point mi-bras.
  - CA : fonctionne sur 10 photos de bras de test ; les masques s'affichent.
- [ ] **T1.2** *(code prêt, compile, lint OK — à valider sur appareil : TP-T1.2)* Application minimale ARCore : vérifier la compatibilité (`isDepthModeSupported`), afficher la caméra, afficher en surimpression la distance médiane (mm) au centre de l'écran à partir de la profondeur brute.
  - CA : sur un téléphone compatible, la distance affichée varie correctement quand on avance ou recule (à valider sur appareil).
- [ ] **T1.3** *(mode test objet + export CSV + 05_evaluation prêts — à valider sur appareil : TP-T1.3)* Mode « test objet » : l'utilisateur vise un tube, touche ses deux bords sur l'écran, et l'application calcule le diamètre avec w_mm = w_px × Z / f, puis le périmètre π × d.
  - CA : procédure de test écrite ; tableau de résultats prévu dans `05_evaluation.ipynb`. **Décision go/no-go** : si l'erreur moyenne sur objets dépasse 10 mm, passer en priorité au mode carte (§13).

### Phase 2 — Module `core` (jours 1–2)

- [x] **T2.1** Types de données : `Point2`, `Point3`, `Intrinsics`, `Pose`, `KeyFrame` (largeur px, Z, f, θ, indicateurs qualité), `MeasurementResult`.
- [x] **T2.2** `WidthEstimator` : largeur du masque le long de **n** au point M, 5 lignes, médiane, sous-pixel (§5.3).
  - CA : tests unitaires sur masques synthétiques (rectangles, ellipses) avec erreur < 0,5 px.
- [x] **T2.3** `ScaleConverter` : conversion px → mm avec Z et f, correction Z_surface → Z_axe par itération (§5.4) ; variante carte ArUco.
  - CA : tests unitaires sur cylindres synthétiques (projection parfaite) : erreur < 0,5 mm.
- [x] **T2.4** `ViewAngleEstimator` : angle θ de chaque image à partir des poses et de l'axe 3D du bras (§5.5).
  - CA : tests avec des poses synthétiques à 0°, 30°, 60°, 90°.
- [x] **T2.5** `EllipseFitter` : ajustement a, b, φ par moindres carrés non linéaires avec contraintes ; repli circulaire si couverture < 30°.
  - CA : sur données synthétiques bruitées (bruit 1 mm), périmètre retrouvé à ±1 mm ; tests du cas de repli.
- [x] **T2.6** `Perimeter.ramanujan(a, b)`.
  - CA : cercle (a = b = r) → 2πr à 10⁻⁶ près.
- [x] **T2.7** `QualityChecker` : tous les contrôles du §5.6, avec un message prioritaire (§2.2).
  - CA : tests unitaires pour chaque contrôle et pour l'ordre de priorité des messages.
- [x] **T2.8** `Calibration` (α, β) et `UncertaintyEstimator` (§5.7).
- [x] **T2.9** `Classifier` (§2.3, §5.8).
  - CA : tests aux bornes exactes : 114, 115, 117, 118, 122, 124, 125, 128 mm ; œdème = Oui → MAS ; zone d'incertitude.
- [x] **T2.10** `MeasurementPipeline` (Kotlin pur) : liste de `KeyFrame` → `MeasurementResult`.
  - CA : test de bout en bout sur données synthétiques ; couverture de tests du module `core` ≥ 80 %.

### Phase 3 — Vision sur Android (jour 2)

- [x] **T3.1** Placer les modèles dans `assets/models/` ; script ou instructions pour les télécharger (ne pas commettre de gros fichiers si le dépôt l'interdit : utiliser Git LFS ou un script de téléchargement au moment de la compilation, **jamais** à l'exécution).
- [ ] **T3.2** *(code prêt — à valider sur appareil avec la phase 4)* `PoseDetector` (MediaPipe `PoseLandmarker`) : mode LIVE_STREAM pour le guidage (≥ 10 images/s), mode IMAGE pour les images clés.
  - CA : renvoie S, E, W et leur visibilité ; pas de fuite mémoire (fermer les ressources).
- [ ] **T3.3** *(conversion testée en Kotlin pur — placement des points à valider sur appareil)* Conversion de l'image ARCore YUV_420_888 → `Bitmap`/`MPImage` avec la bonne rotation.
  - CA : les points MediaPipe tombent au bon endroit sur l'image affichée (à valider sur appareil).
- [ ] **T3.4** *(export + vérification ONNX Runtime ↔ PyTorch faits sur 10 images synthétiques, IoU min 0,9989 ; reste : 10 vraies photos)* Notebook `02_export_mobilesam_onnx.ipynb` : exporter l'encodeur et le décodeur MobileSAM en ONNX (opset compatible avec ONNX Runtime Mobile), vérifier que les sorties ONNX et PyTorch sont identiques (écart IoU > 0,99 sur 10 photos), mesurer la taille des fichiers.
- [ ] **T3.5** *(IoU 0,9997–1,0 contre le notebook sur JVM ; temps sur téléphone à mesurer)* `ArmSegmenter` (ONNX Runtime) : prétraitement (redimensionnement 1024, normalisation), encodeur, décodeur avec points et boîte (§5.2), post-traitement OpenCV.
  - CA : même masque que dans le notebook sur les mêmes images (IoU > 0,95) ; temps mesuré et journalisé.
- [ ] **T3.6** *(code prêt — à valider sur appareil)* `SleeveDetector` (MediaPipe `ImageSegmenter`, modèle multiclasse) pour le contrôle « manche ».
- [x] **T3.7** *(Kotlin pur au lieu d'OpenCV, vérifié contre OpenCV — voir DECISIONS)* `ImageQuality` (OpenCV) : flou (laplacien), luminosité.
- [x] **T3.8** *(détecteur ArUco Kotlin pur au lieu d'OpenCV, vérifié — voir DECISIONS)* `ArucoScale` (OpenCV `ArucoDetector`) pour le mode carte.
- [x] **T3.9** `DepthSampler` : lecture de la profondeur brute et de la confiance, alignement avec l'image caméra, médiane dans une zone du masque.

### Phase 4 — Capture guidée (jours 2–3)

- [ ] **T4.1** *(code prêt — à valider sur appareil (TP-T4))* Session ARCore : configuration de la profondeur (`RAW_DEPTH_ONLY` ou `AUTOMATIC` selon le support), choix d'une configuration caméra avec une image CPU d'au moins 1280 px de large si disponible, focus automatique.
- [ ] **T4.2** *(code prêt — à valider sur appareil (TP-T4))* Rendu de la caméra (GLSurfaceView) et surimpression Compose : contour du bras, points S, E, M, cadre coloré, message.
- [x] **T4.3** Machine à états `CaptureStateMachine` : `NotTracking → Searching → Adjusting → Ready → Capturing → Processing → Done / Failed`.
  - CA : tests unitaires des transitions (module `core` ou tests JVM).
- [ ] **T4.4** *(logique testée — à valider sur appareil (TP-T4))* Sélection des images clés : 8 à 12 images, espacées d'au moins 5° d'angle, toutes conformes aux contrôles qualité ; arrêt quand la couverture ≥ 60° ou après 3 s.
- [ ] **T4.5** *(logique testée — fichiers audio et appareil à valider)* Messages audio (§2.2) : lecteur audio avec file d'attente, pas plus d'un message toutes les 2 s, pas de répétition inutile.
- [ ] **T4.6** *(code prêt — à valider sur appareil)* Retours haptiques (début et fin de capture) et barre de progression.
- [ ] **T4.7** *(logique testée — à valider sur appareil)* Gestion des erreurs : perte du suivi, enfant qui bouge, délai dépassé → message clair et bouton « Recommencer ».

### Phase 5 — Calcul, résultat et données (jour 3)

- [ ] **T5.1** *(code prêt — temps < 3 s à valider sur appareil (TP-T5))* `MeasurementOrchestrator` : images clés → segmentation → `KeyFrame` → `MeasurementPipeline` (core), sur `Dispatchers.Default`, avec mesure du temps de chaque étape.
  - CA : temps total < 3 s sur appareil compatible (à valider sur appareil) ; sinon réduire le nombre d'images clés à 6.
- [ ] **T5.2** *(code prêt — à valider sur appareil (TP-T5))* Écrans E5, E6 (œdèmes) et E7 (résultat) conformes au §2.1 et au §2.3.
- [x] **T5.3** *(à valider sur appareil : TP-T5)* Saisie optionnelle du MUAC au ruban sur l'écran de résultat (pour la validation).
- [x] **T5.4** *(à valider sur appareil : TP-T5)* Base Room + SQLCipher : entité `Measurement` (§2.4), DAO, migration initiale ; clé de chiffrement stockée dans Android Keystore.
- [x] **T5.5** *(à valider sur appareil : TP-T5)* Écran Historique (E8) et export CSV (en-têtes en français, séparateur point-virgule, encodage UTF-8 avec BOM pour Excel).
- [x] **T5.6** *(à valider sur appareil : TP-T5)* Mode recherche (§2.6) : enregistrement des sessions brutes, export ZIP, protégé par PIN ; script `read_session_zip.py` pour les lire en Python.
- [x] **T5.7** *(à valider sur appareil : TP-T5)* Plan B : bouton « Exporter la session » même si le calcul sur téléphone échoue.

### Phase 6 — Interface, langues, accessibilité (jour 3)

- [x] **T6.1** Écrans E0 à E4, E9 ; navigation Compose ; thème à fort contraste.
- [x] **T6.2** Ressources `strings.xml` en français et en arabe ; mise en page de droite à gauche vérifiée.
- [x] **T6.3** Liste des messages audio : `docs/AUDIO_MESSAGES.md` (identifiant, texte français, langue) + fichiers audio vides à remplacer par les enregistrements de l'équipe.
- [x] **T6.4** Pictogrammes vectoriels simples pour chaque consigne (bras découvert, distance, lumière, immobile).
- [x] **T6.5** Écran « À propos » : version, équipe SupNum, licences, avertissement (« Outil de dépistage en cours de validation, ne remplace pas le jugement d'un professionnel de santé »).

### Phase 7 — Synchronisation optionnelle (si le temps le permet)

- [x] **T7.1** *(à valider sur appareil avec un serveur : TP-T7)* Variante `sync` : WorkManager avec contrainte réseau, envoi des mesures (sans photos) à une adresse configurable, en HTTPS uniquement ; marquage « synchronisé ».
- [x] **T7.2** Désactivée par défaut ; activation explicite dans les paramètres.

### Phase 8 — Recherche, calibration et évaluation (jours 3–4)

- [x] **T8.1** Notebook `03_geometrie.ipynb` : même algorithme qu'au §5 en Python ; comparaison avec le module Kotlin sur les mêmes sessions (écart < 0,5 mm).
- [x] **T8.2** *(prêt ; résultats réels après les mesures de l'équipe)* Notebook `04_calibration.ipynb` : lire les sessions et les mesures au ruban ; séparer **entraînement / test** par personne (par exemple 2/3 – 1/3) ; régression linéaire → α, β ; reporter l'erreur **sur l'ensemble de test uniquement**.
- [x] **T8.3** *(prêt ; résultats réels après les mesures de l'équipe)* Notebook `05_evaluation.ipynb` :
  - erreur moyenne absolue (mm), erreur quadratique moyenne, biais ;
  - graphique de Bland-Altman (biais et limites d'accord à 95 %) ;
  - répétabilité (écart entre 3 mesures du même bras) ;
  - résultats par objet, par distance, par condition de lumière ;
  - taux de captures refusées et temps de calcul ;
  - (phase 2, enfants) sensibilité et spécificité pour MAS (< 115 mm) et MAG (< 125 mm), matrice de confusion.
- [x] **T8.4** *(prêt ; résultats réels après les mesures de l'équipe)* Générer automatiquement un tableau et des graphiques prêts pour le rapport (`research/output/`).

### Phase 9 — Livraison (jour 4)

- [x] **T9.1** *(outil de signature prêt et vérifié ; clé réelle à créer par l'équipe)* APK signé de la variante `offline` (clé de signature conservée hors du dépôt).
- [x] **T9.2** `README.md` complet : présentation, installation, téléphones compatibles, mode carte, mode recherche, reproduction des résultats.
- [x] **T9.3** `docs/PROGRESS.md` final et liste des limites connues.
- [x] **T9.4** Vérification finale de la liste du §12.

### Phase 10 — Ajustement des modèles d'IA sur données locales (phase 2, après avis éthique)

Pas d'entraînement depuis zéro : on part des modèles pré-entraînés (MobileSAM) et on les ajuste (*fine-tuning*, *transfer learning*) sur des photos d'enfants mauritaniens collectées avec consentement.

- [ ] **T10.1** Format des données : les sessions du mode recherche (§2.6) servent de base ; script `research/scripts/build_dataset.py` qui extrait les images clés, les points MediaPipe et le MUAC au ruban, et crée un fichier d'index (CSV) avec identifiant anonyme, âge, sexe, teinte de peau (catégorie), lumière, condition.
- [ ] **T10.2** Annotation : guide d'annotation `docs/ANNOTATION.md` (tracer le contour du bras nu entre épaule et coude, exclure manches et bracelets) ; projet CVAT ou Label Studio ; export des masques au format COCO ou PNG.
  - CA : au moins 300 enfants ; 2 annotateurs sur 10 % des images pour mesurer l'accord (IoU moyen ≥ 0,9).
- [ ] **T10.3** Séparation des données **par enfant** : entraînement 70 %, validation 15 %, test 15 % ; l'ensemble de test n'est jamais utilisé pour l'entraînement ni pour les réglages.
- [ ] **T10.4** Notebook `06_finetune_mobilesam.ipynb` (Google Colab, GPU gratuit) : geler l'encodeur d'images, ajuster le décodeur de masques avec les invites (points et boîte) générées comme au §5.2 ; perte = Dice + entropie croisée ; augmentation des données (luminosité, contraste, flou léger, rotation faible) ; arrêt anticipé sur la validation.
  - CA : IoU du masque sur l'ensemble de test supérieur à celui du modèle d'origine, **par teinte de peau** et par condition de lumière.
- [ ] **T10.5** Ré-exporter le modèle ajusté en ONNX (même procédure que T3.4), vérifier la cohérence PyTorch ↔ ONNX, remplacer le fichier dans `assets/models/` avec un numéro de version.
- [ ] **T10.6** Recalculer la correction α, β (T8.2) sur les données d'enfants (ensemble d'entraînement uniquement).
- [ ] **T10.7** Évaluation finale sur l'ensemble de test enfants (T8.3) : erreur en mm, Bland-Altman, sensibilité et spécificité pour MAS et MAG, matrice de confusion, résultats par teinte de peau et par âge.
- [ ] **T10.8** Fiche du modèle `docs/MODEL_CARD.md` : données utilisées, résultats, limites connues, populations sur lesquelles le modèle n'a pas été testé.

---

## 9. Tests et validation

### 9.1 Tests automatiques (Claude Code)

| Niveau | Contenu | Outil |
| --- | --- | --- |
| Unitaires `core` | Géométrie, ellipse, Ramanujan, conversion d'échelle, qualité, classification, machine à états | JUnit 5 |
| Données synthétiques | Cylindres et ellipses projetés sous plusieurs angles avec bruit | `synthetic_cylinders.py` + fichiers de test JSON partagés avec Kotlin |
| Cohérence Python ↔ Kotlin | Mêmes entrées → mêmes sorties | Fichiers de référence dans `core/src/test/resources` |
| Interface | Navigation, consentement obligatoire, affichage des classes | Tests Compose |
| Analyse statique | Lint Android, détection de fuites de ressources | `./gradlew lint` |

### 9.2 Tests sur appareil (humains, procédures écrites par Claude Code)

1. Compatibilité : application installée sur chaque téléphone de l'équipe ; mode ARCore ou carte choisi automatiquement.
2. Mode avion : parcours complet sans réseau.
3. Objets : 10 objets × 3 distances × 3 lumières × 3 répétitions.
4. Adultes volontaires : 20 à 30 personnes, 2 mesures au ruban + 3 mesures avec l'application.
5. Temps de calcul et consommation de batterie sur 20 mesures.
6. Lisibilité au soleil et compréhension des messages par une personne extérieure à l'équipe.

### 9.3 Critères de succès de la phase 1

| Critère | Objectif |
| --- | --- |
| Erreur moyenne sur objets | ≤ 5 mm |
| Erreur moyenne sur adultes (ensemble de test) | ≤ 10 mm |
| Biais (Bland-Altman) | proche de 0 après correction |
| Répétabilité | ≤ 5 mm |
| Temps de calcul | < 3 s |
| Hors ligne | 100 % |
| Captures refusées | < 10 % |

Ces chiffres sont des **objectifs**, pas des garanties. Les résultats réels, bons ou mauvais, sont rapportés tels quels.

---

## 10. Tâches que seuls les humains peuvent faire

Claude Code ne peut pas les faire ; il doit les lister dans `docs/PROGRESS.md` et les rappeler.

- [ ] Vérifier chaque téléphone sur la liste officielle ARCore (<https://developers.google.com/ar/devices>) et installer « Google Play Services for AR ».
- [ ] Installer l'APK, tester sur appareil, remonter les erreurs (captures d'écran, journaux `adb logcat`).
- [ ] Imprimer la carte ArUco et vérifier l'échelle avec une règle.
- [ ] Rassembler 10 objets de périmètre connu (tubes PVC, bouteilles), mesurer leur périmètre au ruban.
- [ ] Obtenir le consentement écrit des volontaires adultes et faire les mesures au ruban.
- [ ] Enregistrer les messages audio en hassaniya, pulaar, soninké, wolof (et français).
- [ ] Obtenir l'avis du comité d'éthique et un partenaire de santé avant toute mesure sur des enfants (phase 2).
- [ ] Faire valider le choix de licence du code (Apache 2.0 proposé) par l'encadreur.

---

## 11. Répartition dans l'équipe

| Membre | Matricule | Tâches principales |
| --- | --- | --- |
| Taghle Ely Abeily | 24226 | Coordination ; T1.1, T3.4, T3.5 (MobileSAM et ONNX), T2.8 et T8.2 (correction) |
| Mokhtar Sidi Bouya | 24016 | T0.2, T6.1, T6.2, T6.5 (application, écrans, langues) |
| Ematt Ahmed El Hadi | 24040 | T1.2, T1.3, T3.9, T4.1 (ARCore, profondeur) |
| Mokhtar Ethman | 24106 | T3.2, T3.3, T4.2 à T4.7 (guidage, capture, hors ligne) |
| El Hassen Salem Oumeiry | 24238 | T2.2 à T2.6, T8.1 (géométrie, périmètre) |
| Essalme Abdallahi | 24269 | T2.7, T2.9, T2.10, T5.1, T5.2 (qualité, classification, résultat) |
| Noura Salem | 23061 | Photos de test, T6.4 (pictogrammes), contrôle qualité des masques (T3.5) |
| Hindou Limam | 24176 | T0.5, T8.3, T8.4 (protocole, évaluation, graphiques) ; T5.4 à T5.6 avec Essalme |
| Nanna Marrakchi | 24069 | Mesures de référence au ruban, objets, saisie, vérification de la répétabilité |

---

## 12. Définition de « terminé »

L'application est terminée pour la phase 1 quand **tout** ce qui suit est vrai :

- [ ] L'APK `offline` s'installe et fonctionne en mode avion sur au moins un téléphone compatible Depth API.
- [ ] Le parcours E0 → E7 fonctionne de bout en bout, avec guidage, capture automatique, calcul et résultat.
- [ ] Le mode carte fonctionne sur un téléphone non compatible.
- [x] Le consentement est obligatoire ; aucune photo n'est conservée hors mode recherche.
- [ ] Les données sont chiffrées ; l'export CSV fonctionne.
- [x] Tous les tests unitaires passent ; couverture du module `core` ≥ 80 %.
- [ ] Les notebooks 01 à 05 s'exécutent du début à la fin sur Google Colab.
- [ ] Les résultats d'évaluation (§9.3) sont calculés sur l'ensemble de test et documentés, y compris s'ils n'atteignent pas les objectifs.
- [x] `README.md`, `PROGRESS.md`, `DECISIONS.md`, `TEST_PROCEDURES.md`, `THIRD_PARTY_LICENSES.md` sont à jour.
- [x] Aucune dépendance interdite (§0, règle 3).

---

## 13. Risques connus et plans B

| Risque | Signe | Plan B |
| --- | --- | --- |
| Profondeur ARCore pas assez précise à 50–70 cm sur un objet de 3–5 cm | Erreur sur objets > 10 mm au test T1.3 | Mode carte ArUco comme mode principal du prototype ; ARCore garde le guidage et les poses |
| Aucun téléphone compatible Depth API dans l'équipe | `isDepthModeSupported` = faux | Mode carte ; emprunter un téléphone compatible |
| MobileSAM trop lent sur le téléphone | Calcul > 3 s | Moins d'images clés (6) ; image d'entrée plus petite ; segmenteur MediaPipe multiclasse en secours |
| Export ONNX de MobileSAM bloquant | Échec T3.4 | Utiliser un export ONNX existant sous licence Apache 2.0 (vérifier la licence) ; sinon segmenteur MediaPipe |
| Intégration incomplète au jour 3 | Pipeline Android non fonctionnel | Mode recherche : enregistrer les sessions sur le téléphone et faire le calcul dans `03_geometrie.ipynb` |
| Bras qui bouge (enfant agité) | Captures refusées > 10 % | Capture plus courte, plus d'images, message « Ne bougez plus » |
| Manches, voiles, bracelets | Contrôle « manche » déclenché | Consigne claire ; refus de mesurer |
| Peaux foncées, lumière dure | Masques de mauvaise qualité | Tests séparés par teinte de peau ; ajustement de MobileSAM sur photos locales en phase 2 |

---

## 14. Références techniques

- ARCore — Depth et Raw Depth API : <https://developers.google.com/ar/develop/java/depth/raw-depth>
- ARCore — appareils compatibles : <https://developers.google.com/ar/devices>
- MediaPipe Pose Landmarker (Android) : <https://ai.google.dev/edge/mediapipe/solutions/vision/pose_landmarker/android>
- MediaPipe Image Segmenter : <https://ai.google.dev/edge/mediapipe/solutions/vision/image_segmenter>
- MobileSAM : <https://github.com/ChaoningZhang/MobileSAM>
- ONNX Runtime Android : <https://onnxruntime.ai/docs/install/>
- OpenCV Android et ArUco : <https://docs.opencv.org/>
- Nainggolan P.I. et al., *Contactless mid-upper arm circumference estimation from 2D images…*, Array, 2026 : <https://www.sciencedirect.com/science/article/pii/S2590005626004704>
- Seuils MUAC de l'OMS (enfants de 6 à 59 mois) : < 115 mm MAS, 115–124 mm MAM, ≥ 125 mm normal.
- Fiche de recherche du projet (SupNum) : à joindre au dépôt dans `docs/`.
