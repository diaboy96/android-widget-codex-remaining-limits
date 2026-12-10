# Third-party notices

Usage widget for Codex is licensed under the GNU General Public License v3.0 (see `LICENSE`).
The APK also contains the following third-party software. The full license texts are included in
the app (Settings → Open-source licenses) and in `app/src/main/assets/licenses/`.

## OpenAI Codex App Server

* Component: `codex-app-server` 0.175.0 (`aarch64-unknown-linux-musl`), the official, **unmodified**
  release binary from https://github.com/openai/codex/releases/tag/rust-v0.175.0
  (SHA-256 of the release archive: `2ae27d3fbd936b7352471b06db56db12d8835faeabfb7228c548669542e4d9d3`).
* License: Apache License 2.0. Copyright 2025 OpenAI.
* NOTICE: reproduced verbatim in `app/src/main/assets/licenses/CODEX-NOTICE.txt`.
* Source code: https://github.com/openai/codex/tree/rust-v0.175.0
* The binary is a separate program; this app runs it as a process and talks to it over its
  documented JSON-RPC interface. It is not linked into the app.
* The binary statically includes open-source Rust crates and vendored C libraries (e.g. OpenSSL,
  libbzip2, SQLite). Their complete license and copyright notices, including the source-code
  availability statement for MPL-2.0 components, are in
  `app/src/main/assets/licenses/CODEX-THIRD-PARTY-LICENSES.txt` (shown in the app). The file is
  generated from `codex-rs/Cargo.lock` at the release tag with
  `scripts/licenses/generate-codex-notices.sh`; regenerate it whenever the Codex version changes.

## How redistribution obligations are met

| License family | Obligation | How it is met |
|---|---|---|
| Apache-2.0 (Codex, many crates, AndroidX, Kotlin) | Provide the license and NOTICE files; mark modifications | License and NOTICE texts bundled; Codex binary unmodified |
| MIT, BSD-2/3-Clause, ISC, Zlib, BSL-1.0, 0BSD, Unicode-3.0, bzip2 | Reproduce copyright and license notice | All texts bundled in CODEX-THIRD-PARTY-LICENSES.txt |
| MPL-2.0 (`option-ext`, `symphonia*`) | Tell recipients where the source code is available | Source URLs for the exact versions listed in the notices |
| Dual licenses offering GPL/LGPL (`r-efi`, `self_cell`) | none (permissive alternative elected) | MIT / Apache-2.0 elected |
| GPL-3.0 (this app) | Source available, license provided | Public repository; license bundled; Apache-2.0 is GPL-3.0 compatible, and Codex runs as a separate program |

## Android libraries

AndroidX (Core, Activity, Lifecycle, Navigation, Compose, Material 3, Glance, WorkManager,
DataStore, Browser), Kotlin standard library, kotlinx.coroutines and kotlinx.serialization:
Apache License 2.0.

"OpenAI", "ChatGPT" and "Codex" are trademarks of OpenAI. This project is not affiliated with,
endorsed or sponsored by OpenAI.
