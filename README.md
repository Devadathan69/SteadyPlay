# SteadyPlay

SteadyPlay helps players who find it difficult to hold a touchscreen joystick steady. **Open SteadyPlay and tap Play.** Practice offline in the range; setup is optional. The app processes only its own controls.

**Unified demo · 0.5.1-demo.** Build `:app:assembleDebug` for the finals APK.

## One-phone demo

1. **Play** opens the practice range. Move with your left thumb, swipe on the right to look, and steer through the doorway. Tap **Steering** if you want help: **Assist off** follows your thumb exactly, **Standard** smooths small wobbles without setup, and **Personalized** uses a fitted profile. **Strength** controls how much smoothing is applied.
2. **Set up steering** opens a guided 30-second exercise. Follow the ring with your left thumb, then tap **Use for this play session**. Return to **Play** holding the phone the same way. The shared profile stays in memory.
3. **More options** contains **Steering lab** for tests and **Rover course** for a five-gate driving game. If a setup has been shared, **Forget this session’s steering setup** removes it. The rover's separate saved profiles are managed in its **Device** menu.

### Optional controls

| Where | Option | What it does |
|---|---|---|
| Range | Set up grip | Fit the stick inside this game. Starting a new calibration clears this drive. |
| Range | Show paths / Hide paths | Toggle the map that compares steering modes. |
| Range | Restart drive / Replay drive | Start over, or watch the drive you just recorded. |
| Range | Save CSV | Export the movement recording as a spreadsheet file. |
| Lab | Precision trial | Follow a ten-second course, then compare how each mode handled the same input. |
| Lab | Calibrate / AutoTune | Teach the lab your grip, or try a short test to choose a strength for lab trials. |
| Lab → More tests and settings | Free practice / Live pair | Try the stick without a timer, or play the same task twice with different assistance. |
| Lab → More tests and settings | GripSync | Test whether a tap with your other thumb nudges the joystick. |
| Lab → Response and device settings | Performance / Sensors / TouchSense | Request a display speed, choose how often to sample phone motion, or turn vibration cues on or off. |
| Lab | Show live numbers / Show details | Reveal measurements during practice or the precision trial, or read a full result after a lab test. |

[Development notes](docs/Release-0.3.0.md) · [Team plan](docs/SteadyPlay-Implementation-Plan.md) · [Filter handoff](docs/Touch-Filter-Handoff.md) · [Game SDK preview](docs/SDK.md)

## Range Lab (two-app integration demo)

The separate [Range Lab project](RangeLab/README.md) is the optional external integration example. It includes a native SteadyPlay Companion, a Unity URP Android game and a signed-app session bridge. Use this build only when demonstrating two cooperating apps. Both builds use the same canonical steering core.

