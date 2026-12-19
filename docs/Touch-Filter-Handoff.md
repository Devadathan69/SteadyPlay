# Touch filter integration

**v0.3.0 development · 18 December 2026.** The current live response and the historical V2 benchmark share the V1 touch profile format. The app, replay and [SDK preview](SDK.md) use `newLiveFilter(profile)`. Keep `newFilter(profile)` for reproducing the [frozen V2 simulations](Replay-Benchmark.md). The published v0.2.0 APK predates these [development changes](Release-0.3.0.md).

## Calibration and live play

1. Feed the initiating pointer's historical and current events in timestamp order. Use normalized stick radii with right and down positive. Call `motion.atTouch(uptimeMs)` before changing the time origin. Calibration excludes lift gaps. Live runs keep them.
2. On completion, cancel the active contact and check `cal.hasCoverage()`. Snapshot `cal.samples.toList()` on the UI thread. Run `fit(samples)` on a worker. Drop late results when the activity or calibration attempt changes.
3. On `FitResult.Retry`, show the reason and keep the prior compatible profile. Raw and One Euro remain available. A quiet finger can meet the time requirement and still produce too few measured windows. Never fabricate Android MOVE events.
4. On `FitResult.Success`, take `result.profile` and its `quality`. The summary counts usable hold and sweep windows and reports jitter and comfortable deflection in stick radii. Discard the calibration snapshot after fitting. Freeze the active profile, course and strength for each drive.
5. Use `Lane(Blend(newLiveFilter(profile), level / 100f), layout)` for personalized play. Strength ranges from 0 to 100. Zero bypasses smoothing. Each lift, cancellation or new contact resets filter history. Project quiet holds without advancing real event history.

### Optional sensor assistance

Run `fitMotion(samples)` separately on the same snapshot. It fits six-axis ridge regression on settled 400 ms windows and checks generalization across hold cues. If it qualifies, use `withMotion(newLiveFilter(profile), pairedProfile)` inside `Blend`. The warm touch path remains available when readings are absent, stale or unreliable. A null fit is normal on a braced phone. Only show a fourth replay result if motion actually changes a sample.

`holdPeak(samples)` estimates a repeatable 3–12 Hz component when at least three hold cues agree. This diagnostic does not change steering. Repetition in simulations can itself introduce a peak.

### Storage and consent

`PlayerSettings` keeps hand, course and refresh preferences separately from profile consent. Touch profile saving is off by default. Enable it only after explicit consent on a personal device. `ProfileStore` maintains a private slot per grip and Android display rotation, including reverse landscape. The app selects `Grip.LEFT` or `Grip.RIGHT`. Invalid or mismatched profiles are ignored.

Serialize disk work off the UI thread. Do not activate a late load after a hand change or once driving or calibration begins. A save failure leaves the session profile usable. Offer deletion of the current slot and a global opt-out with erasure. Clear session state on a slot change or deletion. Raw samples and motion coefficients remain in memory. A restored touch profile needs a new calibration for Motion. The debug runner sets `dev.steadyplay.qa.ISOLATED`, which selects `qa-player` preferences and `qa-` profile filenames across activity recreation. The runner never uses real player preferences.

## Replay and evaluation

Create independent `Lane(Raw(), trace.layout)`, `Lane(OneEuro(), trace.layout)` and, when fitted, `Lane(newLiveFilter(profile), trace.layout)` instances. Add Motion under the conditions above. Replay uses full strength and a shared end time. A recording stopped at live arrival can truncate another lane. Report missed and pending gates separately.

Run `ReplayInsights.analyze(trace, filters, courses)` off the UI thread using fresh filters in the same order as the visible lanes, Raw first. Use the corresponding final course states. Wobble is duration-weighted RMS around each hold's own mean. Signed delay measures the first halfway crossing sustained for 20 ms against Raw. The 1 ms signal grid describes analysis resolution. Actual input precision depends on device sampling. Unmatched crossings remain missing.

Only the exact scripted tutorial has known cues in the app. Free-play comparisons estimate holds and turns from Raw once for all lanes. Record coverage and matched counts with every estimate. For formal evaluation, use separate fixed-duration episodes with external intent labels. Include small sustained corrections and a sharp turn after an event gap. Freeze parameters on development data and use new confirmation data for the live response.

## Model reference

The class-balanced logistic fit uses 80 ms windows, clips features at ±4 standard deviations and runs 480 full-batch updates with L2 = 0.001 and an unpenalized intercept. Holds and sweeps have equal weight in normalization and loss.

The original response (`originalFilter`) interpolates from 1.6 to 48 Hz across probabilities 0.25–0.85. V2 adds multiscale drift confirmation and adapts quiet grace to measured intervals bounded to 4–20 ms. Large steps take the fast path. Projection reaches the last measured position by 770 ms. The live response additionally fits a time-weighted line over 240 ms. A small sustained, nearly straight correction can raise the cutoff floor up to 3.25 Hz. This rule can miss noisy corrections or follow very slow involuntary drift. Historical V2 results do not evaluate it.

For a hand check, move right by 0.005 stick radii every 10 ms. Over 80 ms, net displacement is 0.04, path speed is 0.5 radii/s and straightness is 1. For a test profile with net mean 0.02, scale 0.01, weight 2 and all other coefficients zero, the logit is 4 and turn probability is 0.982. Changing the mean to 0.06 gives −4 and 0.018. `FilterChecks` verifies the fast and slow responses on the frozen V2 path.

## Checks

Run `sh gradlew :core:check` or `.\gradlew.bat :core:check` for the shared and model suites, including motion regression, slow corrections, replay analysis, the SDK adapter and known-answer benchmark checks. See the [README](../README.md) for manual and Android smoke checks. Alternatively use Kotlin 2.2+ and JDK 17 from the repository root.

```sh
kotlinc core/src/main/kotlin checks -jvm-target 17 -include-runtime -d /tmp/steadyplay-checks.jar
java -cp /tmp/steadyplay-checks.jar dev.steadyplay.FilterChecks
java -cp /tmp/steadyplay-checks.jar dev.steadyplay.VerifyKt
```
