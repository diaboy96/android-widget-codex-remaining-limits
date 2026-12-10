# Architecture

Single Gradle module (`:app`), package `app.codexusage`, organized by responsibility. Dependencies
are wired by hand in `AppContainer`; there is no DI framework.

```
app.codexusage
├── CodexUsageApp, AppContainer   process entry point and dependency container
├── core/        Clock, log redaction
├── security/    SecretCipher: AES-256-GCM with an Android Keystore key
├── auth/        AuthConfig, AuthApi (auth.openai.com), AuthManager (session + refresh),
│                DeviceLoginController (device authorization state machine),
│                EncryptedFileTokenStore, Jwt claims
├── network/     OkHttp client factory, host policy, error classification, Retry-After
├── usage/       domain: UsageParser, UsageSnapshot, WindowKind, LimitState, Countdown,
│                PercentFormat, UsageLevel, PlanNames, DotDetector
├── data/        UsageApi (chatgpt.com), UsageRepository, CachedState (DataStore),
│                SettingsRepository (Preferences DataStore)
├── sync/        SyncWorker, SyncScheduler (WorkManager)
├── notify/      ThresholdEvaluator (pure), UsageNotifier
├── widget/      WidgetPresenter (pure), WidgetLayout, WidgetPalette, UsageWidget (Glance)
└── ui/          MainActivity, MainViewModel, navigation, screens, theme, UsageText
```

## Data flow

```
 WorkManager ──► SyncWorker ─┐
 Widget refresh ─► SyncScheduler.syncNow ─┘
 App (open / pull / button) ──────────────► UsageRepository.refresh(trigger)
                                               │  dedup: one in-flight Deferred
                                               │  gates: freshness, Retry-After
                                               ▼
                         AuthManager.credentials()  ──(mutex)──► AuthApi.refresh
                                               ▼
                         UsageApi.fetch ──► UsageParser ──► UsageSnapshot
                                               ▼
                    CachedState (DataStore): snapshot + SyncStatus + NotificationState
                         │                                  │
                         ▼                                  ▼
        ThresholdEvaluator ─► UsageNotifier        DisplayRefresher ─► UsageWidget.updateAll
                         │
                         ▼
        StateFlows ─► MainViewModel ─► Compose screens
```

* **Single source of truth.** `CachedState` holds the last valid snapshot, the last sync status
  and the notification de-duplication state. Every failure updates only `SyncStatus`, so valid
  data is never replaced by an error or an estimate.
* **Pure presentation.** `WidgetPresenter` turns `CachedState`, `AuthState`, `AppSettings` and the
  current time into a `WidgetModel` (percentages, levels, countdowns, states). The widget and the
  dashboard both use it, and it is unit tested without Android.
* **No network in rendering.** `UsageWidget.provideGlance` reads DataStore and StateFlows only. The
  refresh button enqueues a WorkManager job.

## Concurrency

| Concern | Mechanism |
|---|---|
| Overlapping syncs | `UsageRepository` keeps one in-flight `Deferred`; concurrent callers await it |
| Duplicate background jobs | Unique work names (`usage-sync-periodic` KEEP/UPDATE, `usage-sync-now` KEEP) |
| Concurrent token refresh | `AuthManager` mutex around read, refresh and write; rejected-token check prevents a second refresh |
| Sign-out / sign-in vs. running sync | `UsageRepository.clear()` cancels the in-flight sync and resets the cache under the same lock; sign-in and sign-out run under `NonCancellable` |
| Refresh token rotation | Whole session written to a temp file, fsynced, atomically renamed |
| Request frequency | Manual: at most once per 20 s; app open: once per interval; periodic: ≥ 15 min; Retry-After gate |

## Background synchronization

* `SyncScheduler.schedulePeriodic` enqueues unique periodic work (15/30/60/120 min) with a
  `CONNECTED` network constraint and exponential backoff (60 s base). WorkManager persists it
  across reboots and process death; no boot receiver of our own is needed.
* `SyncWorker` maps results: success or permanent failures → `success()`, transient failures →
  `retry()` (up to 3 attempts), 429 with Retry-After → a delayed one-time job.
* Doze and app-standby buckets can delay work. The app never uses exact alarms, foreground
  services or wake locks.
* `WidgetRenderWorker` re-renders widgets from the cache **without network access** at the next
  reset time, the moment data turns stale, or after 30 minutes at most. Countdowns, "reset due"
  and "stale" labels therefore stay correct while syncs are deferred (offline, Doze).
* Delayed Retry-After jobs use their own unique name, so a pending retry never swallows a manual
  refresh. Periodic work is cancelled when the session expires and rescheduled on sign-in.

## Widget

* `SizeMode.Exact` so that progress bars can be drawn with precise widths on every API level
  (Glance's progress indicator ignores custom colors before Android 12). Before Android 12 the
  rounded background comes from a shape drawable, because Glance cannot round corners there.
* The layout is chosen from the effective height (size ÷ font scale), so large text switches to
  a less detailed layout instead of clipping. The refresh button is drawn as an overlay with a
  44 dp touch target that takes no layout space.
* Layouts by actual size: compact (< 180 dp wide), horizontal (< 150 dp high), detailed
  (< 240 dp high, default 4×3), large (additional buckets when enabled).
* Colors: semantic green / amber / red / gray from the displayed percentage; a status word
  ("Low", "Exhausted") and the number itself carry the same meaning for color-blind users and
  screen readers. Each limit has a combined content description.
* Theme: system (day/night color providers), forced light or dark, or wallpaper colors on
  Android 12+.

## Storage

| Data | Location | Protection |
|---|---|---|
| Tokens, account email, plan | `noBackupFilesDir/secure/session.bin` | AES-256-GCM, Keystore key, no backup |
| Usage snapshot, sync status | `noBackupFilesDir/datastore/usage_cache.json` | private, no backup, corruption → reset |
| Settings | `noBackupFilesDir/datastore/settings.preferences_pb` | private, no backup |

## Testing

JVM unit tests (JUnit 4, kotlinx-coroutines-test, MockWebServer) cover the domain, networking,
auth and repository layers. Robolectric tests cover localized text, WorkManager scheduling and
Glance widget composition at several sizes, themes and locales. See `docs/TEST_REPORT.md`.
