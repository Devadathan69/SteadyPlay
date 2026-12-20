# SteadyPlay SDK preview

Use this controller inside an Android game you develop. It consumes the game's own virtual joystick events and returns a bounded movement vector. The library has no network, permission or overlay requirements. The game owns its controls, consent, calibration prompts and scoring.

## Kotlin or Java Android host

Use the existing `:core` Gradle module in this project, or build the standalone JAR with `.\gradlew.bat :core:jar` on Windows or `sh gradlew :core:jar` on Linux/macOS. Copy the resulting JAR from `core/build/libs/` to the host's `app/libs/` as `steadyplay-core.jar`. Use a JDK 17 Android toolchain and set minSdk to at least 26. The JAR does not bundle the Kotlin runtime. In a Groovy Android module that does not already supply a compatible Kotlin standard library, include both dependencies and make Maven Central available.

```groovy
dependencies {
    implementation files('libs/steadyplay-core.jar')
    implementation 'org.jetbrains.kotlin:kotlin-stdlib:2.2.20'
}
```

Use only one copy of the core. The following is the full event sequence for a single Android joystick, with explicit sample coordinates for illustration.

```kotlin
import dev.steadyplay.input.Contact
import dev.steadyplay.input.Stick
import dev.steadyplay.sdk.SteadyController

fun example(): Stick {
    val pad = SteadyController(strength = 0.65f)
    pad.accept(7, 1000L, Contact.DOWN, Stick.ZERO)
    pad.accept(7, 1016L, Contact.MOVE, Stick.normalized(.07f, -.8f))
    val movement = pad.read(1032L)
    pad.accept(7, 1050L, Contact.UP)
    check(pad.read(1060L) == Stick.ZERO)
    return movement
}
```

- Create one controller per stick on one thread and keep its configuration fixed until release. Strength ranges from 0 (raw) to 1 (full). Without a profile it uses One Euro.
- Supply the Android pointer ID and event uptime in milliseconds. Feed historical moves before the current position. Subtract the stick center and divide both axes by the stick radius before calling `Stick.normalized`. Right and down are positive. Keep dead zones and game-specific gain downstream.
- Only the initiating finger controls the stick. Other fingers and out-of-order moves are ignored. The owner's lift and a global `CANCEL` stop movement immediately. Call `pad.cancel()` when focus is lost or play is interrupted.
- At each game tick read `pad.read(SystemClock.uptimeMillis())`. It projects quiet holds without consuming the history of a delayed batch.
- For personalization, follow [the calibration contract](Touch-Filter-Handoff.md). Run `fit` on a completed snapshot off the UI thread. On success use `SteadyController(1f, result.profile)` for the next run. A retry can keep a previous compatible profile.
- For optional motion, pass a successful `fitMotion` result from the same capture as the third constructor argument. Supply causal matching `Motion` data to `accept`, or null when unavailable. Touch-only fallback remains active. The host handles sensor registration, clock mapping, coordinate conversion and teardown. The Unity sample below is touch-only.

## Optional tilt-steering profile

Open **More options → Rover course → Tilt setup**. Hold neutral, left, and right for four seconds each. The rover fits a linear steering map from Android game rotation vector readings and keeps it in memory. Tap **Touch drive** to switch to **Tilt drive**: the rover advances automatically and you tilt to steer through two gates. Tap **Tilt drive** to return to touch. Tilt setup is optional and independent of touch calibration.

A cooperating racing-game host can use the same core types after collecting its own three-pose capture:

```kotlin
val result = fitTilt(samples)
if (result is TiltFitResult.Success) {
    val steering: Float = result.profile.steering(currentScreenRelativeRollRadians)
}
```

Keep **Raw Tilt** available, keep the mapping local to the game, and discard/retry the profile when the orientation source is unavailable or the fit returns `Retry`. The core library does not register sensors or intercept device-wide tilt input; the host owns its sensor lifecycle and applies the resulting bounded `-1..1` steering value.

## Unity Android sample

The included [SteadyPlayStick.cs](../integrations/unity/SteadyPlayStick.cs) component targets an existing Unity uGUI joystick. It exposes Unity coordinates, with right and up positive. It defaults to One Euro on Android and raw input in the Editor or on other platforms.

1. Copy `steadyplay-core.jar` into `Assets/Plugins/Android/`. Select Android in the plug-in inspector. In the Android player settings select a minimum of API 26. Use an Android build toolchain compatible with Java 17 and Kotlin 2.2 bytecode.
2. Add `implementation 'org.jetbrains.kotlin:kotlin-stdlib:2.2.20'` to the existing `dependencies` block in the Unity library's custom `mainTemplate.gradle` unless a compatible runtime is already provided. Preserve the generated dependencies and template placeholders. Enable Maven Central in the project's Android repositories. For minification, append [these rules](../integrations/unity/steadyplay-rules.pro) to the custom Android ProGuard configuration.
3. Copy `SteadyPlayStick.cs` into `Assets/Scripts/`. Add the component to a stationary, raycastable UI Image centered on the stick. Use a square rectangle that spans the full stick diameter, a Canvas with a GraphicRaycaster and a scene EventSystem. Keep the visual thumb on a separate child. Remove any duplicate input handler for that stick.
4. Set `strength` before contact. Read `Vector2 v = pad.Value;` once per tick from a reference to `SteadyPlay.SteadyPlayStick`. Feed `new Vector3(v.x, 0f, v.y)` to the game's movement code. Apply game speed and time scaling once. Profile the JNI call in the target game. It returns one short float array per active read.
5. Optional personalization requires a calibration flow in the host game. Pass the bytes produced by `ProfileCodec.encode(StoredProfile(profile, grip, rotation))` to `pad.UseProfile(record, gripName, rotation)` between drags. Use the matching grip name (`LEFT`, `RIGHT` or `TWO_HANDED`) and Android display rotation (0–3). Invalid data clears the selection. Calls during a drag return false and leave that drag alone. Call `pad.ClearProfile()` on deletion or a grip/rotation change. Disabling the component releases the bridge. No profiles are read from other apps.

## Verification scope

The core verifier includes [AdapterChecks.kt](../checks/AdapterChecks.kt). It exercises pointer ownership, clock order, re-grip, bypass, quiet projection, profile compatibility and JVM bridge values. The host still needs an Android player build, including a minified build if used. Confirm full deflection in all four directions, same-frame release, two fingers, background/return, invalid profile fallback and zero strength. Unity event times reflect dispatch in the UI loop and cannot establish physical touch latency or substitute for Android's historical samples.

References include [Unity JAR import](https://docs.unity.com/en-us/engine/6000.0/manual/platform-specific/android/developing/plugins-for/plugin-types/jarplugins), [Gradle templates](https://docs.unity3d.com/6000.0/Documentation/Manual/android-gradle-template-variables.html), [Java bridge calls](https://docs.unity3d.com/6000.0/Documentation/ScriptReference/AndroidJavaObject.Call.html) and [Android Kotlin toolchain support](https://developer.android.com/build/kotlin-support).
