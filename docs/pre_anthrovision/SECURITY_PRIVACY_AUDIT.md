# SECURITY_PRIVACY_AUDIT — Sécurité, confidentialité, licences (16/12/2026)

Périmètre : branche `feature/pre-anthrovision-readiness` (25 commits au-dessus de `origin/main` 17867bc, plus les
corrections de cette passe). Dépôt GitHub `taghle24226/muac-scan-supnum-mr` : **public**. Tout ce qui est poussé
devient lisible par tous ; l'audit a donc été fait avant le push.

| Point | Résultat | Preuve / commande |
|---|---|---|
| Secrets (clés d'API, jetons GitHub/AWS/Google, clés privées) | PASS : aucun | `git grep` des motifs `AKIA…`, `ghp_…`, `AIza…`, `BEGIN … PRIVATE KEY`, `sk-…` ; idem sur le diff de la branche |
| Identifiants Apple, équipe de signature, profils, certificats | PASS : aucun suivi | aucun `*.p12`, `*.mobileprovision`, `*.jks`, `*.keystore`, `signing.local` dans `git ls-files` ; `DEVELOPMENT_TEAM` seulement en exemple (`ABCDE12345`) ; `ios/signing.local` ignoré |
| Adresses e-mail, chemins personnels, identifiants d'appareil | PASS : aucun dans le diff | recherche `@…`, `/Users/…`, UUID d'appareil |
| Fichiers volumineux | PASS : aucun nouveau fichier > 5 Mo dans la branche | `git rev-list --objects origin/main..HEAD` ; les deux ONNX MobileSAM (16 Mo + 8 Mo) sont déjà sur `main` |
| Poids de modèles publiés | PASS : aucun nouveau | MobileSAM (Apache 2.0, déjà sur `main`) ; MediaPipe `.task`/`.tflite` **non suivis** (téléchargés à la compilation, `.gitignore`) ; RTMPose et EdgeSAM **non téléchargés** |
| Caches, compilations, pods | PASS : ignorés | `build/`, `.gradle/`, `Pods/`, `*.xcworkspace`, `MuacScan.xcodeproj/`, `DerivedData/`, `.venv/` ignorés ; ORT iOS (98 Mo) hors Git, seulement l'empreinte SHA-256 |
| Données d'enfants dans le dépôt | PASS : aucune | `research/data/*`, `sessions/`, `*.zip` ignorés ; preuves = captures d'écran de **simulations** et CSV synthétiques (`demo_synthetique_*`) |
| Dossier `livrables/` et suppression du PDF de recherche | non touchés, **non commités** | à décider par vous (voir `GITHUB_RELEASE_CHECKLIST.md`) |
| Permissions Android (variante `offline`) | PASS : CAMERA + VIBRATE seulement | `aapt2 dump permissions` sur l'APK ; INTERNET et ACCESS_NETWORK_STATE retirés (`tools:node="remove"`) |
| Réseau dans la mesure | PASS (code) : aucun | aucun `URLSession`, `HttpURLConnection`, OkHttp, Retrofit, socket dans `android/app/src/main`, `core`, `ios/MuacApp/Sources` ; synchronisation seulement dans la variante `sync`, désactivée par défaut |
| Télémétrie | PASS (code + journal) | ORT Android : fournisseur de télémétrie retiré du manifeste, journal « telemetry is unavailable » ; MediaPipe `datatransport` : récepteurs retirés ; ORT iOS compilé sans télémétrie (`ORT_IOS_BUILD_GUIDE.md`) |
| Stockage chiffré | PASS (émul./simul.) | Android : SQLCipher, clé dans Android Keystore (`databaseFileIsEncrypted`) ; iOS : fichiers chiffrés + `completeFileProtection` (`SecureStore`, `ResearchStore`) |
| Sauvegarde cloud | PASS : désactivée sur Android | `allowBackup="false"`, `fullBackupContent="false"`, `dataExtractionRules` |
| Exports | PASS (code) | Android : `FileProvider` non exporté, dossier de partage temporaire vidé (`ExportCache`) ; export de recherche protégé par PIN (archive chiffrée) ; iOS : `clearExports()` |
| Consentement | PASS | accord du parent obligatoire (`consentIsMandatory`, tests UI iOS) ; accord recherche séparé, images gardées seulement avec lui |
| Photos | PASS (code) | aucune image enregistrée hors mode recherche |
| Journaux (logs) | PASS (code) : pas d'âge, sexe, code ménage | journaux = tailles d'image, durées, états de capture, voix manquante |
| Suppression des données | **limite** : pas de bouton « supprimer une mesure » | désinstaller l'app efface tout ; à prévoir avant une vraie campagne (voir `REMAINING_BLOCKERS.md`) |
| Simulation jamais confondue avec une vraie mesure | PASS | code ménage forcé « SIMULATION » (`SimulationLabelTest`, `SimulationLabelTests`) ; menu de simulation absent de l'APK release Android |

## Licences

- Code du projet : Apache 2.0 (`LICENSE`), « à confirmer par l'encadreur » (README).
- Dépendances : Apache 2.0 / MIT / BSD + ARCore ; liste et exceptions examinées dans `docs/THIRD_PARTY_LICENSES.md`
  (SQLCipher BSD-3, `checker-compat-qual` sous MIT). Script `research/scripts/license_audit.py`.
- Modèles embarqués : MediaPipe Pose Landmarker Full et Selfie Multiclass (Apache 2.0), MobileSAM (Apache 2.0).
- **Bloqués** : RTMPose (licence des poids à confirmer auprès d'OpenMMLab), EdgeSAM (permission écrite) — rien
  téléchargé, rien publié.
- À confirmer : JUnit (EPL 2.0) sert seulement aux tests, n'est pas embarqué.

## Conclusion

Aucun risque de confidentialité, de licence ou de conflit trouvé pour pousser la branche : `origin/main` n'a pas bougé
depuis la base de la branche (17867bc), donc aucune modification d'un autre membre n'est écrasée.
**Ceci n'est pas une validation médicale ni un audit de sécurité indépendant.**
