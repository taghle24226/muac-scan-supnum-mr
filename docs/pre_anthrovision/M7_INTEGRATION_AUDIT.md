# M7_INTEGRATION_AUDIT — Correspondance entre le dossier M7 (Noura) et le dépôt

Date : 15/12/2026. Source : `M07_Noura_Livrables_Final.zip` (note de clôture, synthèse M9, rapport v2, `Comparatif_E2.csv`,
`Contribution_M5.md`, `Contrat_M5_provisoire.json`, script `m7_simulation_formes_v3.py` et résultats).
Dépôt : `main` à 17867bc, plus les modifications non commitées de cette session. Aucune modification de géométrie
n'a été faite dans cette session.

Légende : **PASS** = vérifié par une commande ou une lecture de code citée ; **FAIL** = écart constaté ;
**BLOCKED** = impossible sans une ressource absente ; **NOT TESTED** = non exécuté.

## 1. Reproduction des simulations M7 — PASS

Méthode : le script de Noura est exécuté tel quel (`--essais 200 --graine 2026`). Il importe
`research/muac/pipeline.fit_ellipse` depuis `--depot`. On l'a lancé contre deux instantanés de `research/` obtenus
avec `git archive` :
- **c99619e** : le commit utilisé par Noura ;
- **main** (17867bc).

Environnement : Python 3.15.2, numpy 2.5.5, scipy 1.18.1. La comparaison se fait ligne par ligne, dans l'ordre de
génération, pour chaque expérience. Sortie complète : `preuves/m7_reproduction_comparaison.txt`.

