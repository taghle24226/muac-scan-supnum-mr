# PHYSICAL_TEST_PROTOCOL — Essais sur objets physiques (sans donnée pédiatrique)

**Ce protocole n'est pas une validation clinique.** Il mesure la chaîne capteur → géométrie sur des objets dont le
périmètre est connu. Il ne dit rien de la précision chez l'enfant : peau, posture, mouvements, vêtements, modèles de
pose entraînés sur des adultes.

Statut : **NOT TESTED**. Le protocole est prêt ; les essais demandent les objets et les téléphones de l'équipe.

## 1. But et sources d'erreur à séparer

On sépare 5 sources d'erreur, chacune isolée par une série :

| Source | Comment l'isoler | Série |
|---|---|---|
| Échelle (profondeur ARCore/ARKit ou carte ArUco) | objet cylindrique parfait ; la forme n'introduit aucune erreur | A, B |
| Forme (ellipse vs section réelle) | même échelle, sections elliptiques ou irrégulières | C |
| Couverture angulaire (nombre et répartition des vues) | même objet, couverture imposée | C |
| Contour (segmentation) | masque manuel vs masque MobileSAM sur les mêmes images | D |
| Repères (épaule, coude, donc point M) | sur objet, M est marqué par un point coloré : on compare M marqué et M calculé | E (mannequin seulement) |

## 2. Objets (à fabriquer ; périmètre mesuré au ruban, 3 mesures, moyenne)

Matériau mat, couleur peau claire et foncée (2 versions de chaque), longueur ≥ 25 cm, un repère de hauteur à
mi-longueur.

| Code | Section | Périmètre cible (mm) | Fabrication suggérée |
|---|---|---|---|
| C100, C115, C125, C135, C160 | cercle | 100 / 115 / 125 / 135 / 160 | tube PVC + mousse + gaine |
| E115, E125, E135 | ellipse, rapport b/a ≈ 0,6 | 115 / 125 / 135 | mousse découpée au gabarit imprimé |
| E125f | ellipse aplatie, b/a ≈ 0,5 (b ≈ 13 mm) | 125 | gabarit, pour tester la borne 11 mm |
| I125 | irrégulière (superellipse n = 3 ou creux léger) | 125 | gabarit imprimé |

Les seuils OMS du MUAC (115 et 125 mm) sont couverts exprès.

## 3. Conditions

| Facteur | Niveaux |
|---|---|
| Distance téléphone–objet | 50, 60, 70 cm (mètre ruban au sol) |
| Couverture | 60°, 90°, 120°, 180° (rapporteur au sol, l'opérateur tourne autour de l'objet) |
| Éclairage | lumière du jour à l'ombre ; néon intérieur ; faible lumière (< 100 lux, mesurée au luxmètre du téléphone) |
| Échelle | ARCore Depth (Android compatible), ARKit LiDAR ou sceneDepth (iPhone Pro), carte ArUco 50 mm (tous) |
| Téléphones | au moins 1 Android d'entrée de gamme (Tecno ou Infinix), 1 Samsung A, 1 iPhone sans LiDAR, 1 iPhone avec LiDAR |
| Fond | mur uni ; fond chargé (tissu à motifs) |

## 4. Séries

- **A. Échelle, cylindres.** C100 à C160, 60 cm, 180°, néon, chaque mode d'échelle, 5 répétitions. Erreur de
  périmètre = mesure − ruban.
- **B. Distance.** C125 à 50, 60 et 70 cm, 180°, 5 répétitions par mode d'échelle.
- **C. Forme × couverture.** E115, E125, E125f, I125 et C125, à 60, 90, 120 et 180°, 60 cm, 5 répétitions. On
  compare aux simulations M7 (E2) : mêmes formes, mêmes couvertures.
- **D. Contour.** Sur 30 captures de la série C, on exporte les images (mode recherche, chiffré) et on dessine les
  masques à la main (2 annotateurs). Puis `research/scripts/segmentation_benchmark.py` calcule : IoU, largeur à M
  et impact sur le périmètre. On y tranche aussi la question M5 : « largeur locale » ou « médiane de 5 lignes ».
- **E. Repères (facultatif).** Mannequin de vitrine ou bras de démonstration, jamais une personne mineure.
  Écart entre M marqué et M calculé, avec `pose_benchmark.py`.
- **F. Robustesse.** C125 sous faible lumière, fond chargé, carte inclinée de 20° et 40°, et téléphone en
  mouvement. On note le taux de refus et les messages affichés.

## 5. Mesures relevées (une ligne par capture)

`date, operateur, telephone, os, mode_echelle, objet, perimetre_ruban_mm, distance_cm, couverture_deg, eclairage,
fond, resultat_mm (ou REFUS + motif), incertitude_mm, nb_vues, rms_fit_mm, borne_active, duree_capture_s,
latence_calcul_ms`.

Outils déjà dans l'app :
- **Outils → Test objet (tube)** : journal CSV ;
- **Mode recherche** : export chiffré ;
- **Outils → Modèles d'IA** : latence des modèles.

Sur iPhone, noter en plus pour MobileSAM (jamais mesuré sur un vrai iPhone) : latence encodeur et décodeur, et
mémoire de l'app pendant la segmentation (Xcode → Instruments). Sur simulateur : ≈ 720 Mo.

## 6. Analyse et critères

- Par série et par mode d'échelle : biais, MAE, p95 de l'erreur absolue, Bland-Altman (biais ± 1,96 ET) et taux
  de refus.
- Critère indicatif (à confirmer par M5) : p95 ≤ 5 mm et biais ≤ 2 mm pour C115 à C135 à 60 cm.
- Toute mesure affichée doit avoir une erreur ≤ 2 × l'incertitude affichée dans 95 % des cas (cohérence de
  l'incertitude).
- Si la série C montre une erreur nettement plus grande que les simulations M7, il faut chercher la cause dans
  l'échelle ou le contour, pas dans la géométrie, avant de toucher à `EllipseFitter`.
