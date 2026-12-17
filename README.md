# SteadyPlay

A native Android experiment in stabilizing a virtual joystick while preserving deliberate turns. The demo is an original rover course. It only handles touches inside this app.

[Team implementation plan](docs/SteadyPlay-Implementation-Plan.md) · [Pure Kotlin input contract](core/src/main/kotlin/dev/steadyplay/input/Input.kt) · [Checks](checks/Verify.kt)

## What works in this increment

- Drag a single joystick through two entry gates, turn right, cross three more and reach the dock. Lift to stop. A live run has a 30-second limit.
- Tap **Assist off** before starting to enable a provisional One Euro filter. Set its strength before the run. **Reset** unlocks the controls.
- Tap **Demo** from the ready state for a simulated trace. After a live run, tap **Replay** for your own in-memory trace. Raw is amber and the full-strength One Euro reference is lime. The moving plot shows two seconds of horizontal input. At the end it switches to the full horizontal (X) and vertical (Y) history. The times above the plots are dock arrival times. DNF means the rover did not reach the dock during the trace. Gate symbols in this overlay refer to the raw lane. Each row has its own pass and miss counts.
- Tap **Calibrate** to capture six five-second cues. Follow the gold target. Lift to pause. Insufficient coverage prompts a retry. The last successful capture is in memory only.

There is no trained player model yet. Calibration has no effect on the current filter. Sensor capture, the personalized modes, formal benchmarking and player testing are upcoming. The tutorial illustrates replay and is excluded from evaluation. No evidence of benefit or specific device performance is claimed.

## Build and check

Use JDK 17, the Android SDK platform 36, Build Tools 36.0.0 and platform-tools. Point Android Studio at the SDK or set `ANDROID_HOME`. The wrapper uses Gradle 9.4.1, Android Gradle Plugin 9.1.1 and Kotlin 2.2.20. The first build requires dependency downloads unless they are cached. Minimum Android version is 8.0 (API 26).

```powershell
.\gradlew.bat :core:verifyCore :app:assembleDebug :app:lintDebug
```

On macOS or Linux, use `sh gradlew :core:verifyCore :app:assembleDebug :app:lintDebug`. The APK is under `app/build/outputs/apk/debug/app-debug.apk`. The application ID is `dev.steadyplay`.

For command-line builds on Windows, set `JAVA_HOME` to your JDK 17 directory and `ANDROID_HOME` to your Android SDK directory. Add `%JAVA_HOME%\bin` and `%ANDROID_HOME%\platform-tools` to `PATH`.

With a single authorized Android development device connected, the install and launch commands are

```powershell
adb devices
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n dev.steadyplay/.MainActivity
```

The debug APK is for testing. Use the same development signing key when installing updates over an existing build. Never put signing keys, player data or local SDK paths in source control.

## Integration

| Owner | Start here | Next deliverable |
|---|---|---|
| Devadathan M R | `app/src/main/java/dev/steadyplay/` and `core/src/main/kotlin/dev/steadyplay/course/` | Integrate the trainer and motion source, show the four-way report and retest on both target phones. |
| Mathew Joseph | `core/src/main/kotlin/dev/steadyplay/input/` and a new sibling `filter/` package | Turn labelled calibration data into a versioned profile. Provide independent touch and motion filter instances and a quality result. |
| Mathew P Hans | New `capture/` and `performance/` packages in the app plus `benchmark/` in core | Resolve sensor data at touch uptime, then supply paired fixtures, per-mode reports and real frame measurements. |

The app sends the active pointer's historical and current positions to `MainActivity.onSample`. Look up sensor data **before** replacing Android uptime with run-relative time. `Sample.ms` is milliseconds since the first contact, with lift gaps removed for calibration only. `Motion?` defaults to null. Each replay `Lane` owns its own `SteeringFilter`. The state after the last real event is authoritative. `preview` projects without consuming future events. Do not train on course results or use upcoming gates to steer.

The reference uses a shared two-axis speed, minimum cutoff 1.4 Hz, beta 2 and derivative cutoff 1 Hz. To avoid a frozen output after sparse Android events, it continues settling after a 16 ms gap. The idle rule is a prototype extension. Tune and document it on development data before comparison. Replays always run the full-strength baseline regardless of the live slider.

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
