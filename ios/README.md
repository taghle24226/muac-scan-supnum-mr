# MUAC-Scan iOS

Version iPhone de MUAC-Scan : Swift, SwiftUI, ARKit. Même parcours, mêmes seuils, mêmes textes (français et arabe, de droite à gauche) et même identité visuelle que l'application Android (`android/`).

> ## Statut (15 décembre 2026)
> Le code iOS a été rédigé sur une machine Linux sans Swift ni Xcode. Ce qui a été vérifié depuis, sur un Mac **sans Xcode** (outils en ligne de commande seulement, Swift 6.3.3) :
> - **`MuacCore` compile** (`swift build`, 0 erreur, 0 avertissement) et **ses 43 tests passent** (433 vérifications, dont `FixtureTests` : Swift = Kotlin à 1e-4 mm). Sans Xcode le module `XCTest` n'existe pas : les tests ont été lancés avec un petit remplaçant d'XCTest. À relancer avec `swift test` une fois Xcode installé.
> - Seuils Swift = Kotlin **de cette branche** (`check_ios_config.py` : 103 valeurs identiques). Attention : `main` a depuis modifié le cœur Kotlin (borne d'ellipse 15 → 11 mm, profondeur, résultats incomplets, mode adulte retiré) ; ce port ne l'a pas encore suivi.
> - `xcodegen generate` et `pod install` (MediaPipeTasksVision 1.0.1) fonctionnent. Les noms d'API MediaPipe du code correspondent aux en-têtes installés. Les noms d'entrée et de sortie des modèles MobileSAM correspondent au code.
>
> **L'application elle-même n'a jamais été compilée ni lancée** (Xcode absent). **ONNX Runtime** : l'ancien paquet Swift n'existe plus ; le pod `onnxruntime-objc` le remplace mais son téléchargement échoue aujourd'hui (voir `Podfile`). Sans lui, MobileSAM est indisponible.

## Contenu

| Dossier | Rôle |
| --- | --- |
| `MuacCore/` | Paquet Swift pur (Foundation seulement), port de `android/core` : types, seuils, ellipse, géométrie, profondeur, qualité, machine à états de capture, guide du bras, ArUco, masques et transformations MobileSAM, pipeline, classification OMS, CSV, test objet. Compile sous macOS **et Linux**. |
| `MuacApp/Sources/Services` | ARKit (`ArSession`), capture (`CaptureController`), pose du bras (`PoseDetector`, framework Vision), manche (`SleeveDetector`, MediaPipe), MobileSAM (`SamSegmenter`, ONNX Runtime), calcul (`MeasurementOrchestrator`), stockage chiffré (`SecureStore`), voix et vibrations (`Feedback`), réglages (`Settings`), conversions d'image (`ImageUtils`). |
| `MuacApp/Sources/UI` | SwiftUI : thème, composants, accueil, réglages, historique, fiche, consignes, capture, résultat, mode « Test sur adulte ». |
| `MuacApp/Resources` | `fr.lproj` et `ar.lproj` générés depuis les `strings.xml` Android. |
| `project.yml`, `Podfile` | Génération du projet Xcode (XcodeGen) et dépendance MediaPipe (CocoaPods). |
| `scripts/` | `check_ios_config.py`, `convert_strings.py`, `download_models.sh`. |

## Ce qui est porté, ce qui ne l'est pas

| Fonction Android | iOS |
| --- | --- |
| Parcours E0 à E9 (bienvenue, accueil, fiche enfant, consignes, capture, calcul, œdème, résultat, historique, réglages, à propos) | ✅ écrit |
| Mode « Test sur adulte » (démonstration jury) et son CSV `adultes_test.csv` | ✅ écrit |
| Capture guidée, guide du bras, messages précis, vibrations, voix | ✅ écrit |
| Mode carte ArUco (détecteur Swift pur) | ✅ écrit |
| Mesure simulée (Outils), utilisable dans le **simulateur** iOS | ✅ écrit |
| Historique chiffré, export CSV (feuille de partage iOS) | ✅ écrit |
| Mode recherche (PIN, sessions chiffrées, ZIP) | ❌ non porté |
| Synchronisation HTTPS optionnelle (variante `sync`) | ❌ non porté |
| Outils Distance et Test objet (le calcul `ObjectTestCalculator` est porté, pas les écrans) | ❌ écrans non portés |
| Messages audio enregistrés | ⚠️ les `.ogg` ne sont pas lisibles : à convertir en `.m4a` ; en attendant, la voix du système lit le texte |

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

### Premier build : attendez-vous à corriger
1. Erreurs de compilation (code jamais compilé). Commencer par `swift test` dans `MuacCore` : si ce paquet compile et que `FixtureTests` passe, le calcul est fidèle à Kotlin (périmètre et incertitude à 1e-4 mm).
2. Noms d'API à confirmer à la compilation : ONNX Runtime (`ORTSession`, `ORTValue`) et ARKit (`smoothedSceneDepth`). MediaPipe (`ImageSegmenter`, `Mask`, `MPImage`) a été vérifié dans les en-têtes de la version 1.0.1.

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
- Les textes se changent dans les `strings.xml` Android, puis `python3 ios/scripts/convert_strings.py` régénère les fichiers iOS. Ne pas éditer les `.strings` à la main.
- Aucun appel réseau dans le parcours de mesure ; pas de télémétrie ; consentement obligatoire.
