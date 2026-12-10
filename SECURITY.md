# Security

Usage widget for Codex is a read-only client. It shows Codex usage limits and nothing else: it never sends
prompts, runs Codex tasks, redeems or buys credits, or changes account settings.

## Sign-in and credentials

* Sign-in uses the official open-source **Codex App Server** (`codex-app-server`, pinned release,
  SHA-256 verified at build time) running on the phone, and its documented device-code sign-in.
  The password and MFA are entered only on `auth.openai.com` in the browser; the app never sees them.
* The app contains no OAuth client secrets, API keys or tokens. No OpenAI Platform API key is used.
* Codex stores and refreshes its own tokens in `CODEX_HOME/auth.json` inside the app's private
  no-backup storage. Whenever the App Server is not running (all but a few seconds per refresh),
  that file exists only AES-256-GCM-encrypted with a non-exportable Android Keystore key
  (`codex/auth.vault`).
* Sign-out calls `account/logout`, then deletes all Codex data, the encrypted credentials, the
  Keystore key, cached usage and notifications. Uninstalling the app removes all of it as well.
  The OpenAI session itself can additionally be revoked in ChatGPT → Settings → Security.
* Codex's optional "remote control" feature is never enabled by the app (it requires an explicit
  pairing that the app does not perform).
* Codex is started with a fixed `config.toml` that disables its analytics, feedback uploads,
  metrics export, update checks and plugin sync. Verified: without a sign-in the App Server then
  makes no outbound connections; sign-in reaches only `auth.openai.com`.

## Network

* The app itself opens no internet connections. The App Server reaches OpenAI through a
  loopback-only HTTP CONNECT proxy in the app that:
  * listens on `127.0.0.1` only and requires a random per-run credential,
  * tunnels only to exactly `auth.openai.com` and `chatgpt.com` on port 443 (everything else is
    refused),
  * lets Android resolve host names (the static binary has no resolver configuration on Android).
* TLS is end-to-end between Codex and OpenAI, verified against Android's trusted CA certificates
  (exported to a PEM file for the binary). The proxy cannot read the traffic.
* `cleartextTrafficPermitted="false"`. No backend, analytics, telemetry, crash reporting, ads or
  remote configuration.

## Android platform

* Permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS` (requested only when a
  notification feature is enabled), plus `WAKE_LOCK` and `RECEIVE_BOOT_COMPLETED` added by
  WorkManager. No foreground service; WorkManager's foreground-service support is removed.
* Exported components: only the launcher activity and the widget receiver (required by Android).
* `allowBackup="false"` and backup / data-extraction rules exclude all data.
* The countdown tick uses a non-waking, inexact alarm and re-renders saved data only.
* Logs go through `AppLog`, which redacts tokens and OAuth fields; response bodies are never logged.

## Repository hygiene

No credentials, signing keys, device data or screenshots of real accounts belong in this
repository. `.gitignore` excludes `local.properties`, keystores, `keystore.properties`, APKs and
build output. Test fixtures contain only fabricated values. Release signing is read from Gradle
properties or environment variables.

## Reporting

Report vulnerabilities privately to the maintainer. Never include tokens, sign-in codes or
account identifiers in reports.
