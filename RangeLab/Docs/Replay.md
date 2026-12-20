# Range Lab steering and replay

## Record a comparison

1. Start in landscape. Use the game's left stick to complete the six five-second calibration cues. The clock runs during contact only. Finish at least two full sweeps on the fast cue. A valid fit unlocks Personalized. A rejected attempt leaves any previous valid profile intact.
2. Set Assist Off and reset the drive. Wait for a stable frame setting and keep it unchanged for all modes. Close any panel before touching the course.
3. Hold the stick forward through the narrow doorway. At the bend near 12 m, about 3.75 seconds at full speed, slide to the right and hold it there for at least one second. Keep the same finger down throughout the turn. Keep the view pointed forward for this measurement. This intentionally uses a strafe to isolate the left stick. Practice free look and shooting separately.
4. While moving, the **Map** shows where Raw, Standard (One Euro) and Personalized would be from the same input. The player's view follows the applied assist. The map toggle does not stop recording. With no calibration only Raw and Standard run.
5. Lift and choose **Replay** to see the paths and summary. Changing the replay camera restarts that comparison. Wait for the final table and any pending turn estimate. Capture all rows, including misses, ties and regressions. **Save CSV** near the live map or in replay exports the synchronized event log. For fields and units, see `docs/Movement-CSV.md` at the repository root.
6. Stop replay to restore the paused live position and recording. Start a new drive with Reset. Reset preserves the local profile. Calibration starts a new recording. A recording freezes after 30 seconds or at the event budget, whichever comes first. The first gameplay contact starts the clock. Cancel pauses it and clears touch ownership.

The calibration profile and bounded recording stay in the game process unless the player explicitly saves a movement CSV. The profile is not included in the CSV. Ending the process loses the profile and unsaved data. Nothing is sent to Companion. The game uses touch-only personalization. This prototype does not estimate aim or apply a correction to the look control.

## Frozen settings

| Item | Setting |
|---|---|
| Start | x = z = 0 m, yaw = pitch = 0 degrees, facing +Z |
| Fixed physics | 5 ms steps, same event order for every lane |
| Movement | Unit-disc stick, radial dead zone 0.08, remainder linearly mapped to 3.2 m/s |
| Look | 180 degrees yaw and 135 degrees pitch per screen height, pitch clamped to ±77 degrees |
| Door | z = 6 m, 0.4 m thick, ±0.86 m opening, 0.25 m player margin on each axis |
| Route | Straight through doorway, right turn at z = 12 m, east corridor ending at x = 15 m |
| Raw | Original stick via the existing SDK at zero assist |
| Standard | Existing tuned One Euro, minimum 0.8 Hz, beta 1, derivative cutoff 2 Hz, full strength |
| Personalized | Existing `newLiveFilter`, profile fitted exclusively on the previous calibration, full strength |

The One Euro settings came from the original project's odd-ID development split in `docs/Replay-Benchmark.md`. The new FPS route and the recorded drive do not participate in tuning. The live slider affects play. Replay uses the frozen settings above even if the live slider changed. Camera input is identical across lanes. Replay suppresses weapon effects and scoring. The game computes all available lanes on the same frame, keeping the rendered workload paired. The fixed simulation rate makes no claim about actual display refresh or sustained FPS.

## Reading the results

- **Door / Clear** counts entries into blocked movement against the doorway, using 3 cm of separation before counting the next contact. Clear means the player's centre reached z ≥ 6.45 m. A player who never reaches the door may have zero contacts. Check Clear before interpreting a low count.
- **RMS cm** is the root mean square of lateral x displacement from the intended first-lane centreline over active movement steps before first reaching z ≥ 9.25 m. This includes bias, intentional sidesteps and steering corrections. A shorter or blocked drive can change the observation interval. Compare similar completion states.
- **Turn ms** is the median signed movement-filter delay relative to Raw, in software time. The existing `ReplayInsights` estimator identifies stable stretches from the recorded raw movement using 200 ms blocks, requiring at least 600 ms per stretch and about 45 degrees of direction change. It searches for the projected halfway crossing sustained for 20 ms during the same contact. The windows are identical across modes. The 1 ms signal query grid cannot improve source timestamp accuracy. Batched callbacks older than the latest game clock are clamped to that clock in delivery order.
- **Matched** reports successful crossings over qualifying raw turns. A dash means insufficient evidence. A release, prolonged stop, look-only rotation or gradual curve can produce no eligible turns. Never score an unmatched crossing as zero delay. A zero difference means matching the Raw crossing time. Player intent is estimated on free play.
- None of these timings measures touch-to-display latency. Measuring that requires an independent physical test. A recorded drive only describes that drive. Lower drift alone is insufficient to claim a benefit.

## Reproduce the software checks

From `RangeLab/Android` with JDK 17 and the Android SDK configured, run

