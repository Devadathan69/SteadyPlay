# SteadyPlay device check

**17 December 2026 · Xiaomi 15 · Android 16 (API 36) · debug build 0.1.2 (3)**

All ten Android checks passed on this phone. The installed APK matched the local build byte for byte by SHA-256. The application was reopened after removing the test package.

## Course results

The automatic controller sent a full-up command, then turned fully right at 2,500 ms. Android received a short sequence of scripted MotionEvents with assigned timestamps. The app replayed the recorded trajectory on the display clock. Every tested lane passed all five gates.

| Trace | Raw dock time | One Euro dock time | Missed gates |
|---|---:|---:|---:|
| Scripted right turn | 7.020 s | 7.075 s | 0 in either lane |
| Simulated tutorial with jitter | 7.700 s | 7.720 s | 0 in either lane |

The first row reproduced the live simulation times in replay. Differences in dock times include all movement along the course. Measuring added turn delay requires labelled turn thresholds. These runs do not establish a benefit for players with tremor.

[Simulated tutorial result](device-demo.png) · [Scripted turn result](device-turn.png)

## On-device checks

| Check | Verified behavior |
|---|---|
| Launch | The activity opened and the board and joystick rendered. |
| Demo | Two 5/5 finishes, restart and return to driving. |
| Multiple fingers | Reordered pointer indices preserved ownership. Releasing the owner stopped movement, as did cancellation. |
| Batched touches | Historical samples kept the correct time order and coordinates. |
| Timeout | A contact with an aged timestamp triggered the 30 s limit, released the stick and preserved pending gates. |
| Raw | Full-stick finish matched the 7,020 ms reference and replay. |
| Assisted | Strength controls worked at 0, 25, 50, 75 and 100 percent. The 100 percent reference matched replay. |
| Rotation | Landscape recreation produced a usable layout and neutral control state. |
| Invalid calibration | A stationary contact spanning the full duration was rejected. |
| Guided calibration | All six prompts ran over 30 seconds of contact. Lift paused the timer. Resume, coverage validation, retry and cancel passed. |

The launcher also returned from Home to the same app process. The inspected app logs showed no crash or ANR. The manifest requests no permissions, including network access. The phone's network settings were left unchanged.

## Fixes and repeatability

- Ignore stray moves after release until the next touch begins.
- Require sustained holds and direction changes outside settling periods. Quiet fingers can hold a valid position without continuous move events.
- Normalize the outer edge consistently so rounding does not add a physics tick.
- Display both steering axes and the two dock times on completion. The rolling graph previously lost the start of the run.
- Keep the display awake during active runs and calibration contact. Release the request when finished or paused.

The JVM suite also passed 40 seeded drives and 120 replay comparisons. Android lint reported zero errors and one target API warning. See [the on-device test instructions](../README.md#on-device-checks).

**Limits.** The Android test runner dispatches synthetic events to SteadyPlay views. It does not reproduce physical finger biomechanics or measure touch-to-photon latency. Personalized learning, sensor fusion, hardware refresh comparisons and player trials remain separate work.

APK SHA-256 `0D5F94372023CBA25DFB40D9AD0D94289618D907704C9FBD6585373C54F8EA4D`
