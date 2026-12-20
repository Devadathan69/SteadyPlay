# SteadyPlay · Range Lab

An offline Android FPS and a separately installable session controller for Team Arrakis. The exported control channel serves only this signed, cooperating game. Range Lab owns the touchscreen, the trained profile, all camera and trigger input, game physics and the recorded drive.

## Run the pair

Build and package the pair using the steps below. The APKs, local signing key and device captures are not checked into Git. Install **Builds/SteadyPlay-Companion.apk** first and **Builds/Range-Lab.apk** second on an ARM64 Android phone with Android 8.0 or newer and OpenGL ES 3. The signing pair is for local demonstration. Both apps have their own launcher and APK. The original rover package can coexist. Companion also offers **Play rover demo**.

With USB debugging already authorized on Windows, run these from the RangeLab directory. The installer uses an update install and will stop on a signature conflict. It never grants overlay access.

```powershell
.\Tools\Test-Phone.ps1 -VerifyOnly
.\Tools\Test-Phone.ps1 -Install
```

1. Launch **Range Lab** by itself. Start in Raw. Drag the left stick, look on the right, and press **Fire** with a third finger. Lift just the movement thumb. Look should continue, and the next movement contact should start fresh.
2. Open **SteadyPlay Companion** and tap **Start session**. Grant Display over other apps to Companion if you choose. Return to Companion, then tap **Open Range Lab**. The edge handle appears after the focused game confirms the initial Raw request.
3. Tap the handle. Request **Personalized** before calibration to demonstrate the explicit Standard fallback. Check both requested and applied values. Set strength, then **Close Panel** to play. All active contacts are cancelled when the panel opens. Touch down again to resume.
4. Choose **Calibrate** in the game and follow six cues for 30 seconds of contact with the left thumb. The final cue needs quick left-right sweeps. Lifting pauses the countdown. A valid fit updates the applied mode. A zero-strength request always uses Raw. A new calibration clears the current recording. Closing the game process loses the profile and recording.
5. For a measured drive, select **Assist Off**, close the panel, tap **Reset** and move through the doorway. The **Map** shows Raw, Standard (One Euro) and Personalized positions from the same input while you play. Keep looking forward and slide the same thumb right at the bend, about 3.75 seconds into a full-speed forward hold. Keep the rightward stick position for at least one second. Lift, tap **Replay**, and wait for the table. Use **Save CSV** beside the live map or in replay to export the synchronized movement log. Each POV button restarts the same recorded inputs. A look-only turn does not give a movement-stick turn time.
6. Switch away. The overlay must disappear. Reopening the game starts the link in Raw. **End Session** removes the handle and requires a fresh start in Companion. If access is denied, local **In-game controls** allow testing. Identify this as offline control in any demo.

## Scope

| Component | Responsibility |
| --- | --- |
| Android/app | Kotlin Companion launcher, original rover, user consent, bound service and one tightly bounded overlay |
| ../core | Canonical SteadyPlay Kotlin sources, including UnityBridge, calibration and filters |
| Android/core | RangeEngine, movement ownership, live comparison and replay; builds the Range sources and shared core into one `core.jar` for Unity |
| Android/gamebridge | Explicit foreground binding and acknowledgements over Android Messenger |
| Unity | Unity 6.3 LTS, URP, ARM64 IL2CPP, runtime arena, manual raycast, blaster, Android touch and HUD |
| Android/portable | Android OpenGL ES test renderer used for early phone checks, same game application ID as Unity |

The project has two install slots. Building the native test renderer replaces the Unity game in the same slot. It does not install a third launcher. Neither renderer uses aim adjustment. Session messages carry settings, availability, panel state, acknowledgements and liveness only. The demo has no game-wide touch interception, root, external gesture injection, usage tracking, accessibility service, server or multiplayer. Only games integrating the SDK can use this design.

## Build and verify

Use Unity 6000.3.27f2 with Android Build Support, SDK/NDK and OpenJDK. The Android modules use Java 17 or a compatible JDK, Android platform and build tools 36, Gradle 9.4.1 and AGP 9.1.1. Set ANDROID_HOME and JAVA_HOME. The PowerShell helpers include this machine's paths as defaults. Keep the demo key outside the repository. Passing the same -KeyDir for both builds allows updates. The key is for this demo only.

Run these commands from `RangeLab` inside the full SteadyPlay checkout. The Android build reads shared sources from the sibling `core` directory.

```powershell
.\Tools\Build.ps1 -Renderer Unity
.\Tools\Source-Revision.ps1
.\Tools\Source-Revision.ps1 -Verify
```

If batch licensing fails, open the isolated **Unity** folder from Unity Hub with the Android platform selected. Use the following commands from RangeLab to build Companion and the game plugins first.

```powershell
Push-Location Android
.\gradlew.bat :core:check :gamebridge:unityPlugins :app:assembleDebug :app:lintDebug
Pop-Location
```

In the editor, choose **Range Lab → Build Android APK**. It recreates the generated scene, saves the forward URP assets, retains the runtime shaders and generates the launcher textures. After success, set the local key directory and package the pair.

```powershell
.\Tools\Package-Pair.ps1 -Renderer Unity -KeyDir D:\workspace\RangeLabBuild
.\Tools\Test-Phone.ps1 -VerifyOnly
```

The editor intermediate is not the delivery APK. Install only the two filenames listed at the top. **Builds/Build.txt** identifies the renderer and signing certificate. **Builds/SHA256SUMS.txt** covers installable files. Code and APK checks do not establish device latency or accessibility benefit.

**Source provenance.** `Source-Revision.ps1` writes `Builds/SOURCE_SHA256_v2.txt` with repository-relative paths. It records the shared Kotlin files used by Range (excluding `dev/steadyplay/lab`), RangeLab Android and Unity inputs, build tools, and RangeLab documentation. `-Verify` compares the current checkout to that manifest without replacing it. Keep the manifest with the APK hashes for each build.

The 154-file `Builds/SOURCE_SHA256.txt` fingerprint in `QA.md` identifies the tested December 2026 build, before shared-core deduplication. The v2 script leaves that manifest intact; verify a historical build with its original checkout and script.

## Phone checks and recording

Run the inspector once in each state. It checks the focused package, flags and maximum bounds without tapping the phone. Verify touch behavior manually.

```powershell
.\Tools\Inspect-Overlay.ps1 -Expect Handle
.\Tools\Inspect-Overlay.ps1 -Expect Panel
.\Tools\Inspect-Overlay.ps1 -Expect Hidden
.\Tools\Record-Take.ps1 -Seconds 90
```

Do the 30-second calibration first. End any open session, keep the game process alive, return home, and hide private notifications. Show both launcher icons, start Companion, open Range Lab, show all modes and the slider, close the panel and play. Reset before the measurement drive. Replay until all three rows are visible. Hold the result. Use the original rover for submission if the separate session is unreliable or a phone blocks overlay capture.

See [session and IPC](Docs/Session.md), [replay protocol](Docs/Replay.md), [asset credits](THIRD_PARTY_ASSETS.md) and [QA report](QA.md).
