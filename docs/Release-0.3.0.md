# SteadyPlay 0.3.0 | Team test guide

**18 December 2026** · Android 8.0+ · Package `dev.steadyplay` · Version code 5

This is a local test candidate. Use the 0.3.0 debug APK for the checks below. The [older Xiaomi test](Xiaomi-15-QA.md) and [V2 benchmark](Replay-Benchmark.md) describe earlier builds. Record the build and phone alongside every new result.

## Run it on a phone

For manual testing, install the debug APK on an Android test phone and launch **SteadyPlay**. A phone with a differently signed copy cannot update in place. Use a compatible signing key or a separate test device. Uninstalling erases app data and saved profiles.

For repeatable QA on Windows, open PowerShell in the checkout, build both APKs and connect one unlocked USB debugging device. Finish any active drive first. The runner opens a fresh activity and changes orientation.

```powershell
.\gradlew.bat :core:check :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
.\tools\Test-SteadyPlay.ps1 -RunChecks
```

With the supplied local build already present, the second line alone suffices. The [helper](../tools/Test-SteadyPlay.ps1) prints the package hashes, installs both APKs, checks for `STEADYPLAY_PASS` and reopens the app. Add `-Serial` and the device ID if several are connected. Without `-RunChecks`, it only installs and launches the app. Add `-VerifyOnly` to check local files without contacting ADB. See the [manual ADB commands](../README.md#on-device-checks) for other platforms.

Approve the phone's install prompts for the app and test package. On Xiaomi devices, check **Developer options → Install via USB** if the phone reports a user restriction. An Android test package is temporary. The runner uses separate QA settings and disposable profiles. It does not erase the player's saved profiles. Keep a copy of the printed result or the failing stage.

## A two-minute hands-on check

| Action | Expected behavior |
| --- | --- |
| Start offline, select a hand, switch courses and play **Demo** | The stick moves to the selected physical side. Switchback and Precision have five gates. A fresh session compares Raw and One Euro. |
| Choose **Compare results** | The demo is labelled as scripted. The dashed turn marker appears on both axes. Switchback turns at 2.750 s and Precision at 3.000 s. |
| Return to **Drive** and tap **Calibrate** | Follow six cues. Lift to pause, resume and finish 30 seconds of contact. Inadequate coverage offers a retry. A successful fit selects Personalized. |
| Drag up, turn right, then release | Lift stops movement. A second finger cannot take control. On Precision, ease down through gate 4 and up toward gate 5. The cyan ring indicates the filtered stick. |
| Tap **Replay**, then **Compare results** | A successful calibration adds the personal lane. Motion appears only if the fit qualifies and changes at least one sample. The recorded course stays fixed. **Copy summary as CSV** includes all visible lanes. |
| Tap **Restart** and compare the results | The same input produces the same gate outcomes and metrics. A live comparison can end before another lane docks. Pending gates and misses are distinct. |

## Three-person validation

| Owner | What to verify | What to retain |
| --- | --- | --- |
| Devadathan M R | Fresh install, both hands, reverse landscape, compact portrait, large text, background and return, cancellation, both courses and script output. | Version, phone, OS, script result, any failing screen and a continuous live demonstration. |
| Mathew Joseph | On a personal test phone, try session mode first. Enable saving, train, relaunch, switch hands, rotate, return to the matching slot, delete the slot, then disable saving and erase all. Replay a slow correction and a sharp turn. | Aggregate comparisons, failures and whether each remembered profile was matched correctly. |
| Mathew P Hans | Compare braced and handheld sessions. Test the display modes below. Record requested and observed rates separately. Check the software event-to-draw numbers during actual drives. | Display and live device reports with the test conditions, missed gates, pending gates and any missing measurements. |

Keep saving off on shared phones. Use consenting volunteers and let them stop at any time. Ask about steering effort, comfort and responsiveness with assist off and on, alternating the order. Keep feedback anonymous. Avoid copying a participant's report without permission. A lower wobble score alone cannot demonstrate comfort or a benefit for players with tremor.

## Display comparison

1. From the ready screen, choose the closest-to-60 Hz request under **Device**. Keep brightness, battery mode, temperature and orientation comparable. Disable screen recording for timing runs.
2. Open **Device → Run 90 s display check**. The phone repeats the same two-lane Switchback workload for 30 seconds of warm-up and 60 seconds of measurement. **Stop** or leaving the app cancels the run. Copy the result before the next check.
3. Repeat at the highest available same-resolution mode. Alternate for three checks per setting. If the highest is unstable and an intermediate mode is available, repeat there. Label a rate stable only if every measured minute reaches at least 95% of requested FPS with a p95 frame interval below 1.5 frame periods. Record any change in observed mode.
4. Drive separately at each rate for inference time, sensor pairing and event-to-draw timing. The display loop has no human input. Event-to-draw measures software timing only. Physical touch-to-photon delay requires an independent measurement.

## Local build evidence

The offline rebuild executed all 121 Gradle tasks. All 20 JVM check groups passed, including 40 seeded drives, 120 replay comparisons, 12 slow corrections, four oscillating holds, and the separate synthetic matrix below. Debug, instrumentation and unsigned release packages compiled. Android lint reported zero errors and one warning for target API 36. The release variant still needs a production signing key for distribution. Use the debug variant for the team's phone tests.

The debug APK and instrumentation APK both passed signature and alignment verification and use the same signing certificate. The application requests no Android permissions. The PowerShell helper passed its local verification mode. Physical phone tests, real sensor comparisons, a Unity player build and participant feedback are outstanding for this revision.

| Package in this build | SHA-256 |
| --- | --- |
| App, debug | `42572edf47c85e7f3eb2981f76614bbf7fbe277be3375309274ada5c930ffdc3` |
| Instrumentation, debug | `0384bb38162cc8f4c866c3d3313a26aaa0ce29ee102eb4350903c22b0ab7fefc` |

### Synthetic regression results

The [matrix check](../checks/MatrixChecks.kt) uses five scripted drives per course with four sensor conditions on each drive, for 40 cases. These are ten distinct touch traces with one synthetic calibration. Each set includes a clean control, deliberate drift and an early stop. The table reports the mean RMS during the first hold in joystick radii. Smaller values indicate lower variation.

| Course | One Euro | Personalized | Personalized with deliberately correlated motion |
| --- | ---: | ---: | ---: |
| Switchback | 0.002462 | 0.001704 | 0.001459 |
| Precision | 0.002429 | 0.001661 | 0.001433 |

On each course, personalized steering gave lower first-hold RMS on four fixtures and tied on the clean control. Unrelated, braced and missing motion produced the same reported RMS as touch alone. All three modes above passed 21 gates, missed one, left three pending and docked four times per five drives on each course. These checks showed no gate advantage. The synthetic correlation is generated by design. Use fresh paired observations to evaluate a possible benefit on a phone.

## Reading the evidence

The comparison always uses the same saved-in-memory input and full-strength filters. Live strength can differ. Hold wobble is the time-weighted RMS distance from the mean of each steady segment. A positive CSV reduction means less wobble than Raw. A negative value means more. Delay is the difference from Raw in reaching halfway through a direction change and sustaining it for 20 ms. Positive delay is later. Low coverage, near-zero raw variation and unmatched turns can produce unavailable values. Only the built-in demo uses known cues. In a player's run the app estimates possible holds and turns from raw input.

The live response follows small, consistent changes over a 240 ms window. Review slow drift, repeated reversals and very small corrections. The earlier V2 replay set had seven cases of higher wobble than tuned One Euro. The revised response needs a fresh evaluation set. Keep One Euro available and report regressions. Simulated sensor correlation cannot prove a gain on a real phone.

The [SDK preview](SDK.md) is for controls inside a participating game. Its Android Unity component needs a host player build. SteadyPlay cannot change controls in unrelated installed games. A wider rollout would need an OEM integration.
