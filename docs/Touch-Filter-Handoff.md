# Touch filter integration (profile v1)

The V2 steering response uses the V1 touch profile format. See `Replay-Benchmark.md` for frozen development settings and held-out simulation results. Experimental motion coefficients are session-only.

## Dathan: calibration and play

1. After `pad.cancel()` and `cal.hasCoverage()`, snapshot `cal.samples.toList()` on the UI thread. Pass the snapshot to `dev.steadyplay.filter.fit` on a worker. Drop the result if the activity or calibration attempt changed in the meantime.
2. `FitResult.Retry.reason` is for the player. Keep the previous profile; if none exists, offer Raw and One Euro. A valid 30-second capture can have too few **measured** hold windows for a model. Do not insert fake Android MOVE events.
3. On `FitResult.Success`, use `result.profile` and its `quality` (usable hold and movement window counts, jitter and comfortable deflection in stick radii). Keep the profile in memory unless the player opts into saving on a personal device. Discard the raw calibration snapshot after fitting.
4. Use `Lane(Blend(newFilter(profile), level / 100f))` for a new live run. Freeze the strength and profile for that run. For comparison, construct independent `Lane(Raw())`, `Lane(OneEuro())`, and `Lane(newFilter(profile))` instances. Use full strength on replay. Keep a reference to the **run's** profile so later recalibration cannot silently alter a replay.
5. A touch profile alone has no sensor coefficients: `newFilter(profile, useMotion = true)` returns touch fallback. To fit experimental motion call `fitMotion(samples)` separately. It uses six-axis ridge regression on 400 ms settled windows and checks generalization across hold cues. If a motion profile qualifies, use `withMotion(newFilter(profile), pairedProfile)` inside `Blend`. Runtime corrections require synchronized, reliable evidence. The UI suppresses the fourth result unless at least one sample changed. A null motion fit is normal on a braced phone.
6. `holdPeak(samples)` estimates a repeatable 3–12 Hz component in the calibration holds when at least three cues agree. It is displayed as a diagnostic and does not change the steering response. Repetition in a simulation can itself introduce a peak.

### Optional storage

On a personal phone, instantiate `dev.steadyplay.profile.ProfileStore(context, personalDeviceOptIn = true)` after opt-in. On a worker thread call `save(profile, grip, rotation)` and check its Boolean result. There is one app-private slot. `load(grip, rotation)` returns null if the profile is absent, invalid, or incompatible with that grip and display rotation. Use `Grip.LEFT`, `Grip.RIGHT` or `Grip.TWO_HANDED` and Android's `Surface.ROTATION_*` values. `delete()` is available even without opt-in; clear the in-memory profile and return to Raw as well. Storage is disabled by default.

## Hans: comparisons

Give every filter the same fixed-duration episode with external intent labels. A trace cut at the live player's dock time can truncate another lane. Compare the 50% sustained turn crossing against raw, not the time difference at the dock. Include slow corrections and a sharp turn after an event gap. Freeze the reference and touch settings on development data before scoring evaluation traces.

The original response (`originalFilter`) uses a 1.6–48 Hz cutoff with a smooth transition from probability 0.25 to 0.85. A single step exceeding the larger of six times the jitter and 18% of comfortable deflection (bounded to 0.10–0.50 radii) uses the fast cutoff immediately. V2 adds multiscale drift confirmation and adjusts the original 16 ms quiet grace to measured event intervals, bounded to 4–20 ms. Projection reaches the last measured position by 770 ms.

Training gives holds and sweeps equal total weight for both normalization and logistic loss. Features are clipped at ±4 standard deviations. The deterministic fit uses 480 full-batch updates, L2 = 0.001 and an unpenalized intercept.

Hand check: move right by 0.005 stick radii every 10 ms. Over 80 ms, net displacement is 0.04, path speed is 0.5 radii/s and straightness is 1. For a test profile with net mean 0.02, scale 0.01, weight 2 and all other coefficients zero, the logit is 4 and turn probability is 0.982. Changing the mean to 0.06 gives −4 and 0.018. `FilterChecks` verifies that the same drag follows the fast and slow responses respectively.

## Checks

`sh gradlew :core:check` runs the shared and model suites, including motion regression tests and known-answer benchmark checks. Alternatively use a Kotlin 2.2+ CLI and JDK 17 from the repository root:

```sh
kotlinc core/src/main/kotlin checks -jvm-target 17 -include-runtime -d /tmp/steadyplay-checks.jar
java -cp /tmp/steadyplay-checks.jar dev.steadyplay.FilterChecks
java -cp /tmp/steadyplay-checks.jar dev.steadyplay.VerifyKt
```
