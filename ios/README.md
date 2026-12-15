# MUAC-Scan iOS (en cours)

Version iPhone de MUAC-Scan : Swift, SwiftUI, ARKit. Même parcours, mêmes seuils et même style que l'application Android (`android/`).

> **Statut : début de port.** Le paquet `MuacCore` (logique de mesure) est écrit mais **n'a jamais été compilé** : il a été rédigé sur une machine Linux sans Swift ni Xcode. À valider sur un Mac (voir ci-dessous). L'application SwiftUI n'existe pas encore.

## Contenu

| Élément | État |
| --- | --- |
| `MuacCore/` : paquet Swift pur (sans UIKit ni ARKit), port de `android/core` | écrit, **non compilé** |
| `scripts/check_ios_config.py` : seuils Swift = seuils Kotlin (103 valeurs) | vérifié (Python) |
| Application SwiftUI, capture ARKit, MobileSAM, MediaPipe, base chiffrée, audio, langues | à faire |

### Déjà porté dans `MuacCore`
Types et poses, `MeasurementConfig` (tous les seuils, mode adulte compris), statistiques et angles, ajustement d'ellipse (Levenberg-Marquardt, pondération de Huber), périmètre de Ramanujan, conversion px → mm (profondeur et carte), angle de vue, largeur sur masque, repère du bras, contrôles qualité et messages de guidage, correction α β et incertitude, classification OMS, pipeline complet.

### Reste à porter
Échantillonnage de profondeur (`DepthSampler`), `KeyframeMeasurer`, évaluateur d'image en direct, machine à états de capture, sélection des images clés, guide du bras, détecteur ArUco, opérations sur masque et transformations SAM, qualité d'image, formats CSV/session, test objet, hash du PIN.

## Valider sur un Mac

```bash
cd ios/MuacCore
swift build
swift test
```

`FixtureTests` lance le pipeline Swift sur `android/core/src/test/resources/synthetic_cases.json` et compare à `research/tests/fixtures/kotlin_synthetic_results.json` (le résultat du pipeline Kotlin) : périmètre et incertitude à 1e-4 mm près. C'est le critère pour dire que le port est fidèle. Les autres tests reprennent ceux de Kotlin (classification, qualité, géométrie).

Contrôle des seuils, sans Mac :

```bash
python3 ios/scripts/check_ios_config.py
```

## Choix pour la suite

- **Profondeur** : ARKit `sceneDepth` exige un LiDAR (iPhone Pro). Les autres iPhone passent en mode carte ArUco.
- **Poses** : ARKit et ARCore ont les mêmes axes caméra (regarde vers −Z, +Y en haut, +X à droite) ; les translations ARKit sont en mètres, à multiplier par 1000 avant de construire `Pose`. À vérifier sur appareil.
- **Audio** : les `.ogg` ne sont pas lisibles par `AVAudioPlayer` ; les 100 fichiers devront être convertis en `.m4a`.
- **Règle** : un seuil se change dans `Config.swift` **et** `MeasurementConfig.kt`, puis `check_ios_config.py` doit passer.
