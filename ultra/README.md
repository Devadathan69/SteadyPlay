# SteadyPlay native host adapter

This is opt-in host code. A cooperating Android game can link `implementation project(':ultra')` (which exports `:core`). For binary integration, package both the `:ultra` AAR and the `:core` JAR, plus the Kotlin standard library, once. Build via `./gradlew :ultra:assembleRelease :core:jar`. The library compiles the sensor and display adapters from the Android prototype; do not also include a second copy of those classes. Minimum Android API 26. Merge the library manifest and consumer rules.

In the host activity, on the Android UI thread:

```kotlin
private val stick by lazy {
    dev.steadyplay.ultra.UnityInput(this, dev.steadyplay.input.OneEuro())
}

override fun onResume() {
    super.onResume()
    stick.resume()
}

override fun onPause() {
    stick.pause()
    super.onPause()
}

override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
    // Supply actual stick bounds from the game UI, in window pixels, Y down.
    stick.observe(event, centerX, centerY, radius)
    return super.dispatchTouchEvent(event)
}
```

Set the bounds before the first contact; radius zero disables acquisition. Pause when hiding the stick or leaving the playable screen. For GripSync on the integrated branch, pass the same session's qualified `GripSync` as the filter and use the optional `secondary` callback for manually pressed controls only. Supply `stick.motionAt(ms)` to `GripTap`; missing motion disables compensation. Never generate a press from model output.

Attach `examples/SteadyPlayInput.cs` to one active GameObject in an Android Unity build, after installing the native hook. Consume `Stick` once per simulation step instead of filtering Unity touch input a second time. The adapter inverts Y and polls the latest immutable pair; it requests a frame rate, not a new simulation timestep. Keep fixed-step physics. The Android lab measures its own View draws, not Unity GPU or presentation times. Verify Unity timings in the host profiler.
