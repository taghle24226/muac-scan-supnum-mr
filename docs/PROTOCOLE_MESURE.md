# Protocole de mesure — Phase 1 (objets et adultes volontaires)

> Aucune mesure sur des enfants avant l'avis du comité d'éthique et l'accord d'un centre de santé partenaire (phase 2).

## 1. Matériel

- Téléphone(s) avec l'APK `offline` installé ; « Google Play Services for AR » à jour ; **mode avion activé**.
- Ruban MUAC officiel (UNICEF/OMS) et mètre ruban de couturière (précision 1 mm).
- Carte ArUco imprimée à 100 % (`docs/carte_aruco_50mm.pdf`), échelle vérifiée avec une règle.
- Feuille de saisie papier (ou tableur) : identifiant, condition, mesures au ruban, mesures application.
- Repère au sol à 50, 60 et 70 cm de l'objet ou du bras (ruban adhésif).

## 2. Objets de périmètre connu

### 2.1 Choix des objets

- **10 objets** cylindriques : tubes PVC, bouteilles, rouleaux de carton, couvrant **110 à 160 mm** de périmètre (diamètre ≈ 35 à 51 mm). Viser au moins 3 objets entre 110 et 130 mm (zone des seuils OMS).
- Surface mate de préférence ; couvrir les surfaces brillantes ou transparentes d'un ruban adhésif de couleur peau ou d'un tissu fin collé.
- Numéroter chaque objet (O01 … O10).

### 2.2 Référence

- Mesurer le périmètre de chaque objet **3 fois** au mètre ruban, à mi-hauteur, par la même personne. Référence = moyenne. Noter aussi le diamètre au pied à coulisse si disponible (périmètre = π × d).

### 2.3 Plan d'expérience

10 objets × 3 distances × 3 lumières × 3 répétitions = **270 mesures**.

| Facteur | Niveaux |
| --- | --- |
| Distance | 50 cm, 60 cm, 70 cm |
| Lumière | ombre extérieure, soleil direct, intérieur éclairé |
| Répétitions | 3 (relever le téléphone et recommencer la capture à chaque fois) |

- Objet tenu verticalement sur un support (pas tenu à la main), fond non uni de préférence (meilleure profondeur ARCore).
- Mode « test objet » (T1.3) pour la faisabilité, puis parcours de capture complet en mode recherche pour enregistrer les sessions.
- Ordre des conditions **tiré au hasard** pour éviter un effet d'apprentissage.

## 3. Adultes volontaires

### 3.1 Recrutement et consentement

- **20 à 30 adultes** volontaires (≥ 18 ans), variés en corpulence et en teinte de peau.
- Fiche d'information + **consentement écrit** signé avant toute mesure. Le volontaire peut se retirer à tout moment.
- Aucun nom dans les fichiers : identifiant anonyme V01 … V30. Le lien nom ↔ identifiant est conservé sur papier, sous clé, par la cheffe de projet.
- Mode recherche (images) uniquement si le volontaire coche la case spécifique.

### 3.2 Mesure de référence au ruban

- Bras **gauche** découvert, relâché le long du corps, coude tendu.
- Repérer le point mi-bras : coude fléchi à 90°, mesurer acromion → olécrane, marquer le milieu au crayon dermographique. Puis bras relâché.
- **2 mesures** au ruban MUAC officiel par **le même mesureur**, ruban ni trop serré ni trop lâche, lecture au mm. Si les 2 mesures diffèrent de plus de 5 mm, faire une 3ᵉ mesure ; référence = moyenne des deux plus proches.

### 3.3 Mesures avec l'application

- **3 mesures** successives du même bras, avec relevé du téléphone entre chaque mesure.
- Distance libre (l'application guide), lumière : ombre extérieure ou intérieur.
- Sur la fiche enfant (E2), saisir l'identifiant du volontaire (`V01`, `V02`…) dans **« Code ménage »** : c'est lui qui permet de séparer entraînement et test par personne (notebooks 04 et 05). Âge : mettre 0 pour un adulte (l'avertissement 6–59 mois est normal).
- Saisir la mesure au ruban dans l'écran Résultat (champ de validation) : la **moyenne** des deux mesures au ruban.
- Noter : captures refusées (et message affiché), temps de calcul affiché.

## 4. Données à enregistrer

| Champ | Exemple |
| --- | --- |
| id | O03 / V12 |
| type | objet / adulte |
| ref_mm | 124,3 |
| distance_cm | 60 |
| lumiere | ombre / soleil / interieur |
| repetition | 1, 2, 3 |
| app_mm | 126 |
| incertitude_mm | 2,4 |
| refus | oui/non + message |
| temps_s | 2,1 |
| telephone | modèle |

Les sessions du mode recherche (ZIP) sont copiées dans `research/data/` (jamais commises dans git).

## 5. Analyse

Copier les exports CSV de l'application (Historique → Exporter) dans `research/data/mesures/`, les ZIP du mode recherche dans `research/data/sessions/`, les fichiers du mode « test objet » dans `research/data/objets/`. Puis exécuter `04_calibration.ipynb`, ensuite `05_evaluation.ipynb` (et `03_geometrie.ipynb` pour recalculer les sessions hors téléphone).

Voir `research/notebooks/05_evaluation.ipynb` : erreur moyenne absolue, biais, Bland-Altman, répétabilité, résultats par objet / distance / lumière, taux de refus. Pour les adultes, la calibration (α, β) est apprise sur 2/3 des volontaires et l'erreur est rapportée **uniquement** sur le 1/3 restant.
