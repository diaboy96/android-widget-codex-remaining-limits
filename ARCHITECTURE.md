# Architecture

Single Gradle module (`:app`), package `app.codexusage`, dependencies wired by hand in
`AppContainer`.

```
app.codexusage
├── CodexUsageApp, AppContainer   process entry point, dependency container, display refresh
├── codex/       CodexRuntime (runs the bundled App Server, encrypts auth.json at rest),
│                AppServerProcess (JSON-RPC over stdio), CodexAccountService (sign-in, account,
│                rate limits, sign-out), RateLimitsMapper, LocalConnectProxy, CaBundle
├── auth/        AuthState, LoginState and related models
├── security/    SecretCipher: AES-256-GCM with an Android Keystore key
├── usage/       domain: UsageSnapshot, WindowKind, LimitState, Countdown, PercentFormat, …
├── data/        UsageRepository (sync, dedup, cache), CachedState (DataStore), SettingsRepository
├── sync/        SyncWorker + SyncScheduler (WorkManager), CountdownTicker (minute tick)
├── notify/      ThresholdEvaluator (pure), UsageNotifier (alerts, reset, ongoing status)
├── widget/      WidgetPresenter (pure), WidgetLayout, WidgetPalette, UsageWidget (Glance)
└── ui/          MainActivity, screens (dashboard, sign-in, settings), theme, UsageText
```

## Data flow

```
 WorkManager (15–120 min) ─┐
 Widget update (30 min) ───┤
 Widget / app refresh ─────┼─► UsageRepository.refresh(trigger)   (one in-flight sync, freshness gates)
 Reset time passed (tick) ─┘            │
                                        ▼
               CodexAccountService ─► CodexRuntime.session { App Server }
                 account/read, account/rateLimits/read   (Codex refreshes its own tokens)
                                        ▼
                    CachedState: snapshot + sync status + notification state
                        │                         │
                        ▼                         ▼
          ThresholdEvaluator ─► UsageNotifier     refreshDisplays(): widgets, status notification,
          (low / exhausted / confirmed reset)     arm CountdownTicker
```

* **Single source of truth:** failures only update the sync status; the last valid snapshot is
  kept and never replaced by estimates.
* **No network in rendering:** widgets and the status notification render cached data. The
  minute tick (non-waking alarm) only re-renders; when a reset time passes it asks the backend
  to confirm (at most every 2 minutes) instead of assuming a reset.
* **Reset alerts** fire only when the backend reports a later window period with lower usage,
  once per period (stored in `NotificationState.notifiedResets`), on a sound or silent channel.

## Background execution

WorkManager periodic work (network constraint, exponential backoff, Retry-After honored) is the
main schedule and is re-registered on every process start. Some vendor systems (e.g. MIUI without
"Autostart") block WorkManager jobs; the widget's 30-minute system update also triggers a sync,
so data stays fresh there. No exact alarms, foreground services or wake locks.

## Widget

`SizeMode.Exact`; layout chosen from the effective size (size ÷ font scale): row (1 cell high),
compact (2×2), horizontal (4×2), detailed (4×3), large (4×4+ with optional extra buckets). When
height is tight, the header carries sync time and plan instead of the title and footer.

## Testing

* JVM/Robolectric unit tests: parsing, App Server mapping, classification, countdowns/DST,
  notification thresholds and reset de-duplication, settings, scheduling, widget rendering.
* Instrumented tests (`app/src/androidTest`): Keystore encryption, widget in picker, widget
  resizing through the real AppWidget framework (no clipping/overlap at 7 sizes), notification
  channels, reset and ongoing notifications. Run them on an emulator built with
  `-PcodexUsage.includeX86_64=true`.
