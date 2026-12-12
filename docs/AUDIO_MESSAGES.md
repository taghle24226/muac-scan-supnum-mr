# Messages audio (T6.3)

Généré par `research/scripts/make_audio_placeholders.py` à partir de `res/values/strings.xml` — ne pas modifier à la main.

## Enregistrement (tâche humaine, §10)

- Un fichier par message et par langue : `android/app/src/main/res/raw/<langue>_<identifiant>.ogg`.
- Langues : `fr` = Français, `mey` = Hassaniya, `fuc` = Pulaar, `snk` = Soninké, `wo` = Wolof.
- Format : **OGG (Vorbis ou Opus), mono, 16 à 48 kHz**, ≤ 4 s, voix calme et claire, sans musique ; couper les silences au début et à la fin.
- Les fichiers présents sont **vides** : remplacer chacun par l'enregistrement correspondant (même nom). Un fichier vide est ignoré : l'application lit alors le texte avec la voix du téléphone (synthèse vocale hors ligne) — en **arabe** pour le hassaniya, en **français** pour le pulaar, le soninké et le wolof, en attendant les enregistrements. L'arabe n'a pas de fichiers : il utilise toujours la voix du téléphone.
- **Paramètres → Langue des messages audio → Tester la voix** : vérifie la voix sur le téléphone ; si la voix française ou arabe n'est pas installée, le bouton « Installer la voix » ouvre l'installation (Internet nécessaire une seule fois).
- Traduire le **sens** du texte français, avec des mots simples ; « gauche » = gauche de l'enfant.
- Total : 25 messages × 5 langues = 125 fichiers.

| Identifiant | Écran | Texte français | Fichiers |
| --- | --- | --- | --- |
| `not_tracking` | Guidage (E4, §2.2) | Le téléphone n'arrive pas à se repérer, bougez-le doucement. | `fr_not_tracking` `mey_not_tracking` `fuc_not_tracking` `snk_not_tracking` `wo_not_tracking` |
| `more_light` | Guidage (E4, §2.2) | Plus de lumière. | `fr_more_light` `mey_more_light` `fuc_more_light` `snk_more_light` `wo_more_light` |
| `go_to_shade` | Guidage (E4, §2.2) | Mettez-vous à l'ombre. | `fr_go_to_shade` `mey_go_to_shade` `fuc_go_to_shade` `snk_go_to_shade` `wo_go_to_shade` |
| `show_left_arm` | Guidage (E4, §2.2) | Montrez le bras gauche de l'enfant. | `fr_show_left_arm` `mey_show_left_arm` `fuc_show_left_arm` `snk_show_left_arm` `wo_show_left_arm` |
| `wrong_arm` | Guidage (E4, §2.2) | C'est le bras droit : tournez l'enfant pour montrer son bras gauche. | `fr_wrong_arm` `mey_wrong_arm` `fuc_wrong_arm` `snk_wrong_arm` `wo_wrong_arm` |
| `show_elbow` | Guidage (E4, §2.2) | Montrez le bras jusqu'au coude. | `fr_show_elbow` `mey_show_elbow` `fuc_show_elbow` `snk_show_elbow` `wo_show_elbow` |
| `show_shoulder` | Guidage (E4, §2.2) | Montrez l'épaule de l'enfant. | `fr_show_shoulder` `mey_show_shoulder` `fuc_show_shoulder` `snk_show_shoulder` `wo_show_shoulder` |
| `uncover_arm` | Guidage (E4, §2.2) | Découvrez le bras. | `fr_uncover_arm` `mey_uncover_arm` `fuc_uncover_arm` `snk_uncover_arm` `wo_uncover_arm` |
| `no_depth` | Guidage (E4, §2.2) | Bougez doucement le téléphone pour mesurer la distance. | `fr_no_depth` `mey_no_depth` `fuc_no_depth` `snk_no_depth` `wo_no_depth` |
| `show_card` | Guidage (E4, §2.2) | Posez la carte à côté du bras, bien visible. | `fr_show_card` `mey_show_card` `fuc_show_card` `snk_show_card` `wo_show_card` |
| `move_closer` | Guidage (E4, §2.2) | Rapprochez-vous. | `fr_move_closer` `mey_move_closer` `fuc_move_closer` `snk_move_closer` `wo_move_closer` |
| `move_back` | Guidage (E4, §2.2) | Reculez. | `fr_move_back` `mey_move_back` `fuc_move_back` `snk_move_back` `wo_move_back` |
| `face_arm` | Guidage (E4, §2.2) | Tenez le téléphone face au bras. | `fr_face_arm` `mey_face_arm` `fuc_face_arm` `snk_face_arm` `wo_face_arm` |
| `hold_still` | Guidage (E4, §2.2) | Ne bougez plus. | `fr_hold_still` `mey_hold_still` `fuc_hold_still` `snk_hold_still` `wo_hold_still` |
| `perfect` | Guidage (E4, §2.2) | Parfait ! Tournez doucement autour du bras. | `fr_perfect` `mey_perfect` `fuc_perfect` `snk_perfect` `wo_perfect` |
| `instr_uncover` | Consignes (E3) | Découvrez le bras gauche de l'enfant. | `fr_instr_uncover` `mey_instr_uncover` `fuc_instr_uncover` `snk_instr_uncover` `wo_instr_uncover` |
| `instr_along_body` | Consignes (E3) | Le bras pend le long du corps. | `fr_instr_along_body` `mey_instr_along_body` `fuc_instr_along_body` `snk_instr_along_body` `wo_instr_along_body` |
| `instr_calm` | Consignes (E3) | L'enfant est calme et ne bouge pas. | `fr_instr_calm` `mey_instr_calm` `fuc_instr_calm` `snk_instr_calm` `wo_instr_calm` |
| `instr_shade` | Consignes (E3) | À l'ombre si le soleil est fort. | `fr_instr_shade` `mey_instr_shade` `fuc_instr_shade` `snk_instr_shade` `wo_instr_shade` |
| `result_sam` | Résultat (E7) | Malnutrition aiguë sévère (MAS). Référer immédiatement au centre de santé. | `fr_result_sam` `mey_result_sam` `fuc_result_sam` `snk_result_sam` `wo_result_sam` |
| `result_mam` | Résultat (E7) | Malnutrition aiguë modérée (MAM). Référer pour prise en charge. | `fr_result_mam` `mey_result_mam` `fuc_result_mam` `snk_result_mam` `wo_result_mam` |
| `result_normal` | Résultat (E7) | Normal. Pas de malnutrition aiguë détectée par le MUAC. | `fr_result_normal` `mey_result_normal` `fuc_result_normal` `snk_result_normal` `wo_result_normal` |
| `result_oedema` | Résultat (E7) | Œdème bilatéral : malnutrition aiguë sévère (MAS). Référer immédiatement au centre de santé. | `fr_result_oedema` `mey_result_oedema` `fuc_result_oedema` `snk_result_oedema` `wo_result_oedema` |
| `result_incomplete` | Résultat (E7) | Évaluation incomplète. Vérifier la présence d’un œdème prenant le godet aux deux pieds avant de conclure. | `fr_result_incomplete` `mey_result_incomplete` `fuc_result_incomplete` `snk_result_incomplete` `wo_result_incomplete` |
| `result_out_of_range` | Résultat (E7) | Mesure hors tranche d’âge. Les seuils pédiatriques de ce dépistage s’appliquent de 6 à 59 mois. | `fr_result_out_of_range` `mey_result_out_of_range` `fuc_result_out_of_range` `snk_result_out_of_range` `wo_result_out_of_range` |
