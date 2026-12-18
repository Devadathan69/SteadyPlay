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
