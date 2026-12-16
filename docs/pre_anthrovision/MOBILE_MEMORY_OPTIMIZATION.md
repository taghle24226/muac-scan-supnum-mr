# Mémoire de MobileSAM sur téléphone

Date : 16/12/2026, branche `feature/pre-anthrovision-readiness`. Mesures faites sur le **simulateur iOS** (iPhone 18 Pro,
Mac Apple Silicon) et l'**émulateur Android** (arm64, 2 Go de RAM). **Aucune mesure sur un téléphone physique** : les
chiffres ci-dessous donnent des ordres de grandeur et des comparaisons avant/après, pas la mémoire réelle d'un iPhone.

Règles respectées : poids de MobileSAM inchangés (`mobilesam_fp16`), résolution 1024 × 1024 et nombre de vues inchangés,
chaque optimisation comparée pixel par pixel aux masques d'avant.

## 1. Où partent les ~720 Mo (avant optimisation)

`SamMemoryProfileTests.testComponentBreakdown` appelle ONNX Runtime directement et note l'empreinte après chaque étape
(`phys_footprint`, ce qu'iOS compte contre l'app). Journal : `preuves/sam_memory_ios_simulator.log`.

| Étape | Variation | Empreinte après |
|---|---|---|
| Départ du processus de test | — | 30 Mo |
| Session encodeur (poids fp16) | +13 Mo | |
| Session décodeur | +14 Mo | |
| Tenseur d'entrée 1 × 3 × 1024 × 1024 (float32) | +28 Mo | |
| 1er passage de l'encodeur (arène mémoire d'ONNX Runtime) | +294 Mo | 379 Mo |
| 2e passage : l'arène continue de grossir | +276 Mo | 655 Mo |
| Décodeur (sortie `masks` 12 Mo) | +48 Mo | 703 Mo (pic 731 Mo) |
| Post-traitement Swift par image (logits 3 Mo, masques 1,5 Mo, masque doux 3 Mo) | ~7,5 Mo | |

Conclusion : presque toute la mémoire est la **mémoire de travail de l'encodeur** (activations du ViT à 1024 × 1024),
gardée par l'**arène** d'ONNX Runtime après chaque passage. Les poids, les images RGB et les objets Swift pèsent peu.

## 2. Optimisations étudiées

| Piste | Statut | Résultat |
|---|---|---|
| Rendre l'arène après chaque passage (`memory.enable_memory_arena_shrinkage=cpu:0`) | **ADOPTÉE** (iOS et Android, par défaut) | empreinte de fin 704 → 108 Mo, pic 782 → 451 Mo, masques identiques |
| Poids hors de l'arène (`session.use_device_allocator_for_initializers=1`) | testée, non adoptée | 443 Mo de pic (−8 Mo seulement) |
| `autoreleasepool` autour de chaque segmentation (iOS) | ADOPTÉE (phase précédente) | évite +32 Mo par image |
| Réutiliser les sessions d'une capture à l'autre | déjà le cas | voir §4 |
| Traitement séquentiel des vues | déjà le cas | une image à la fois |
| XNNPACK (accélération CPU) | testée, non adoptée | pic 815 Mo, 2,6 fois plus lent sur simulateur |
| CoreML (Neural Engine) | **échoue** sur l'encodeur | « Invalid shape for output feature _encoder_layers_1_blocks_0_Pad_output_0 » ; à revoir sur iPhone physique |
| Moins de copies (tenseurs réutilisés) | non nécessaire | < 10 Mo en jeu |
| Choix intelligent des images clés | existe déjà | `KeyframeSubset` : 6 vues d'abord, les autres si le temps le permet |
| Réduire la résolution ou le nombre de vues | **refusé** | interdit sans validation : changerait les masques |

## 3. Variantes mesurées (simulateur iOS, 10 images de référence, un processus par variante)

| Variante | Pic | Empreinte en fin | Encodeur (médiane) | IoU min brut / nettoyé vs PyTorch | Masques vs baseline |
|---|---|---|---|---|---|
| baseline (sans optimisation) | 782 Mo | 704 Mo | 399 ms | 0,9989 / 0,9997 | — |
| **default (arène rendue)** | **451 Mo** | **108 Mo** | 420 ms | 0,9989 / 0,9997 | **0 pixel différent** |
| arène rendue + poids hors arène | 443 Mo | 107 Mo | 417 ms | 0,9989 / 0,9997 | 0 pixel différent |
| XNNPACK | 815 Mo | 737 Mo | 1051 ms | 0,9989 / 0,9997 | 0 pixel différent |
| CoreML | — | — | — | échec | pas de masque |

