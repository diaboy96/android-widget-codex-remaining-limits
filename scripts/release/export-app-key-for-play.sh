#!/usr/bin/env bash
# Encrypts the app signing key for Google Play App Signing ("Use a different app signing key →
# Export and upload a key from Java keystore"). Both inputs are downloaded from Play Console:
#   $1  path to pepk.jar
#   $2  path to encryption_public_key.pem
# PEPK asks for the app signing key password. The output zip is encrypted for Google only and is
# written next to the keys, outside the repository.
source "$(dirname "$0")/common.sh"
refuse_inside_repo

[[ $# -eq 2 ]] || { echo "Usage: $0 <pepk.jar> <encryption_public_key.pem>" >&2; exit 1; }
[[ -f "$APP_KEYSTORE" ]] || { echo "Missing $APP_KEYSTORE – run create-signing-keys.sh first." >&2; exit 1; }

out="$SIGNING_DIR/app-signing-key-for-play.zip"
umask 077
java -jar "$1" \
  --keystore="$APP_KEYSTORE" \
  --alias="$APP_ALIAS" \
  --output="$out" \
  --include-cert \
  --rsa-aes-encryption \
  --encryption-key-path="$2"

echo
echo "Upload this file in Play Console:  $out"
echo "Then upload the upload key certificate:  $UPLOAD_CERT"
