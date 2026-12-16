# Guide pour les personnes qui enregistrent les messages audio

Généré par `research/scripts/audio_inventory.py` à partir de `AUDIO_INVENTORY.csv` (ne pas modifier à la main).

## À lire avant de commencer

- **Aucune traduction n'est fournie** pour le hassaniya, le pulaar, le soninké et le wolof : elles doivent être faites par un locuteur natif, puis relues par un second locuteur. L'équipe technique n'en a écrit aucune.
- Les **30 lignes marquées MÉDICAL** (6 messages de résultat × 5 langues) disent le résultat du dépistage et quoi faire. Elles doivent être validées par un **professionnel de santé** : traduction, puis **rétro-traduction** en français par une autre personne, comparée au texte source. Ne pas enregistrer avant cette validation.
- Traduire le **sens**, avec des mots simples. « Gauche » = gauche **de l'enfant**.
- Ne rien ajouter (pas de chiffre, pas de diagnostic, pas de nom de maladie qui n'est pas dans le texte source).

## Comment enregistrer

1. Pièce calme, téléphone ou micro à 20 cm de la bouche, voix calme et claire, sans musique.
2. Un fichier par ligne du tableau, **nom exact** de la colonne « Fichier » (minuscules, sans espace).
3. Couper les silences au début et à la fin ; 4 secondes au plus pour le guidage.
4. Garder un original en WAV (mono, 48 kHz). L'équipe technique produit ensuite :
   - Android : `android/app/src/main/res/raw/<fichier>.ogg` (OGG Vorbis ou Opus, mono) — remplace le fichier vide existant ;
   - iPhone : `ios/MuacApp/Resources/audio/<fichier>.m4a` (AAC). Sur Mac : `afconvert -f m4af -d aac original.wav <fichier>.m4a`, puis `./ios/scripts/setup_ios.sh`.
5. Vérifier dans l'application : **Paramètres → Langue des messages audio → Tester la voix**.
6. Mettre à jour l'inventaire : `python3 research/scripts/audio_inventory.py --out docs/pre_anthrovision/AUDIO_INVENTORY.csv --guide docs/pre_anthrovision/AUDIO_RECORDING_GUIDE.md`.

En attendant un enregistrement, l'application lit le texte avec la voix du téléphone : arabe pour le hassaniya (ce n'est **pas** du hassaniya), français pour le pulaar, le soninké et le wolof.

## Contextes

- **Guidage (E4, §2.2)** : dit PENDANT la capture, quand l'agent filme le bras : phrase courte, ton calme, 4 s au plus.
- **Consignes (E3)** : dit AVANT la capture, à la mère ou à l'agent, pour préparer l'enfant.
- **Résultat (E7)** : dit APRÈS la mesure : résultat de dépistage et conduite à tenir (message MÉDICAL).

## Français (`fr`) — 25 fichiers

