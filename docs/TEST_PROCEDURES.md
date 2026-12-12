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

## Diagnostic : « la capture ne démarre pas »

La version de test (offlineDebug) affiche en bas de l'écran de capture un **panneau Diagnostic** : chaque condition en vert (✓) ou rouge (✗), avec sa valeur mesurée et son seuil (lumière, bras détecté et visibilité de l'épaule/du coude, taille du bras dans l'image, manche, distance et pixels de profondeur fiables, angle, netteté, images analysées par seconde). Toucher le panneau pour le replier.

1. Pendant l'essai, **faire une capture d'écran** (Volume bas + bouton latéral) au moment où ça bloque, et noter la ou les lignes rouges.
2. Mieux : brancher le téléphone au Mac et lancer `adb logcat -s MuacDiag` : une ligne par seconde avec toutes les valeurs (à copier dans le compte rendu).
3. Recommencer avec un **adulte** dans les mêmes conditions : si l'adulte passe et pas l'enfant, noter quelle ligne diffère.

## TP-T4 — Capture guidée (adulte volontaire, bras gauche découvert)

**Position de l'enfant (important)** : enfant assis **de profil, côté gauche vers le téléphone** (pas de face), manche relevée au-dessus de l'épaule, bras gauche **pendant le long du corps, un peu écarté**, rien devant (main du parent sur l'autre épaule ou dans le dos). Toute la partie haute du bras, **de l'épaule au coude**, doit être visible à l'écran, à environ 60 cm.

**Guide de placement** : avant la capture, une zone en pointillés montre où placer le bras (épaule en haut, coude en bas, trait au milieu = endroit du MUAC). Vérifier qu'elle devient verte (« Bras bien placé ✓ ») quand le bras est dedans, qu'une flèche jaune apparaît quand le bras est décalé, et noter si sa taille paraît adaptée à un bras d'enfant à 60 cm.

Menu → « 📷 Capture guidée (phase 4) ». Sur un téléphone sans Depth API, l'écran passe tout seul en mode carte. « 🔲 … mode carte » force le mode carte (carte ArUco imprimée posée contre le bras).

1. **Messages, dans l'ordre de priorité** (§2.2) — provoquer chaque situation et noter le message affiché ET entendu :
   | Situation | Message attendu | ☐ |
   | --- | --- | --- |
   | Téléphone immobile au démarrage | « Le téléphone n'arrive pas à se repérer… » | |
   | Pièce sombre | « Plus de lumière » | |
   | Personne absente du cadre | « Montrez le bras gauche de l'enfant » | |
   | Manche longue | « Découvrez le bras » | |
   | Téléphone à 1 m | « Rapprochez-vous » | |
   | Téléphone à 30 cm | « Reculez » | |
   | Téléphone très incliné vers le haut/bas | « Tenez le téléphone face au bras » | |
   | Secouer le téléphone | « Ne bougez plus » | |
2. **Surimpression** (T3.3, T4.2) : les points orange (épaule), violet (coude) et blanc (milieu) tombent sur le bras **gauche** ; le cadre est rouge / orange / vert selon la situation.
3. **Capture automatique** : tout vert pendant 0,5 s → vibration courte, « Parfait ! Tournez doucement autour du bras », cercle de progression. Tourner en arc d'environ 60–90° autour du bras en 2–3 s → double vibration, « Capture terminée : N images clés » avec N entre 8 et 12.
4. **Erreurs** (T4.7) :
   - cacher l'objectif pendant la capture → « Le téléphone a perdu ses repères… » + bouton « Recommencer » ;
   - rester immobile pendant la capture (pas d'arc) → après 3 s « Pas assez d'images nettes… » ;
   - « Recommencer » relance le guidage depuis le début.
5. **Performance** : la ligne du bas affiche « analyse N/s » ; noter N (objectif ≥ 10). Noter si l'aperçu caméra saccade.
6. **Batterie** (§3) : quitter l'écran → l'indicateur caméra d'Android s'éteint immédiatement.
7. **Hors ligne** : refaire 3 et 4 en mode avion. Pendant ce temps, `adb logcat | grep -i -E "datatransport|FATAL"` : aucun FATAL.

Résultat : ☐ OK ☐ KO — téléphone : ______ — mode : ☐ ARCore ☐ carte — N analyses/s : ____ — date : ______

## TP-T5 — Mesure complète, résultat, historique, recherche

> Sans téléphone ARCore, la chaîne de calcul peut déjà être vérifiée avec une **version de test** (`installOfflineDebug`) : Paramètres → Outils de test → **Mesure simulée** → choisir un bras (≈ 110, 120 ou 138 mm). Le résultat attendu est à ± 2 mm de la valeur annoncée.

Préparer : un adulte volontaire (consentement écrit), bras gauche découvert, mesure au ruban faite avant.

1. **E2** : « ➕ Nouvelle mesure ». Sans cocher l'accord du parent, « Continuer » reste grisé. Âge 3 ou 70 → avertissement « seuils … 6 à 59 mois ». Remplir âge 24, sexe, cocher l'accord.
2. **E4 → E5** : capture guidée (TP-T4), puis « Calcul en cours… ». Chronométrer de la double vibration jusqu'à la question œdème : **objectif < 3 s**. Relever `adb logcat -s MuacScan | grep measurement` (temps par étape, nombre d'images clés).
3. **E6** : répondre « Non ». **E7** : MUAC en mm, couleur, texte, conseil, lecture audio. Saisir la mesure au ruban → « Enregistrer la mesure au ruban ».
4. Répéter avec « Oui » à l'œdème → rouge « Œdème bilatéral : MAS » quel que soit le MUAC.
5. **Rejet** : capturer une manche bien serrée qui trompe le détecteur, ou bouger beaucoup → « Mesure impossible », **aucun chiffre affiché**.
6. **E8** : « 📋 Historique » montre les mesures (date, âge, MUAC, couleur, 📏 si à vérifier, valeur au ruban). Filtres par couleur. « Exporter (CSV) » → envoyer par Bluetooth/câble → ouvrir dans Excel/LibreOffice : colonnes correctes, accents corrects, décimales avec virgule.
7. **Chiffrement** : `adb shell run-as mr.supnum.muacscan ls databases/` puis copier `muac.db` (`adb exec-out run-as mr.supnum.muacscan cat databases/muac.db > muac.db`) et l'ouvrir avec `sqlite3 muac.db .tables` → doit échouer (« file is not a database »).
8. **Mode recherche** : « 🔬 Mode recherche » → créer un PIN → activer. Nouvelle mesure en cochant « Accord spécifique… » → après la mesure, « Sessions enregistrées : 1 ». « Exporter toutes les sessions » → copier le ZIP sur l'ordinateur → `python research/scripts/read_session_zip.py export.zip` : images, profondeurs (≈ distance réelle en mm), poses, θ. Mauvais PIN → refus.
9. **Plan B** : en mode recherche, provoquer un rejet (5.) → « Exporter la session » avec le PIN.
10. **Mode avion** : refaire 1–6 en mode avion.

Résultat : ☐ OK ☐ KO — temps de calcul : ____ s — MUAC app / ruban : ____ / ____ mm — téléphone : ______

## TP-T6 — Interface, langues, accessibilité

1. **Premier lancement (E0)** : désinstaller puis réinstaller. Choisir la langue (Français / العربية) et la langue audio, parcourir les 3 images, lire le résultat de compatibilité :
   - téléphone avec Depth API → « mesure la distance tout seul » ; sans → « mode carte activé ».
   Relancer l'application : E0 ne réapparaît pas.
2. **Accueil (E1)** : trois gros boutons avec pictogrammes, badge vert « ✓ Hors ligne OK », mode affiché (sans carte / carte).
3. **Arabe** : E9 → العربية. Tout le texte est en arabe et **aligné à droite**, les rangées de boutons sont inversées ; les pictogrammes (bras gauche) ne sont **pas** retournés ; les nombres (mm) restent lisibles. Parcourir E1 → E2 → E3 → E4 → E7 → E8 en arabe. Noter tout texte resté en français.
4. **Voix (à faire en premier sur chaque téléphone)** : volume média monté, mode avion **activé**. E9 → Langue des messages audio → pour Français, Arabe, Hassaniya, Pulaar, Soninké, Wolof : appuyer sur « Tester la voix » et noter ce qui est entendu et le texte affiché sous le bouton :
   - Français / Arabe : « Voix prête sur ce téléphone, même sans Internet » et le message est entendu dans la bonne langue ;
   - Hassaniya : lu en arabe, Pulaar / Soninké / Wolof : lus en français, tant que les enregistrements manquent (texte explicatif affiché) ;
   - si « Aucune voix … n'est installée » : appuyer sur « Installer la voix » (Internet une fois), revenir, retester. Sur Samsung, si la voix arabe manque, choisir aussi « Synthèse vocale Google » comme moteur préféré (Paramètres Android → Gestion globale → Synthèse vocale).
5. **Consignes (E3)** : les 4 consignes défilent ; chacune est lue **une fois, entièrement**, dans la langue de la voix (pas celle de l'interface), puis les images continuent sans son. « Écouter » relit les 4 consignes.
6. **Résultat (E7)** : le résultat et le conseil sont lus automatiquement ; « Écouter » les relit. Tester interface en français + voix en arabe, et l'inverse.
7. **Enregistrements** : remplacer un fichier vide (ex. `mey_more_light.ogg`) par un enregistrement, recompiler : avec Hassaniya choisi, c'est l'enregistrement qui est joué (et non plus la voix arabe).
8. **Lisibilité au soleil** (§9.2.6) : en plein soleil, luminosité automatique, faire lire l'écran E7 et un message de guidage par une personne extérieure à l'équipe à 50 cm : noter ce qui est difficile à lire ou à comprendre.
9. **À propos** : version, équipe, avertissement, licences dont la notice SQLCipher.
10. **Paramètres** : mode Automatique / Carte pris en compte à la mesure suivante ; « Outils de l'équipe » accessible uniquement depuis E9.

Résultat : ☐ OK ☐ KO — remarques (textes, contraste, compréhension) : ____________

## TP-T7 — Synchronisation (variante `sync`)

Préparer un serveur HTTPS de test (certificat valide) qui enregistre le corps des requêtes (format : `docs/SYNC.md`).

1. `./gradlew installSyncDebug`. Paramètres : la section « Synchronisation » est visible, **désactivée**. Faire 2 mesures : rien n'est envoyé (journal du serveur vide).
2. Saisir `http://…` : l'interrupteur reste grisé, message « Seules les adresses https:// … ».
3. Saisir l'adresse `https://…` (et la clé), activer. En moins d'une minute, le serveur reçoit les 2 mesures ; dans l'Historique, « ☁️ synchronisée ».
4. Mode avion, faire une mesure, puis désactiver le mode avion : elle est envoyée automatiquement.
5. Saisir une mesure au ruban sur une mesure déjà envoyée : elle est renvoyée avec `tape_muac_mm`.
6. Vérifier sur le serveur : aucun code ménage, aucune image.
7. `adb logcat | grep -i -E "firebaselogging|datatransport|ORTTelemetry"` pendant une mesure : aucun envoi réussi.

Résultat : ☐ OK ☐ KO — date : ______

## TP-Adulte — Test sur adulte (démonstration jury, phase 1)

But : montrer le scan complet et vérifier le modèle de mesure sur des adultes volontaires, sans enfant. Même capture, même segmentation, même géométrie que pour l'enfant ; seuls les réglages de taille du bras changent (`MeasurementConfig.ADULT_TEST` : guide à l'écran pour un bras de 30 cm, demi-axe maximal 90 mm). Pas de classification OMS.

1. Mesurer le tour du bras gauche au ruban, au milieu épaule–coude (moyenne de 2 mesures).
2. Accueil → **Test sur adulte**. Code volontaire (V01…, jamais de nom), tour au ruban (mm), cocher l'accord.
3. **Commencer le scan**. Volontaire de profil, côté gauche vers le téléphone, manche relevée au-dessus de l'épaule, bras détendu, téléphone à environ 60 cm.
4. Suivre le guide et la voix ; quand le cadre est vert, tourner doucement autour du bras jusqu'à la vibration.
5. Lire : tour de bras mesuré ± incertitude, écart avec le ruban (objectif ≤ 10 mm), distance caméra–bras, images clés, couverture, modèle.
6. **Mesurer encore le même bras** deux fois : l'écran affiche l'écart entre les essais (objectif ≤ 5 mm).
7. **Volontaire suivant** ou **Terminer**. Les résultats (et les refus) sont enregistrés dans `adultes_test.csv`, à exporter avec **Partager les résultats (n)** sur l'écran du test.

Résultats : erreur moyenne ______ mm · écart de répétabilité ______ mm · refus ___ / ___ — date : ________
