# Smart HUD — Offline Navigation HUD for Android (هدآپ هوشمند)

Native Kotlin app. Phone on the dashboard → huge arrow reflected on the windshield.
Everything runs on-device. **No INTERNET permission** (explicitly removed in the manifest).

## وضعیت صادقانه / Honest status
- This source was written without access to Gradle, the Android SDK or a network. **It has not been compiled, the unit tests have not been run, and it has not been tested on a device or with any real navigation app.** Expect to fix a few compile errors on the first build.
- No APK is included. Build it with the GitHub Actions workflow (below) or Android Studio.

## Build
**GitHub Actions (no PC needed):** push this folder to a GitHub repo → Actions → "Build APK" → download artifact `NavHUD-apk` (debug + release APK; release is signed with the debug key). Unit tests run in a separate step that does not block the APK; report is uploaded as `unit-test-report`.

**Locally:** JDK 17, Android SDK 34, Gradle 8.7:
```
gradle assembleDebug assembleRelease testDebugUnitTest
```
Stack: AGP 8.5.2, Kotlin 1.9.24, compileSdk/targetSdk 34, **minSdk 26** (Android 8.0: foreground-service + notification-channel baseline, ~97% of devices). Offline voice needs Android 13+.

## Install & first run
1. Install the APK (allow "unknown sources").
2. Settings → grant: **Accessibility**, **Notification access**, Microphone, Notifications (and Location only if you want speed).
   Android 13+ blocks both special accesses for sideloaded apps: App info → ⋮ → **Allow restricted settings**, then retry.
3. Settings → Battery optimization → Unrestricted (recommended).
4. Main screen → **START HUD**. Android asks for screen-capture consent each time (choose *Entire screen*) — optional, only for OCR.
5. Leave the HUD open; start navigation in any supported app. Back gesture or the notification's *Stop* ends the HUD.

## Sources (all independent, merged by `NavigationEngine`)
| Source | Works when | Notes |
|---|---|---|
| Notification listener | nav app posts a navigation notification (Google Maps, Waze, Organic Maps…) | **Primary source while the HUD is full-screen.** Distance only if the notification contains it. |
| Accessibility | the nav app window is *visible* (split-screen, floating/PiP window) | Android does not deliver content events from fully hidden apps. Generic text walk + per-package adapters (`AdapterRegistry`). |
| Screen OCR | nav app visible on screen (split-screen) | MediaProjection + bundled ML Kit **Latin** OCR. Paused while the HUD itself is full-screen (it would only see the HUD). Arrow *icons* are not recognized, only text/arrow glyphs. |
| Voice | Android 13+ with an on-device speech model for the chosen language | Uses `createOnDeviceSpeechRecognizer` only. **Never falls back to the cloud.** If no offline model exists the source shows "unavailable". Download offline languages in the system speech-service settings. Audio is not recorded or stored by the app. |

Known nav package list: `KnownNavApps.PACKAGES` (extend freely). Unknown apps are ignored unless they post a notification with category *navigation*.

## Languages
- Phrase dictionary (text from notifications/accessibility/OCR/voice): **fa, en, ar, tr, ru, az** (unit tests included).
- OCR: Latin script only (en/tr/az + digits). **Persian/Arabic/Russian OCR is NOT included** (ML Kit's bundled model has no such scripts); those languages work through notification, accessibility and voice.
- Voice: whatever on-device models your phone has. No model files are bundled.
- App UI: Persian / English.

## Engine behaviour (see `engine/NavigationEngine.kt`)
- Rejects stale (>8 s), out-of-order and low-confidence results; weighs source reliability; multi-source agreement raises confidence; anti-flicker window 700 ms; a weaker source cannot flip a fresh stronger one.
- Heartbeats (periodic re-reads of an unchanged notification/screen) only keep a maneuver alive, never change it.
- Flash at exactly 3 Hz **only** when a real distance ≤ 50 m is known. Unknown distance → steady arrow. STRAIGHT never flashes.
- Passing a maneuver: previous arrow keeps flashing ≤ 5 s unless the next maneuver is ≤ 50 m (instant switch); then black.
- ENDED / GPS_LOST / no instruction / expired → pure black. Never a default arrow.
- Roundabout: dedicated ring renderer. Exit direction is drawn only if the text states left/right/straight; otherwise just the circular path. Exit number kept internally, shown only if enabled.
- U-turn with no side stated defaults to LEFT (right-hand traffic) with reduced confidence.
- `APP_CLOSED` cannot be detected reliably from other apps on Android; a removed navigation notification is reported as ENDED after 2 s.
- Mirror flips only the final canvas; commands are never reversed.
- Brightness: window-level 1.0 while the HUD is open (no WRITE_SETTINGS); the system value is restored on exit. Some devices may still cap brightness.

## Debug screen
Settings → *Debug / simulator*: sends synthetic results (any command, distance, source, scenarios for 50 m flashing, hold, conflicts, stale data, statuses) through the same manager as the real sources, with a live preview and log. Not reachable from the HUD.

## Tests (`app/src/test`)
Phrase dictionary (6 languages, statuses, distances), engine (all commands, flashing threshold, duplicates, stale, out-of-order, conflicts, GPS loss, ended, 5 s hold, next ≤ 50 m, heartbeat), HUD math (3 Hz clock, mirror, arrow fit in portrait/landscape, color palette). Orientation is covered only at the layout-math level; the Activity uses `fullSensor` + `configChanges`, not tested on device.

## Privacy
No network. Screens are processed in memory and discarded. No audio is saved. The diagnostic log is an in-memory list of recognition outcomes (no transcripts, no images).
