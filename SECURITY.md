# Security

Codex Usage is a read-only client. It shows usage limits and nothing else: it never sends
prompts, runs Codex tasks, redeems or buys credits, resets limits or changes account settings.

## Threat model summary

| Asset | Protection |
|---|---|
| OAuth access, refresh and ID tokens | AES-256-GCM encryption with a non-exportable Android Keystore key; app-private `noBackupFilesDir`; never logged, displayed or exported |
| Account email and plan | Stored only inside the encrypted session file |
| Cached usage data | App-private, no-backup storage; deleted on sign-out |
| One-time device code | Shown on a screen with `FLAG_SECURE`; copied with the Android 13+ "sensitive" clipboard flag |

## Credentials

* The app never asks for a ChatGPT password. Sign-in, MFA and account verification happen on
  `auth.openai.com` in the system browser or a Custom Tab.
* No cookies or credentials are read from the ChatGPT app or any browser. Root is not needed.
* No OpenAI Platform API key is used or accepted.
* No client secret exists (public OAuth client). The OAuth client identifier is not bundled by
  default; see [docs/API.md](docs/API.md#authentication-status).
* Refresh is serialized with a mutex. A rotated refresh token is persisted atomically together
  with its access token (write to temp file, fsync, rename). If persisting fails after the
  issuer rotated the token, the session is ended rather than continuing with a possibly
  invalidated token.
* Permanent refresh failures (revoked, expired, reused token) wipe all tokens immediately.
* Sign-out overwrites and deletes the session file, deletes the Keystore key, clears cached
  usage data, cancels background work and notifications, and then revokes the refresh token at
  `auth.openai.com/oauth/revoke` (best effort, bounded).
* If the Keystore key is invalidated, missing or the file is corrupted or tampered with, the
  stored session is discarded and the user is told to sign in again. Transient Keystore errors
  (for example a busy Keystore right after boot) never delete credentials; the next attempt
  retries.
* Sign-out runs to completion even if the screen is closed: local credentials, cached usage and
  notifications are wiped first, then the refresh token is revoked.
* Cached usage is tagged with its account ID and is never reused for a different account; a
  second HTTP 401 only expires the session that issued the rejected token.
* Objects holding tokens or codes override `toString()`, and parser exceptions are not attached
  as causes because their messages can echo token-bearing input.

## Network

* HTTPS only: `cleartextTrafficPermitted="false"` plus an OkHttp interceptor (application and
  network level) that only allows `https://auth.openai.com` and `https://chatgpt.com`.
* System trust anchors and standard certificate validation. No custom trust managers, no
  certificate pinning (pinning to OpenAI's rotating certificates would break the app).
* Redirects are not followed, so the bearer token cannot be forwarded to another host.
* OkHttp's transparent retry is disabled, so a token refresh POST is never silently repeated
  (a repeated refresh would reuse a rotated refresh token and end the session).
* Response bodies are size-limited (512 KiB usage, 64 KiB auth).
* There is no backend, proxy, analytics, telemetry, crash reporting, advertising or remote
  configuration. No fonts or assets are downloaded at runtime.

## Logging

All log output goes through `AppLog`, which redacts bearer tokens, JWTs and OAuth fields. Request
and response bodies are never logged. Release builds strip debug and info logs with R8.
`toString()` of session and credential objects omits token values.

## Android platform

* Permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS` (requested only when
  the user enables notifications). WorkManager adds `RECEIVE_BOOT_COMPLETED` and
  `WAKE_LOCK` for its own scheduler; its unused foreground service and `FOREGROUND_SERVICE`
  permission are removed from the merged manifest.
* Exported components: the launcher activity and the widget receiver (required by the
  AppWidget host). Everything else is not exported.
* `allowBackup="false"`, and backup/data-extraction rules exclude every domain.
* `PendingIntent`s are immutable.

## Repository hygiene

`.gitignore` excludes `local.properties`, keystores (`*.jks`, `*.keystore`, `*.p12`, `*.pem`),
`keystore.properties` and build output. Test fixtures contain only fabricated, sanitized values.
Release signing is read from Gradle properties or environment variables, never from tracked
files.

## Reporting

This project has no public issue tracker yet. Report vulnerabilities privately to the
maintainer. Do not include tokens, codes or account identifiers in reports.
