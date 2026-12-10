#!/usr/bin/env bash
# Builds and verifies a release:
#   dist/UsageWidgetForCodex-<version>.apk  – GitHub Releases, signed with the APP SIGNING key
#   dist/UsageWidgetForCodex-<version>.aab  – Google Play upload, signed with the UPLOAD key
# Passwords are read without echo (or from CODEXUSAGE_APP_KEY_PASSWORD /
# CODEXUSAGE_UPLOAD_KEY_PASSWORD) and only passed to the build as environment variables.
source "$(dirname "$0")/common.sh"
refuse_inside_repo
cd "$REPO_ROOT"

for f in "$APP_KEYSTORE" "$UPLOAD_KEYSTORE"; do
  [[ -f "$f" ]] || { echo "Missing $f – run scripts/release/create-signing-keys.sh first." >&2; exit 1; }
done

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk" && -f local.properties ]]; then sdk="$(sed -n 's/^sdk.dir=//p' local.properties)"; fi
build_tools="$(ls -d "$sdk"/build-tools/* 2>/dev/null | sort -V | tail -1)"
[[ -x "$build_tools/apksigner" ]] || { echo "apksigner not found; set ANDROID_HOME." >&2; exit 1; }

version_name="$(sed -n 's/^[[:space:]]*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)"
version_code="$(sed -n 's/^[[:space:]]*versionCode = \([0-9]*\)/\1/p' app/build.gradle.kts)"
echo "Release $version_name (versionCode $version_code)"

if [[ -z "${CODEXUSAGE_APP_KEY_PASSWORD:-}" ]]; then
  read -rsp "App signing key password: " CODEXUSAGE_APP_KEY_PASSWORD; echo
fi
if [[ -z "${CODEXUSAGE_UPLOAD_KEY_PASSWORD:-}" ]]; then
  read -rsp "Upload key password: " CODEXUSAGE_UPLOAD_KEY_PASSWORD; echo
fi
export CODEXUSAGE_APP_KEY_PASSWORD CODEXUSAGE_UPLOAD_KEY_PASSWORD
trap 'unset CODEXUSAGE_APP_KEY_PASSWORD CODEXUSAGE_UPLOAD_KEY_PASSWORD' EXIT

# Fail early on a wrong password and remember the expected certificate fingerprints.
app_sha="$(sha256_of_keystore "$APP_KEYSTORE" "$APP_ALIAS" CODEXUSAGE_APP_KEY_PASSWORD)"
upload_sha="$(sha256_of_keystore "$UPLOAD_KEYSTORE" "$UPLOAD_ALIAS" CODEXUSAGE_UPLOAD_KEY_PASSWORD)"
[[ -n "$app_sha" && -n "$upload_sha" ]] || { echo "Could not open a keystore (wrong password?)." >&2; exit 1; }
[[ "$app_sha" != "$upload_sha" ]] || { echo "App signing key and upload key must differ." >&2; exit 1; }

gradle() { # <keystore> <alias> <password env var> <tasks…>
  local ks="$1" alias="$2" pwvar="$3"; shift 3
  CODEX_USAGE_RELEASE_STORE_FILE="$ks" CODEX_USAGE_RELEASE_KEY_ALIAS="$alias" \
  CODEX_USAGE_RELEASE_STORE_PASSWORD="${!pwvar}" CODEX_USAGE_RELEASE_KEY_PASSWORD="${!pwvar}" \
    ./gradlew --no-daemon --no-configuration-cache --quiet "$@"
}

mkdir -p dist
apk="dist/UsageWidgetForCodex-$version_name.apk"
aab="dist/UsageWidgetForCodex-$version_name.aab"

echo "== Building APK (app signing key)"
gradle "$APP_KEYSTORE" "$APP_ALIAS" CODEXUSAGE_APP_KEY_PASSWORD assembleRelease
cp app/build/outputs/apk/release/app-release.apk "$apk"

echo "== Building AAB (upload key)"
gradle "$UPLOAD_KEYSTORE" "$UPLOAD_ALIAS" CODEXUSAGE_UPLOAD_KEY_PASSWORD bundleRelease
cp app/build/outputs/bundle/release/app-release.aab "$aab"

echo "== Verifying"
"$build_tools/apksigner" verify --verbose "$apk" | grep -E "Verifies|v2 scheme|v3 scheme"
apk_sha="$("$build_tools/apksigner" verify --print-certs "$apk" | sed -n 's/.*certificate SHA-256 digest: //p' | head -1)"
[[ "$apk_sha" == "$app_sha" ]] || { echo "APK is NOT signed with the app signing key!" >&2; exit 1; }
echo "APK signed with app signing key   SHA-256 $app_sha"

jarsigner -verify "$aab" >/dev/null || { echo "AAB signature invalid!" >&2; exit 1; }
aab_sha="$(keytool -printcert -jarfile "$aab" | sed -n 's/^[[:space:]]*SHA256: //p' | head -1 | tr -d ':' | tr 'A-F' 'a-f')"
[[ "$aab_sha" == "$upload_sha" ]] || { echo "AAB is NOT signed with the upload key!" >&2; exit 1; }
echo "AAB signed with upload key        SHA-256 $upload_sha"

badging="$("$build_tools/aapt2" dump badging "$apk")"
echo "$badging" | grep -oE "package: name='[^']+' versionCode='[0-9]+' versionName='[^']+'"
echo "$badging" | grep -q "versionCode='$version_code'" || { echo "Unexpected versionCode in APK" >&2; exit 1; }

(cd dist && sha256sum "$(basename "$apk")" "$(basename "$aab")" > "SHA256SUMS-$version_name.txt")
echo
echo "Done:"
echo "  $apk   → GitHub Releases"
echo "  $aab   → Google Play Console"
echo "  dist/SHA256SUMS-$version_name.txt"