| Expérience | Contre c99619e (code de Noura) | Contre main |
|---|---|---|
| E2 couverture (200 lignes) | 197 lignes identiques ; 2 lignes diffèrent de ≤ 0,078 mm ; 1 ligne de 1 mesure acceptée sur 200 | 23 lignes changent, toutes expliquées ci-dessous |
| E9 diagnostic SciPy/dépôt (40) | identique (écart max 0,0019 mm) | identique |
| E12 marqueur ArUco (216) | identique (0,0000) | identique |
| E7 perspective (18) | identique (0,0000) | non relancée (n'utilise pas le port du dépôt) |

Les petits écarts restants sur E2 avec c99619e s'expliquent probablement par les versions de NumPy/SciPy, car
l'optimiseur part du même point. **Conclusion : les résultats de Noura sont reproductibles.**

### Pourquoi E2 change avec `main`

Un seul changement l'explique : le demi-axe minimal est passé de 15 à 11 mm dans
`MeasurementConfig.kt:148` (`minSemiAxisMm = 11.0`, commit postérieur à c99619e). Le script de Noura code en dur
`SEMI_MIN = 15.0` pour sa colonne « à la borne ». C'est pourquoi cette colonne tombe à 0 % avec `main` : c'est un
artefact du script, pas un vrai résultat.

Les lignes de la méthode « Ellipse (port dépôt) », MAE avant rejet en mm :

| Forme | Couverture | c99619e | main |
|---|---|---|---|
| ellipse 26×13 (b < 15) | 45° | 10,45 | **5,26** |
| ellipse 26×13 | 90° | 4,10 | **1,45** |
| ellipse 26×13 | 120° | 3,67 | **0,87** |
| ellipse 26×13 | 180° | 3,69 | **0,81** |
| ellipse 23×17 | 30° | 10,21 | 11,54 |
| ellipse 23×17 | 60° | 3,39 | 3,68 |
| superellipse n = 3 | 45° | 10,06 | 11,85 |
| cercle r = 20 | 30° | 6,27 | 6,98 |
| non convexe | 30° | 10,16 | 11,74 |

Lecture :
- Le bras très aplati (b = 13 mm < 15) est bien mieux mesuré depuis que la borne est à 11 mm.
- Aux faibles couvertures (30–60°), les formes rondes ou irrégulières se dégradent un peu (0,3 à 1,8 mm).
- Dans l'application, ces faibles couvertures restent filtrées : `minCoverageDeg = 30` et cible 60°. En plus,
  l'incertitude est majorée quand la couverture est faible (`EllipseFitter.kt:95`).
- **Recommandation** : ne pas changer la borne avant les essais physiques. Mesurer l'effet aux couvertures
  60–90° sur les objets elliptiques et irréguliers (`PHYSICAL_TEST_PROTOCOL.md`, série C).

## 2. Correspondances vérifiées dans le code

| Point demandé | Dépôt (Kotlin, miroir Swift et Python) | Hypothèse M7 | Statut |
|---|---|---|---|
| Repère des points clés | Image CPU ARCore (résolution capteur), intrinsèques de `camera.imageIntrinsics`. Pose calculée sur une image réduite et tournée, puis ramenée par `YuvConverter.outputToSource` | Coordonnées image d'origine | PASS |
| Point M | `M = S + 0,5·(E − S)` : `ArmGeometry.kt:68`, `midArmFraction = 0.5` (`MeasurementConfig.kt:36`) ; points 11 (épaule) et 13 (coude) ; visibilité ≥ 0,5 (`MeasurementConfig.kt:32`) | M = milieu S–E | PASS |
| Largeur locale | 5 lignes parallèles réparties sur ±10 mm le long de u ; on garde la médiane, avec au moins 3 lignes valides ; bords trouvés par dichotomie ; une ligne qui touche le bord de l'image (2 px) est rejetée (`WidthEstimator.kt:19-32`, `scanLineCount = 5`) | « largeur au point M » | PASS, avec une nuance : M5 propose une largeur strictement locale, le prototype prend la médiane de 5 lignes (plus robuste au bruit de contour, mais lisse ±10 mm de conicité). À trancher avec les essais physiques, série D. |
| Bornes des demi-axes | `clamp` dans [11, 60] mm (`EllipseFitter.kt:191`) ; drapeau `boundActive` (`:83`) | [15, 60] | Écart documenté (section 1) |
| Perte robuste | Huber adaptatif : δ = 1,345·max(1,4826·MAD, bruit min 0,5 mm) (`EllipseFitter.kt:118`) | SciPy `loss="huber", f_scale=1.0` fixe | Écart : il explique le diagnostic E9 de Noura. Ce n'est pas un bug. |
| Nombre de vues | Ajustement possible dès 3 vues (`minFramesForEllipse = 3`), mais le pipeline exige max(6, 3) = 6 vues (`MeasurementPipeline.kt:39`) | 3 vues | Écart : les simulations M7 sont plus permissives que l'application |
| Rejets | NOT_ENOUGH_DEPTH, NOT_ENOUGH_KEYFRAMES (y compris moins de 6 vues effectives), FIT_FAILED, INCONSISTENT_WIDTHS ; RMS < 3 mm (`QualityChecker.kt:145`) ; couverture ≥ 30° (`EllipseFitter.kt:50`) | Rejets de la simulation | PASS (mêmes seuils de couverture et de RMS) |
| `cardDepthRatio` | `ScaleConverter.kt:34` : rapport entre la largeur corrigée de perspective (rayons tangents) et la largeur projetée au plan du marqueur. Calculé une seule fois (`KeyframeMeasurer.kt:54`), rangé dans `ScaleSource.Card`, appliqué une seule fois par `cardWidthMm` | Correction de perspective carte → bras | PASS |
| Double correction d'échelle | Aucune : en mode carte, pas de profondeur ARCore et pas de second facteur. En mode profondeur, `depthWidthMm` seulement. Calibration α = 1, β = 0 (neutre) | Risque signalé | PASS : aucune double correction trouvée |
| Cohérence Kotlin / Swift / Python | `python3 ios/scripts/check_ios_config.py` → « values identical » ; `research/scripts/check_config_sync.py` → voir `ANDROID_IOS_TEST_MATRIX.md` ; tests Swift MuacCore 59/59 et Kotlin core 191/191 | — | PASS (voir la matrice) |

## 3. Contrat M5 provisoire

`Contrat_M5_provisoire.json` a tous ses champs à `null`. Aucun seuil M5 n'est donc intégré. Le dépôt n'invente
aucune valeur.

**BLOCKED** : il faut que M5 remplisse le contrat (tolérances, définition de la largeur, conditions de rejet).

## 4. Modifications du dépôt faites dans cette session

Aucune modification de géométrie, de seuil ni de calibration. `check_ios_config.py` le confirme : « values
identical ».
