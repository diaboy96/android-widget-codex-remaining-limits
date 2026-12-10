# Shared settings for the release scripts. Sourced, not executed.
# Keys live OUTSIDE the repository; override the location with CODEXUSAGE_SIGNING_DIR.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SIGNING_DIR="${CODEXUSAGE_SIGNING_DIR:-$HOME/.config/codexusage-signing}"
APP_KEYSTORE="$SIGNING_DIR/app-signing.p12"   # app signing key: GitHub APK + Play App Signing
APP_ALIAS="app"
UPLOAD_KEYSTORE="$SIGNING_DIR/upload.p12"     # upload key: only for uploading AABs to Play
UPLOAD_ALIAS="upload"
UPLOAD_CERT="$SIGNING_DIR/upload_certificate.pem"

refuse_inside_repo() {
  local dir
  dir="$(realpath -m "$SIGNING_DIR")"
  case "$dir/" in
    "$REPO_ROOT"/*) echo "Refusing: signing directory $dir is inside the repository." >&2; exit 1 ;;
  esac
}

sha256_of_keystore() { # <keystore> <alias> <env var holding the password>
  keytool -list -v -keystore "$1" -alias "$2" -storepass:env "$3" \
    | sed -n 's/^[[:space:]]*SHA256: //p' | tr -d ':' | tr 'A-F' 'a-f'
}
