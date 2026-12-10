# Codex Usage

A native Android app and home screen widget that shows the **remaining** usage of your
ChatGPT/Codex subscription: the 5-hour and weekly Codex limits, exact reset times, countdowns,
your plan and when the data was last refreshed.

> **Unofficial.** Codex Usage is an independent project. It is not made, endorsed or supported
> by OpenAI. It reads an undocumented OpenAI interface that can change at any time.

> **Sign-in status.** The default build **cannot sign in**. OpenAI has not published a way for
> third-party apps to obtain the token the usage endpoint requires, so no OAuth client
> identifier is bundled. The complete sign-in flow is implemented and tested against a mock
> server, and can be enabled at build time with a client identifier you are permitted to use.
> See [docs/API.md](docs/API.md#authentication-status).

## Features

* Home screen widget (Jetpack Glance) with compact 2×2, horizontal 4×2, detailed 4×3 and large
  layouts, chosen from the actual size the launcher gives it. It shows:
  * 5-hour remaining %, progress bar and reset countdown
  * weekly remaining %, progress bar and reset countdown
  * a refresh button, the last refresh time and the plan
* Semantic colors: green 51–100 %, amber 21–50 %, red 0–20 %, gray when unknown. Every limit
  also shows its number and a status word ("Low", "Exhausted"), so color is never the only cue.
* Dashboard: account and plan, detailed limit cards with exact reset date and time, additional
  limit buckets, credits, workspace spend limits, sync status, pull to refresh, and a link to the
  official usage page.
* Distinct states: available, exhausted, not in plan, not available, unlimited. Nothing is
  estimated or filled in; if OpenAI does not report a value, the app says so.
* Background refresh with WorkManager every 15, 30, 60 or 120 minutes. It survives reboots,
  respects Retry-After and backs off exponentially. Offline, the app keeps the last data and
  marks it stale.
* Optional local notifications (off by default): low remaining usage at configurable thresholds
  (default 20 %, 10 %, 0 %), exhaustion, confirmed resets and sign-in expiry. Each fires at
  most once per limit period.
* Light, dark and system themes, optional wallpaper (dynamic) colors, English and Czech, font
  scaling and TalkBack descriptions.
* Dot: shown only if OpenAI reports a separate, measurable Dot limit. Today it does not, so the
  section is hidden.

## Requirements

| Tool | Version |
|---|---|
| JDK | 17 or newer |
| Android SDK | Platform 37.2 (`platforms;android-37.2`), Build-Tools 37 |
| Gradle | 9.9.3 via the wrapper (downloaded automatically) |
| Device | Android 8.0 (API 26) or newer, tested configuration targets API 37 |

## Build

Point Gradle at your SDK with `ANDROID_HOME` or a `local.properties` file containing
`sdk.dir=/path/to/Android/Sdk`. Then, on Linux or macOS:

```bash
./gradlew clean testDebugUnitTest lintDebug assembleDebug assembleRelease
```

On Windows, use `gradlew.bat` with the same arguments.

Outputs:

* `app/build/outputs/apk/debug/app-debug.apk` (installable, debug-signed)
* `app/build/outputs/apk/release/app-release-unsigned.apk`, or `app-release.apk` when a signing
  configuration is supplied

Prebuilt artifacts:

* `dist/CodexUsage.apk`: installable, debug-signed build of this source
* `dist/CodexUsage-release-unsigned.apk`: minified release build; sign it before installing

### Optional build settings

All of these can be Gradle properties (`-P…` or `~/.gradle/gradle.properties`), entries in
`local.properties`, or environment variables. None of them belong in version control.

| Property | Environment variable | Purpose |
|---|---|---|
| `codexUsage.oauthClientId` | `CODEX_USAGE_OAUTH_CLIENT_ID` | OAuth public client identifier that enables sign-in |
| `codexUsage.release.storeFile` | `CODEX_USAGE_RELEASE_STORE_FILE` | Release keystore |
| `codexUsage.release.storePassword` | `CODEX_USAGE_RELEASE_STORE_PASSWORD` | Keystore password |
| `codexUsage.release.keyAlias` | `CODEX_USAGE_RELEASE_KEY_ALIAS` | Key alias |
| `codexUsage.release.keyPassword` | `CODEX_USAGE_RELEASE_KEY_PASSWORD` | Key password |

## Install the APK

### From a computer (any Android version)

1. On the phone, enable **Developer options** (Settings → About phone → tap *Build number* seven
   times), then turn on **USB debugging**.
2. Connect the phone and run:

   ```bash
   adb install -r dist/CodexUsage.apk
   ```

### Directly on the phone (Android 8 and newer, including Android 12)

1. Copy `CodexUsage.apk` to the phone (USB, cloud drive or e-mail to yourself).
2. Open it from the **Files** app or the browser's downloads.
3. When Android asks, allow **Install unknown apps** for that app (Android 8+ asks per source:
   Settings → Apps → *Files* or *Chrome* → Install unknown apps → Allow).
4. Tap **Install**. Google Play Protect may warn about an unknown developer; choose
   *More details → Install anyway* only if you built or trust this APK.

## Add the widget

1. Long-press an empty area of the home screen and choose **Widgets**.
2. Find **Codex Usage**, then drag it to the home screen.
3. Resize it by long-pressing the widget and dragging its handles: 2×2 shows just the
   percentages, 4×2 shows both limits side by side, 4×3 (default) adds reset countdowns, and
   4×4 or larger can also show additional limits (Settings → Widget).
4. Tap the widget to open the app; tap the circular arrow to refresh.

You can add several widgets; all of them update together.

## Sign in

Requires a build with an OAuth client identifier (see above).

1. Open the app and tap **Start sign-in**.
2. Tap **Open sign-in page**. The official `auth.openai.com` page opens in a browser tab. Sign
   in there, including any MFA step. The app never sees your password.
3. Enter the one-time code shown in the app.
4. Return to the app. It finishes automatically and loads your usage.

**If sign-in is rejected (device authorization disabled):** device code sign-in is a beta
feature that may need to be enabled. In ChatGPT on the web, open **Settings → Security** and
turn on device code authorization for Codex. In a ChatGPT workspace, an admin may need to allow
it in workspace permissions. Then start sign-in again.

## Usage notes

* Values are **remaining** usage: 100 % minus the percentage OpenAI reports as used, rounded
  down.
* Android may postpone background refreshes (Doze, battery saver). The widget shows when the
  data was last refreshed and labels old data as stale.
* When a reset time passes, the app shows *Reset due · awaiting update* until OpenAI confirms the
  new values; it never assumes 100 %.

## Screenshots

Renders of the dashboard and every widget size, in light, dark, English and Czech, are in
[docs/screenshots](docs/screenshots). They show fabricated test data, not a real account.

## Documentation

* [ARCHITECTURE.md](ARCHITECTURE.md): structure, data flow, concurrency
* [SECURITY.md](SECURITY.md): credential handling and privacy
* [docs/API.md](docs/API.md): endpoints, fields, semantics, verified limitations, Dot findings
* [docs/TEST_REPORT.md](docs/TEST_REPORT.md): build and test results

## Privacy

The app talks only to `auth.openai.com` and `chatgpt.com`. There is no backend, analytics,
advertising, tracking or crash reporting. Tokens are encrypted with a hardware-backed key and
excluded from backups. Sign-out deletes everything.

## Licenses

Third-party libraries: AndroidX, Kotlin, kotlinx.coroutines, kotlinx.serialization, OkHttp and
Okio, all under the Apache License 2.0. The API integration is based on reading the
Apache-2.0-licensed [openai/codex](https://github.com/openai/codex) source; no code is copied.
ChatGPT and Codex are trademarks of OpenAI.
