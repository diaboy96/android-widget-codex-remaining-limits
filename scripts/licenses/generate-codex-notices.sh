#!/usr/bin/env bash
# Regenerates app/src/main/assets/licenses/CODEX-THIRD-PARTY-LICENSES.txt for the Codex App Server
# version pinned in app/build.gradle.kts. Run it whenever that version changes.
# Downloads Cargo.lock for the release tag, every crate in the codex-app-server dependency tree
# (each verified against its Cargo.lock checksum), and the SPDX standard license texts; only
# license, NOTICE and copyright files are read. Needs python3 >= 3.11 and internet access.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
HERE="$ROOT/scripts/licenses"
version="$(sed -n 's/^val codexVersion = "\(.*\)"/\1/p' "$ROOT/app/build.gradle.kts")"
sha="$(sed -n 's/.*"codex-app-server-aarch64-unknown-linux-musl.tar.gz" to "\([0-9a-f]*\)".*/\1/p' "$ROOT/app/build.gradle.kts")"
[[ -n "$version" && -n "$sha" ]] || { echo "Could not read the pinned Codex version" >&2; exit 1; }
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
mkdir -p "$work/spdx"
curl -fsSL -o "$work/Cargo.lock" "https://raw.githubusercontent.com/openai/codex/rust-v$version/codex-rs/Cargo.lock"
for l in MIT Apache-2.0 BSD-2-Clause BSD-3-Clause BSL-1.0 Zlib MPL-2.0 ISC Unicode-3.0 0BSD CC0-1.0; do
  curl -fsSL -o "$work/spdx/$l.txt" "https://raw.githubusercontent.com/spdx/license-list-data/main/text/$l.txt"
done
mkdir -p "$work/tools"; cp "$HERE"/*.py "$work/tools/"
python3 -I "$work/tools/gen.py" "$work"
python3 -I "$work/tools/retry.py" "$work"
python3 -I "$work/tools/git.py" "$work"
out="$ROOT/app/src/main/assets/licenses/CODEX-THIRD-PARTY-LICENSES.txt"
CODEX_VERSION="$version" CODEX_SHA256="$sha" python3 -I "$work/tools/render.py" "$work" "$out"
echo "Wrote $out"
