# Test report

| Check | Result |
|---|---|
| `./gradlew testDebugUnitTest` | ✅ 106 tests, 0 failures |
| `./gradlew lintDebug` | ✅ 0 issues |
| Instrumented tests on Android 17 (API 37) emulator, x86_64 | ✅ 7 tests |
| Instrumented tests on an Android 12 (API 31) phone (1.0.0 build) | ✅ 9 tests, including widget resize at 7 sizes and the reset-notification path |
| Live sign-in and usage sync through the Codex App Server (Android 12 phone) | ✅ verified |
| Manual refresh from the widget, widget-update background sync (Android 12 phone) | ✅ verified |
| Codex outbound hosts with the app's `config.toml` (official x86_64 build on Linux, logging proxy) | ✅ none before sign-in; `account/login/start` reaches only `auth.openai.com` |
| Production APK (app key) and AAB (upload key), `apksigner` / `jarsigner` / `aapt2` | ✅ verified; production APK installs on the Android 12 phone |
| Release signing dry run with throwaway keys (`scripts/release`) | ✅ APK signed with app key, AAB with upload key; APK built from the AAB and re-signed like Play App Signing has the same certificate as the GitHub APK |

Instrumented tests (`app/src/androidTest`):

* `DeviceIntegrationTest`: Keystore round trip, tamper detection, destroyed key, widget offered
  in the picker.
* `WidgetResizeDeviceTest`: binds a real widget instance and resizes it to 2×1, 4×1, 2×2, 4×2,
  4×3, 5×3 and 4×4; every size must render without clipped, ellipsized or overlapping text.
* `NotificationDeviceTest`: reset channels (sound / silent), reset notification channel choice,
  ongoing status notification posted and cancellable, and a confirmed reset (two fabricated
  snapshots: a new window period with lower usage) going through `ThresholdEvaluator` and the
  notifier to a posted notification on the sound channel, announced only once.

A reset reported by the real backend was not waited for; the same code path is exercised on the
device with fabricated snapshots.

No test uses real credentials; fixtures contain fabricated values only.
