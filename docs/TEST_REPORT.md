# Test report

| Check | Result |
|---|---|
| `./gradlew testDebugUnitTest` | ✅ 106 tests, 0 failures |
| `./gradlew lintDebug` | ✅ 0 issues |
| Instrumented tests on Android 17 (API 37) emulator, x86_64 | ✅ 7 tests |
| Instrumented tests on an Android 12 (API 31) phone (earlier build) | ✅ 5 tests |
| Live sign-in and usage sync through the Codex App Server (Android 12 phone) | ✅ verified |
| Manual refresh from the widget, widget-update background sync (Android 12 phone) | ✅ verified |

Instrumented tests (`app/src/androidTest`):

* `DeviceIntegrationTest`: Keystore round trip, tamper detection, destroyed key, widget offered
  in the picker.
* `WidgetResizeDeviceTest`: binds a real widget instance and resizes it to 2×1, 4×1, 2×2, 4×2,
  4×3, 5×3 and 4×4; every size must render without clipped, ellipsized or overlapping text.
* `NotificationDeviceTest`: reset channels (sound / silent), reset notification channel choice,
  ongoing status notification posted and cancellable.

Not verified on a device: a real backend-confirmed limit reset notification (unit-tested with
fabricated snapshots) and the minute countdown tick while signed in.

No test uses real credentials; fixtures contain fabricated values only.
