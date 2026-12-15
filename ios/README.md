# MUAC-Scan iOS

Version iPhone de MUAC-Scan : Swift, SwiftUI, ARKit. Même parcours, mêmes seuils, mêmes textes (français et arabe, de droite à gauche) et même identité visuelle que l'application Android (`android/`).

> ## Statut (15 décembre 2026)
> Rédigé d'abord sans Swift ni Xcode, puis vérifié sur un Mac avec **Xcode 27.3** (simulateur iPhone 17, iOS 27.3) :
> - **`MuacCore`** : `swift build` sans erreur ni avertissement, **`swift test` : 55 tests, 0 échec** (dont `FixtureTests` : Swift = Kotlin à 1e-4 mm, `bound_active` compris).
> - **L'application compile** (`BUILD SUCCEEDED`, aucun avertissement dans son code), y compris le code ARKit, Vision et MediaPipe (pod 1.0.1).
> - **Lancée sur le simulateur** ; **test d'interface `MuacScanUITests` : 8 tests, 0 échec**. Parcours complet sans caméra en français et en arabe (bienvenue, accueil, paramètres, outils, mesure simulée 110 mm rouge / 120 mm jaune / 138 mm vert, œdème, résultat, historique, export CSV), changement de langue immédiat avec passage de droite à gauche, réouverture de l'app, consentement obligatoire, message « pas compatible ARCore » sur l'écran de capture sans ARKit.
> - Seuils Swift = Kotlin **de cette branche** (`check_ios_config.py` : 100 valeurs identiques).
>
> **Non vérifié** :
> - **Jamais lancée sur un iPhone** : caméra, ARKit, LiDAR, Vision sur une vraie image, temps de calcul.
> - **ONNX Runtime absent** : l'ancien paquet Swift n'existe plus ; le pod `onnxruntime-objc` le remplace mais son téléchargement échouait le 15/12/2026 (voir `Podfile`). Le code MobileSAM (`SamSegmenter.swift`, partie `#if canImport(onnxruntime_objc)`) **n'a donc jamais été compilé** ; sans lui, une vraie mesure ne peut pas aboutir.
> - **Calcul aligné sur `main` (15/12/2026)** : borne d'ellipse 11 mm, indicateur de borne, couverture effective, profondeur UV, bord d'image, nombre minimal de vues, âge 6-59 mois, œdème inconnu = évaluation incomplète, affichage au 0,1 mm, rejet `INFERENCE_FAILED`. Vérifié par `swift test`, `check_ios_config.py` (100 valeurs identiques) et les tests UI (6/6). Échec d'enregistrement : écran « Réessayer » comme sur Android (testé) ; échec d'export : message `export_failed` (non testé automatiquement, difficile à provoquer). `research_write_failed` est sans objet : l'app iOS n'a pas de mode recherche.

## Contenu

| Dossier | Rôle |
| --- | --- |
| `MuacCore/` | Paquet Swift pur (Foundation seulement), port de `android/core` : types, seuils, ellipse, géométrie, profondeur, qualité, machine à états de capture, guide du bras, ArUco, masques et transformations MobileSAM, pipeline, classification OMS, CSV, test objet. Compile sous macOS **et Linux**. |
| `MuacApp/Sources/Services` | ARKit (`ArSession`), capture (`CaptureController`), pose du bras (`PoseDetector`, framework Vision), manche (`SleeveDetector`, MediaPipe), MobileSAM (`SamSegmenter`, ONNX Runtime), calcul (`MeasurementOrchestrator`), stockage chiffré (`SecureStore`), voix et vibrations (`Feedback`), réglages (`Settings`), conversions d'image (`ImageUtils`). |
| `MuacApp/Sources/UI` | SwiftUI : thème, composants, accueil, réglages, historique, fiche, consignes, capture, résultat. |
| `MuacApp/Resources` | `fr.lproj` et `ar.lproj` générés depuis les `strings.xml` Android. |
| `project.yml`, `Podfile` | Génération du projet Xcode (XcodeGen) et dépendance MediaPipe (CocoaPods). |
| `scripts/` | `check_ios_config.py`, `convert_strings.py`, `download_models.sh`. |

## Ce qui est porté, ce qui ne l'est pas

| Fonction Android | iOS |
| --- | --- |
| Parcours E0 à E9 (bienvenue, accueil, fiche enfant, consignes, capture, calcul, œdème, résultat, historique, réglages, à propos) | ✅ écrit |
| Mode « Test sur adulte » | ❌ retiré le 15/12/2026, comme sur Android |
| Capture guidée, guide du bras, messages précis, vibrations, voix | ✅ écrit |
| Mode carte ArUco (détecteur Swift pur) | ✅ écrit |
| Mesure simulée (Outils), utilisable dans le **simulateur** iOS | ✅ écrit |
| Historique chiffré, export CSV (feuille de partage iOS) | ✅ écrit |
| Mode recherche (PIN, sessions chiffrées, ZIP, export « plan B » sur l'écran de rejet) | ✅ écrit ; même format de session qu'Android (JSON identique à la fixture Kotlin, lu par `read_session_zip.py`) ; parcours testé dans le simulateur (sans images : pas de caméra) ; images non testées sur un iPhone |
| Synchronisation HTTPS optionnelle (variante `sync`) | ❌ non porté |
| Outils d'équipe : Distance, Test objet (journal `objets_T1.3.csv`, mêmes colonnes qu'Android), Capture guidée seule, Capture mode carte, diagnostic traduit | ✅ écrit ; ouverture testée dans le simulateur (message « pas compatible ARKit ») ; non testé sur un iPhone LiDAR |
| Messages audio enregistrés | ⚠️ sur Android les 116 fichiers `.ogg` sont encore **vides** (emplacements réservés) : rien à convertir pour l'instant. Quand ils existeront, les convertir en `<langue>_<message>.m4a` (AVAudioPlayer ne lit pas l'Ogg) ; un fichier vide est ignoré, comme sur Android |
| Vérification de la voix (Réglages) | ✅ voix prête / lecture en français ou arabe pour les langues locales / aucune voix installée (alors rien n'est lu, plutôt que lire dans une autre langue) ; le bouton « Installer la voix » ouvre Réglages (iOS n'a pas de lien direct vers la liste des voix : Accessibilité → Contenu énoncé → Voix) |

