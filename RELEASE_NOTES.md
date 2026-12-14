# Usage widget for Codex 1.0.1

- The Android widget picker now renders the example with both usage bars.
- Narrow 2×2 widgets show both reset countdowns when there is enough height for the selected font size.
- The collapsed status notification shows both remaining percentages on one line. Expand it to see the progress bars and reset countdowns.

This update uses version code 2. Install the signed APK over 1.0.0 to keep your sign-in, widgets and settings.

---

# Usage widget for Codex 1.0.0

First public release: an unofficial Android app and home screen widget that shows the remaining
usage of your ChatGPT / Codex subscription.

## Highlights

- **Your real limits from OpenAI:** remaining 5-hour and weekly Codex usage in percent, exact
  reset times and your plan.
- **Home screen widget:** resizable from 2×1 to 4×4 and larger; the layout adapts so nothing is
  clipped. One-tap refresh.
- **Live countdowns** (`2h 34m`, `3d 12h 45m`), updated every minute from saved data without
  extra requests. A limit is shown as reset only after OpenAI confirms it.
- **Optional notifications** (off by default): ongoing status with both limits; a limit-reset
  alert with its own channel and optional sound; low-usage alerts at thresholds you choose.
- English and Czech, light/dark/system theme.

## Sign-in, privacy and security

- Sign-in uses OpenAI's official open-source **Codex App Server** (`codex-app-server` 0.175.0,
  unmodified, SHA-256 verified at build time) running on your phone, with its device-code
  sign-in on `auth.openai.com`. The app never sees your password.
- Sign-in data is encrypted with an Android Keystore key, stays on the device and is excluded
  from backups.
- The app talks only to `auth.openai.com` and `chatgpt.com`. Codex analytics, feedback, metrics,
  update checks and plugin downloads are disabled. No developer servers, ads or tracking.
- Read-only: the app never sends prompts or runs Codex tasks.

## Requirements

- Android 8.0 or newer on a **64-bit ARM (arm64-v8a)** phone
- A ChatGPT plan that includes Codex
- Xiaomi/POCO (MIUI): enable **Autostart** for 15-minute background refresh; otherwise the
  widget refreshes about every 30 minutes and on tap.

## Install

Download `UsageWidgetForCodex-1.0.0.apk` below and open it on your phone, or run
`adb install -r UsageWidgetForCodex-1.0.0.apk`. Verify it with `SHA256SUMS-1.0.0.txt`.
Then long-press the home screen → **Widgets** → **Usage widget for Codex**.

This APK has the same signing certificate as the Google Play version, so you can later switch
between them without uninstalling. A previously installed debug build must be uninstalled once.

## Known limitations

- x86_64 devices and emulators are not supported (Android blocks a system call the official
  Codex binary uses there).
- The usage interface is not a documented public API and may change.
- OpenAI documents App Server sign-in as allowed for local and open-source applications and not
  permitted for commercial or hosted services. This app is free, open source and runs only on
  your device.

---

Licenses: GPL-3.0 for this app; the bundled Codex App Server is Apache-2.0 (see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)). Not affiliated with, endorsed or sponsored by
OpenAI. ChatGPT and Codex are trademarks of OpenAI.
