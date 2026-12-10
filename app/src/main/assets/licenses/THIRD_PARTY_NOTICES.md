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
* The binary statically includes Rust libraries under these licenses (per the project's
  `codex-rs/deny.toml`): Apache-2.0, Apache-2.0 WITH LLVM-exception, MIT, BSD-2-Clause,
  BSD-3-Clause, BSL-1.0, CC0-1.0, CDLA-Permissive-2.0, ISC, MIT-0, MPL-2.0, OpenSSL, Unicode-3.0,
  Unlicense and Zlib.
  The complete dependency list is `codex-rs/Cargo.lock` at the tag above.

## Android libraries

AndroidX (Core, Activity, Lifecycle, Navigation, Compose, Material 3, Glance, WorkManager,
DataStore, Browser), Kotlin standard library, kotlinx.coroutines and kotlinx.serialization:
Apache License 2.0.

"OpenAI", "ChatGPT" and "Codex" are trademarks of OpenAI. This project is not affiliated with,
endorsed or sponsored by OpenAI.
