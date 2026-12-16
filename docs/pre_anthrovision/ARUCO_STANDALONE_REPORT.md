# Mesure ArUco autonome (sans ARCore ni ARKit) — mode EXPÉRIMENTAL

Date : 16/12/2026. **Tout ce qui suit est vérifié sur des scènes simulées uniquement.** Aucune photo réelle, aucun
téléphone, aucun enfant. Ce n'est **ni une validation physique ni une validation clinique**.

## 1. Objectif

Permettre une mesure expérimentale sur les appareils sans ARCore Depth ou sans LiDAR (Android sans ARCore, iPhone sans
LiDAR, téléphones modestes, hors ligne), quand les informations géométriques suffisent — et la **refuser** sinon.

## 2. Pourquoi la carte seule ne suffit pas

Le mode carte actuel convertit les pixels en mm avec `50 mm / côté du marqueur en pixels`. C'est exact seulement si le
bord du bras est **à la même profondeur que la carte**. Sur une vue de face, bras circulaire de 125 mm de périmètre
(`preuves/aruco_standalone_montecarlo.csv`, lignes `card_alone_*`) :

| Carte par rapport à l'axe du bras | Erreur de périmètre (carte seule, une vue) |
|---|---|
| 30 mm plus près de la caméra | −4,4 mm |
| 10 mm plus près | −0,2 mm |
| même profondeur | +1,9 mm |
| 10 mm plus loin | +4,0 mm |
| 30 mm plus loin | **+8,1 mm** |

8 mm suffisent à changer une classification (seuils 115 et 125 mm). Le nouveau mode **n'utilise jamais** cette échelle.

## 3. Méthode (identique en Python, Kotlin et Swift)

1. **Intrinsèques** : focales, centre optique et distorsion (k1, k2, k3, p1, p2) de la **calibration d'usine** du
   téléphone. Inconnues → refus `INTRINSICS_UNKNOWN`. Aucune valeur n'est jamais supposée (une distorsion inconnue
   n'est pas une distorsion nulle).
2. **Pose de la caméra par vue** à partir des 4 coins du marqueur de 50 mm : coins corrigés de la distorsion,
   homographie, rotation la plus proche, affinage de Gauss-Newton ; la seconde solution plane (normale miroir) est
   aussi calculée pour détecter l'**ambiguïté de pose**.
3. **Contrôle par vue** : marqueur trop petit (< 60 px de côté), reprojection > 1 px, pose ambiguë (rapport < 2 **et**
   les deux solutions placent la caméra à plus de 3 mm l'une de l'autre), carte trop inclinée (> 70°). Une vue
   rejetée n'est pas utilisée ; la raison est gardée.
4. **Axe du bras** : épaule et coude (détecteur de pose) triangulés sur toutes les vues. Incohérent (> 15 mm) → refus.
5. **Distance carte–bras** : la carte doit être à moins de 250 mm de l'axe du bras. La profondeur relative carte/bras
   n'est **pas supposée** : elle est mesurée par la triangulation.
6. **Tangentes** : chaque bord de la silhouette du bras au point M (masque MobileSAM) donne une droite tangente à la
   section, vue le long de l'axe.
7. **Ellipse** ajustée à toutes les tangentes (conique duale, puis affinage géométrique), périmètre de Ramanujan comme
   dans le pipeline ARCore/ARKit.
8. **Contrôle final** : couverture angulaire < 30° → refus ; demi-axes hors 11–60 mm → refus ; tangentes à plus de 1 mm
   de l'ellipse (carte ou bras qui a bougé) → refus.

Motifs de refus communs aux trois plateformes : `INTRINSICS_UNKNOWN`, `NOT_ENOUGH_VIEWS`, `AXIS_INCONSISTENT`,
`CARD_TOO_FAR`, `COVERAGE_TOO_SMALL`, `FIT_FAILED`, `IMPLAUSIBLE_SECTION`, `INCONSISTENT_VIEWS` ; par vue :
`MARKER_TOO_SMALL`, `REPROJECTION`, `POSE_AMBIGUOUS`, `MARKER_TILT`. Les seuils sont **proposés**, à confirmer par la
campagne physique.

## 4. Où est le code

| Plateforme | Fichier | Tests |
|---|---|---|
| Python (référence) | `research/muac/aruco_standalone.py` | `research/tests/test_aruco_standalone.py` (21) |
| Kotlin core | `android/core/.../core/card/StandaloneAruco.kt` | `StandaloneArucoParityTest` (16), `StandaloneArucoViewTest` (2) |
| Swift MuacCore | `ios/MuacCore/Sources/MuacCore/StandaloneAruco.swift` | `StandaloneArucoParityTests` (2), `StandaloneArucoViewTests` (2) |

`viewFrom(...)` construit une vue à partir de ce que l'app calcule déjà : coins du marqueur (`ArucoDetector`), masque
du bras (MobileSAM) et repère du bras (épaule, coude, M). Le bord de silhouette utilise la même recherche de bord que
`WidthEstimator.measure` (nouvelle fonction `edgesAlongNormal`, sans changement de `measure`).

Les modes ARCore et ARKit, la méthode géométrique M7 et les seuils médicaux **ne sont pas modifiés**.

