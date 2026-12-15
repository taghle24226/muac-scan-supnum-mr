# ANTHROVISION_DATASET_REQUIREMENTS — Ce qu'il faut vérifier avant d'utiliser le jeu de données

Nous ne présumons **rien** du contenu d'AnthroVision. Aucune image n'a été reçue ni téléchargée. Les outils
ci-dessous lisent le dossier sans jamais le modifier. Leurs sorties restent dans `research/data/`, qui n'est jamais
commité (`.gitignore`).

## 1. Audit à faire, dans l'ordre

| # | Point | Comment vérifier | Bloquant si absent ? |
|---|---|---|---|
| 1 | Licence | Texte exact : usage recherche ? entraînement de modèles ? distribution des poids entraînés dans une app gratuite ? | Oui |
| 2 | Accord d'utilisation des données (DUA) | Signé par SupNum et le fournisseur | Oui |
| 3 | Éthique | Numéro d'approbation du comité, pays, date | Oui |
| 4 | Consentement parental | Couvre-t-il l'entraînement de modèles et le partage interne ? | Oui |
| 5 | Âge | Âge en mois (ou date de naissance + date de mesure) ; garder 6–59 mois | Oui pour MUAC |
| 6 | Images | Format, résolution, bras visible, nombre d'images par enfant, visages masqués ou non | Oui |
| 7 | Points clés | Épaule et coude, ou acromion et olécrane (définition OMS du point milieu) ? En pixels de quelle image ? | Oui pour la pose |
| 8 | Masques | Bras seul (peau) ? Vêtements exclus ? Protocole d'annotation ? Accord inter-annotateurs ? | Oui pour la segmentation |
| 9 | MUAC au ruban | Valeur en mm, mesurée par qui, combien de répétitions, quel ruban | Oui pour la calibration |
| 10 | Métadonnées caméra | Focale (px ou EXIF + taille capteur), distance, profondeur, marqueur d'échelle | Oui pour les mm |
| 11 | Multivue | Plusieurs vues du même bras ? Angle de chaque vue ? | Oui pour l'ellipse multivue |
| 12 | Identifiants | Pseudonymisés (pas de nom, pas de date de naissance complète) | Oui |
| 13 | Rétention | Durée de conservation, règle de suppression | Oui |

Les points 1 à 4, 12 et 13 forment la liste `CHECKLIST_ITEMS` (`research/muac/dataset.py`). Un membre de l'équipe
la remplit et la signe (`_signed_by`, `_date`, `_evidence`). Tant qu'un seul point vaut `false`, la commande
`prepare` **refuse** de s'exécuter. Le chargeur d'entraînement (`ManifestDataset`) refuse aussi.

## 2. Outils prêts (testés sur un jeu synthétique)

```bash
# 1. Inventaire neutre : extensions, tailles d'images, champs EXIF (aucune hypothèse)
python research/scripts/anthrovision.py inventory /chemin/AnthroVision --out research/data/anthrovision/audit
# 2. Modèles à remplir par un humain, après lecture de la documentation du jeu
python research/scripts/anthrovision.py template --out research/data/anthrovision
# 3. Audit, nettoyage, découpage par enfant, export COCO (refusé si la checklist est incomplète)
python research/scripts/anthrovision.py prepare /chemin/AnthroVision --mapping mapping.json \
    --checklist checklist.json --out research/data/anthrovision/prepared
# Audit seul, même si la checklist est incomplète (aucune donnée copiée) :
python research/scripts/anthrovision.py prepare ... --audit-only
```

- **Conversion** : `mapping.json` relie les colonnes du jeu à notre schéma (`SCHEMA`), avec l'unité d'âge
  (mois, années ou jours).
- **Nettoyage et contrôle qualité** : `quality_report` signale :
  - les âges hors 6–59 mois ;
  - les identifiants qui ressemblent à des noms ;
  - un consentement absent ;
  - les doublons et les fichiers manquants ;
  - les MUAC hors de la plage plausible.
- **Découpage par enfant** : `split_by_child` (hachage SHA-256 de `child_id`, 70/15/15, déterministe). Toutes les
  images d'un enfant restent dans le même lot.
- **Annotation** : `export_coco_keypoints` (17 points au format MMPose, seuls épaules et coudes renseignés ;
  acromion et olécrane en option). Les masques sont référencés par `mask_path`.
- **Usages possibles** : `quality_report` indique, champ par champ, si le jeu permet la calibration, le multivue,
  la pose, la segmentation et les mesures en mm.

Tests : `research/tests/test_dataset.py`, 3 tests PASS (jeu synthétique avec âges en années, doublons et noms
simulés).

## 3. Ce qu'on fera avec le jeu, selon ce qu'il contient

| Contenu présent | Usage |
|---|---|
| Points clés | `POSE_BENCHMARK.csv` (BlazePose, Apple Vision ; RTMPose si la licence est confirmée), puis fine-tuning RTMPose |
| Masques | `SEGMENTATION_BENCHMARK.csv`, puis entraînement DeepLabV3 MobileNetV3 et PP-LiteSeg |
| MUAC au ruban + échelle | calibration α/β (`research/muac/calibration.py`) et validation de bout en bout |
| Multivue + angles | test de l'ellipse multivue sur vrais bras |
| Une seule vue sans échelle | pose et segmentation seulement, jamais de MUAC en mm |