## Correspondances Android → iOS

| Android | iOS | Remarque |
| --- | --- | --- |
| ARCore (poses, Depth API) | ARKit, `sceneDepth` | **La profondeur exige un LiDAR (iPhone Pro).** Les autres iPhone utilisent le mode carte ArUco. |
| MediaPipe Pose | Vision `VNDetectHumanBodyPoseRequest` | Pas de modèle à embarquer. Comme MediaPipe, entraîné surtout sur des adultes. |
| MediaPipe segmenteur multiclasse (manche) | MediaPipe (CocoaPods) | Sans le pod, la manche est « inconnue » et la capture ne démarre jamais (volontaire : on ne suppose jamais qu'une valeur est bonne). |
| MobileSAM, ONNX Runtime | MobileSAM, ONNX Runtime (pod `onnxruntime-objc`) | **Les mêmes fichiers `.onnx`** (référencés dans `android/app/src/main/assets/models`, non copiés). |
| Room + SQLCipher + Keystore | JSON chiffré AES-256-GCM (CryptoKit), clé dans le Trousseau | Voir `docs/DECISIONS_IOS.md`. |
| Compose, Material 3 | SwiftUI | Mêmes couleurs, texte ≥ 18 pt, boutons ≥ 56 pt. |
| TextToSpeech, `.ogg` | `AVSpeechSynthesizer`, `.m4a` | |
| Vibrator | `UIImpactFeedbackGenerator` | |

## Mettre en route (sur un Mac)

Prérequis : Xcode 15 ou plus (obligatoire, même pour `swift test` : le module XCTest vient d'Xcode), [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`), CocoaPods.

```bash
# 1. Vérifier le calcul seul, sans iPhone
cd ios/MuacCore && swift build && swift test

# 2. Modèle de manche (MediaPipe), une seule fois
cd .. && ./scripts/download_models.sh

# 3. Projet Xcode
xcodegen generate && LANG=en_US.UTF-8 pod install   # LANG évite une erreur d'encodage de CocoaPods
open MuacScan.xcworkspace
```

Dans Xcode : choisir votre équipe (Signing & Capabilities), brancher un iPhone, lancer. Pour le simulateur (sans caméra) : **Réglages → Outils → Mesure simulée**.

### Vérifier
```bash
cd ios/MuacCore && swift test                      # calcul (55 tests)
cd .. && xcodebuild test -workspace MuacScan.xcworkspace -scheme MuacScan \
  -destination 'platform=iOS Simulator,name=iPhone 17' -parallel-testing-enabled NO   # parcours (5 tests)
```
Les captures d'écran de chaque étape sont jointes au résultat du test (`.xcresult`, ouvrable dans Xcode).

Reste à confirmer à la compilation, une fois le pod ONNX Runtime installable : les noms d'API `ORTEnv`, `ORTSession`, `ORTValue` dans `SamSegmenter.swift`. Les noms d'entrée et de sortie des modèles (`image`, `image_embeddings`, `point_coords`, `point_labels`, `mask_input`, `has_mask_input`, `orig_im_size`, `masks`, `iou_predictions`) ont été vérifiés dans les fichiers `.onnx`.

## Points à valider sur un iPhone

- **Repère de l'image** : `capturedImage` est en paysage ; l'application est verrouillée en portrait. Les conversions capteur ↔ portrait sont dans `CameraGeometry` (`ImageUtils.swift`). Si les points du bras sont décalés ou tournés, c'est là.
- **Gauche / droite de Vision** : vérifier que `leftShoulder` est bien le bras gauche de l'enfant.
- **Pose ARKit** : translations en mètres converties en millimètres ; mêmes axes caméra qu'ARCore (−Z devant). À confirmer par une mesure d'objet de périmètre connu.
- **Confiance de profondeur** : ARKit donne 0 / 1 / 2 ; mappée à 0 / 128 / 255, donc seule la confiance « haute » passe le seuil 200.
- **Profondeur sur un bras d'enfant** : la résolution LiDAR (256 × 192) est faible ; vérifier le nombre de pixels fiables (journal `MuacDiag` dans la console Xcode).
- **Enfants** : Vision et MediaPipe sont entraînés surtout sur des adultes. Même risque que sur Android (voir `docs/PROGRESS.md`).
- **Temps de calcul** (< 3 s visé) : jamais mesuré.

## Règles

- Un seuil se change dans `MuacCore/Sources/MuacCore/Config.swift` **et** `android/.../MeasurementConfig.kt`, puis `python3 ios/scripts/check_ios_config.py` doit passer.
- Les textes se changent dans les `strings.xml` Android, puis `python3 ios/scripts/convert_strings.py` régénère les fichiers iOS. Ne pas éditer les `.strings` à la main. Le script remplace les noms propres à Android (`ARCore` → `ARKit`, « paramètres Android » → « Réglages de l'iPhone », MediaPipe → Vision pour la pose) : liste `PLATFORM_WORDS`.
- Aucun appel réseau dans le parcours de mesure ; pas de télémétrie ; consentement obligatoire.
