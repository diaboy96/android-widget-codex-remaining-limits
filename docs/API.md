# API integration

Codex Usage talks to two OpenAI hosts only: `auth.openai.com` (sign-in, token refresh,
revocation) and `chatgpt.com` (usage). Neither interface is a documented public API. Both are
internal interfaces used by OpenAI's own Codex clients and may change without notice.

Everything below was verified against the open-source Codex client
([openai/codex](https://github.com/openai/codex), `main` at commit `3ce49ef`, 2026-12-10),
specifically `codex-rs/login`, `codex-rs/backend-client` and
`codex-rs/codex-backend-openapi-models`. It was **not** verified against a live account (see
[Verification status](#verification-status)).

## Authentication status

**The default build cannot sign in.** This is a deliberate, documented blocker.

* The usage endpoint accepts ChatGPT OAuth access tokens issued to the Codex client. The only
  public way to obtain such a token is the OAuth flow of the Codex CLI, which uses the Codex
  CLI's own public client identifier.
* OpenAI has not published any statement that permits third-party applications to use the
  Codex CLI's client identifier. OpenAI's documented route for third-party apps
  ("Sign in with ChatGPT", developers.openai.com/siwc) requires an app-specific registered
  client, has no Android SDK, and documents no usage or limits endpoint.
* Using another application's OAuth client without permission would be impersonation, so the
  client identifier is **not** bundled. `BuildConfig.OAUTH_CLIENT_ID` is empty by default, the
  app shows "Sign-in unavailable", and no request is ever sent to OpenAI.

The complete flow is implemented and covered by tests against a mock server. To enable it, build
with a client identifier you are permitted to use:

```bash
./gradlew assembleDebug -PcodexUsage.oauthClientId=<client-id>
```

The identifier can also come from `local.properties` (`codexUsage.oauthClientId=…`) or the
environment variable `CODEX_USAGE_OAUTH_CLIENT_ID`. It is a public client identifier, not a
secret, but it is still kept out of the repository. Whether a given identifier may be used for
this app is a decision for its owner, not something this project can grant.

## Device authorization flow

Implemented in `auth/AuthApi.kt` and `auth/DeviceLoginController.kt`, matching
`codex-rs/login/src/device_code_auth.rs`.

| Step | Request | Notes |
|---|---|---|
| 1 | `POST https://auth.openai.com/api/accounts/deviceauth/usercode` JSON `{"client_id"}` | Response: `device_auth_id`, `user_code` (older field name `usercode`), `interval` (seconds, sent as a **string**). HTTP 404 means device code login is not enabled. |
| 2 | User opens `https://auth.openai.com/codex/device` (Custom Tab) and enters the code | Password, MFA and account checks happen on OpenAI's page. Codes expire after 15 minutes. |
| 3 | Poll `POST https://auth.openai.com/api/accounts/deviceauth/token` JSON `{"device_auth_id","user_code"}` | HTTP 403/404 means pending. Success returns `authorization_code`, `code_challenge`, `code_verifier`. |
| 4 | `POST https://auth.openai.com/oauth/token`, **form-encoded**: `grant_type=authorization_code`, `client_id`, `code`, `redirect_uri=https://auth.openai.com/deviceauth/callback`, `code_verifier` | Returns `id_token`, `access_token`, `refresh_token`. |

**Enabling device authorization.** OpenAI's Codex documentation says device code login is in beta
and must be enabled in ChatGPT security settings (personal accounts) or in workspace permissions
(workspace admins). The app links to ChatGPT security settings when the user-code request
returns 404.

### Token refresh and rotation

* `POST https://auth.openai.com/oauth/token`, **JSON** body
  `{"client_id","grant_type":"refresh_token","refresh_token"}`.
* The response may contain a new `refresh_token` (rotation). If present it replaces the old
  one; the new access token, refresh token and ID token are written to storage in a single
  atomic file replacement.
* The app refreshes when the access token's JWT `exp` is within 5 minutes, when `exp` is
  unknown and the last refresh is older than 8 days (the Codex CLI's interval), and once after
  an HTTP 401 from the usage endpoint.
* Permanent failures: HTTP 401, `invalid_grant` with HTTP 400, or error codes
  `refresh_token_expired`, `refresh_token_reused`, `refresh_token_invalidated`. The tokens are
  wiped and the user is asked to sign in again. Other failures are transient and keep the
  session.
* All refreshes are serialized by a mutex; a caller reporting a rejected token that was already
  rotated by another caller gets the new token without another refresh.

### Logout

Best effort `POST https://auth.openai.com/oauth/revoke` JSON
`{"token","token_type_hint":"refresh_token","client_id"}` (8-second limit), then local
credentials, the Keystore key, cached usage and notifications are deleted, even when offline.

### Account identification

Claims are read from the ID token (falling back to the access token) under
`https://api.openai.com/auth`: `chatgpt_account_id`, `chatgpt_plan_type`, `chatgpt_user_id`;
email from `email` or `https://api.openai.com/profile.email`. The account ID is sent as the
`ChatGPT-Account-Id` header, which selects the workspace.

## Usage endpoint

`GET https://chatgpt.com/backend-api/wham/usage`

Headers sent:

| Header | Value |
|---|---|
| `Authorization` | `Bearer <access token>` |
| `ChatGPT-Account-Id` | account ID from the token claims |
| `Accept` | `application/json` |
| `User-Agent` | `CodexUsage-Android/<version> (Android <release>; unofficial)` |

The app identifies itself honestly; it does not send the Codex CLI's `originator` header or
user agent. Redirects are never followed, so the bearer token cannot leak to another host.

### Response (fields used)

```jsonc
{
  "plan_type": "plus",                       // free, go, plus, pro, prolite, promax, team, business, enterprise, edu, … or "unknown"
  "rate_limit": {                            // may be null
    "allowed": true,
    "limit_reached": false,
    "primary_window":   { "used_percent": 22, "limit_window_seconds": 18000,  "reset_after_seconds": 9240,   "reset_at": 1765375200 },
    "secondary_window": { "used_percent": 64, "limit_window_seconds": 604800, "reset_after_seconds": 302400, "reset_at": 1765668360 }
  },
  "additional_rate_limits": [                // may be null or absent
    { "limit_name": "…", "metered_feature": "…", "normal_model_slug": "…", "rate_limit": { /* same shape */ } }
  ],
  "credits": { "has_credits": false, "unlimited": false, "balance": "0" },
  "spend_control": { "reached": false, "individual_limit": { "remaining_percent": 0, "reset_at": 0, "unit": "credit" } },
  "rate_limit_reached_type": { "type": "rate_limit_reached" },   // or workspace_*_credits_depleted / *_usage_limit_reached
  "rate_limit_reset_credits": { "available_count": 0 },
  "account_id": "…", "user_id": "…", "rate_limit_upsell": null
}
```

### Semantics

* **Percentages.** `used_percent` is the share consumed (0–100; the Codex client treats it as a
  float). The app displays **remaining = 100 − used**, clamped to 0–100 and rounded **down**, so
  remaining allowance is never overstated. Example: 22 used → 78 % remaining.
* **Windows.** `primary_window`/`secondary_window` are not assumed to be 5-hour/weekly. Each
  window is classified only by `limit_window_seconds`: 4.5–5.5 h = 5-hour, 23–25 h = daily,
  6.5–7.5 days = weekly, 28–31 days = monthly; anything else is shown with its own duration,
  and a missing duration is "Usage limit". Additional `*_window` objects are kept.
  Live 429 headers published in openai/codex issue #58413 (`X-Codex-Primary-Window-Minutes: 300`,
  `X-Codex-Secondary-Window-Minutes: 10080`) agree with 5-hour primary and weekly secondary on
  that account.
* **Reset times.** `reset_at` is Unix seconds (millisecond values are normalized defensively).
  If missing, `reset_after_seconds` is added to the time the response was received. Countdowns
  are computed from the absolute instant and the device clock, so time zones and DST do not
  affect them. When a reset time passes, the app shows "Reset due · awaiting update" and keeps
  the old percentage until the backend reports new values.
* **States.** A limit is *available* (remaining > 0), *exhausted* (remaining = 0), *not in plan*
  (the backend reported the account's limits but not this window, e.g. a weekly-only plan),
  *unavailable* (no data, `rate_limit` null, or `used_percent` missing) or *unlimited* (only
  where the backend says so explicitly, i.e. `credits.unlimited`). These are never conflated.

### Errors

| Condition | Handling |
|---|---|
| No network, DNS failure, connection refused | "Offline", keep last snapshot, retry with backoff |
| Timeout | "Timed out", keep snapshot, retry with backoff |
| 401 | Refresh once and retry; a second 401 ends the session |
| 403 | "Access denied" (account or workspace lacks Codex); no automatic retry |
| 404 | "Interface may have changed"; no automatic retry |
| 429 | Honor `Retry-After` (seconds or HTTP date, capped at 6 h; 5 min if absent); no request before then |
| 5xx | Transient; exponential backoff via WorkManager |
| Non-JSON or no recognizable usage fields | "Unexpected format"; keep snapshot |

## Dot

OpenAI's help article "Getting started with your dot" states that Dot has its **own daily
limit**, and that on Plus, tasks Dot starts in ChatGPT Work or Codex count toward those tools'
usage limits. No source shows the Dot limit in the `wham/usage` response: the Codex client has
no Dot bucket, and the reference implementations never mention Dot.

The app therefore shows Dot **only** if an `additional_rate_limits` entry's `limit_name` or
`metered_feature` contains the word `dot` (as a whole token) and reports a usage percentage.
Otherwise the Dot section is hidden entirely, with no placeholder or explanatory text.

## Shared allowances

The help article "Understanding ChatGPT and Codex usage limits" says that "starting in
December" Plus, Pro and Business usage is shared between ChatGPT and Codex (article read on
2026-12-10). "Using Codex with your ChatGPT
plan" says Codex, ChatGPT Work, ChatGPT for Excel and Workspace Agents share one allowance and
credit pool. The usage response itself does not distinguish products, so the app shows no
per-product split and no shared-allowance label.

## Reference projects

* [openai/codex](https://github.com/openai/codex) (Apache-2.0): the reference for every endpoint,
  header and field. No code is copied.
* guberm/Codex-Usage-Android and guberm/Codex-Usage-Chrome (MIT): reviewed for comparison. They
  use the same flow with the Codex CLI client identifier bundled; this project deliberately does
  not. No code is copied.

## Verification status

| Item | How it was verified |
|---|---|
| Endpoints, request bodies, encodings, headers | Codex source code; mock-server unit tests |
| Response parsing, percentages, window classification | Fixtures modelled on Codex's own test fixtures; unit tests |
| Live sign-in and live usage sync | **Not verified.** No permitted OAuth client is available. |
