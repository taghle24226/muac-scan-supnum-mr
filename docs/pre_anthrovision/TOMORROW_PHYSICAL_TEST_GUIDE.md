# TOMORROW_PHYSICAL_TEST_GUIDE — Premiers essais sur vrais téléphones (pas à pas)

**Uniquement sur des objets ou des fantômes anthropométriques. Jamais sur un enfant.** Ne contournez aucun contrôle de
qualité : un refus est un résultat à noter, pas un problème à forcer. Aucun chiffre de ce guide n'a encore été mesuré
sur un vrai téléphone.

Durée prévue : 2 h 30 pour une personne (installation 45 min, diagnostic 45 min, pilote 1 h).

## 0. Ce qu'il faut préparer (la veille)

- [ ] Le Mac avec le dossier `~/Documents/MUAC` à jour (branche `feature/pre-anthrovision-readiness`).
- [ ] Un téléphone Android **arm64** (Android 7 ou plus ; la liste ARCore pour le mode sans carte) et un câble USB.
- [ ] Un iPhone (iOS 16 ou plus), son câble, et **votre identifiant Apple** (vous seul le tapez dans Xcode).
- [ ] La carte ArUco imprimée **à 100 %** (`docs/carte_aruco_50mm.pdf`) : la règle de contrôle doit mesurer 10 cm.
- [ ] Les objets du protocole (`PHYSICAL_TEST_PROTOCOL.md` §2) : au moins un cylindre de 125 mm de périmètre, mesuré
      trois fois au ruban MUAC (noter la moyenne).
- [ ] Le fichier `PHYSICAL_TEST_PILOT.csv` ouvert dans Numbers ou Excel (une ligne par capture).
- [ ] Un ruban MUAC officiel.

## 1. Installer sur Android (15 min)

Fichier à installer (hors ligne, sans permission réseau) :
`~/Documents/MUAC/android/app/build/outputs/apk/offline/debug/app-offline-debug.apk`

Suivre `REAL_DEVICE_INSTALLATION_GUIDE.md` partie A (méthode 1 avec câble). En résumé, dans **Terminal**
(⌘ Espace, taper « Terminal ») :

```bash
~/Library/Android/sdk/platform-tools/adb devices
```

```bash
~/Library/Android/sdk/platform-tools/adb install -r ~/Documents/MUAC/android/app/build/outputs/apk/offline/debug/app-offline-debug.apk
```

Résultat attendu : « Success ». Noter le modèle du téléphone et la version d'Android.

## 2. Installer sur iPhone (30 min, la première fois)

Suivre `REAL_DEVICE_INSTALLATION_GUIDE.md` partie B, étapes 1 à 5 :
1. Xcode → **Réglages** (⌘ ,) → **Comptes** → **+** → Apple ID : **vous tapez vous-même** votre identifiant.
2. Relever le **Team ID**, l'enregistrer une fois (`ios/signing.local`, jamais commité).
3. `LANG=en_US.UTF-8 LC_ALL=en_US.UTF-8 ios/scripts/setup_ios.sh`, puis ouvrir `ios/MuacScan.xcworkspace`.
4. Brancher l'iPhone, activer le **Mode développeur** (Réglages → Confidentialité et sécurité), choisir l'iPhone
   en haut de Xcode, **Run** (⌘ R).
5. Sur l'iPhone : Réglages → Général → VPN et gestion de l'appareil → faire confiance au développeur.

Si une étape échoue, faire une capture d'écran (⇧ ⌘ 4 sur le Mac) et noter le message exact.

## 3. Liste de diagnostic (45 min, sur chaque téléphone)

Cocher **PASS / FAIL / BLOCKED** et noter la valeur. Ne rien inventer.

