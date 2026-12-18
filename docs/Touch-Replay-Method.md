# Paired touch replays from smartphone drawings

These are **simulated joystick sessions**. The perturbations come from real finger drawings; the intended commands and their timing are scripted. No participant played SteadyPlay or performed its calibration in this dataset. The residuals are not ground-truth tremor.

## Reproduce

From the repository root, use Python 3 with NumPy and SciPy. Versions used for verification: Python 3.12.14, NumPy 2.0.2, SciPy 1.18.0.

```sh
python3 tools/recordings/touch.py /home/mathew/Downloads/dump/steadyplay-data
```

The argument is an external data directory. The script downloads the unmodified S2 ZIP once, verifies its SHA-256 on every run and reads it in memory without unpacking it. To run offline, place the same ZIP at `10.1371.journal.pone.0327733.s002.zip` in that directory. A different checksum stops generation. There is no random seed or fitting step.

* `source-runs.csv` records the ZIP member, original row count, duplicate and gap counts, selected start/end times in source milliseconds and retained sample count for each drawing.
* `replays/cal-001.csv` through `cal-058.csv` use **Spiral only**. `replays/drive-001.csv` through `drive-058.csv` use **Wavy only**. The three-digit source ID, not directory order or diagnosis, pairs the tasks. The script requires exactly one drawing per ID per task. No Wavy samples or statistics enter calibration.
* `replays/cal-000.csv` and `replays/drive-000.csv` contain just the commands, on identical clocks. This is a control, not a participant. Keep each participant's two files together in any downstream split. The source IDs are group-ordered; a consecutive range may not represent both groups.

## Offline conversion of each drawing

1. Read only screen X, Y in pixels and elapsed milliseconds. Keep the last event for equal timestamps; reject backwards time or nonfinite values. Split at intervals over 50 ms (three nominal 60 Hz periods). Select the longest run by elapsed time, earliest on ties, requiring at least two seconds. This discards shorter runs rather than bridging gaps, compressing pauses or concatenating strokes. The archive contains 10 duplicate timestamps and 90 gaps by these rules.
2. Linearly interpolate both axes within that run onto a 60 Hz grid starting at its first timestamp and ending at or before its last. This uses the study's nominal sampling rate while respecting recorded elapsed time. Do not stretch a drawing to the simulated duration. Retain screen axes (+X right, +Y down). Convert pixels to mm by multiplying by 25.4 and dividing X by 403.411 and Y by 401.594, from `Dataset/data description.docx`.
3. Estimate the slower drawing trajectory separately on each axis with a second-order Butterworth low-pass (2 Hz design cutoff, 60 Hz sampling), applied forward and backward with SciPy `sosfiltfilt` and default padding. Subtract that trend from position. This fixed separation attenuates slow path motion while retaining faster deviations. Forward/backward filtering uses future drawing points; it is an **offline fixture construction** operation, never a live steering filter. It operates before adding any joystick commands, so it cannot smooth the scripted turn.
4. Drop 30 samples (0.5 s) at each end to reduce edge effects. Divide both residual axes by a fixed **10 mm stick radius**: one centimetre of finger travel from centre to rim, or a 20 mm diameter thumb control. This is a physical scenario assumption, not a measured device layout. A 1 mm displacement is 0.1 stick units for every ID and task. No participant scaling, axis rotation, injected noise, IMU data or tuning against filter or course results is used.
5. Taper the first and last 100 ms of the retained segment between zero and full weight with a squared sine ramp (seven samples including endpoints). Repeat the segment in order, truncating at session end. This avoids position jumps at joins but creates periodicity and brief quiet edges. The retained segments span 105–931 samples for Spiral and 109–651 for Wavy. Repeats are not independent observations.

## CSV and commands

Each file has header `ms,x,y`. Times are integer relative milliseconds, rounded from a 60 Hz clock. Interpret the first row at zero as DOWN, interior rows as MOVE, and only the last row as UP at `(0,0)`. Zero displacement during contact is valid. There is no motion or contact column. At each contact sample, add the two-axis residual to the clean command, then radially cap the vector at one (a `1e-7` inward margin protects CSV and Float rounding). Release always overrides the residual.

**Calibration:** 1,801 data rows including release at 30,000 ms. The six consecutive 5,000 ms cues follow `Cue.target` in `core/src/main/kotlin/dev/steadyplay/input/Calibration.kt`: centre `(0,0)`, up `(0,-0.68)`, right `(0.68,0)`, left `(-0.68,0)`, then slow and fast horizontal sweeps. Sweep X is `-0.68 cos(2π × cycles × phaseMs / 5000)` with one cycle then three, phase reset per cue, Y zero.

**Drive:** 572 data rows including release at 9,500 ms. The command is `(0,-0.8)` before 3,125 ms and `(0.8,0)` from 3,125 ms onward. Insert an event at exactly 3,125 ms, halfway between two grid points. Average just their residuals and apply the new command immediately. From 4,500 to 6,500 ms add `0.12 sin(2π × (ms - 4500) / 2000)` to Y, with zero endpoints. This deliberate correction peaks positive at 5,000 ms and negative at 6,000 ms; it is part of the clean target even in control 000.

The control commands assume instantaneous cue changes and perfect tracking. The drawing residual can include intentional corrections, corners, touch quantization and device processing; it can also lose slow involuntary motion. Transferring it between tasks assumes additive displacement independent of joystick intent. These fixtures support controlled replay checks, not claims about patient gaming, real calibration quality, clinical symptoms or on-device effectiveness.

## Source and attribution

Zhaohui Zhu, E Wu, Pengfei Leng, Jiajun Sun, Mingming Ma and Zhigeng Pan (2025). *Finger drawing on smartphone screens enables early Parkinson’s disease detection through hybrid 1D-CNN and BiGRU deep learning architecture*. PLOS ONE 20(7): e0327733. S2 File, Dataset. The replays adapt this work as described above.

Article: https://doi.org/10.1371/journal.pone.0327733

Dataset: https://journals.plos.org/plosone/article/file?type=supplementary&id=10.1371/journal.pone.0327733.s002

License: CC BY 4.0 https://creativecommons.org/licenses/by/4.0/

ZIP SHA-256: `51c2d5c8fdb28d0e1085854aab492f3bafe0c2fc66b808d052ce32617672e906`
