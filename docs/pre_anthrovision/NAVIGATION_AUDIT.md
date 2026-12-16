# NAVIGATION_AUDIT — Audit des écrans, boutons et routes (16/12/2026)

Base : branche `feature/pre-anthrovision-readiness`, commit gelé `5decbb5`, puis corrections de cette passe.
Méthode : lecture du graphe de navigation, de chaque écran et de chaque bouton (Android `MainActivity.kt`,
`MeasurementFlow.kt`, `ui/**` ; iOS `AppModel.swift`, `FlowScreens.swift`, `UI/**`), puis tests automatiques des
parcours. **Émulateur Android et simulateur iOS seulement** : aucun téléphone physique.

Légende : **PASS** vérifié par un test ou par l'exécution ; **PASS (code)** vérifié par lecture, sans test dédié ;
**CORRIGÉ** anomalie prouvée par un test en échec, corrigée, test passant ; **NOT TESTED** ; **BLOCKED** (caméra réelle).

## 1. Routes

### Android (Compose `NavHost`, `MainActivity.kt`)

| Route | Écran | Atteinte depuis | Retour (bouton écran / bouton système) | Statut |
|---|---|---|---|---|
| `e0` | Premier lancement (langue, 3 pages, compatibilité) | 1er lancement | page précédente / page précédente (**corrigé**) | CORRIGÉ |
| `e1` | Accueil | après premier lancement, relance | — / quitte l'app | PASS |
| `measure` | Parcours de mesure (fiche → consignes → capture → calcul → œdème → enregistrement → résultat / refus) | Accueil « Nouvelle mesure » (permission caméra demandée) | voir §2 | CORRIGÉ |
| `e8` | Historique (compteurs-filtres, export CSV) | Accueil | Accueil / Accueil | PASS |
| `e9` | Paramètres (langues, voix, mode de mesure) | Accueil | Accueil / Accueil | PASS |
| `research` | Mode recherche (PIN, activation, export) | Paramètres | Paramètres / Paramètres | PASS |
| `about` | À propos | Paramètres | Paramètres / Paramètres | PASS (code) |
| `tools` | Outils de test (équipe) | Paramètres | Paramètres / Paramètres | PASS |
| `tools/distance` | Test de distance | Outils | Outils / Outils | PASS (code) ; caméra BLOCKED |
| `object_test` | Test objet | Outils | Outils / Outils | PASS (code) ; caméra BLOCKED |
| `capture`, `capture_card` | Capture de test (sans carte / carte) | Outils | Outils / Outils | PASS (émul., message « non compatible ») |
| `simulate`, `simulate/{case}` | Mesure simulée | Outils, **version debug seulement** (`BuildConfig.DEBUG`) | Outils / Outils | PASS ; absente en release (code) |
| `models` | Diagnostic des modèles d'IA | Outils | Outils / Outils | PASS (capture d'écran) |

Permission caméra refusée : un message s'affiche et l'utilisateur reste sur l'écran d'origine (aucune mesure lancée) —
PASS (code).

### iOS (`NavigationStack`, `AppModel.Route`)

Les 12 routes (`measure`, `history`, `settings`, `about`, `tools`, `models`, `simulate`, `research`, `distance`,
`objectTest`, `capture`, `captureCard`) ont chacune leur écran dans `navigationDestination`. Le bouton retour système
est masqué (`navigationBarBackButtonHidden`) : seul le bouton « Retour » de l'écran agit, ce qui évite les sorties
involontaires. Mesure simulée : présente dans Outils (étiquette SIMULATION forcée). PASS (code + 9 tests UI).

## 2. Parcours de mesure — chaque bouton