## 5. Parité Python / Kotlin / Swift

`research/scripts/make_aruco_standalone_fixture.py` écrit `android/core/src/test/resources/aruco_standalone_cases.json`
(15 cas synthétiques et les seuils). Les trois plateformes lisent le même fichier.

| Contrôle | Python | Kotlin | Swift |
|---|---|---|---|
| Même statut et même motif de refus (15 cas) | référence | PASS | PASS |
| Mêmes vues rejetées, même motif | référence | PASS | PASS |
| Périmètre et demi-axes à 1e-3 mm, couverture à 1e-6° | référence | PASS | PASS |
| Seuils identiques | référence | PASS | PASS |
| Cas exacts : erreur < 1e-6 mm | PASS | PASS | PASS |

Cas : 4 sans bruit (ellipse, cercle avec carte 30 mm devant, ellipse aplatie avec carte 30 mm derrière, 115 mm sur
90°), 4 bruités, 7 refus (intrinsèques inconnues, distorsion inconnue, 4 vues, couverture 20°, marqueur trop petit,
carte déplacée de 15 mm pendant le balayage, carte à 300 mm du bras).

## 6. Monte Carlo (simulation, 200 essais par condition)

Bruit supposé : coins 0,2 px, bords de silhouette 0,5 px, épaule/coude 8 px. Résultat complet :
`preuves/aruco_standalone_montecarlo.csv`.

| Condition | Biais | MAE | RMSE | p95 de l'erreur |
|---|---|---|---|---|
| Ellipse 125 mm, carte au niveau du bras | −0,22 mm | 1,34 mm | 1,66 mm | 3,25 mm |
| Carte 30 mm derrière / devant | −0,04 / +0,04 mm | 1,09 / 1,32 mm | 1,43 / 1,62 mm | 2,62 / 3,11 mm |
| Cercles 115 et 125 mm | 0,00 / −0,01 mm | 1,32 / 1,24 mm | 1,70 / 1,58 mm | 3,26 / 3,16 mm |
| Distance 50 / 70 cm | +0,18 / −0,06 mm | 1,19 / 1,52 mm | 1,45 / 1,88 mm | 2,87 / 3,51 mm |
| Couverture 40° | −0,03 mm | 2,43 mm | 3,04 mm | 6,01 mm |
| Couverture 90° | −0,14 mm | 0,98 mm | 1,26 mm | 2,47 mm |
| Focale fausse de ±1 % | −0,05 / +0,19 mm | 1,37 / 1,42 mm | 1,73 / 1,76 mm | 3,42 / 3,41 mm |
| Couverture 25° | refus 100 % (`COVERAGE_TOO_SMALL`) | | | |

Lecture : sans biais visible, quelle que soit la profondeur de la carte ; l'erreur aléatoire dépend surtout de la
couverture angulaire. Ces chiffres dépendent entièrement du bruit **supposé** : le vrai bruit des coins et des masques
n'est connu qu'avec de vraies images.

## 7. Ce qui ne peut pas être vérifié sans téléphone

- **Intrinsèques réelles** : Android `CameraCharacteristics.LENS_INTRINSIC_CALIBRATION` et `LENS_DISTORTION` (absents
  sur certains téléphones → refus), à remettre à l'échelle de l'image analysée ; iPhone `AVCameraCalibrationData`, qui
  donne une **table de distorsion radiale** et non k1–k3 (une conversion sera à écrire et à tester).
- Bruit réel des coins (flou, reflets, carte plastifiée), des bords de masque et des points épaule/coude.
- Stabilité réelle de la carte contre le bras pendant le balayage.
- Le comportement des seuils sur de vraies captures (taux de refus).

## 8. Ce qui n'est PAS encore fait (et pourquoi)

- **La capture sans ARCore/ARKit** (caméra CameraX/Camera2 sur Android, AVFoundation sur iPhone, lecture des
  intrinsèques d'usine) **n'est pas écrite**. Aujourd'hui, toutes les images de l'app viennent d'ARCore/ARKit. Ce
  nouveau chemin de capture demande un nouvel écran (changement de design, à autoriser) et ne peut être vérifié
  qu'avec un téléphone. Le calcul est prêt et testé ; il ne manque que l'arrivée des images.
- Le mode n'est donc **pas proposé à l'utilisateur**. Quand il le sera, son résultat devra porter la mention
  « expérimental » et ne jamais remplacer les modes de référence.

## 9. Protocole physique proposé (série B de la campagne)

1. Imprimer la carte (`research/scripts/generate_aruco_card.py`), vérifier au réglet que le marqueur fait 50,0 mm.
2. Fixer la carte **contre l'objet** (cylindre du protocole), tournée d'environ 40° par rapport au trajet de la caméra,
   sans qu'elle puisse glisser.
3. Balayer au moins 60° autour de l'objet à 50–70 cm, 10 vues au moins, marqueur toujours visible et net.
4. Exporter en mode recherche ; recalculer hors ligne avec `research/muac/aruco_standalone.py` ; comparer au ruban.
5. Répéter carte devant / derrière l'objet (±30 mm) pour vérifier sur de vraies images l'absence de biais.