| Message | Contexte | Texte source (français) | Médical | Fichier | Validation | Traduction (à écrire) | Fait |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `not_tracking` | Guidage (E4, §2.2) | Le téléphone n'arrive pas à se repérer, bougez-le doucement | non | `fr_not_tracking` | relecture par l'équipe | | ☐ |
| `more_light` | Guidage (E4, §2.2) | Plus de lumière | non | `fr_more_light` | relecture par l'équipe | | ☐ |
| `go_to_shade` | Guidage (E4, §2.2) | Mettez-vous à l'ombre | non | `fr_go_to_shade` | relecture par l'équipe | | ☐ |
| `show_left_arm` | Guidage (E4, §2.2) | Montrez le bras gauche de l'enfant | non | `fr_show_left_arm` | relecture par l'équipe | | ☐ |
| `wrong_arm` | Guidage (E4, §2.2) | C'est le bras droit : tournez l'enfant pour montrer son bras gauche. | non | `fr_wrong_arm` | relecture par l'équipe | | ☐ |
| `show_elbow` | Guidage (E4, §2.2) | Montrez le bras jusqu'au coude. | non | `fr_show_elbow` | relecture par l'équipe | | ☐ |
| `show_shoulder` | Guidage (E4, §2.2) | Montrez l'épaule de l'enfant. | non | `fr_show_shoulder` | relecture par l'équipe | | ☐ |
| `uncover_arm` | Guidage (E4, §2.2) | Découvrez le bras | non | `fr_uncover_arm` | relecture par l'équipe | | ☐ |
| `no_depth` | Guidage (E4, §2.2) | Bougez doucement le téléphone pour mesurer la distance | non | `fr_no_depth` | relecture par l'équipe | | ☐ |
| `show_card` | Guidage (E4, §2.2) | Posez la carte à côté du bras, bien visible | non | `fr_show_card` | relecture par l'équipe | | ☐ |
| `move_closer` | Guidage (E4, §2.2) | Rapprochez-vous | non | `fr_move_closer` | relecture par l'équipe | | ☐ |
| `move_back` | Guidage (E4, §2.2) | Reculez | non | `fr_move_back` | relecture par l'équipe | | ☐ |
| `face_arm` | Guidage (E4, §2.2) | Tenez le téléphone face au bras | non | `fr_face_arm` | relecture par l'équipe | | ☐ |
| `hold_still` | Guidage (E4, §2.2) | Ne bougez plus | non | `fr_hold_still` | relecture par l'équipe | | ☐ |
| `perfect` | Guidage (E4, §2.2) | Parfait ! Tournez doucement autour du bras | non | `fr_perfect` | relecture par l'équipe | | ☐ |
| `instr_uncover` | Consignes (E3) | Découvrez le bras gauche de l'enfant | non | `fr_instr_uncover` | relecture par l'équipe | | ☐ |
| `instr_along_body` | Consignes (E3) | Le bras pend le long du corps | non | `fr_instr_along_body` | relecture par l'équipe | | ☐ |
| `instr_calm` | Consignes (E3) | L'enfant est calme et ne bouge pas | non | `fr_instr_calm` | relecture par l'équipe | | ☐ |
| `instr_shade` | Consignes (E3) | À l'ombre si le soleil est fort | non | `fr_instr_shade` | relecture par l'équipe | | ☐ |
| `result_sam` | Résultat (E7) | Malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `fr_result_sam` | relecture par l'équipe + professionnel de santé | | ☐ |
| `result_mam` | Résultat (E7) | Malnutrition aiguë modérée (MAM) Référer pour prise en charge | OUI | `fr_result_mam` | relecture par l'équipe + professionnel de santé | | ☐ |
| `result_normal` | Résultat (E7) | Normal Pas de malnutrition aiguë détectée par le MUAC | OUI | `fr_result_normal` | relecture par l'équipe + professionnel de santé | | ☐ |
| `result_oedema` | Résultat (E7) | Œdème bilatéral : malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `fr_result_oedema` | relecture par l'équipe + professionnel de santé | | ☐ |
| `result_incomplete` | Résultat (E7) | Évaluation incomplète Vérifier la présence d’un œdème prenant le godet aux deux pieds avant de conclure. | OUI | `fr_result_incomplete` | relecture par l'équipe + professionnel de santé | | ☐ |
| `result_out_of_range` | Résultat (E7) | Mesure hors tranche d’âge Les seuils pédiatriques de ce dépistage s’appliquent de 6 à 59 mois. | OUI | `fr_result_out_of_range` | relecture par l'équipe + professionnel de santé | | ☐ |

## Hassaniya (`mey`) — 25 fichiers

