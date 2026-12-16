# Installer MUAC-Scan sur un vrai téléphone (guide pas à pas)

Date : 16/12/2026. **L'application n'a encore été installée sur aucun téléphone physique** : ce guide a été préparé et
les fichiers ont été construits sur le Mac, mais l'installation elle-même reste à faire par l'équipe.
Usage : **recherche et essais techniques uniquement**, sur des objets (tubes, cylindres). Pas de mesure d'enfant, pas
d'usage médical.

---

## Partie A — Android (APK de recherche hors ligne)

### Ce qui est prêt

- Fichier : `android/app/build/outputs/apk/offline/debug/app-offline-debug.apk` (92 083 545 octets, construit le
  16/12/2026, **avec le mode ArUco autonome**).
- Empreinte SHA-256 : `a344886d86928bed049af3775bdc666124b4baa23af066aa656730ad90e94db8`
  (une nouvelle compilation donne une autre empreinte : c'est normal).
- Permissions : **caméra** et **vibration** seulement. **Aucune permission Internet** (vérifié avec `aapt2`).
- Version 0.1.0, Android 7.0 (API 24) minimum, processeurs **arm64** seulement.
- Signée avec la clé de débogage : installable directement, mais **pas** publiable sur Google Play.
- Pour la refaire : `cd ~/Documents/MUAC/android && ./gradlew :app:assembleOfflineDebug`.

### Téléphones compatibles

- **Mesure sans carte** : téléphone avec ARCore **et** l'API Depth (liste Google « ARCore supported devices »,
  colonne Depth). L'app le vérifie au premier lancement.
- **Mode carte** : ARCore sans Depth suffit (carte ArUco imprimée).
- **Sans ARCore** : mode **ArUco autonome (expérimental)**, si le téléphone publie l'étalonnage d'usine de sa caméra
  (Android 9 ou plus). L'app le vérifie elle-même : **Paramètres → Modes de capture sur ce téléphone** dit pour chaque
  mode « Disponible » ou la raison exacte.

### Installation (méthode 1, avec le Mac et un câble)

1. Sur le téléphone : **Paramètres → À propos du téléphone**, toucher 7 fois **Numéro de build**. Le mode développeur
   s'active.
2. **Paramètres → Système → Options pour les développeurs → Débogage USB** : activer.
3. Brancher le téléphone au Mac, accepter « Autoriser le débogage USB » sur le téléphone.
4. Sur le Mac, dans Terminal :

```bash
~/Library/Android/sdk/platform-tools/adb devices
```

```bash
~/Library/Android/sdk/platform-tools/adb install -r ~/Documents/MUAC/android/app/build/outputs/apk/offline/debug/app-offline-debug.apk
```

Le téléphone doit apparaître dans la liste, puis « Success » s'affiche.

### Installation (méthode 2, sans câble)

1. Copier l'APK sur le téléphone (clé USB, AirDrop vers un ordinateur puis câble, etc.).
2. L'ouvrir dans **Fichiers** ; Android demande d'autoriser « Installer des applis inconnues » pour cette application :
   accepter, installer, puis **désactiver à nouveau** cette autorisation.

### Vérifications au premier lancement

1. Activer le **mode avion** : l'application doit tout faire sans réseau.
2. Accepter la caméra. Au premier lancement, ARCore peut demander « Google Play Services pour la RA » : il faut
   l'installer une fois (avec Internet), puis remettre le mode avion.
3. **Outils → Modèles d'IA → Tester** : noter les durées et la mémoire, toucher **Partager (CSV)**.

---

## Partie B — iPhone (Xcode, avec votre identifiant Apple)

### Ce qui est prêt

- Projet Xcode généré par `ios/scripts/setup_ios.sh`, avec ONNX Runtime (MobileSAM).
- Compilation **pour un vrai iPhone** vérifiée le 16/12/2026, **sans signature** (`BUILD SUCCEEDED`, Release, arm64).
  La signature avec votre compte et l'installation restent à faire par vous.
- iPhone avec iOS 16 ou plus récent. Sans LiDAR, l'app utilise le mode carte.
- Mode **ArUco autonome (expérimental)**, sans ARKit : demande un iPhone avec **au moins deux objectifs arrière** ou le
  LiDAR (Apple ne publie la distorsion de l'objectif qu'avec la profondeur). Avec un seul objectif arrière, le mode
  n'est pas proposé et Paramètres en donne la raison. Procédure d'essai : partie D.

### Ce qu'il faut

- Le Mac avec Xcode (déjà installé), un câble USB-C ou Lightning, l'iPhone, et **votre identifiant Apple**. Je ne
  saisis jamais votre mot de passe : c'est vous qui vous connectez dans Xcode.
- Un compte gratuit suffit pour essayer : l'app **expire au bout de 7 jours** (la réinstaller avec Xcode). Le
  programme développeur payant (99 $/an) donne un an.

### Étape 1 — Ajouter votre compte dans Xcode

1. Ouvrir Xcode. Menu **Xcode → Settings…** (raccourci **⌘ ,**), onglet **Accounts**.
2. Bouton **+** en bas à gauche → **Apple ID** → se connecter.
3. Votre équipe apparaît, par exemple « Taghle (Personal Team) ».

### Étape 2 — Trouver votre identifiant d'équipe (Team ID)

1. Ouvrir le projet :

```bash
open ~/Documents/MUAC/ios/MuacScan.xcworkspace
```

2. Dans la colonne de gauche, cliquer sur **MuacScan** (icône bleue), cible **MuacScan**, onglet
   **Signing & Capabilities**, choisir votre équipe dans **Team**.
3. Dans Terminal, afficher le Team ID (10 caractères, lettres et chiffres) :

