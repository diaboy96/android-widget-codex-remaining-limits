# Test report

## 1.0.1

| Check | Result |
|---|---|
| JVM and Robolectric regression suite | 110 passed, including compact countdowns on APIs 26, 31 and 34 and notification layouts at font scales 1.0 and 1.3 on API 31. |
| Debug lint | 0 errors and 0 warnings. |
| Android 17 (API 37), Pixel launcher | 9 instrumented tests passed. The picker rendered both example bars. A bound widget rendered at eight sizes with populated limits and no clipped, ellipsized or overlapping text. |
| Android 12 (API 31), AOSP emulator | 9 instrumented tests passed with demo usage data. Visually checked the launcher picker and both notification sizes at font scales 1.0 and 1.3. |
| Release upgrade | Installed the production 1.0.0 APK on an API 37 emulator with ARM translation, updated in place to the production 1.0.1 APK, and launched it. The original installation timestamp was preserved. |
| Production artifacts | APK signer matched 1.0.0. AAB signature matched the existing upload certificate. Bundle validation and both SHA-256 checksums passed. Both manifests declare app.codexusage, version 1.0.1, code 2. |
| Live countdown and notification shade, API 37 | The 2×2 widget displayed both countdowns. The 5-hour countdown advanced while its last successful sync time stayed fixed. Both percentages fit in the collapsed shade and both countdowns and bars fit when expanded at font scales 1.0 and 1.3. |
| Confirmed reset alerts | The 5-hour and weekly alerts both remained posted after a display refresh. Test cleanup now removes both alerts. |
| Play graphics | All eight PNGs were regenerated from the launcher artwork and emulator demo data, visually reviewed, and checked for the expected dimensions. |

## 1.0.0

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