Comparaison pixel par pixel : `research/scripts/compare_sam_masks.py` → `preuves/sam_memory_masks_before_after.csv`
(20 masques par variante). Android : test JVM « arena shrinkage gives the same masks pixel for pixel » (3 images,
0 pixel différent) dans `SamOnnxSegmenterTest`.

## 4. Stabilité sur plusieurs captures (nouveau, 16/12/2026)

`SamMemoryProfileTests.testRepeatedCapturesAreStable` : 5 captures de 10 images avec la même session, puis 3 captures
avec une nouvelle session à chaque fois (comme après avoir fermé et rouvert l'écran de capture).
Journal : `preuves/sam_memory_repeated_captures_ios_simulator.log`.

| Capture | Empreinte après | Pic |
|---|---|---|
| même session, captures 1 à 5 | 137 Mo à chaque fois | 484 Mo |
| nouvelle session, captures 1 à 3 | 137 Mo | 538 puis 545 Mo |

- Dérive entre la 2e et la dernière capture : **0,1 Mo** (seuil du test : 40 Mo). Pas de fuite.
- Masques **identiques** d'une capture à l'autre (8 captures × 10 images).
- Le pic monte à 545 Mo seulement parce que le test garde l'ancienne session vivante pendant qu'il en crée une
  nouvelle ; l'app n'en garde qu'une.

Android (émulateur, `preuves/sam_memory_android_emulator_pss.log`) : PSS 115 Mo avant les sessions, puis 589 à 639 Mo
pendant les 10 images, sans croissance d'une image à l'autre. Le PSS compte aussi le tas Java et les bibliothèques ;
ce n'est pas la même mesure que l'empreinte iOS.

## 5. Protocole Instruments sur iPhone physique (à faire par l'équipe)

Matériel : un Mac avec Xcode, l'iPhone branché par câble, l'app installée en mode développeur
(`REAL_DEVICE_INSTALLATION_GUIDE.md`).

1. Dans Xcode : menu **Product → Profile** (raccourci **⌘ I**). Instruments s'ouvre.
2. Choisir le modèle **Allocations**, puis ajouter l'instrument **VM Tracker** (bouton **+** en haut à droite).
3. Cliquer sur le bouton rouge (enregistrer). Sur l'iPhone : **Outils → Modèles d'IA → MobileSAM → Tester**, puis
   une mesure complète sur un objet du protocole (mode recherche), trois fois de suite.
4. Arrêter. Noter : **Persistent Bytes** au repos, le **pic** pendant la segmentation, la valeur après chaque mesure.
5. Refaire avec l'instrument **Time Profiler** pour la durée de l'encodeur.
6. Recommencer avec l'app réglée sur `SamRuntimeOptions.baseline` (compilation de test) pour comparer, sur le même
   iPhone, avant et après optimisation.
7. Reporter les chiffres dans `PHYSICAL_TEST_CAMPAIGN.csv` (colonne `remarques`) et dans ce document, avec le modèle
   d'iPhone et la version d'iOS.

Critère : aucune fermeture de l'app par iOS (journal **Réglages → Confidentialité et sécurité → Analyses et
améliorations → Données d'analyse**, fichiers `JetsamEvent`), et une empreinte qui revient au niveau de repos.

## 6. Profilage Android (à faire sur téléphone)

1. Android Studio → **View → Tool Windows → Profiler**, choisir le téléphone et `mr.supnum.muacscan`.
2. **Memory** : lancer une mesure, noter le pic « Native » (ONNX Runtime) et « Java ».
3. En ligne de commande pendant une mesure :

```bash
adb shell dumpsys meminfo mr.supnum.muacscan
```

4. Les tests instrumentés écrivent aussi le PSS par image : `adb logcat -s SAM_PARITY`.

## 7. Ce qui reste

- Mémoire et vitesse réelles : **NOT TESTED** sur iPhone et Android physiques.
- CoreML / Neural Engine : à réessayer sur iPhone physique et avec une version future d'ONNX Runtime.
- Si un iPhone d'entrée de gamme ferme l'app malgré tout : fermer les sessions après chaque mesure (code prêt :
  une nouvelle session par capture est déjà testée en §4), jamais en réduisant la résolution sans validation.
