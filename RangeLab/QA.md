# Range Lab device and replay QA

## Build under test

Code 6 for both APKs. Android 16, API 36, Xiaomi 15 model 24129PN74I. Android build BP2A.250605.031.A3, HyperOS OS3.0.306.0.WOCINXM. No physical iQOO measurements. The device report (`Builds/phone/20261219-143810-718/Device.json`) records the package versions and installed hashes. The shared demo certificate fingerprint is in Build.txt (`Builds/Build.txt`).

| Package | Version | Result |
|---|---|---|
| dev.steadyplay.companion | 0.4.0-demo | Companion and the rover are separate activities. Only Companion launches from the icon. |
| dev.steadyplay.rangelab | 0.4.0-urp-demo | Unity 6000.3.27f2, URP 17.3.0 and IL2CPP ARM64. Launched on the Xiaomi. The in-process bridge self-check (`Builds/phone/20261219-143810-718/Bridge.txt`) passed. |

APK checks passed for alignment, signing identity, distinct launchers, application IDs, the signature permission grant, the three SDK classes in DEX and absence of Internet permission. Both installed APK digests matched SHA256SUMS.txt (`Builds/SHA256SUMS.txt`). The demo signing key is outside the project. The locally generated source manifest (`Builds/SOURCE_SHA256.txt`) identifies the tested 154-file source snapshot with SHA-256 `06a6567475dbe3819f6e360ff1a059a050d50795ffe8b60f1ede136be2fb3fc3`. APKs, raw device reports, phone captures and other build outputs remain local and are intentionally excluded from this repository.

## Results by evidence type

- **Automated checks.** The original UnityBridge is byte-identical to the rover source. All 10,338 output comparisons passed across two frozen traces and three modes. Checks passed for simultaneous move/look/fire, lift and cancellation with look active, orphan moves, ID reuse, switching assist off during a hold, disconnection, calibration gating and deterministic playback. See Checks.txt (`Builds/Checks.txt`).
- **Unity on the phone.** Cold launch in Raw (`Builds/Unity-Start.png`) worked with the session off. A player reached the second bay (`Builds/Unity-Check.png`), with 20 scored hits and zero doorway contacts at 19.4 seconds. The completed 30-second drive recorded 32 scored hits. The hit counter includes repeated hits. The original rover remains independently buildable.
- **Earlier phone checks on the OpenGL test build.** The same Companion APK, Kotlin SDK and session link were exercised with the alternate native renderer 0.4.0-native-demo before the Unity update. The operator confirmed three controls together, immediate lift, clean regrip, and no dead zone after closing the panel. Android reported a 156 × 208 px handle and a 1190 × 874 px panel at 520 dpi, non-focusable, non-modal and split-touch. The game kept focus. Requesting Personalized at 75% fell back to Standard (`Builds/phone/Native-preflight/OverlayCheck.png`). Completing the local calibration applied Personalized (`Builds/phone/Native-preflight/Applied.png`). Force-stopping Companion (`Builds/phone/Native-preflight/ForceStop.png`) removed the window and returned the running game to Raw. These observations are specific to the preflight build.
- **Final Unity pair, 19 December 2026.** Both installed APKs were reverified against their local SHA-256 values. The operator confirmed opening and closing the panel, selecting Personalized after calibration, simultaneous movement/look/fire, ending the session, return to Raw and no invisible touch-blocking area. ADB independently verified the 156 x 208 px handle with the Unity game focused and, after End Session, no overlay while the same Unity activity retained focus. The earlier native preflight still provides the detailed lift/cancel, panel-dimension and force-stop observations; the final Unity run did not repeat every negative test or capture the requested complete continuous take.
- **Publication checks.** The original rover passed its 20 JVM check groups and debug app/test APK build. Range Lab passed 26 JVM check groups, debug builds for Companion and the native test renderer, and the Unity Android player/editor C# compilation checks. Both Android projects passed lint with zero errors (rover 1 warning, Companion 2 warnings, native renderer 4 warnings). Gradle also reported future-version deprecations. The Unity APK was built and installed earlier; this publication check compiled its C# source without rebuilding the IL2CPP player.
- **Permissions.** With overlay access initially disallowed, Raw started without an overlay. The user granted access through Android. A full denial, retry and revocation sequence has not been observed on this phone.

## Short display observation

A SurfaceFlinger observation of the completed-drive screen recorded 1,822 presented frames over 29.986 seconds (60.73 FPS; p95 interval 16.517 ms; maximum 24.689 ms). The reported display period was 8.33 ms. This is a short presentation-rate sample at the result screen, not a controlled gameplay workload, sustained performance test, or physical touch-to-display measurement.

## Untuned evaluation route

The [protocol](Docs/Replay.md) freezes the starting pose, 0.08 radial dead zone, look sensitivity, 5 ms physics steps, input ordering and rendering settings. Replays use full assist for the two filtered modes. All lanes consume one game-recorded sequence. The standard reference uses the previously selected One Euro parameters. No filter was tuned against this route.

| Simulated held-out drive | Door contacts | Cleared | Lateral RMS | Added software turn delay | Matched |
|---|---:|---|---:|---:|---:|
| Raw | 0 | Yes | 0.8 cm | 0 ms | 1/1 |
| Tuned One Euro | 0 | Yes | 1.6 cm | +10 ms | 1/1 |
| Personalized | 0 | Yes | 2.4 cm | 0 ms | 1/1 |

All modes tied at the doorway. Standard increased drift by 0.8 cm and added 10 ms. Personalized increased drift by 1.6 cm relative to Raw and matched its turn timing. The paths and report agreed under 6 ms, 17 ms and batched callbacks. This one synthetic run does not demonstrate an accessibility benefit. No hardware touch-to-display latency, sustained frame rate or controlled player study was measured.
