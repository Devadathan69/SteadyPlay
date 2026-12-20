# SteadyPlay Lab · iQOO 16

Open **SteadyPlay → More options → Steering lab** for tests, or **Set up steering** on the home screen for calibration alone. The lab runs inside the `dev.steadyplay` app and processes only its own controls. The optional game adapter is documented in `ultra/README.md`.

## Build and install

Use JDK 17 and Android SDK 36. Set `ANDROID_HOME` or `sdk.dir` as in the Android prototype. Choose your own device serial from `adb devices`.

```sh
sh gradlew :core:check :app:assembleDebug
adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" shell am start -n dev.steadyplay/.HomeActivity
```

The library's instrumentation is separate from the player APK. To exercise calibration, validation, two-finger input, replay, live pairs and interruption on a dedicated test device:

```sh
sh gradlew :lab:assembleDebugAndroidTest
adb -s "$SERIAL" install -r -t lab/build/outputs/apk/androidTest/debug/lab-debug-androidTest.apk
adb -s "$SERIAL" shell am instrument -w dev.steadyplay.iqoolab.test/dev.steadyplay.iqoolab.LabChecks
```

Expect `LAB_PASS`. Synthetic input tests routing and scoring, not the hardware or a player's performance.

## Demo sequence

1. Open **More tests and settings → Response and device settings**. Cycle Performance to Ultra. Start **Free practice**. Use the left stick; cyan is raw and lime is the selected response. Tap **Show live numbers** for measurements. Finish to review or copy the report.
2. **Calibrate** for 30 contact seconds, including the slow and fast sweeps. Lift to pause. Use the same grip for later tasks. A successful fit selects Personal. The CPU intent experiment is reported separately from steering; it compares a temporal CNN with a logistic baseline on withheld cue tails. Cue agreement measures this recording only.
3. **AutoTune** uses another 9.6 seconds. Follow three repetitions of up, a small right nudge, then a right turn. Keep contact. Raw must demonstrate all corrections. A candidate needs at least two repeat wins, ≥10% and ≥0.002 absolute spread reduction, ≤35 ms added delay and bounded tracking error. Motion must also outperform touch at the same strength. Raw can win. An invalid run keeps the previous setting.
4. **GripSync**: hold up, then use the other thumb for about 12 separate pad taps. Allow at least 250 ms between taps. The model needs a consistent, small, motion-supported displacement, including on three withheld usable taps. It is a separate selectable response; select it in settings for live practice. Missing sensors or no measurable disturbance are valid reasons to skip it.
5. **Precision trial**: keep the stick up, manually tap during the cue, nudge and turn. **Compare paths** overlays one response at a time against the same Raw input. Scrub the 5 ms replay grid. Vertical markers are actual tap times. The corridor uses integrated horizontal stick position, not distance in centimetres. The corridor closes at 7 s; turn time starts at 8.3 s. The 200 Hz scoring clock is independent of screen and touch rates.
6. Use **Live pair** with a non-Raw response. The starting condition alternates after each completed pair. These are separate attempts, so use several pairs and retain misses. Replay isolates filter effects; it cannot measure a person's adaptation to the controls. Session stability uses the first three qualifying raw holds as baseline and offers a settings review after repeated increases. No response is changed mid-round.

Losing focus ends a running attempt. Leaving the lab discards its raw samples and experimental fits. After calibration, **Use for this play session** returns just the fitted touch parameters for the current left-hand orientation. **Copy report** copies summary text to the system clipboard. No raw trace files or accounts are required.

## Device measurements

- With the same performance plan, compare **100 Hz / 200 Hz / 400 Hz / Fastest** across similar one-minute practice runs. Keep moving the thumb. Record delivered gyro/accelerometer rates, pairing coverage, observed display mode, draw FPS, p95 inference, event-to-draw proxy and missed deadlines. Repeat after the phone warms up. Sensor counters restart on rate changes; use stable periods for comparisons.
- Ultra requests the highest mode at the current resolution. Android chooses the actual mode and sensor rates. The event-to-draw proxy ends at app drawing, not panel scanout. Touch Hz counts delivered steering positions including history. Pressure and relative contact size are diagnostics only; some phones report constants.
- The thermal governor checks status and available headroom about every ten seconds. It can shorten trails, slow reports, cap sensor requests and lower the display preference. Recovery requires three cool readings per tier within a run. Android performance hints describe lab drawing work only.
- TouchSense is opt-in. Compare identical tasks with it off and on. Motion pairing is suppressed around requested vibration. Unsupported primitive effects use short pulses where available. Disable haptics for a clean motion comparison.

## Local branch map

| Branch | Contents / dependency |
| --- | --- |
| `iqoo/autotune` | Hold, nudge and turn validation; response selection |
| `iqoo/gripsync` | Secondary-contact impulse model and motion gate |
| `iqoo/challenge` | Deterministic replay and evidence scoring; includes `iqoo/gripsync` |
| `iqoo/ultra` | Android input, motion rates, refresh preference, hints and thermal limits |
| `iqoo/touchsense` | Haptic cues and motion masking on the Ultra library |
| `iqoo/unity-bridge` | Optional native host hook, contact diagnostics and C# polling example on Ultra |
| `iqoo/session` | Between-round stability summaries and review trigger |
| `iqoo/intent` | CPU temporal convolution experiment |
| `iqoo/lab` | All features, combined checks, standalone app and interactive comparison |

Feature branches expose components; the Lab branch wires them together. The game host must explicitly adopt the bridge. No Unity scene, game controls or game build are required to run these trials.
