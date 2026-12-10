# Build and test report

Date: 2026-12-10 · Host: Linux x86_64, JDK 17.0.19 (Temurin), Gradle 9.9.3, AGP 9.5.3,
Kotlin 2.5.0, compile SDK 37.2, target SDK 37, min SDK 26.

## Commands

| Command | Result |
|---|---|
| `./gradlew clean` | ✅ |
| `./gradlew testDebugUnitTest` | ✅ 156 tests, 0 failures, 0 skipped |
| `./gradlew lintDebug` | ✅ 0 errors, 0 warnings |
| `./gradlew assembleDebug` | ✅ `dist/CodexUsage.apk` (debug-signed, APK Signature Scheme v2 verified) |
| `./gradlew assembleRelease` | ✅ `dist/CodexUsage-release-unsigned.apk` (R8-minified, unsigned: no signing key configured) |
| `./gradlew assembleDebugAndroidTest` | ✅ instrumented tests compile |
| `./gradlew connectedDebugAndroidTest` | ⛔ not run: no device, and the emulator cannot start (`/dev/kvm` unavailable; hardware virtualization is disabled or the KVM module is not loaded) |

SHA-256 values for the APKs are given in the final delivery note; they change with every
rebuild.

## Unit and Robolectric tests

| Test class | Tests | Failures |
|---|---|---|
| `auth.AuthApiTest` | 9 | 0 |
| `auth.AuthManagerTest` | 15 | 0 |
| `auth.DeviceLoginControllerTest` | 4 | 0 |
| `auth.JwtAndRedactionTest` | 4 | 0 |
| `auth.TokenStoreTest` | 5 | 0 |
| `data.SettingsRepositoryTest` | 3 | 0 |
| `data.SyncSchedulerTest` (Robolectric) | 5 | 0 |
| `data.UsageRepositoryTest` | 17 | 0 |
| `network.NetworkTest` | 5 | 0 |
| `notify.ThresholdEvaluatorTest` | 9 | 0 |
| `screenshots.ScreenshotEnglishTest` / `ScreenshotCzechTest` (Robolectric) | 10 | 0 |
| `ui.UsageTextEnglishTest` / `UsageTextCzechTest` (Robolectric) | 7 | 0 |
| `usage.CountdownTest` | 9 | 0 |
| `usage.UsageParserTest` | 14 | 0 |
| `usage.UsageSummaryTest` | 7 | 0 |
| `widget.WidgetPresenterTest` | 8 | 0 |
| `widget.WidgetRenderTest` (Robolectric, API 26, 31 and 34) | 24 | 0 |
| `widget.WidgetRenderCzechTest` (Robolectric, Czech, night) | 1 | 0 |
| **Total** | **156** | **0** |

### Coverage of the required scenarios

| Scenario | Where |
|---|---|
| Remaining = 100 − used, rounding down, clamping, < 1 % | `UsageSummaryTest`, `UsageParserTest` |
| Window classification by duration, swapped primary/secondary | `UsageParserTest.classifiesByDurationNotByPosition`, `UsageSummaryTest.windowClassificationBoundaries` |
| Countdown, reset due, time zones, DST (Europe/Prague both transitions) | `CountdownTest`, `UsageTextEnglishTest.resetDateUsesLocalZoneAcrossDst` |
| Missing, unknown, null, mistyped and extra JSON fields | `UsageParserTest` |
| Additional windows and buckets | `UsageParserTest`, `WidgetPresenterTest`, `WidgetRenderTest` |
| Dot only when a separate bucket exists; no Dot or shared-allowance placeholder | `UsageSummaryTest.dotOnlyWhenSeparateBucketReported`, `WidgetPresenterTest.dotRowOnlyWhenReported`, `WidgetRenderTest` |
| Plan without a 5-hour limit, exhausted weekly | `UsageParserTest.weeklyOnlyPlan…`, `WidgetRenderTest.weeklyOnlyPlanShowsNotInPlan` |
| Auth state transitions, token expiry, refresh, rotation, revoked token, concurrent refresh (8 callers → 1 request), transient Keystore failure | `AuthManagerTest` |
| Device flow (pending, approval, exchange, disabled, cancel) | `AuthApiTest`, `DeviceLoginControllerTest` |
| HTTP 401/403/404/429/5xx/other, timeout, offline, changed schema, Retry-After | `UsageRepositoryTest`, `NetworkTest` |
| Deduplicated concurrent syncs, freshness gating, cache kept on failure, corrupted cache | `UsageRepositoryTest` |
| Account change never reuses cached data | `UsageRepositoryTest.otherAccountsDataIsNeverReused` |
| Notification thresholds, single alert per period, jitter-tolerant period key, confirmed reset | `ThresholdEvaluatorTest`, `UsageRepositoryTest.thresholdAlertsFireOncePerPeriod` |
| Settings persistence and defaults (notifications off, 20/10/0) | `SettingsRepositoryTest` |
| WorkManager scheduling (unique, interval change, retry naming, cancel) | `SyncSchedulerTest` |
| Widget sizes 2×2, 4×2, 4×3, 4×4+, light/dark/system, English/Czech, loading/signed-out/offline/stale states | `WidgetRenderTest`, `WidgetRenderCzechTest` |
| Localized text, spoken durations for TalkBack | `UsageTextEnglishTest`, `UsageTextCzechTest` |
| Log redaction, no secrets in `toString()` | `JwtAndRedactionTest` |

No test uses real credentials or contacts OpenAI. Fixtures under `app/src/test/resources/fixtures`
are fabricated, and network tests use MockWebServer on localhost.

## Instrumented tests (written, not run)

`app/src/androidTest/.../DeviceIntegrationTest.kt` exercises the real Android Keystore
(round trip, random IV, tamper detection, destroyed key) and checks that the widget is listed by
`AppWidgetManager`. Run them on a device with:

```bash
./gradlew connectedDebugAndroidTest
```

## Screenshots

`docs/screenshots/` contains renders of the dashboard (light/dark, English/Czech) and the widget
(2×2, 4×2, 4×3, 4×4, light/dark, English/Czech, weekly-only plan). They were produced by
Robolectric's native graphics in `ScreenshotTest`, because no emulator could run. They use
fabricated fixture data, not a real account. Fonts and corner clipping can differ slightly from
a real launcher.

## Independent review

Three separate reviews (security and authentication, Android lifecycle and synchronization, and
UI/accessibility/localization) read the code and screenshots. No critical or high-severity
security or lifecycle issue was found. All findings were fixed, including:

* sign-out made non-cancellable, with local wipe before revocation
* transient Keystore errors no longer delete credentials
* cache tagged with account ID; guarded `markUnauthorized`
* no transparent OkHttp retries of token refresh; secret-safe `toString()`
* network-free widget re-rendering so countdowns, "reset due" and "stale" stay correct offline
* unknown-duration windows reported as unavailable instead of "not in plan"
* jitter-tolerant notification de-duplication; separate retry work name; retry count fixed
* shared-allowance text removed from the dashboard; no empty bars for missing limits
* 44 dp widget refresh target, 48 dp settings rows, spoken durations for TalkBack, theme-safe
  wallpaper colors, Czech wording fixes

## What is **not** verified

| Item | Status |
|---|---|
| Live sign-in with a real ChatGPT account | **Not verified.** The default build has no OAuth client; see docs/API.md |
| Live `wham/usage` synchronization | **Not verified**, for the same reason |
| Behavior on a physical device or emulator, real launchers, Doze timing | **Not verified.** No Android runtime was available; Robolectric was used instead |