- [Build and install both apps](RangeLab/README.md#build-and-verify)
- [Device and replay QA](RangeLab/QA.md)
- [Asset credits](RangeLab/THIRD_PARTY_ASSETS.md)

## Try the rover

1. Pick the screen orientation and tap **Left hand** or **Right hand** to move the stick. Tap the course name to switch between **Switchback** and **Precision**. Both have five gates. Precision narrows the openings and shifts the last two.
2. Tap **Demo** for a scripted run on the selected course. It does not train a profile. Tap **Drive** to return to the controls.
3. Choose **Assist off** for Raw or tap it to select **One Euro**, the generic speed-adaptive filter. For personal steering, tap **Calibrate** and follow the gold ring for six five-second cues. Rest at center, hold up, right and left, then follow the slow and fast sweeps. Lift to pause. A successful on-device fit selects **Personalized**. A failed retry keeps the previous compatible profile.
4. Set assist strength before driving. Zero gives raw input. **Motion** is experimental and appears only after a qualifying sensor fit. It falls back to touch when readings are absent or unreliable.
5. Drag up through the first two gates, turn right and steer through three more to the dock. Lift to stop movement. While you play, the colored paths compare Raw, One Euro and (after calibration) Personalized using the same input. The white rover uses your selected mode and strength. **Device → Hide live paths** hides the overlay before a drive without stopping the comparison or logging.
6. The run clock continues up to 30 seconds. Finish or choose **Replay**, then use **Device → Save movement CSV…** to export the synchronized streams. **Replay → Compare results** shows the summary and offers the same export. **Reset** clears the drive. See `docs/Movement-CSV.md` for the CSV fields.

## Read the results

- Replay uses independent filters at **100% strength** on the same events, even if the live strength was lower. Raw is amber, One Euro lime, Personalized cyan and Motion coral. A profile adds the personal lane. Motion appears only if it changes a sample. Gate markers on the map follow Raw.
- The moving plot shows two seconds of horizontal steering. At the end, dashed lines mark Raw's halfway crossings on the two-axis plot. Tap **Compare results** for each lane's gate counts, dock time, hold wobble and signed turn delay relative to Raw. Use **Copy summary as CSV** to copy the figures. A lane that runs out of recording before docking is incomplete. Check pending gates as well as misses.
- Wobble is the root mean square distance from each hold's mean in stick radii. Delay compares sustained halfway crossings of the same turn. A positive delay means later steering. Demo cues are scripted. Player holds and turns are estimated from raw input, so inspect coverage and matched turns. **N/A** means insufficient evidence. Dock time and display latency measure different things.
- **Device** shows fit quality and a report from the last measured contact or drive. Compare observed display mode, drawn FPS, frame intervals, inference, sensor pairing and event-to-draw timing. **Copy device report** retains the figures on the clipboard. Event-to-draw is a software estimate and excludes physical screen response.

## Check display performance

From the ready screen, open **Device** and request 60 Hz or the highest same-resolution refresh rate. Android may override the request. Reopen **Device** and tap **Run 90 s display check**. A two-lane scripted Switchback loop warms up for 30 seconds and measures drawing for 60 seconds. **Stop** cancels it. Use **Copy display check** after each completed run.

Repeat three times per mode in alternating order under comparable conditions. If the fastest request is unstable, try an intermediate rate when offered for the session. The target is at least 95% of requested FPS and a p95 frame interval below 1.5 frame periods. Test touch, sensor pairing and inference separately in live drives.

## Profiles and privacy

Hand, course and the 60 Hz or highest-rate preference persist locally. Touch profiles default to session only. On a personal device, **Device** offers **Remember profiles on this phone**. After confirmation the app saves fitted touch parameters separately for each hand and display rotation in private storage. A matching profile can reload when you return. Use **Delete current profile** for one slot or **Turn off saving and erase profiles** for all slots. The bounded gameplay log stays in memory until you choose to export processed stick positions, simulation coordinates and metrics. Calibration samples, touchscreen coordinates, sensor readings and experimental motion coefficients are not in the CSV. Keep profile saving off on shared and competition phones. Export only when appropriate for the device and participant.

## Evidence so far

In 29 held-out joystick simulations derived from touchscreen drawings, the current Personalized filter slightly reduced median hold wobble vs the previous live filter (0.014486 → 0.014428), but slow-tracking error increased (0.034691 → 0.035138). Both matched Raw's scripted turn timing. The current filter was 20.1% lower than tuned One Euro on median wobble, but that bootstrap interval includes no improvement. Every mode cleared all 145 gates. See `docs/Replay-Benchmark.md` for details. These simulations do not establish player benefit, sensor benefit or iQOO performance.

See [simulation provenance](docs/Touch-Replay-Method.md), [auxiliary data and licenses](docs/External-Data.md) and the [earlier Xiaomi 15 report for v0.1.2](docs/Xiaomi-15-QA.md).

## Build and check

Use JDK 17, the Android SDK platform 36, Build Tools 36.0.0 and platform-tools. Point Android Studio at the SDK or set `ANDROID_HOME`. The wrapper uses Gradle 9.4.1, Android Gradle Plugin 9.1.1 and Kotlin 2.2.20. The first build requires dependency downloads unless they are cached. Minimum Android version is 8.0 (API 26).

```powershell
.\gradlew.bat :core:check :app:assembleDebug :app:lintDebug
```

On macOS or Linux, use `sh gradlew :core:check :app:assembleDebug :app:lintDebug`. `:core:check` includes `verifyCore` and `verifyFilters`. The APK is under `app/build/outputs/apk/debug/app-debug.apk`. The application ID is `dev.steadyplay`.

For command-line builds on Windows, set `JAVA_HOME` to your JDK 17 directory and `ANDROID_HOME` to your Android SDK directory. Add `%JAVA_HOME%\bin` and `%ANDROID_HOME%\platform-tools` to `PATH`.

Connect one authorized Android development device, then install and launch the app.

```powershell
adb devices
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n dev.steadyplay/.HomeActivity
```

The debug APK is for testing. Use the same development signing key when installing updates over an existing build. If Android reports a signature conflict, use a separate test device or uninstall the old build only if its local data can be lost. Never put signing keys, player data or local SDK paths in source control.

## Integration

The [SDK preview](docs/SDK.md) includes a Kotlin controller and an Android Unity example for games you develop. It needs host-game testing. Supporting unrelated installed games would require an OEM integration.

Android passes the active pointer's historical and current positions to `MainActivity.onSample`. Pair sensors before converting uptime to run-relative milliseconds. Only calibration removes lift gaps. Each replay lane owns a fresh filter. Frame previews leave measured history intact. Use `newLiveFilter(profile)` for current gameplay and matching replay. The earlier `newFilter(profile)` remains the frozen V2 benchmark path. See the [input contract](core/src/main/kotlin/dev/steadyplay/input/Input.kt) and [filter handoff](docs/Touch-Filter-Handoff.md).

## Verification

The [JVM checks](checks/Verify.kt) cover course physics, the 7,020 ms clean Switchback reference, frame cadence, batched delivery, cancellation, zero assist, calibration, Precision, replay analysis, slow corrections, the controller adapter, display trial timing and simulated sensor conditions. Android input, rendering, storage, sensor behavior and actual refresh rates need device checks.

### Manual smoke test

1. Launch in airplane mode. With no profile, play **Demo** on Switchback. Check both lanes finish and pass all five gates. Repeat on Precision and check the two shifted openings. Tap **Restart**, compare scores, then **Drive**.
2. Drive with one finger, add a second and lift the first. Verify movement stops. Try zero and full strength on separate runs. Replay a drive twice and compare the gate counts and copied summaries. Background the app mid-drive and return to a cleared run.
3. Lift during calibration and check progress pauses. Finish all six prompts, then cancel a recalibration and confirm the previous profile remains available. Drive with three live paths, save a movement CSV, and check for three rows per event with the same `event_index` and `elapsed_ms`. Replay the drive and inspect the personal lane. A braced phone may yield touch only.
4. On a personal test device, check session-only rotation, opt-in saving, relaunch, opposite hand, reverse orientation, return to the matching slot and both deletion options using disposable test profiles. Verify the old profile cannot return after deletion.
5. Run the [display checks](#check-display-performance) and compare live drives at the same requested rates. Keep the device, build and test conditions with the measurements.

### On-device checks

On Windows, after building both APKs, use `.\tools\Test-SteadyPlay.ps1 -RunChecks` to install, run the checks and reopen the app. The [test guide](docs/Release-0.3.0.md) covers the expected outcomes, local build results and separate display measurements. The individual ADB commands below provide the same checks.

The v0.3.0 debug runner launches with isolated QA preferences and profile files. It leaves player preferences and saved profiles untouched. It checks profile storage and sends synthetic touch events inside SteadyPlay to exercise controls, pointer ownership, rendering, scoring, calibration and replay. The runner starts a fresh activity, so finish any unsaved session first. Synthetic input cannot measure a person's tremor or physical touch latency.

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