| # | Vérification | Comment | Valeur à noter |
|---|---|---|---|
| D1 | Premier lancement | langue, 3 pages, écran de compatibilité ; le bouton Retour du téléphone revient à la page précédente | mode choisi (ARCore / ARKit / carte / indisponible) et raison |
| D2 | Mode avion | voir §4 | toutes les fonctions sans réseau ? |
| D3 | Modèles d'IA | Outils → Modèles d'IA → Tester ; **Partager (CSV)** | durées (ms), mémoire, chaque modèle OK |
| D4 | ARCore / ARKit | Outils → Capture (sans carte) | profondeur disponible ? message affiché |
| D5 | ArUco autonome | Paramètres → mode de mesure : proposé ou non, et pourquoi | étalonnage (intrinsèques), distorsion, objectif |
| D6 | Pose (BlazePose / Apple Vision) | Outils → Capture, cadrer un bras **adulte volontaire** ou le fantôme | points trouvés ? |
| D7 | MobileSAM | D3 + une capture complète | durée de l'encodeur, masque plausible |
| D8 | Selfie Multiclass (manche) | capture avec une manche longue | refus « vêtement » attendu |
| D9 | Mémoire maximale | voir §5 | pic, repos, fermeture forcée ? |
| D10 | Vitesse | voir §6 | durée capture et calcul |
| D11 | Stabilité | 5 mesures simulées puis 5 captures d'objet d'affilée | plantage ? ralentissement ? |
| D12 | Stockage et export | Historique → Exporter (CSV) par Bluetooth ou câble | fichier lisible ? |
| D13 | Voix FR / AR hors ligne | Paramètres → Tester la voix, en mode avion | voix entendue ? |
| D14 | Retour du téléphone dans la mesure | Consignes → Retour système = fiche ; question œdème → Retour système = rien ne se perd | conforme ? |

## 4. Protocole mode avion (10 min)

1. Activer le **mode avion** (et couper le Wi-Fi s'il reste actif).
2. Fermer complètement l'app, la rouvrir.
3. Faire : une mesure simulée (Outils), une capture d'objet, l'historique, un export CSV, la voix.
4. Noter tout message demandant Internet. Exception connue : sur Android, « Google Play Services pour la RA » doit être
   installé **une fois** avec Internet avant l'essai.

## 5. Protocole mémoire (15 min)

- iPhone : `MOBILE_MEMORY_OPTIMIZATION.md` §5 (Xcode → Product → Profile, ⌘ I, Allocations + VM Tracker).
- Android : `MOBILE_MEMORY_OPTIMIZATION.md` §6, ou pendant une mesure :

```bash
~/Library/Android/sdk/platform-tools/adb shell dumpsys meminfo mr.supnum.muacscan
```

Noter le pic et la valeur au repos après chaque mesure (3 mesures). Les chiffres du simulateur (pic 451 Mo) ne sont
**pas** des chiffres de téléphone.

## 6. Protocole vitesse (10 min)

1. Outils → Modèles d'IA → Tester : noter les durées de chaque modèle.
2. Sur Android, pendant une capture d'objet :

```bash
~/Library/Android/sdk/platform-tools/adb logcat -s MuacScan
```

   Noter les lignes `SAM …: encoder … ms` et `time budget reached after … keyframes`.
3. Chronométrer : appui sur « Commencer la mesure » → écran œdème (durée totale ressentie).

## 7. Pilote (1 h) — `PHYSICAL_TEST_PILOT.csv`

1. Suivre les lignes du pilote dans l'ordre (série de référence d'abord, cylindre 125 mm, 60 cm, lumière intérieure).
2. Pour chaque capture, remplir : date, opérateur, version d'OS, version de l'app, `perimetre_ruban_mm`,
   `perimetre_estime_mm` **ou** `statut = refus` avec `motif_refus` tel qu'affiché, `incertitude_mm`, `nb_vues`,
   `duree_capture_s`, remarques.
3. En mode recherche (Paramètres → Mode recherche, PIN), garder l'archive de chaque capture et l'exporter à la fin.
4. **Ne pas lancer la campagne de 720 lignes** avant l'analyse du pilote.

## 8. Signaler une anomalie

Pour chaque problème, noter dans un fichier `anomalies_AAAA-MM-JJ.md` (hors Git si des données personnelles
apparaissent) :

1. Téléphone, version d'OS, version de l'app (À propos).
2. Écran, bouton touché, ce qui était attendu, ce qui s'est passé.
3. Capture d'écran (Android : bouton marche + volume bas ; iPhone : bouton latéral + volume haut).
4. Le journal, juste après le problème :

```bash
~/Library/Android/sdk/platform-tools/adb logcat -d > ~/Desktop/muac_logcat.txt
```

   iPhone : Xcode → Window → Devices and Simulators → l'iPhone → Open Console (ou Réglages → Confidentialité →
   Analyses → Données d'analyse pour un plantage).
5. Peut-on le refaire ? (toujours / parfois / une fois).

Une anomalie n'est corrigée qu'avec cette preuve, un test qui la reproduit, et une comparaison avant/après.
