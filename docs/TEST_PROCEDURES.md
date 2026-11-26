# Procédures de test sur appareil

Claude Code ne peut pas tester sur un vrai téléphone (§0 règle 10). Chaque tâche « à valider sur appareil » a ici sa procédure. Reporter le résultat (OK / KO + captures d'écran + `adb logcat`) dans `docs/PROGRESS.md`.

## Préparation commune

1. Vérifier le téléphone sur <https://developers.google.com/ar/devices> et noter s'il supporte la **Depth API**.
2. Installer « Google Play Services for AR » depuis le Play Store.
3. Activer le mode développeur et le débogage USB.
4. Compiler et installer :
   ```bash
   cd android
   ./gradlew installOfflineDebug
   ```
5. Journaux : `adb logcat -s MuacScan:*` (étiquette de journal de l'application).

## TP-T0.2 — Installation et écran vide

1. Installer l'APK `offline` (ci-dessus).
2. Lancer « MUAC-Scan ».
3. **Attendu** : un écran blanc avec le texte « MUAC-Scan — prototype en cours de développement », en portrait.
4. Passer le téléphone en arabe (Paramètres → Langue) et relancer : texte en arabe, aligné à droite.
5. Vérifier dans Paramètres Android → Applications → MUAC-Scan → Autorisations : **aucune** autorisation réseau listée.

Résultat : ☐ OK ☐ KO — téléphone : ________ — date : ________

## TP-T1.2 — Distance ARCore (à écrire avec la tâche T1.2)

## TP-T1.3 — Mode « test objet » (à écrire avec la tâche T1.3)