```powershell
.\gradlew.bat :core:verifyRange
```

The checks compare the existing Unity bridge to the reference lane on both original rover traces across all modes. A separate in-process smoke test uses isolated controllers. The gesture checks cover three simultaneous roles, release and cancel with look still active, pointer reuse, a late down event, mid-hold Off, pause, disconnect, a sustained doorway block and calibration gating.

The new open-loop test records synthetic inputs through the game interface. The calibration follows the six original cues with a small 8 Hz perturbation. The independent drive uses Java Random seed `0x52414E47454C` for the phases of 6.2 and 8.45 Hz perturbations. Its 820 movement samples at 10 ms intervals hold forward until 4200 ms and right until release at 8200 ms. No output or collision feeds the input generator. Checks require doorway clearance, one matched turn, travel through both legs, and reproducible final coordinates and report when the replay camera or callback spacing changes. The comparison labels ties and regressions at displayed precision. These are deterministic software checks, separate from a physical phone run.

## Engine interface

The game thread owns one `dev.steadyplay.range.RangeEngine` instance. Pass the same monotonic millisecond clock to input and render calls. Process all touch events before the frame's tick. On pointer down, choose a role and retain that role until up or cancel. There is no reassignment when a finger crosses another control.

| Call | Meaning |
|---|---|
| `input(id, kind, phase, ms, x, y)` | Kinds 0 move, 1 look, 2 fire. Phases 0 down, 1 move, 2 up, 3 cancel. Move uses displacement in stick radii, look uses absolute positions in screen heights, both right/up positive. |
| `configure(mode, strength)` | Returns the applied mode. Modes 0 Raw, 1 Standard, 2 Personalized. Strength 0–100. Missing profiles fall back to Standard. Zero strength forces Raw. Re-acknowledge changes after a fit. |
| `calibrate()`, `cue()` | Start calibration and read the current cue or retry message. |
| `cancel()`, `disconnect()` | Cancel releases all pointers and pauses. Use on focus loss and panel opening. Disconnect also resets the mode to Raw. Clear matching finger IDs on the host. |
| `replay(mode)`, `stopReplay()` | Start comparison following the selected lane, or restore live state. A false start means no eligible recording or unavailable mode. |
| `report()` | Read the table during replay and after completion, polling until the turn analysis finishes. |
| `movementSnapshot()` | Capture the paired live movement log for local export. Returns null before the first movement contact. Does not consume or modify the log. |
| `selfCheck()` | Run the known-trace bridge smoke test without touching player data. |

`tick(ms)` returns one float array. Boolean fields are 0 or 1.

| Index | Field |
|---|---|
| 0–3 | World x, z, yaw, Unity pitch in degrees |
| 4–7 | Stick x, y, fire held, one-frame fire pulse |
| 8–9 | Elapsed seconds, doorway contacts |
| 10–12 | Calibration fraction and cue target x, y |
| 13–14 | Replay camera mode or −1, replay fraction |
| 15–16 | Calibration status (0 idle, 1 active, 2 fitting, 3 success, 4 retry), valid profile |
| 17–20 | Applied live mode, applied strength in percent, recording available, replay complete |
| 21–26 | Paired comparison x, z for Raw, Standard and Personalized in order, live or replay. Show only the pairs indicated by index 28. |
| 27 | Recording frozen. Reset to drive again. |
| 28–29 | Comparison lane count, movement CSV available. |

## Recorded software check on 18 December 2026

The JVM `:core:verifyRange` run passed 10,338 bridge comparisons, the independent control checks, the calibration checks and the synthetic drive. The same replay produced identical final coordinates and report with one batch, 17 ms callbacks and 6 ms callbacks.

| Mode | Door contacts | Cleared | RMS lateral displacement | Added turn time | Matched |
|---|---:|---|---:|---:|---:|
| Raw | 0 | Yes | 0.8 cm | 0 ms | 1/1 |
| Standard, tuned One Euro | 0 | Yes | 1.6 cm | +10 ms | 1/1 |
| Personalized | 0 | Yes | 2.4 cm | 0 ms | 1/1 |

All three tied on doorway contacts. Both assisted modes **increased** lateral displacement on this drive. Personalized had 0.8 cm more drift than Standard and matched Raw's turn timing. Standard trailed both by 10 ms. A filter can smooth the stick while accumulating an offset in world position. This single synthetic run provides no evidence that assist improves doorway clearance, and no physical display latency or human performance was measured. Keep the original settings for replication. Any retuning requires a separate evaluation drive.

Re-running the same synthetic drive after the quiet-hold update gave 2.6 cm lateral RMS for Personalized (previously 2.4 cm). Door clearance, contact counts and measured turn timing did not change. This is a regression check on the same drive, not independent confirmation.
