#!/bin/bash
# Legt einmalig den Signaturschlüssel für Hörhilfe-Test an, neben dem Repo, nie darin.
# Das Passwort ist zufällig und steht nur in signatur.properties. Einen vorhandenen Schlüssel überschreibt es nie.
set -euo pipefail
umask 077
FOLDER=$(realpath "$(dirname "$0")/../..")/hoerhilfe-android-schluessel
if [ -e "$FOLDER" ]; then
    echo "Gibt es schon, nichts geändert: $FOLDER" >&2
    exit 1
fi
mkdir "$FOLDER"
cd "$FOLDER"
SIGNING_PASSWORD=$(python3 -c 'import secrets; print(secrets.token_hex(24))')
export SIGNING_PASSWORD
keytool -genkeypair -keystore PRIVAT-android-schluessel.p12 -storetype PKCS12 -alias hoerhilfe \
    -keyalg RSA -keysize 4096 -validity 20000 -dname "CN=Hoerhilfe" \
    -storepass:env SIGNING_PASSWORD -keypass:env SIGNING_PASSWORD 2>/dev/null
printf 'datei=PRIVAT-android-schluessel.p12\nname=hoerhilfe\npasswort=%s\n' "$SIGNING_PASSWORD" > signatur.properties
tar -cz PRIVAT-android-schluessel.p12 signatur.properties | base64 > PRIVAT-github-secret.txt
echo "Fertig: $FOLDER"
echo "Diesen Ordner sichern und nie veröffentlichen."