| Message | Contexte | Texte source (français) | Médical | Fichier | Validation | Traduction (à écrire) | Fait |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `not_tracking` | Guidage (E4, §2.2) | Le téléphone n'arrive pas à se repérer, bougez-le doucement | non | `mey_not_tracking` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `more_light` | Guidage (E4, §2.2) | Plus de lumière | non | `mey_more_light` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `go_to_shade` | Guidage (E4, §2.2) | Mettez-vous à l'ombre | non | `mey_go_to_shade` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_left_arm` | Guidage (E4, §2.2) | Montrez le bras gauche de l'enfant | non | `mey_show_left_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `wrong_arm` | Guidage (E4, §2.2) | C'est le bras droit : tournez l'enfant pour montrer son bras gauche. | non | `mey_wrong_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_elbow` | Guidage (E4, §2.2) | Montrez le bras jusqu'au coude. | non | `mey_show_elbow` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_shoulder` | Guidage (E4, §2.2) | Montrez l'épaule de l'enfant. | non | `mey_show_shoulder` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `uncover_arm` | Guidage (E4, §2.2) | Découvrez le bras | non | `mey_uncover_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `no_depth` | Guidage (E4, §2.2) | Bougez doucement le téléphone pour mesurer la distance | non | `mey_no_depth` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_card` | Guidage (E4, §2.2) | Posez la carte à côté du bras, bien visible | non | `mey_show_card` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `move_closer` | Guidage (E4, §2.2) | Rapprochez-vous | non | `mey_move_closer` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `move_back` | Guidage (E4, §2.2) | Reculez | non | `mey_move_back` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `face_arm` | Guidage (E4, §2.2) | Tenez le téléphone face au bras | non | `mey_face_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `hold_still` | Guidage (E4, §2.2) | Ne bougez plus | non | `mey_hold_still` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `perfect` | Guidage (E4, §2.2) | Parfait ! Tournez doucement autour du bras | non | `mey_perfect` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_uncover` | Consignes (E3) | Découvrez le bras gauche de l'enfant | non | `mey_instr_uncover` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_along_body` | Consignes (E3) | Le bras pend le long du corps | non | `mey_instr_along_body` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_calm` | Consignes (E3) | L'enfant est calme et ne bouge pas | non | `mey_instr_calm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_shade` | Consignes (E3) | À l'ombre si le soleil est fort | non | `mey_instr_shade` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `result_sam` | Résultat (E7) | Malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `mey_result_sam` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_mam` | Résultat (E7) | Malnutrition aiguë modérée (MAM) Référer pour prise en charge | OUI | `mey_result_mam` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_normal` | Résultat (E7) | Normal Pas de malnutrition aiguë détectée par le MUAC | OUI | `mey_result_normal` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_oedema` | Résultat (E7) | Œdème bilatéral : malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `mey_result_oedema` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_incomplete` | Résultat (E7) | Évaluation incomplète Vérifier la présence d’un œdème prenant le godet aux deux pieds avant de conclure. | OUI | `mey_result_incomplete` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_out_of_range` | Résultat (E7) | Mesure hors tranche d’âge Les seuils pédiatriques de ce dépistage s’appliquent de 6 à 59 mois. | OUI | `mey_result_out_of_range` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |

## Pulaar (`fuc`) — 25 fichiers

| Message | Contexte | Texte source (français) | Médical | Fichier | Validation | Traduction (à écrire) | Fait |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `not_tracking` | Guidage (E4, §2.2) | Le téléphone n'arrive pas à se repérer, bougez-le doucement | non | `fuc_not_tracking` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `more_light` | Guidage (E4, §2.2) | Plus de lumière | non | `fuc_more_light` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `go_to_shade` | Guidage (E4, §2.2) | Mettez-vous à l'ombre | non | `fuc_go_to_shade` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_left_arm` | Guidage (E4, §2.2) | Montrez le bras gauche de l'enfant | non | `fuc_show_left_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `wrong_arm` | Guidage (E4, §2.2) | C'est le bras droit : tournez l'enfant pour montrer son bras gauche. | non | `fuc_wrong_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_elbow` | Guidage (E4, §2.2) | Montrez le bras jusqu'au coude. | non | `fuc_show_elbow` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_shoulder` | Guidage (E4, §2.2) | Montrez l'épaule de l'enfant. | non | `fuc_show_shoulder` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `uncover_arm` | Guidage (E4, §2.2) | Découvrez le bras | non | `fuc_uncover_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `no_depth` | Guidage (E4, §2.2) | Bougez doucement le téléphone pour mesurer la distance | non | `fuc_no_depth` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_card` | Guidage (E4, §2.2) | Posez la carte à côté du bras, bien visible | non | `fuc_show_card` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `move_closer` | Guidage (E4, §2.2) | Rapprochez-vous | non | `fuc_move_closer` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `move_back` | Guidage (E4, §2.2) | Reculez | non | `fuc_move_back` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `face_arm` | Guidage (E4, §2.2) | Tenez le téléphone face au bras | non | `fuc_face_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `hold_still` | Guidage (E4, §2.2) | Ne bougez plus | non | `fuc_hold_still` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `perfect` | Guidage (E4, §2.2) | Parfait ! Tournez doucement autour du bras | non | `fuc_perfect` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_uncover` | Consignes (E3) | Découvrez le bras gauche de l'enfant | non | `fuc_instr_uncover` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_along_body` | Consignes (E3) | Le bras pend le long du corps | non | `fuc_instr_along_body` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_calm` | Consignes (E3) | L'enfant est calme et ne bouge pas | non | `fuc_instr_calm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_shade` | Consignes (E3) | À l'ombre si le soleil est fort | non | `fuc_instr_shade` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `result_sam` | Résultat (E7) | Malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `fuc_result_sam` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_mam` | Résultat (E7) | Malnutrition aiguë modérée (MAM) Référer pour prise en charge | OUI | `fuc_result_mam` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_normal` | Résultat (E7) | Normal Pas de malnutrition aiguë détectée par le MUAC | OUI | `fuc_result_normal` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_oedema` | Résultat (E7) | Œdème bilatéral : malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `fuc_result_oedema` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_incomplete` | Résultat (E7) | Évaluation incomplète Vérifier la présence d’un œdème prenant le godet aux deux pieds avant de conclure. | OUI | `fuc_result_incomplete` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_out_of_range` | Résultat (E7) | Mesure hors tranche d’âge Les seuils pédiatriques de ce dépistage s’appliquent de 6 à 59 mois. | OUI | `fuc_result_out_of_range` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |

## Soninké (`snk`) — 25 fichiers

| Message | Contexte | Texte source (français) | Médical | Fichier | Validation | Traduction (à écrire) | Fait |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `not_tracking` | Guidage (E4, §2.2) | Le téléphone n'arrive pas à se repérer, bougez-le doucement | non | `snk_not_tracking` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `more_light` | Guidage (E4, §2.2) | Plus de lumière | non | `snk_more_light` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `go_to_shade` | Guidage (E4, §2.2) | Mettez-vous à l'ombre | non | `snk_go_to_shade` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_left_arm` | Guidage (E4, §2.2) | Montrez le bras gauche de l'enfant | non | `snk_show_left_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `wrong_arm` | Guidage (E4, §2.2) | C'est le bras droit : tournez l'enfant pour montrer son bras gauche. | non | `snk_wrong_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_elbow` | Guidage (E4, §2.2) | Montrez le bras jusqu'au coude. | non | `snk_show_elbow` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_shoulder` | Guidage (E4, §2.2) | Montrez l'épaule de l'enfant. | non | `snk_show_shoulder` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `uncover_arm` | Guidage (E4, §2.2) | Découvrez le bras | non | `snk_uncover_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `no_depth` | Guidage (E4, §2.2) | Bougez doucement le téléphone pour mesurer la distance | non | `snk_no_depth` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_card` | Guidage (E4, §2.2) | Posez la carte à côté du bras, bien visible | non | `snk_show_card` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `move_closer` | Guidage (E4, §2.2) | Rapprochez-vous | non | `snk_move_closer` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `move_back` | Guidage (E4, §2.2) | Reculez | non | `snk_move_back` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `face_arm` | Guidage (E4, §2.2) | Tenez le téléphone face au bras | non | `snk_face_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `hold_still` | Guidage (E4, §2.2) | Ne bougez plus | non | `snk_hold_still` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `perfect` | Guidage (E4, §2.2) | Parfait ! Tournez doucement autour du bras | non | `snk_perfect` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_uncover` | Consignes (E3) | Découvrez le bras gauche de l'enfant | non | `snk_instr_uncover` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_along_body` | Consignes (E3) | Le bras pend le long du corps | non | `snk_instr_along_body` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_calm` | Consignes (E3) | L'enfant est calme et ne bouge pas | non | `snk_instr_calm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_shade` | Consignes (E3) | À l'ombre si le soleil est fort | non | `snk_instr_shade` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `result_sam` | Résultat (E7) | Malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `snk_result_sam` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_mam` | Résultat (E7) | Malnutrition aiguë modérée (MAM) Référer pour prise en charge | OUI | `snk_result_mam` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_normal` | Résultat (E7) | Normal Pas de malnutrition aiguë détectée par le MUAC | OUI | `snk_result_normal` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_oedema` | Résultat (E7) | Œdème bilatéral : malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `snk_result_oedema` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_incomplete` | Résultat (E7) | Évaluation incomplète Vérifier la présence d’un œdème prenant le godet aux deux pieds avant de conclure. | OUI | `snk_result_incomplete` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_out_of_range` | Résultat (E7) | Mesure hors tranche d’âge Les seuils pédiatriques de ce dépistage s’appliquent de 6 à 59 mois. | OUI | `snk_result_out_of_range` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |

## Wolof (`wo`) — 25 fichiers

| Message | Contexte | Texte source (français) | Médical | Fichier | Validation | Traduction (à écrire) | Fait |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `not_tracking` | Guidage (E4, §2.2) | Le téléphone n'arrive pas à se repérer, bougez-le doucement | non | `wo_not_tracking` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `more_light` | Guidage (E4, §2.2) | Plus de lumière | non | `wo_more_light` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `go_to_shade` | Guidage (E4, §2.2) | Mettez-vous à l'ombre | non | `wo_go_to_shade` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_left_arm` | Guidage (E4, §2.2) | Montrez le bras gauche de l'enfant | non | `wo_show_left_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `wrong_arm` | Guidage (E4, §2.2) | C'est le bras droit : tournez l'enfant pour montrer son bras gauche. | non | `wo_wrong_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_elbow` | Guidage (E4, §2.2) | Montrez le bras jusqu'au coude. | non | `wo_show_elbow` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_shoulder` | Guidage (E4, §2.2) | Montrez l'épaule de l'enfant. | non | `wo_show_shoulder` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `uncover_arm` | Guidage (E4, §2.2) | Découvrez le bras | non | `wo_uncover_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `no_depth` | Guidage (E4, §2.2) | Bougez doucement le téléphone pour mesurer la distance | non | `wo_no_depth` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `show_card` | Guidage (E4, §2.2) | Posez la carte à côté du bras, bien visible | non | `wo_show_card` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `move_closer` | Guidage (E4, §2.2) | Rapprochez-vous | non | `wo_move_closer` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `move_back` | Guidage (E4, §2.2) | Reculez | non | `wo_move_back` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `face_arm` | Guidage (E4, §2.2) | Tenez le téléphone face au bras | non | `wo_face_arm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `hold_still` | Guidage (E4, §2.2) | Ne bougez plus | non | `wo_hold_still` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `perfect` | Guidage (E4, §2.2) | Parfait ! Tournez doucement autour du bras | non | `wo_perfect` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_uncover` | Consignes (E3) | Découvrez le bras gauche de l'enfant | non | `wo_instr_uncover` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_along_body` | Consignes (E3) | Le bras pend le long du corps | non | `wo_instr_along_body` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_calm` | Consignes (E3) | L'enfant est calme et ne bouge pas | non | `wo_instr_calm` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `instr_shade` | Consignes (E3) | À l'ombre si le soleil est fort | non | `wo_instr_shade` | traduction ET enregistrement par un locuteur natif + relecture par un 2e locuteur | | ☐ |
| `result_sam` | Résultat (E7) | Malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `wo_result_sam` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_mam` | Résultat (E7) | Malnutrition aiguë modérée (MAM) Référer pour prise en charge | OUI | `wo_result_mam` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_normal` | Résultat (E7) | Normal Pas de malnutrition aiguë détectée par le MUAC | OUI | `wo_result_normal` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_oedema` | Résultat (E7) | Œdème bilatéral : malnutrition aiguë sévère (MAS) Référer immédiatement au centre de santé | OUI | `wo_result_oedema` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_incomplete` | Résultat (E7) | Évaluation incomplète Vérifier la présence d’un œdème prenant le godet aux deux pieds avant de conclure. | OUI | `wo_result_incomplete` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
| `result_out_of_range` | Résultat (E7) | Mesure hors tranche d’âge Les seuils pédiatriques de ce dépistage s’appliquent de 6 à 59 mois. | OUI | `wo_result_out_of_range` | traduction ET enregistrement par un locuteur natif + rétro-traduction validée par un professionnel de santé | | ☐ |
