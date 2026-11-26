# Procédures de test sur appareil

Claude Code ne peut pas tester sur un vrai téléphone (§0 règle 10). Chaque tâche « à valider sur appareil » a ici sa procédure. Reporter le résultat (OK / KO + captures d'écran + `adb logcat`) dans `docs/PROGRESS.md`.

## Préparation commune

1. Vérifier le téléphone sur <https://developers.google.com/ar/devices> et noter s'il supporte la **Depth API**.
2. Installer « Google Play Services for AR » depuis le Play Store.
3. Activer le mode développeur et le débogage USB.
4. Compiler et installer :
   ```bash
   cd android
   ./gradlew installOfflineDebug
   ```
5. Journaux : `adb logcat -s MuacScan:*` (étiquette de journal de l'application).

## TP-T0.2 — Installation et écran vide

1. Installer l'APK `offline` (ci-dessus).
2. Lancer « MUAC-Scan ».
3. **Attendu** : un écran blanc avec le texte « MUAC-Scan — prototype en cours de développement », en portrait.
4. Passer le téléphone en arabe (Paramètres → Langue) et relancer : texte en arabe, aligné à droite.
5. Vérifier dans Paramètres Android → Applications → MUAC-Scan → Autorisations : **aucune** autorisation réseau listée.

Résultat : ☐ OK ☐ KO — téléphone : ________ — date : ________

## TP-T1.2 — Distance ARCore

But : vérifier que la profondeur brute ARCore donne une distance correcte et stable à 50–70 cm.

Matériel : mètre ruban, un carton ou un mur, ruban adhésif au sol à 50, 60 et 70 cm du carton.

1. Menu → « 📏 Distance (profondeur ARCore) ». Autoriser la caméra.
2. **Attendu au démarrage** :
   - téléphone compatible Depth API : l'image caméra s'affiche, puis « Le téléphone n'arrive pas à se repérer… » disparaît après quelques secondes de mouvement doux ;
   - téléphone **sans** Depth API : bandeau rouge « Ce téléphone ne fournit pas la profondeur… » → noter le modèle (il utilisera le mode carte) ;
   - téléphone non ARCore : « Ce téléphone n'est pas compatible ARCore ».
3. Viser le carton avec le cercle blanc au centre, téléphone parallèle au carton, objectif au-dessus du repère 50 cm. Attendre 3 s. Noter la distance affichée.
4. Répéter à 60 et 70 cm, puis en reculant lentement de 40 à 100 cm.
5. **Attendu** : la distance suit le mouvement ; écart ≤ 2 cm avec le repère ; couleur verte entre 500 et 700 mm, orange en dehors ; « Pixels fiables » > 30.
6. Noter aussi : résolution de profondeur (ex. 160×120) et focale f affichées.
7. Quitter l'écran (Retour) : la LED/indicateur caméra d'Android doit s'éteindre immédiatement.

| Repère | Affiché (mm) | Pixels fiables | Remarque |
| --- | --- | --- | --- |
| 50 cm | | | |
| 60 cm | | | |
| 70 cm | | | |

Résultat : ☐ OK ☐ KO — téléphone : ________ — résolution profondeur : ______ — date : ________

## TP-T1.3 — Mode « test objet » (go/no-go)

But : mesurer des tubes de périmètre connu (plan d'expérience de `PROTOCOLE_MESURE.md` §2 : 10 objets × 3 distances × 3 lumières × 3 répétitions) et décider go/no-go.

1. Préparer les objets O01…O10, périmètre de référence mesuré au ruban (moyenne de 3 mesures).
2. Menu → « ⭕ Test objet (tube) ». Tube vertical sur un support, à la distance voulue (repère au sol).
3. Saisir **Objet** (ex. `O03`), **Réf. (mm)** (ex. `124.5`), **Dist. (cm)** (50, 60 ou 70), choisir la **lumière**.
4. Bouger doucement le téléphone jusqu'à ce que la distance s'affiche, puis le tenir immobile.
5. Toucher le **bord gauche** puis le **bord droit** du tube, à mi-hauteur, le plus précisément possible (zoomer avec les yeux, pas avec l'écran).
6. Lire le périmètre. Si « Pas de profondeur fiable » : bouger doucement et recommencer. Si orange (« Peu de points de profondeur ») : noter, puis enregistrer quand même.
7. **Enregistrer**. Relever le téléphone et recommencer pour la répétition suivante (3 par condition).
8. À la fin : **Partager (n)** → envoyer `objets_T1.3.csv` par Bluetooth/câble vers l'ordinateur → copier dans `research/data/objets/`.
9. Exécuter `research/notebooks/05_evaluation.ipynb` → section « Décision go/no-go ».

**Attendu** : erreur moyenne ≤ 5 mm (objectif phase 1). **Si > 10 mm → NO-GO : passer en priorité au mode carte** (§13).

Notes :
- Le pointage manuel des bords ajoute une erreur : 1 px d'erreur sur chaque bord ≈ 2 × 600/f mm de diamètre (≈ 1 mm à f = 1100 px), soit ≈ 3 mm de périmètre. Viser soigneusement ; la mesure finale (phase 4) utilisera les bords du masque.
- Le CSV contient aussi le périmètre « sténopé » (formule simple w × Z / f avec la profondeur de surface) : le notebook compare les deux.

Résultat : erreur moyenne ______ mm — décision ☐ GO ☐ NO-GO — date : ________

## TP-T3 — Modèles et vision (à faire avec la phase 4)

Les classes de vision ne sont pas encore reliées à un écran ; ces vérifications seront faites dès l'écran de capture (phase 4). À noter dès maintenant :

1. **Hors ligne** : Paramètres Android → Applications → MUAC-Scan → Autorisations : aucune autorisation réseau (variante `offline`). `adb logcat | grep -i -E "datatransport|SecurityException"` pendant une capture : des messages d'échec de la télémétrie MediaPipe sont acceptables, **un plantage ne l'est pas**.
2. **T3.3** : les points S, E, M dessinés doivent tomber sur l'épaule, le coude et le milieu du bras, en portrait.
3. **T3.5** : relever dans `adb logcat -s MuacScan` les lignes « SAM … encoder … ms » sur 10 images clés ; objectif < 3 s pour toute la mesure.