| Étape | Bouton écran | Bouton système Android (avant) | Bouton système Android (après) | iOS |
|---|---|---|---|---|
| Fiche enfant | Retour → quitte le parcours ; Continuer (âge, sexe, accord requis) | quitte | quitte (inchangé, rien à perdre) | Retour → quitte ; Continuer (âge 0–120, **sexe choisi**, accord) |
| Consignes | Retour → fiche ; Commencer | **quittait tout le parcours** | → fiche | Retour → fiche |
| Capture (ARCore, carte, ArUco autonome, simulée) | Retour → fiche | **quittait tout le parcours** | → fiche | Retour → consignes |
| Calcul | aucun | **quittait : mesure calculée perdue** | ignoré (calcul jamais abandonné) | pas de retour |
| Question œdème | Oui / Non / Je ne sais pas | **quittait : mesure calculée et non enregistrée perdue** | ignoré (il faut répondre) | pas de retour |
| Enregistrement | aucun (réessayer en cas d'échec) | ignoré (déjà) | ignoré | Réessayer |
| Résultat | Terminer → Accueil ; mesure au ruban ; réécouter | quitte (mesure déjà enregistrée) | inchangé | idem |
| Refus | Recommencer → capture ; Terminer ; Exporter la session (recherche) | quitte (rien d'enregistré, normal) | inchangé | idem |

### Anomalies trouvées et corrigées

**N1 — Android : le bouton système « Retour » faisait perdre la mesure ou la fiche.**
- Preuve : `FlowBackTest` (nouveau, instrumenté) échouait avant correction :
  `the flow was left and the measurement lost expected:<0> but was:<1>` et
  `the flow was left and the child form lost expected:<0> but was:<1>`.
- Cause : seul l'écran « Enregistrement » interceptait le bouton système ; partout ailleurs il dépilait toute la route
  `measure`, alors que les boutons de l'écran revenaient à la fiche.
- Correction : `MeasurementFlow.kt`, un `BackHandler` actif sur Consignes et Capture (→ fiche, comme le bouton de
  l'écran) et sur Calcul et Œdème (ignoré : la mesure calculée n'est jamais jetée sans réponse).
- Après : 3/3 tests `FlowBackTest` passent ; la mesure est bien enregistrée après « Non » (compte de l'historique + 1).

**N2 — Android : le bouton système « Retour » fermait le premier lancement.**
- Preuve : `FlowBackTest.backOnOnboardingGoesToThePreviousPage` échouait (`the onboarding was left expected:<0> but was:<1>`).
- Correction : `HomeScreens.kt` `OnboardingScreen`, `BackHandler(enabled = page > 0) { page -= 1 }`.
- Après : test passant.

**N3 — iOS : sexe « Fille » coché d'avance et âge sans limite sur la fiche enfant.**
- Preuve (lecture) : `ChildInfo(ageMonths: 24, sex: .f, …)` initial et `valid = age > 0 && consent` ; Android exige
  un choix explicite du sexe et un âge de 0 à 120 mois (3 chiffres). Un oubli enregistrait « fille » sans le dire.
- Correction : `FlowScreens.swift` `ChildForm` : rien de coché au départ, « Continuer » exige âge 0–120, sexe choisi et
  accord ; chiffres seulement (3 au plus) ; code ménage limité à 40 caractères (comme Android).
- Test : `testCaptureWithoutArKitShowsMessage` vérifie maintenant qu'aucun sexe n'est coché et que « Continuer »
  reste désactivé tant que le sexe n'est pas choisi ; `fillForm` choisit le sexe.

### Observations non corrigées (pas de perte de mesure)

- Revenir à la fiche (Retour depuis Consignes/Capture) la **vide** : âge, sexe et accord sont à ressaisir (Android et
  iOS). Aucune mesure n'est perdue ; redemander l'accord est même prudent. À décider avec l'équipe.
- Depuis la capture, Retour mène à la **fiche** sur Android et aux **consignes** sur iOS. Les deux sont sûrs ; à
  harmoniser plus tard si l'équipe le souhaite.

## 3. Boutons morts, boucles, écrans inaccessibles

- Aucun bouton sans action trouvé (chaque `onClick` / action mène à une route, une étape ou une fonction).
- Aucun écran inaccessible : chaque route est atteinte depuis un menu ; la simulation n'est volontairement atteignable
  qu'en version de test (Android debug ; iOS menu Outils, résultat étiqueté SIMULATION).
- Pas de boucle sans sortie : Refus → Recommencer → Capture → Retour → Fiche → Retour → Accueil.
- Aucun écran bloquant : le calcul se termine toujours (mesure ou refus) ; un échec d'enregistrement propose
  « Réessayer » (`testSaveFailureOffersRetry`, iOS) ; Android garde l'écran « Enregistrement » avec nouvel essai.

## 4. Parcours complets testés automatiquement

| Parcours | Android | iOS |
|---|---|---|
| Premier lancement (pages, retour) | PASS (`FlowBackTest`, nouveau) | PASS (tests UI) |
| Boutons de l'accueil | PASS (`homeButtonsNavigate`) | PASS (tests UI) |
| Mesure simulée : fiche → calcul → œdème → enregistrement (historique + 1) | PASS (`FlowBackTest`, FR) | PASS (`testFullSimulatedFlowFrench/Arabic`, jusqu'à l'historique) |
| Fiche : accord obligatoire, âge hors plage signalé | PASS (`consentIsMandatory`, `ageOutsideRangeWarns`) | PASS |
| Retour système dans le parcours (consignes, œdème) | PASS (`FlowBackTest`, nouveau) | sans objet (pas de retour système) |
| Mesure réelle sans ARKit / mode indisponible → message, Retour | PASS (`unavailableModeExplainsWhy`) | PASS (`testCaptureWithoutArKitShowsMessage`) |
| Résultats (sévère, normal, hors plage, œdème, incomplet) | PASS (5 tests d'écran) | PASS (parcours simulés) |
| Mode recherche : PIN, archive, export | PASS (code + tests JVM) ; écran NOT TESTED | PASS (`testResearchModeArchivesAndExports`) |
| Changement de langue immédiat | PASS (code, `activity.recreate()`) ; NOT TESTED | PASS (`testLanguageSwitchIsImmediate`) |
| Relance de l'app : historique gardé | PASS (`MigrationTest`, base) | PASS (`testRelaunchKeepsState`) |
| Capture caméra réelle de bout en bout | BLOCKED (téléphone) | BLOCKED (iPhone) |
