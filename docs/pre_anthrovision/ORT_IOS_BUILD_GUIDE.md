# ONNX Runtime pour iOS : compilation reproductible (MobileSAM sur iPhone)

Date : 16/12/2026. Ce guide sert à refaire, sur un autre Mac de l'équipe, exactement les bibliothèques ONNX Runtime
utilisées par l'app iOS. Les bibliothèques compilées (98 Mo) **ne sont pas dans Git**.

## 1. Pourquoi compiler soi-même

Le pod officiel `onnxruntime-objc` télécharge une archive sur `download.onnxruntime.ai`. Le 15/12/2026, ce serveur
présentait un certificat TLS au mauvais nom (`CN=*.azureedge.net`) : le téléchargement est refusé, à juste titre. La
vérification des certificats n'est **jamais** désactivée. On compile donc depuis les sources officielles.

## 2. Versions exactes (compilation de référence)

| Élément | Version |
|---|---|
| ONNX Runtime | **1.32.0**, tag `v1.32.0`, commit `fab30a46491a40f5e4c968b80e8a59acbbb91b53`, sources non modifiées |
| macOS | 26.6, Mac **Apple Silicon** (arm64) obligatoire |
| Xcode | 27.3 (27C47) |
| cmake | 4.5.1 (minimum accepté par le script : 3.28) |
| Python (environnement de compilation) | ≥ 3.10 (référence : 3.15.2) |
| Paquets Python (figés) | `ios/scripts/ort/requirements.txt` : flatbuffers 26.12.11, numpy 2.5.5, packaging 26.4, psutil 7.2.2, setuptools 84.2.1, sympy 1.14.0, wheel 0.45.1 |
| xcodegen / CocoaPods (pour l'app) | 2.49.1 / 1.17.0 |

## 3. Options de compilation

Fichier versionné : `ios/scripts/ort/ort_ios_build_settings.json`, passé à
`tools/ci_build/github/apple/build_and_assemble_apple_pods.py`.

- Architectures : **iPhone arm64** et **simulateur arm64** (pas de simulateur x86_64 : Mac Intel non pris en charge).
- iOS minimum 16.0. Fournisseurs d'exécution : CPU, **CoreML**, **XNNPACK**.
- `--no_telemetry` : **télémétrie désactivée** (le script refuse un fichier de réglages qui ne la contient pas).
- `--skip_tests`, `onnxruntime_BUILD_UNIT_TESTS=OFF`, `--no_kleidiai`,
  `CMAKE_POLICY_VERSION_MINIMUM=3.5` (exigé par cmake 4 pour une dépendance, psimd).

## 4. Installation pas à pas (Mac)

1. Installer Xcode (App Store), l'ouvrir une fois pour accepter la licence.
2. Ouvrir **Terminal** (⌘ Espace, taper « Terminal », Entrée) et installer les outils :

```bash
brew install cmake xcodegen cocoapods
```

3. Compiler (environ **1 heure** ; le Mac doit rester allumé et branché) :

```bash
cd ~/Documents/MUAC
ios/scripts/ort/build_onnxruntime_ios.sh
```

Le script :
- vérifie le Mac (arm64), Xcode, cmake et Python ;
- clone le tag officiel avec ses sous-modules dans `../ort-build/src` (à côté du dépôt), vérifie le commit et
  l'absence de modification locale ;
- crée un environnement Python avec les versions figées ;
- compile, écrit `../ort-build/pods` et le fichier `SHA256SUMS`, puis lance la vérification ;
- refuse de tourner deux fois en même temps (verrou `.build.lock`) et ne recompile pas si les pods existent
  (ajouter `--force` pour recompiler).

Pour un autre dossier : `MUAC_ORT_WORK=/chemin/dossier ios/scripts/ort/build_onnxruntime_ios.sh`.

4. Préparer le projet Xcode (toujours avec ce script, jamais `xcodegen` seul) :

```bash
ios/scripts/setup_ios.sh
```

Il lance `xcodegen generate` puis `pod install` (dans cet ordre) et affiche **« ONNX Runtime : PRÉSENT »** ou
**« ATTENTION : ONNX Runtime ABSENT »**. Si les pods sont ailleurs : `MUAC_ORT_PODS=/chemin/pods ios/scripts/setup_ios.sh`.

## 5. Vérification

```bash
ios/scripts/ort/verify_onnxruntime_ios.sh --strict
```

Contrôles (tous doivent être PASS) :
- versions des podspecs (1.32.0) ;
- `lipo` : arm64 dans la tranche iPhone et dans la tranche simulateur ;
- aucune adresse de télémétrie Microsoft dans les binaires (`events.data.microsoft.com`, `vortex`, `aria`, 1DS) ;
- `CMakeCache.txt` : `onnxruntime_USE_TELEMETRY:BOOL=OFF` ;
- **SHA-256 des 91 fichiers** identiques à la référence `ios/scripts/ort/onnxruntime_ios_1.32.0.sha256`.

Avec `--strict`, une empreinte différente est un échec. Sans `--strict`, elle est signalée : une recompilation sur une
autre machine peut donner des binaires différents octet par octet (dates, chemins) ; les autres contrôles doivent
alors passer, puis il faut relancer les tests de parité (§6).

Résultat le 16/12/2026 sur les pods de référence : 9 PASS, empreintes identiques. Une copie volontairement modifiée
donne FAIL (testé).

## 6. Après une installation : tests à relancer

```bash
cd ~/Documents/MUAC/ios
xcodebuild test -workspace MuacScan.xcworkspace -scheme MuacScan -destination 'platform=iOS Simulator,name=iPhone 18 Pro' -only-testing:MuacScanTests
```

Doivent passer : `SamParityTests` (IoU ≥ 0,99 / 0,95 sur 10 images), `SamMemoryProfileTests`, `MissingRuntimeTests`.

## 7. Si ONNX Runtime est absent

L'app compile quand même, mais **refuse toute mesure par caméra** : message « Le modèle n'a pas pu traiter la
capture. », motif `INFERENCE_FAILED`, et l'écran **Outils → Modèles d'IA** indique « ONNX Runtime not in this build ».
Une mesure simulée reste toujours étiquetée **SIMULATION** (test `SimulationLabelTests`). Testé le 16/12/2026 avec
`MUAC_ORT_PODS` vers un dossier vide : 11 tests, 0 échec (`preuves/ios_sans_onnxruntime.log`).

## 8. Ce qui n'est pas dans Git, et pourquoi

- `ort-build/` (sources 1,x Go, environnements, pods 98 Mo) : trop gros, et reproductible avec ce guide.
- Aucun chemin personnel absolu dans le dépôt : `Podfile` utilise `../../ort-build/pods` (relatif) ou `MUAC_ORT_PODS`.
- Pour partager sans recompiler : copier le dossier `ort-build/pods` par un canal interne, puis lancer
  `verify_onnxruntime_ios.sh --strict` (les empreintes doivent être identiques).
