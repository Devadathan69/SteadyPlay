# Embedded steering lab

`:lab` is an Android library. Its only activity, `dev.steadyplay.iqoolab.LabActivity`, is non-exported and has no intent filter. Add `implementation project(':lab')` to the host. The host owns the launcher, task and application theme.

`LabActivity.intent(context)` opens the menu. For a shortcut, pass a `LabActivity.Entry`: `PRACTICE`, `PRECISION`, `CALIBRATE`, `AUTOTUNE`, or `GRIPSYNC`. Back cancels an active trial and returns to the lab menu; Back at the menu or **Leave lab** finishes the activity. A paused trial stops collecting before returning to the menu.

## Optional play-session handoff

Home can launch `LabActivity.sharedIntent(context, entry, saved)` **for result**. `entry` defaults to `HOME`; `saved` is an optional `StoredProfile` already shared for this play session. Lab only imports a left-hand touch fit for the current display rotation. A plain `intent(context)` launch is always independent. No storage permission, saved-device preference or disk I/O is involved.

Successful calibration enables **Use for this play session**. Tapping it returns `RESULT_OK` and closes Lab. Home should call `LabActivity.returnedTouch(data)` and, if non-null, keep the fit in its in-memory `PlaySession`. Both Rover and embedded Range Lab can consume it when the hand and display rotation match. A normal Back or **Leave lab** returns no profile; keep the previous session fit. Do not persist the result or feed a session fit to Rover's disk-saving path.

Only the bounded `ProfileCodec` touch record crosses this boundary. Touch recordings, IMU samples, motion coefficients, GripSync tap data, AutoTune selections and reports are never included. Finishing Lab discards its session and recordings.

## Checks

From the root workspace:

```sh
./gradlew :lab:assembleDebug :lab:assembleDebugAndroidTest :lab:lintDebug
adb install -r -t lab/build/outputs/apk/androidTest/debug/lab-debug-androidTest.apk
adb shell am instrument -w dev.steadyplay.iqoolab.test/dev.steadyplay.iqoolab.LabChecks
```

The library test APK contains its own non-exported caller. Expect `LAB_PASS`. It checks calibration, AutoTune, precision replay and scrubbing, paired runs, GripSync cancellation, explicit share and re-import, rotation mismatch, and ordinary Back/leave. It does not install or modify the demo APK.

Host check: launch Lab from Home, calibrate and leave normally; the games should retain their previous fits. Repeat and choose **Use for this play session**. With the same left-hand grip and display rotation, both Rover and Range Lab should offer the fit. Switch hand or orientation to check it is not applied to the wrong slot. End the play session and verify the shared fit is gone on relaunch.
