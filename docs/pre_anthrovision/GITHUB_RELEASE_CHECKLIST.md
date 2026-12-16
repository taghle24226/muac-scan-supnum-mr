# GITHUB_RELEASE_CHECKLIST — Publication de la branche (16/12/2026)

Dépôt officiel : `https://github.com/taghle24226/muac-scan-supnum-mr.git` (**public**). Branche publiée :
`feature/pre-anthrovision-readiness`. `main` n'est **pas** modifiée ; la fusion se fait par Pull Request, après
relecture humaine.

| Vérification | Résultat |
|---|---|
| URL du dépôt (`git remote -v`) | `origin` = dépôt officiel ci-dessus |
| `origin/main` a-t-il bougé depuis la base de la branche ? | non : `origin/main` = base `17867bc` ; aucun travail d'un autre membre n'est écrasé, pas de conflit |
| Branche déjà sur GitHub ? | non avant ce push (nouvelle branche) |
| Force push | **interdit, non utilisé** |
| Accès en écriture | vérifié par `git push --dry-run` |
| Secrets, identifiants Apple, certificats, signatures | aucun (`SECURITY_PRIVACY_AUDIT.md`) |
| Gros fichiers, caches, bibliothèques compilées | aucun nouveau > 5 Mo ; `build/`, `Pods/`, `.venv/`, xcodeproj ignorés |
| Poids de modèles | aucun nouveau ; MediaPipe téléchargés à la compilation ; RTMPose / EdgeSAM non téléchargés |
| Données d'enfants, jeux de données non autorisés | aucun |
| Licences | Apache 2.0 / MIT / BSD (`docs/THIRD_PARTY_LICENSES.md`) |
| README racine | mis à jour (mode ArUco autonome, guides de cette passe) |
| Tests | voir `FINAL_QA_REPORT.md` §1 (commandes : `ANDROID_IOS_TEST_MATRIX.md` §1) |

## Non publiés volontairement (décision à prendre par le coordinateur)

- `livrables/` (dossier non suivi) : contenu non examiné ; **pas commité**.
- `Fiche_de_recherche_MUAC_SupNum_v2.pdf` : supprimé du dossier local mais **la suppression n'est pas commitée** ; le
  fichier reste dans Git.
- `Claude outputs/` (dossier local non suivi) : pas commité.

## Pour les 9 membres de l'équipe

1. Récupérer la branche :

```bash
git fetch origin
```

```bash
git switch feature/pre-anthrovision-readiness
```

2. Android : `README.md` → « Compiler » (JDK 17, Android SDK ; MobileSAM déjà dans le dépôt, MediaPipe téléchargé à
   la compilation).
3. iPhone (Mac Apple Silicon) : `ios/scripts/setup_ios.sh`, ONNX Runtime selon `ORT_IOS_BUILD_GUIDE.md`, signature
   avec **son propre** identifiant Apple (`REAL_DEVICE_INSTALLATION_GUIDE.md`).
4. Essais : `TOMORROW_PHYSICAL_TEST_GUIDE.md`.
5. Ne jamais commiter : `ios/signing.local`, `local.properties`, clés, données de `research/data/`, archives de
   sessions.

## Après le push

- [ ] Ouvrir la Pull Request `feature/pre-anthrovision-readiness` → `main` (description : `FINAL_QA_REPORT.md`).
- [ ] Relecture par au moins un autre membre avant fusion. **Pas de fusion automatique.**
- [ ] L'encadreur confirme la licence du code (Apache 2.0).
