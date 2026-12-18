# SteadyPlay

A native Android experiment in stabilizing a virtual joystick while preserving deliberate turns. The demo is an original rover course. It only handles touches inside this app.

[Team implementation plan](docs/SteadyPlay-Implementation-Plan.md) · [Pure Kotlin input contract](core/src/main/kotlin/dev/steadyplay/input/Input.kt) · [Checks](checks/Verify.kt)

## Install the Android prototype

Download the signed APK for Android 8.0 or newer from https://github.com/Devadathan69/SteadyPlay/releases/latest. If Android reports a signature conflict with a debug build, uninstall that build first. Uninstalling clears its local data.

Choose your orientation, tap **Calibrate** and follow all six prompts. A successful fit selects **Personalized** automatically. Drive with nonzero strength, then tap **Replay** to compare your recorded input with Raw and One Euro. Calibration is local to this session; **Demo** alone does not train a model.

## Personalized steering and device measurements

- Drag a single joystick through two entry gates, turn right, cross three more and reach the dock. Lift to stop. A live run has a 30-second limit.
- Tap **Assist off** before starting to select One Euro. After fitting, the mode button also offers Personalized and, only after a qualifying motion fit, experimental Motion. Set strength before the run. **Reset** unlocks the controls.
- **Calibrate** records six five-second contact cues. Follow the gold ring; lift to pause. Fitting runs locally on a worker thread. A retry preserves any prior working profile. **Device** shows fit quality and a delete action. The UI uses session memory; rotation can clear it. Use synthetic or nonpersonal data on competition phones.
- **Demo** replays a tutorial. **Replay** after driving uses the recorded events, independent full-strength filters and a shared end time. Raw is amber, One Euro lime, personalized touch cyan and experimental motion coral. Motion is only shown if at least one output changes. The moving plot shows two seconds of horizontal input, then full X/Y history. Times are dock arrivals. DNF means no arrival before the trace ended; a live finish can truncate other lanes. Gate symbols refer to Raw.
- **Device** switches between the closest supported mode to 60 Hz and the highest same-resolution mode. After a run inspect observed display rate, unique draws, frame timing, software event-to-draw proxy, inference and sensor coverage. The OS can ignore a request. No iQOO refresh rate or physical latency is assumed.

In 29 held-out **simulations derived from touchscreen drawings**, median hold RMS was 0.014233 for V2 vs 0.018048 for tuned One Euro. Seven replays got worse, the bootstrap interval includes no advantage, and a shared profile and disabled classifier performed similarly overall. These are engineering tests, not patient gameplay, user benefit or iQOO results. See `docs/Replay-Benchmark.md` for the protocol, exact commands and limitations, `docs/Touch-Replay-Method.md` for source attribution and `docs/External-Data.md` for motion coverage and licenses.

## Build and check

Use JDK 17, the Android SDK platform 36, Build Tools 36.0.0 and platform-tools. Point Android Studio at the SDK or set `ANDROID_HOME`. The wrapper uses Gradle 9.4.1, Android Gradle Plugin 9.1.1 and Kotlin 2.2.20. The first build requires dependency downloads unless they are cached. Minimum Android version is 8.0 (API 26).

```powershell
.\gradlew.bat :core:check :app:assembleDebug :app:lintDebug
```

On macOS or Linux, use `sh gradlew :core:check :app:assembleDebug :app:lintDebug`. `:core:check` includes `verifyCore` and `verifyFilters`. The APK is under `app/build/outputs/apk/debug/app-debug.apk`. The application ID is `dev.steadyplay`.

For command-line builds on Windows, set `JAVA_HOME` to your JDK 17 directory and `ANDROID_HOME` to your Android SDK directory. Add `%JAVA_HOME%\bin` and `%ANDROID_HOME%\platform-tools` to `PATH`.

With a single authorized Android development device connected, the install and launch commands are

```powershell
adb devices
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n dev.steadyplay/.MainActivity
```

The debug APK is for testing. Use the same development signing key when installing updates over an existing build. Never put signing keys, player data or local SDK paths in source control.

## Integration

The app sends the active pointer's historical and current positions to `MainActivity.onSample`. Look up sensor data **before** replacing Android uptime with run-relative time. `Sample.ms` is milliseconds since the first contact, with lift gaps removed for calibration only. `Motion?` defaults to null. Each replay `Lane` owns its own `SteeringFilter`. The state after the last real event is authoritative. `preview` projects without consuming future events. Do not train on course results or use upcoming gates to steer.

The tuned reference uses a shared two-axis speed, minimum cutoff 0.8 Hz, beta 1 and derivative cutoff 2 Hz. It continues settling after a 16 ms gap. `fit` trains the touch classifier; `newFilter(profile)` supplies a fresh V2 filter. `fitMotion` can reject a session; `withMotion` keeps a warm touch path and requires fresh, predictive motion. See `docs/Touch-Filter-Handoff.md`.

## Verification

The dependency-free JVM checks exercise gate crossings, boundary conditions, a known 7,020 ms finish, frame-cadence invariance, batched delivery, cancellation, saturation, stable replay duration, quiet holds, zero assist and calibration coverage. A passed JVM run does not validate Android touch handling, rendering, sensors or refresh behavior.

For the first device smoke test, launch in airplane mode and use **Demo**. Both tutorial lanes should reach the dock and pass five gates. Then try a real drag, add a second finger, lift the first and check for residual movement. Replay twice and compare scores. Check lift-to-pause during calibration. Background the app and return. The previous drive is cleared. Rotation recreates the activity and clears session state, so choose orientation before calibration.

### On-device checks

The framework instrumentation runner uses synthetic touch events inside SteadyPlay. It checks the Android controls, pointer ownership, rendering, gate counts and calibration on a real device. It also replays the same drive at each reference setting. It does not measure a person's tremor or physical touch latency.

With one unlocked Android test device connected, run these in PowerShell. The runner starts a new SteadyPlay session and rotates its activity. Keep the app in the foreground until it prints `STEADYPLAY_PASS` or a failure with the test stage.

```powershell
.\gradlew.bat :core:check :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb install -r -t .\app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb shell am instrument -w dev.steadyplay.test/dev.steadyplay.qa.SmokeRunner
```

Test-only app screenshots go to `cache/steadyplay-qa` under the debug app. A test run has no network dependency. After testing, the temporary test package can be removed with `adb uninstall dev.steadyplay.test`. The regular SteadyPlay app remains installed.

## Attribution

The team wrote the course and filter implementation for SteadyPlay. The speed-adaptive reference is based on [Casiez, Roussel and Vogel, CHI 2012](https://gery.casiez.net/1euro/). Build tooling uses [Gradle](https://github.com/gradle/gradle/blob/master/LICENSE), the [Android Gradle Plugin](https://developer.android.com/build) and [Kotlin](https://github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt). The wrapper was generated by Gradle. The app has no external art, analytics SDK or online service.