```bash
cd ~/Documents/MUAC/ios && xcodebuild -workspace MuacScan.xcworkspace -scheme MuacScan -showBuildSettings | grep " DEVELOPMENT_TEAM ="
```

### Étape 3 — Enregistrer l'équipe une fois pour toutes

Remplacer `ABCDE12345` par votre Team ID et `votrenom` par un mot à vous (un identifiant d'app doit être unique) :

```bash
cd ~/Documents/MUAC && MUAC_DEVELOPMENT_TEAM=ABCDE12345 MUAC_BUNDLE_ID=mr.supnum.muacscan.votrenom ios/scripts/setup_ios.sh
```

Le script affiche « Signature : équipe ABCDE12345 … » et garde ces valeurs dans `ios/signing.local` (fichier personnel,
jamais envoyé dans Git). Les régénérations suivantes (`ios/scripts/setup_ios.sh` tout court) les reprennent.

### Étape 4 — Préparer l'iPhone

1. Brancher l'iPhone au Mac, le déverrouiller, toucher **Se fier à cet ordinateur**.
2. Activer le **mode développeur** : **Réglages → Confidentialité et sécurité → Mode développeur** → activer.
   L'iPhone redémarre ; après le redémarrage, confirmer **Activer**.
   (L'option n'apparaît qu'après avoir branché l'iPhone à Xcode une première fois.)

### Étape 5 — Installer

1. Rouvrir le projet (`open ~/Documents/MUAC/ios/MuacScan.xcworkspace`), **jamais** le `.xcodeproj`.
2. En haut de la fenêtre, à côté de « MuacScan », choisir **votre iPhone** au lieu d'un simulateur.
3. **Product → Run** (raccourci **⌘ R**). La première fois, Xcode prépare l'iPhone (quelques minutes).
4. Si l'iPhone affiche « Développeur non approuvé » : **Réglages → Général → VPN et gestion de l'appareil** →
   votre identifiant Apple → **Faire confiance**. Puis relancer **⌘ R**.

### Mesurer la mémoire avec Instruments

Voir `MOBILE_MEMORY_OPTIMIZATION.md` §5 (Product → Profile, **⌘ I**, modèle Allocations).

---

## Partie C — Premiers tests à faire soi-même (30 minutes)

Pour chaque téléphone, noter le résultat dans `PHYSICAL_TEST_PILOT.csv` (une ligne par essai) :

1. **Hors ligne** : mode avion activé ; tout le parcours doit fonctionner.
2. **Langues** : passer en arabe (le texte doit être de droite à gauche), revenir en français.
3. **Fiche enfant de test** (nom fictif) et **consentement** : sans consentement, la capture doit être refusée.
4. **Outils → Modèles d'IA → Tester** : MobileSAM doit être « présent » ; partager le CSV.
5. **Mesure d'un tube** de périmètre connu (mesuré au ruban), à 60 cm, en tournant d'au moins 60° autour : noter le
   résultat **ou** le motif de refus. Un refus n'est pas un échec : c'est le comportement voulu quand la géométrie
   est insuffisante.
6. **Mode recherche** : activer, refaire une mesure, exporter le ZIP ; vérifier qu'aucune photo n'est enregistrée hors
   mode recherche.
7. **Historique et export CSV** : la mesure apparaît, le CSV s'ouvre.
8. Si l'app se ferme toute seule : noter le modèle du téléphone, l'étape, et envoyer le journal
   (Android : `adb logcat -d > journal.txt` ; iPhone : Xcode → **Window → Devices and Simulators** → **Open Console**).

## Partie D — Essayer le mode ArUco autonome (sans ARCore ni ARKit)

Matériel : la carte ArUco imprimée (`docs/carte_aruco_50mm.pdf`, vérifier au réglet que le carré noir fait 50,0 mm),
du ruban adhésif, un tube ou un bras d'adulte volontaire (jamais un enfant).

1. **Paramètres** (Android : bouton Paramètres de l'accueil ; iPhone : idem) → descendre à **Modes de capture sur ce
   téléphone**. Noter ce qui est écrit pour les 3 modes (photo d'écran). Si « ArUco autonome » est indisponible, la
   raison est donnée : la noter, le test s'arrête là pour ce téléphone (c'est un résultat utile).
2. S'il est disponible : toucher **ArUco autonome (expérimental)**. L'accueil affiche « Mode : carte ArUco sans ARCore
   (expérimental) ».
3. Fixer la carte **contre** le tube ou le bras, à mi-hauteur, bien à plat. Elle ne doit plus bouger.
4. **Nouvelle mesure** → fiche (nom fictif) → consentement → **Commencer la mesure**.
5. Tenir le téléphone à 40–60 cm, carte et bras (épaule → coude) visibles. Suivre la consigne en haut de l'écran.
   Quand elle dit « Tournez lentement autour du bras », se déplacer lentement autour : le compteur **Vues valides**
   monte jusqu'à 10 et **Tour du bras** jusqu'à 40°.
6. Noter : le résultat ou le motif de refus, le nombre d'images/s affiché en bas, le temps total.
7. Essais de refus volontaires (un à la fois) : cacher la carte ; bouger la carte pendant le tour ; mettre une manche ;
   éteindre la lumière ; recevoir un appel ou verrouiller le téléphone (les vues doivent être effacées) ; toucher
   **Retour** pendant la capture. Chaque fois, l'écran doit dire pourquoi, sans donner de mesure.
8. Comparer au ruban. Le résultat porte toujours la mention « expérimental » : c'est voulu.
9. Pour revenir au mode habituel : **Paramètres → Automatique**.

Rappel : ces essais portent sur des **objets**. Aucune mesure d'enfant tant que la validation scientifique et
l'autorisation éthique ne sont pas obtenues.
