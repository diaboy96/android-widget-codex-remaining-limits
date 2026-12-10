# Google Play listing and declarations

Answers below are derived from the app's actual behavior (see [SECURITY.md](../SECURITY.md)). The
developer is responsible for the final answers in Play Console.

## What leaves the device

| Data | Recipient | When | Purpose |
|---|---|---|---|
| OpenAI sign-in tokens | OpenAI (`auth.openai.com`, `chatgpt.com`) | sign-in, each refresh | authenticate the user's own account |
| ChatGPT account / user identifier | OpenAI (`chatgpt.com`) | each usage refresh | select the account whose limits are read |
| App name and version, OS, CPU type (User-Agent) | OpenAI | each request | technical |

Nothing is sent to the developer or any other party. Codex analytics, feedback, metrics, update
checks and plugin sync are disabled; the in-app proxy blocks every other host. Email, plan and
usage values are received from OpenAI and stored only on the device.

## Data safety form

Google counts data transmitted off the device by code in the app, including bundled
third-party code, as "collected".

* **Does your app collect or share any of the required user data types?** Yes.
* **Collected:** Personal info → **User IDs** (the ChatGPT account identifier sent to OpenAI).
  * Processed ephemerally: No. Required (users can't turn it off): Yes.
  * Purpose: **App functionality**.
* **Shared:** None. The data goes to OpenAI only because the user signs in to their own OpenAI
  account and asks the app to read its usage (user-initiated transfer).
* **Encrypted in transit:** Yes.
* **Deletion:** users can delete all data on the device by signing out or uninstalling; data held
  by OpenAI is managed in the user's OpenAI account.
* Email address: received and stored on the device only; not transmitted by the app, so not
  declared as collected.

## Other App content sections

| Section | Answer |
|---|---|
| Privacy policy | `https://github.com/diaboy96/android-widget-codex-remaining-limits/blob/main/PRIVACY.md` |
| Ads | No ads |
| App access | All functionality requires the user's own ChatGPT plan with Codex. Sign-in happens on auth.openai.com with a one-time device code. Do **not** provide personal credentials. |
| Content rating (IARC) | Utility / productivity; all content questions "No" |
| Target audience | 18 and over |
| Account deletion | The app does not create accounts (sign-in with an existing OpenAI account) |
| Government, financial, health, news features | No |
| Foreground service, exact alarm, other sensitive permissions | Not used |

## Naming and branding

* App name "Usage widget for Codex" uses "Codex" descriptively; do not use "OpenAI", "ChatGPT" or
  "GPT" in the app title (OpenAI design guidelines forbid GPT and model names in app titles).
* Keep the "not affiliated with, endorsed or sponsored by OpenAI" disclaimer in the listing.
* Store screenshots must not show personal data (email, account ID, notifications).
