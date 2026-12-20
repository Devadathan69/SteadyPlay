# In-app Range Lab

The root `:app` launches `Intent(this, dev.steadyplay.rangelab.RangeActivity::class.java)`.
Include `':rangegame'` in root settings and add `implementation project(':rangegame')` to the app.
The library manifest contributes the non-exported, landscape game activity and an optional
OpenGL ES 3.0 feature. The root app's existing `MovementExport` activity handles **Save CSV**.

The module compiles the portable renderer, HUD, and host from `RangeLab/Android/portable/src/main/java`
and the engine and drive from `RangeLab/Android/core/src/main/kotlin/dev/steadyplay/range`.
It depends on root `:core` for filtering and replay metrics and `:ultra` for CSV export.
Each new round starts in Personalized mode at 75% if the user explicitly shared a Lab touch fit for
the left grip and current display rotation. Otherwise it starts in Raw. Flipping to reverse landscape
starts a fresh round and rechecks compatibility. **In-game controls** sets the mode and strength locally; closing the panel
returns to play, and **Exit to SteadyPlay** or system Back returns to the calling activity.

The separate portable APK has its own `RangeActivity` in `RangeLab/Android/portable/src/main/kotlin`.
Only that host supplies a signed companion connection to the shared HUD. The root APK does not
include `:gamebridge`, the standalone manifest, or a second launcher. Unity continues to build
from the separate `RangeLab` project.

Verify the root APK with `./gradlew :app:assembleDebug`. From `RangeLab/Android`,
`bash gradlew :portable:assembleDebug :core:verifyRange` checks the standalone native build
and the common engine's controls, calibration, and replay.
