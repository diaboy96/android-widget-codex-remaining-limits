# Privacy policy — Usage widget for Codex

Usage widget for Codex is an unofficial app that shows the remaining usage limits of your own ChatGPT / Codex
subscription. It is not affiliated with or endorsed by OpenAI.

## What the app processes

* **Your OpenAI sign-in.** You sign in on OpenAI's own website (auth.openai.com). The app never
  sees your password. The resulting sign-in tokens are stored only on your device, encrypted with
  a key from the Android Keystore, and are used only to read your usage limits from OpenAI.
* **Your account email, plan and usage limits** as reported by OpenAI. They are stored only on
  your device to show them in the app, widget and notifications.

## Where data goes

* The app connects **only to OpenAI** (`auth.openai.com` for sign-in, `chatgpt.com` for reading
  your usage), over encrypted connections. All other destinations are blocked inside the app.
* To read your usage, the bundled Codex software sends OpenAI your sign-in token, your ChatGPT
  account identifier and basic technical information (app name and version, operating system
  and processor type). OpenAI processes this under its own privacy policy:
  https://openai.com/policies/privacy-policy/
* Codex's own analytics, feedback uploads, metrics, update checks and plugin downloads are
  **switched off** in this app.
* The developer runs **no server** and receives **no data**. There is no analytics, advertising,
  tracking, telemetry or crash reporting, and no data is sold or shared with anyone.

## Storage and deletion

* All data stays in the app's private storage and is excluded from Android backups.
* Signing out in the app, or uninstalling it, deletes all of it from your device. You can also
  revoke the sign-in on OpenAI's side in ChatGPT → Settings → Security.

## Permissions

* Internet and network state: to reach OpenAI.
* Notifications (optional): only if you enable notifications in the app.

## Contact

Questions about this policy: open an issue in the project's GitHub repository.
