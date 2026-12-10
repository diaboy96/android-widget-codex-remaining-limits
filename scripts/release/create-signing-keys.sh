#!/usr/bin/env bash
# Creates the two release keys (run once, ever):
#   app-signing.p12  – the app signing key. Signs the GitHub APK and is uploaded (encrypted) to
#                      Google Play App Signing, so both channels ship the same signature.
#   upload.p12       – the upload key. Signs AABs you upload to Google Play; replaceable via Play.
# Both: RSA 4096, valid for 100 years. keytool asks for the passwords; they are never stored.
source "$(dirname "$0")/common.sh"
refuse_inside_repo

if [[ -e "$APP_KEYSTORE" || -e "$UPLOAD_KEYSTORE" ]]; then
  echo "Keys already exist in $SIGNING_DIR – refusing to overwrite them." >&2
  exit 1
fi

umask 077
mkdir -p "$SIGNING_DIR"
chmod 700 "$SIGNING_DIR"

read -rp "Certificate owner name (e.g. Jan Novak): " owner
read -rp "Two-letter country code (e.g. CZ): " country
dname="CN=${owner}, C=${country}"

echo
echo "== App signing key (use a long, unique password and store it in a password manager)"
keytool -genkeypair -keystore "$APP_KEYSTORE" -storetype PKCS12 -alias "$APP_ALIAS" \
  -keyalg RSA -keysize 4096 -validity 36500 -dname "$dname"

echo
echo "== Upload key (use a DIFFERENT password)"
keytool -genkeypair -keystore "$UPLOAD_KEYSTORE" -storetype PKCS12 -alias "$UPLOAD_ALIAS" \
  -keyalg RSA -keysize 4096 -validity 36500 -dname "$dname"

echo
echo "== Exporting the upload certificate (public, needed by Play Console)"
keytool -exportcert -rfc -keystore "$UPLOAD_KEYSTORE" -alias "$UPLOAD_ALIAS" -file "$UPLOAD_CERT"
chmod 600 "$APP_KEYSTORE" "$UPLOAD_KEYSTORE" "$UPLOAD_CERT"

cat <<MSG

Done. Keys are in $SIGNING_DIR (outside the repository, readable only by you).

BACK UP NOW: copy $APP_KEYSTORE and $UPLOAD_KEYSTORE to two safe offline places
(e.g. an encrypted USB drive and your password manager's file storage), together with the passwords.
If you lose the app signing key, no GitHub update can ever be installed over an existing install.
MSG
