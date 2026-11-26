#!/bin/bash
# T9.1 — creates the MUAC-Scan release signing key OUTSIDE the repository.
#   ~/.muac-scan/muac-release.p12        the key (keep a backup in a safe place: without it, no update
#                                        of the installed app is possible)
#   ~/.muac-scan/keystore.properties     read by android/app/build.gradle.kts (chmod 600)
# Run it once, by the person responsible for releases. Never commit these files.
set -euo pipefail
DIR="${HOME}/.muac-scan"
KS="${DIR}/muac-release.p12"
PROPS="${DIR}/keystore.properties"
mkdir -p "$DIR" && chmod 700 "$DIR"
if [ -e "$KS" ]; then echo "La clé existe déjà : $KS (rien n'est modifié)"; exit 1; fi
read -r -s -p "Mot de passe de la clé (8 caractères minimum) : " PASS; echo
read -r -s -p "Confirmer : " PASS2; echo
[ "$PASS" = "$PASS2" ] || { echo "Les mots de passe diffèrent."; exit 1; }
[ ${#PASS} -ge 8 ] || { echo "Trop court."; exit 1; }
keytool -genkeypair -alias muac-scan -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=MUAC-Scan, O=SupNum, L=Nouakchott, C=MR" \
  -keystore "$KS" -storetype PKCS12 -storepass "$PASS" -keypass "$PASS"
umask 077
cat > "$PROPS" <<PROPS
storeFile=${KS}
storePassword=${PASS}
keyAlias=muac-scan
keyPassword=${PASS}
PROPS
chmod 600 "$PROPS" "$KS"
echo "Clé créée : $KS"
echo "Paramètres : $PROPS"
echo "Faites une sauvegarde chiffrée de ces deux fichiers (clé USB rangée sous clé)."
