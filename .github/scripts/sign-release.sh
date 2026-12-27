#!/usr/bin/env bash
# Signs the release APK and checks who signed it.
#
#   sign-release.sh UNSIGNED.apk SIGNED.apk CERTIFICATE_SHA256
#
# The key comes from the environment: SIGNING_KEYSTORE is the key file in Base64, and
# SIGNING_PASSWORD opens it.
set -euo pipefail

unsigned=$1
signed=$2
# keytool prints it in capitals with colons, apksigner without.
certificate=$(tr -d : <<< "$3" | tr A-F a-f)
: "${SIGNING_KEYSTORE:?There is no signing key}" "${SIGNING_PASSWORD:?There is no password for it}"

tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -name '[0-9]*' ! -name '*-*' | sort -V | tail -n 1)
keystore=$(mktemp)
trap 'rm -f "$keystore"' EXIT

# PowerShell ends the text with a Windows line break, which isn't Base64.
printf '%s' "$SIGNING_KEYSTORE" | base64 --decode --ignore-garbage > "$keystore"

# Aligning after signing would break the signature.
"$tools/zipalign" -c -P 16 4 "$unsigned"
# Only Android 6 and older need v1 signatures. The app runs on Android 8 and newer.
"$tools/apksigner" sign --ks "$keystore" --ks-pass env:SIGNING_PASSWORD \
  --v1-signing-enabled false --v4-signing-enabled false --out "$signed" "$unsigned"

# An APK signed with another key could never update the app on anyone's phone.
signers=$("$tools/apksigner" verify --print-certs "$signed" | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)
if [[ "$signers" != "$certificate" ]]; then
  rm -f "$signed"
  echo "Signed with another certificate: $signers" >&2
  exit 1
fi
echo "Signed. The certificate's SHA-256 is $signers"
