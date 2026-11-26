# Avancement

Mis à jour à la fin de chaque phase (§0 règle 9). Légende : ✅ fait et vérifié · 📱 à valider sur appareil · ⏳ à faire.

## Phase 0 — Mise en place (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T0.1 Dépôt, structure, `.gitignore`, README | ✅ | `research/data/` ignoré (vérifié avec `git check-ignore`) |
| T0.2 Projet Android, modules `core` + `app`, variantes | ✅ 📱 | `assembleOfflineDebug` et `assembleSyncDebug` réussissent ; APK `offline` sans permission INTERNET (vérifié avec `aapt2`). Installation : TP-T0.2 |
| T0.3 `MeasurementConfig.kt` | ✅ | Tous les seuils du §2 et du §5 |
| T0.4 `requirements.txt` | ✅ (partiel) | Ouverture des notebooks dans Colab à vérifier quand ils existeront (phase 1/8) |
| T0.5 `PROTOCOLE_MESURE.md` | ✅ | |
| T0.6 Carte ArUco PDF | ✅ | `docs/carte_aruco_50mm.pdf` ; auto-contrôle de détection OpenCV OK. Impression à vérifier avec une règle |

## Phase 2 — Module `core` (2026-11-26)

| Tâche | Statut | Notes |
| --- | --- | --- |
| T2.1 Types | ✅ | `model/Types.kt` |
| T2.2 `WidthEstimator` | ✅ | Erreur < 0,25 px sur masques anti-crénelés, exacte sur rectangles binaires |
| T2.3 `ScaleConverter` | ✅ | Cylindres parfaits : erreur < 0,01 mm (forme exacte, voir DECISIONS) ; mode carte |
| T2.4 `ViewAngleEstimator` | ✅ | Poses synthétiques 0°, 30°, 60°, 90° ; obliquité |
| T2.5 `EllipseFitter` | ✅ ⚠️ | LM avec contraintes, repli circulaire. **Le CA « ±1 mm avec bruit 1 mm » n'est atteint qu'à partir de 120° de couverture** — voir DECISIONS « Limite statistique » |
| T2.6 `Perimeter.ramanujan` | ✅ | Cercle → 2πr à 10⁻⁶ |
| T2.7 `QualityChecker` | ✅ | Chaque contrôle + ordre de priorité ; `SleeveAnalyzer`, `DepthSampler` (partie pure de T3.9) |
| T2.8 `Calibration`, `UncertaintyEstimator` | ✅ | |
| T2.9 `Classifier` | ✅ | Bornes 114, 115, 117, 118, 122, 124, 125, 128 ; œdème ; zone d'incertitude |
| T2.10 `MeasurementPipeline` | ✅ | Bout en bout synthétique + 30 cas partagés Python ↔ Kotlin. **Couverture `core` : 99,6 % des lignes** (Kover, seuil 80 % vérifié par `koverVerify`) |
| T4.3 `CaptureStateMachine` (en avance) | ✅ | Transitions testées, `KeyFrameSelector` (T4.4, partie pure) |

Tests : `cd android && ./gradlew :core:test :core:koverVerify` → 125 tests, tous passent.

## Prochaines étapes

1. Phase 1 : T1.1 (notebook MediaPipe + MobileSAM), T1.2 (appli ARCore distance), T1.3 (mode test objet) → **décision go/no-go**.
2. Phase 3 : vision Android (MediaPipe, MobileSAM ONNX, OpenCV).
3. Phases 4–6 : capture guidée, résultat, données, interface.

## Tâches que seuls les humains peuvent faire (§10)

- [ ] Vérifier chaque téléphone sur la liste officielle ARCore et installer « Google Play Services for AR ».
- [ ] Installer l'APK, tester sur appareil (TP-T0.2), remonter les erreurs (captures d'écran, `adb logcat`).
- [ ] Imprimer `docs/carte_aruco_50mm.pdf` à 100 % et vérifier l'échelle avec une règle (10 cm / 5 cm).
- [ ] Rassembler 10 objets de périmètre connu (110–160 mm), mesurer leur périmètre au ruban.
- [ ] Obtenir le consentement écrit des volontaires adultes et faire les mesures au ruban.
- [ ] Enregistrer les messages audio en hassaniya, pulaar, soninké, wolof (et français).
- [ ] Obtenir l'avis du comité d'éthique et un partenaire de santé avant toute mesure sur des enfants (phase 2).
- [ ] Faire valider le choix de licence du code (Apache 2.0 proposé) par l'encadreur — et l'usage de JUnit (EPL 2.0, tests uniquement).
- [ ] **Décider de l'arc de capture** (60° prévu vs 90–120° recommandé, voir DECISIONS).

## Limites connues

- Aucune validation sur appareil à ce stade.
- Le module `app` n'est qu'un écran vide.
