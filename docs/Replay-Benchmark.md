# Recorded-residual replay protocol

This is a simulation benchmark, not a human gameplay trial. Use one driving episode per participant, with calibration and driving residuals from different tasks. Do not use the tutorial, put target labels into the filter, or manufacture a synchronized phone/hand recording by joining independent datasets.

## Development and freeze

- IDs 001–058: odd IDs for development, even IDs held out (14 Parkinson's and 15 controls in each half). ID 000 is a separate noise-free known-answer check. Do not select participants by fit quality. Log every retry and use the tuned reference when no profile fits.
- In development, compare the original `410e4ca` V1 to Raw and One Euro on identical events. Select the reference from minimum cutoff {0.8, 1.4, 2.5} Hz × beta {1, 2, 4, 8} × derivative cutoff {1, 2} Hz. Keep the existing 16 ms idle extension. Minimize median per-run sum of hold RMS, slow RMSE, bias, outstanding gates and DNF penalty, plus 0.0004 per positive millisecond of p95 lag and one per missed/pending gate or DNF across the split. No tuning against even IDs.
- Favor lower hold RMS than the tuned reference (goal 15%), without extra gate misses, fewer completions or materially later turns; check bias and the deliberate correction separately. Retain the simpler option when results are inconclusive. Freeze settings before running the test split. If test results influence future revisions, gather a new confirmation set.

## Measurements

- Replay 9.5 seconds even if one lane reaches the dock earlier. Use the same `Lane`, independent filter state and full strength in all modes. Fixed simulation turn at 3125 ms, secondary slow correction at 4500–6500 ms. Query the 50% turn projection crossing held for 20 ms on a 1 ms software grid over 2800–4100 ms and subtract the raw crossing. Count non-crossings. This is algorithmic delay on a scripted step, not a display or touch latency test. A 1 ms query interval does not give 1 ms input resolution.
- On a 5 ms grid, pool within-hold squared 2D distances to each hold's own output mean, then take the square root. Compute duration-weighted mean distance of those means to the intended directions. Hold intervals in ms are [500,3000), [3500,4400), [6900,8800). Slow RMSE uses both axes relative to the intended sine correction, with no time alignment to hide lag. Units are stick radii. Report participant medians, nearest-rank p95 delays, total gates by status, completion and finisher times.
- Keep raw data, individual scores and traces outside Git. Commit only aggregate results and reproducible code. Data-derived residuals include intentional corrections, device noise and extraction artifacts; they are not labelled tremor or a measure of clinical benefit.

## Frozen settings

One Euro: 0.8 Hz minimum, beta 1, 2 Hz derivative. V1 is the original response from `410e4ca`. V2 keeps the same fitted profile and adds two time scales (2 and 0.65 Hz) to check drift against a personal noise floor. A 1.35 Hz average of their vector difference distinguishes sustained corrections from opposing movements. Its hold cutoff starts at 0.74 Hz. A clear step or large straight displacement gets the fast 48 Hz response, and the quiet-contact grace tracks event intervals rather than screen refresh. These are provisional engineering settings selected on the development split. Frequency estimates are diagnostic only.

Controls: `SharedV2` reuses the median-jitter development profile for everyone (one development record therefore self-matches). `NoClassifier` suppresses the learned probability boost while keeping the same individual's noise thresholds, drift detector and fast path. Compare against both before attributing effects to learning. On development only, pair the 96 sorted independent Strathclyde motion streams round-robin with odd-ID simulated calibrations starting 1 s into each stream. Test for false fusion activation, **not** improvement. Use the original values; the app expects gravity-inclusive acceleration and low magnitudes will be rejected. This control cannot isolate the cause of rejection.

## Reproduction

Use an external data directory. See `Touch-Replay-Method.md` and `External-Data.md` for provenance. Python 3.10+, NumPy ≥1.22, SciPy, JDK 17 and the Android SDK as in the README. Start with a fresh `imu` directory.

```sh
D="$HOME/Downloads/dump/steadyplay-data"
python3 tools/recordings/touch.py "$D"
python3 tools/recordings/phone.py "$D/../phone_data.zip" "$D/imu" > "$D/phone-summary.json"
sh gradlew :core:check :core:benchmarkTouch -PdataDir="$D" -Psplit=dev
python3 tools/recordings/summarize.py "$D/scores-dev.csv"
sh gradlew :core:benchmarkTouch -PdataDir="$D" -Psplit=test
python3 tools/recordings/summarize.py "$D/scores-test.csv"
```

### Compare the current rover filter

Add `-PincludeLive=true` to score `newLiveFilter(profile)` and the frozen `previousLiveFilter(profile)` (v0.3.0) on the same traces at full strength, with the same fit and fallback as frozen V2. This writes `scores-live-dev.csv` or `scores-live-test.csv` without overwriting the frozen scores. The summarizer adds paired comparisons against V2 and the previous live filter. Use a scratch data directory to avoid overwriting previous results.

```sh
sh gradlew :core:benchmarkTouch -PdataDir="$D" -Psplit=test -PincludeLive=true
python3 tools/recordings/summarize.py "$D/scores-live-test.csv"
```

In the 20 December 2026 rerun of the v0.3.0 rover filter (`ac9cb31`), all 29 test replays fitted. Live's median hold RMS was **0.014486** vs **0.018048** for tuned One Euro, a 19.7% reduction (paired 95% interval −4.5% to +27.2%; lower on 22/29). On the 14 Parkinson's-source replays the reduction was 11.7% (−25.4% to +28.7%; lower on 10/14).

Live's overall median wobble was 1.8% higher than frozen V2's. Both had the same median slow-correction error (0.034691) to six decimals: Live was lower on 11 replays, tied on 15 and higher on three. Both matched Raw's scripted turn timing. Every mode passed 145/145 gates. This is a retrospective check against the existing split, not fresh confirmation of the current filter or a test with players.

### Live quiet-hold update

The current response uses the existing 240 ms stroke window to distinguish an oscillating hold from a coherent movement. With evidence of an oscillating hold and little sustained drift, it lowers the minimum cutoff by up to 0.20 Hz. The fast-step and slow-stroke responses remain in place. Settings for this update were evaluated on odd IDs before scoring even IDs; these remain the same drawing-derived fixtures, not a new gameplay dataset.

| Split | Mode | Median hold RMS | Median slow RMSE | Turn delay median / p95 ms |
|---|---|---:|---:|---:|
| Development | Previous Live | 0.016014 | 0.038173 | 0 / 0 |
| Development | Current Live | 0.015892 | 0.038226 | 0 / 0 |
| Held out | Raw | 0.037775 | 0.034665 | 0 / 0 |
| Held out | Tuned One Euro | 0.018048 | 0.034716 | 8 / 8 |
| Held out | Previous Live | 0.014486 | 0.034691 | 0 / 0 |
| Held out | Current Live | 0.014428 | 0.035138 | 0 / 0 |

On the 29 held-out traces, the current filter lowered hold RMS on 27/29 compared with Previous Live, a small 0.4% reduction in the median (paired 95% interval +0.1% to +1.9%). It lowered the median by 20.1% vs One Euro (−4.0% to +29.1%; lower on 22/29). Slow RMSE got worse vs Previous Live. All modes cleared 145/145 gates, finished 29/29 runs and registered every scripted turn. The software crossing timing is not a physical latency measurement.

## Results · 18 December 2026

Frozen benchmark revision `8dd69b6`. Data: Zhu et al. smartphone drawing **residuals transferred to simulated joystick commands**. See `Touch-Replay-Method.md` for source, physical scale, filtering and repeated segments. A source group is a property of the original drawing study; these are not confirmed tremor events. Neither personal calibration nor a game session was measured on a human here.

All 29 development and 29 held-out captures fitted. The original V1 overreacted to short consistent arcs, giving 0.044131 median hold RMS on development vs 0.021858 for tuned One Euro. V2 reached 0.016014, at the cost of worse development slow RMSE (0.038173 vs 0.035708). Only odd IDs informed changes.

### Held-out simulations (29 even IDs)

| Mode | Hold RMS | Bias | Slow RMSE | Added turn median / p95 ms | Median dock ms |
|---|---:|---:|---:|---:|---:|
| Raw | 0.037775 | 0.002043 | 0.034665 | 0 / 0 | 8780 |
| Tuned One Euro | 0.018048 | 0.001655 | 0.034716 | 8 / 8 | 8800 |
| Original V1 | 0.036634 | 0.002591 | 0.035869 | 0 / 0 | 8780 |
| V2 | 0.014233 | 0.001532 | 0.034691 | 0 / 0 | 8775 |
| V2, shared profile | 0.014272 | 0.001444 | 0.034656 | 0 / 0 | 8775 |
| V2, classifier disabled | 0.014233 | 0.001528 | 0.034691 | 0 / 0 | 8775 |

- V2 reduced median RMS by 61.1% vs V1 and 21.1% vs tuned One Euro. The latter is a **ratio of medians**, with a 95% paired participant bootstrap interval of **−4.3% to +27.2%** (10,000 draws, seed 20261218). The point estimate beats the 15% goal; the interval includes no improvement. V2 beat One Euro on 22/29 holds by run, lost on seven, and the worst regression was +42.1% RMS. Slow error was lower on 15/29 and higher on 14/29.
- PD-source drawings (14): RMS 0.019625 → 0.017305, 11.8% lower (interval −25.2% to +28.7%); slow RMSE 0.037256 → 0.038280, **worse**. Control-source drawings (15): RMS 0.013521 → 0.009840, 27.2% lower (interval +2.6% to +27.2%); slow RMSE 0.034067 → 0.034260. Group findings are exploratory and not a comparison of diagnoses.
- Every mode finished 29/29 and passed 145/145 gates, zero misses, pending gates or non-crossings: a ceiling effect. The turn was an abrupt step inserted at 3125 ms between two 60 Hz grid samples. Zero added delay means the same threshold-crossing event as Raw, **not** zero physical latency. Slow movements remain a concern.
- Individual profiles improved median RMS only 0.27% vs the shared profile. Against the classifier-disabled control, V2 was better on seven, identical on 13 and worse on nine. The response change helps on these fixtures; incremental value of learned classification and individual fitting is **unproven**. Keep One Euro accessible.
- Unrelated IMU stress: 171,948 of 172,800 calibration contacts had fresh pairs; zero of 96 unrelated streams qualified for motion fitting. That demonstrates fallback here, not a gain from fusion. Among 14,688 actual recorded **taps**, 14,640 had fresh matches. See `External-Data.md`. Only the PLOS source drives the course scores. The pen, tracking and wrist archives are not pooled with phone input.

SHA-256 of untracked per-run CSVs, generated with JDK 17 on Linux:

```text
d7473357324aa476c5a1ce244103565d3130256ce6c15e33818e6120eb8033f4  scores-dev.csv
942abd827ad0db8f21d6afa68206b286f02159bbd4397a24ad7d4cd5e7f9d8b8  scores-test.csv
```

## Android verification

API 36 x86_64 Android Emulator, Pixel 7 hardware profile, synthetic input, 18 December 2026. The instrumentation runner passed all 11 checks (`STEADYPLAY_PASS`), including six-prompt on-device fitting, cancelled recalibration retaining the prior profile, smoothing a new movement, and replaying a distinct third lane. The first run exposed a scheduler-dependent test: waiting 45 ms between injected moves plus emulator overhead could leave too few valid training windows. The runner now timestamps scripted positions every 16 ms and delivers outstanding events together when delayed. The app's 64 ms training-gap rule was not relaxed. The raw full-stick route took 7,020 ms and the tuned reference 7,120 ms to dock. Those are course times, not algorithmic delays. The older Xiaomi report describes a different build and reference.

No physical iQOO measurement or successful real paired motion trial has been made. On the target phone, use Device to compare closest-to-60 and highest supported same-resolution modes. Record actual display rate, draw rate, timing percentiles, proxy coverage and sensor freshness. Do not interpret a selected mode as delivered FPS or a software draw timestamp as touch-to-photon latency. Keep experimental motion off by default until paired results show benefit at comparable response time.
