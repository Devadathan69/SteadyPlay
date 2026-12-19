# SteadyPlay — Tremor-Adaptive Touch for Mobile Games

**Implementation plan · Updated 18 December 2026 · Open Innovation · iQOO Builders Cup, India**

**v0.3.0 development status.** The [current changes](Release-0.3.0.md) are in the source tree. The [published v0.2.0 Android build](https://github.com/Devadathan69/SteadyPlay/releases/tag/v0.2.0) predates this work. See the [README](../README.md) for build, installation and verification commands. The schedule, acceptance checks and targets below are the team's plan. Completion requires evidence from the selected revision.

**Prototype milestone** 20 December 2026, if shortlisted. The public schedule gives the date. The team lead should check the Reskilll dashboard and organizer email for the exact time, video limit and required link visibility. All work blocks below are internal estimates in IST. Move the freeze earlier if the portal requires it.

## 1. What the team will prove

A player makes one deliberate drag, holds through a narrow doorway, then turns right. SteadyPlay should reduce involuntary steering variation without making that turn feel late. The test is whether personal calibration beats a tuned generic filter and whether phone motion adds anything beyond touch alone.

The prototype is an offline Android app with one joystick in an original game. It needs no account or network. It cannot change input in third-party games. The longer-term product is a drop-in controller for game studios. A device-wide option would need a separate iQOO partnership and compatibility review. No overlay, accessibility injection, root access or proprietary game content belongs in this build.

**The essential demo**

1. Choose the hand, orientation and course. Switchback has a right turn and five gates. Precision narrows the gates and adds two small corrections. Show a scripted **Demo** separately from player input.
2. Tap **Calibrate** and follow six prompts for 30 seconds of contact. Lifting pauses calibration. A good fit enables Personalized. Show the retry or touch fallback when appropriate. Keep profile saving off on loan devices.
3. Set the live strength, drive and lift to stop. The mode and strength stay fixed for a scored run. Reset to change the settings. The player can use Raw or tuned One Euro without fitting.
4. Tap **Replay** to compare the same recorded input at full strength. Show Raw, One Euro and personalized touch when fitted. Include experimental Motion only if it changed a sample. Open **Compare results** to explain wobble, matched turns, gates and incomplete runs. Copy the CSV summary if appropriate.
5. Show **Device** measurements from a real drive. Distinguish the software event-to-draw estimate from steering delay and physical display response. Give an example of uncertainty or regression. End with the [Android controller and Unity integration preview](SDK.md).

**Current implementation.** The app fits a touch classifier locally, optionally fits a separate motion model and supports session-only or explicitly saved touch profiles by hand and rotation. Live play and the matching replay use a new response for slow corrections. Player replay estimates hold and turn segments from raw touch. Only the scripted demo has known intent cues in the app. Neither the tutorial nor those estimates count as held-out evaluation.

**Evidence boundary.** The [historical V2 benchmark](Replay-Benchmark.md) used 29 held-out drawing-derived joystick simulations. The ratio of median hold RMS values favored V2 over tuned One Euro by 21.1%. The paired 95% bootstrap interval ranged from −4.3% to +27.2%, seven runs worsened and all modes passed 145/145 gates. Individual fitting and classification added little in that comparison. Use fresh confirmation traces for the current response. Player effort, motion benefit and iQOO performance still require measurement.

## 2. Equal work split

The estimate is **18 focused hours each**, 54 team hours. The same owner builds, tests and explains each part. Each total includes integration and presentation work. Rebalance after the first integration if a task runs over by more than one hour.

| Owner | Deliverable | Planned hours | Review partner |
|---|---|---:|---|
| Devadathan M R (Dathan) | Android shell, stable joystick geometry, touch history, prompts and lifecycle | 4 | Hans |
| Dathan | Deterministic course, gate scoring, rover, raw capture, replay UI | 5 | Joseph |
| Dathan | Plug in profiles and all modes, fallback copy, strength, accessible layouts | 4 | Joseph |
| Dathan | Physical-device smoke tests, APK and clean build check | 3 | Hans |
| Dathan | Assemble team video and demonstrate the course | 2 | Both |
| Mathew Joseph | Define fit-quality checks, labelled windows, feature extraction and normalization | 4 | Hans |
| Joseph | Fit regularized classifier, profile versioning and local storage adapter | 5 | Dathan |
| Joseph | Tune One Euro and personalized filters, shared response curve and sensor guard | 4 | Hans |
| Joseph | Regression tests, held-out ablation analysis and model limitations | 3 | Dathan |
| Joseph | Model and comparison slides, record technical narration | 2 | Both |
| Mathew P Hans | Android sensors, timestamp alignment, capture health and lifecycle | 4 | Joseph |
| Hans | Trace schema, labelled simulator, deterministic benchmark runner and metrics | 5 | Joseph |
| Hans | Frame timing, refresh controls, sustained performance report | 4 | Dathan |
| Hans | Device matrix, voluntary effort test, evidence quality review | 3 | Dathan |
| Hans | Viability slide, package links and check submission receipt with team lead | 2 | Both |

**Ownership boundaries.** Dathan owns the Android entry point, board, joystick, shared contracts, course and SDK integration. Joseph owns the filter package, One Euro and profile adapter. Hans owns motion capture, device timing and the evaluation tools in `checks/`. Dathan wires the verification entry points. Coordinate contract changes before editing a teammate's file.

## 3. Build order and checkpoints

| Work block | Dathan | Mathew Joseph | Mathew P Hans | Exit condition |
|---|---|---|---|---|
| Dec 17 evening • 3 h each | Bootstrap app, joystick and course. Share contract examples. | Hand-compute sample features and one classification case. Set baseline parameters. | Define sensor time conversion, trace metadata and two labelled fixture seeds. | Everyone can run the same core checks. Review the portal deadline. |
| Dec 18 morning • 3 h each | Finish prompts, bounded recording and replay. | Window builder, quality gate and standardized training set. | Collect motion on a phone and expose a causal match for each touch. | One device yields a trace with explicit motion availability and phase labels. |
| Dec 18 afternoon • 4 h each | Wire trainer result, profile controls, failure UI and mode selector. | Fit, serialize, reload, infer and reset. | Expand generator, calculate wobble and delay, verify known answers. | A real calibration changes assisted steering. Raw and One Euro still work if fitting fails. |
| Dec 19 morning • 4 h each | Add four synchronized lanes, signal magnifier and results view. | Tune on development data only, freeze settings and review sensor fallback. | Run paired evaluation and 60 Hz versus fastest stable tests. | One immutable run bundle reproduces every score. Report harmful or inconclusive comparisons. |
| Dec 19 afternoon • 2 h each | Check clean install, interruptions and different aspect ratios. | Review held-out results and document limitations. | Run effort pilot if volunteers are available. Check consent and release evidence. | Freeze the candidate and record the three speaking segments. |
| Dec 19 evening • 2 h each | Edit the walkthrough and verify APK from the chosen revision. | Finalize model and evidence slides, verify numbers against exports. | Assemble submission links, check access and assist the registered lead. | Submission package ready that evening. Use Dec 20 only as contingency before the actual cutoff. |

**Merge sequence.** First integrate the shared sample types and raw course. Then integrate the touch trainer with `motion = null`, followed by sensor capture and the benchmark runner. Add the fourth lane only when it can be distinguished from the touch lane and its fallback is explicit. Freeze comparison parameters before opening evaluation traces. Preserve a known-good build at each checkpoint.

**Integration handoffs**

- Dathan shares `Sample`, `SteeringFilter`, `MarkedSample`, `Trace`, `CourseLayout` and `Lane`. Preserve the layout with every recording. Use the [SDK preview](SDK.md) for a game that owns its controls.
- Joseph supplies `fit(samples)`, `newLiveFilter(profile)` and optional `fitMotion(samples)` plus `withMotion(touch, pairedProfile)`. Fit on a worker and run inference synchronously on incoming samples. Keep `newFilter(profile)` frozen for historical V2 comparisons. See the [filter handoff](Touch-Filter-Handoff.md).
- Hans supplies `MotionSource.start()`, `stop()` and `atTouch(uptimeMs)`, plus device metrics and a reproducible evaluation protocol. Include paired touch and motion examples with a deliberately missing sensor interval. Keep the app's replay estimates separate from externally labelled scores.

## 4. Implementation specification

### A. Android app and game • Dathan

Use native Kotlin, Android Views and Canvas, with pure JVM code in `:core`. Target API 36 and support API 26 onward for the first build. Keep the course independent of display pixels and avoid per-frame bitmaps. Use real buttons and slider controls with readable labels, 48 dp targets, non-color status cues, a consistent stick radius across modes and optional left/right hand placement. Keep the player's thumb outside the track. Retain the last working profile if a new capture fails.

| Screen or state | Required behavior | Acceptance check |
|---|---|---|
| Ready | Show play, calibration and clearly identified simulated demonstration. Offer raw play immediately. | Airplane mode, fresh install, no permissions dialog. |
| Calibrating | Show target, instruction and contact-time progress. Pause on lift. Allow cancel and retry. | A 3 s lift adds 0 s to the recording. One stationary press fails coverage. |
| Ready with profile | Show grip, quality, touch or sensor status, strength and delete/recalibrate actions. | Reopening a compatible profile preserves output. Deletion returns to raw. |
| Driving | Respect the initiating pointer. Log batched samples, keep strength fixed per scored run, reset on release, cancel or background. | Extra fingers never steal the stick. Returning from Home produces no phantom motion. |
| Comparing | Freeze input and replay from zero with independent filter instances. Distinguish live, simulated and recorded traces. | Repeating a trace produces the same gates and coordinates at different render cadences. |
| Results | Show passed, missed, pending, completion, hold RMS, matched turns and signed delay. Label estimated and scripted segments. | Show N/A if there is too little data. Copied summaries retain source and coverage. |

**Joystick contract.** Use `MotionEvent` pointer ID, then look up its current index. Process historical samples oldest first. Compute the displacement relative to the fixed center and divide by radius. Radially cap length at one. Right is positive X, down is positive Y. Sample uptime is converted to nondecreasing milliseconds relative to the run start. Never divide by a duplicate timestamp. Preserve contact boundaries even at identical times. No gain, course knowledge, snapping or target following inside the model.

**Course contract.** A 1000 × 600 board starts at (180, 510), turns at (180, 135) and ends in a dock at (900, 135). Maximum speed is 150 units/s. The rover radius is 12. Clamp to board edges. Each 5 ms tick uses the input present at its start. Advance with the previous stick before applying the next event. A frame may preview the current position without overwriting the input history. Score each gate on its first forward crossing, including the rover radius. A clipped opening is a miss and the run continues. Show pending gates separately so stopping early cannot look like a perfect score. The clean full-up then right reference reaches the Switchback dock at 7,020 ms with all five gates passed. Precision narrows all openings and shifts gates four and five to Y = 167 and 111 respectively. Every lane uses the recording's layout. A run ends at the dock or 30 s, with a separate data-cap exit.

**Replay UI.** Draw Raw in amber, One Euro in lime, Personalized in cyan and Motion in coral with text labels. Overlay paths and use Raw for map gate symbols. Plot two seconds of horizontal steering during playback, then both axes over the full run. Mark Raw's halfway crossings with dashed lines. The results panel shows each lane's dock time, gate breakdown, wobble and added turn delay. All lanes share the recording's end time. A filtered rover may remain unfinished if the live run docked earlier.

### B. Calibration and learning • Mathew Joseph

Use the player's usual grip. Calibrate gameplay and evaluation in the same orientation. Store cue and settling state with each calibration sample. Keep the marked data in memory for fitting. Preserve run-relative timestamps and resolved motion with each gameplay sample for replay. A cue describes the requested movement and can be wrong if the player moved early, late or in a different direction.

| Contact time | Cue | Training treatment |
|---|---|---|
| 0–5 s | Rest at center | Measure variation around the center hold. |
| 5–10 s | Hold upward | Measure typical steady displacement and jitter. |
| 10–15 s | Hold right | Repeat for the other axis. |
| 15–20 s | Hold left | Include a second horizontal hold. |
| 20–25 s | Follow one slow sweep | Keep sustained movement. Exclude dwell near a reversal. |
| 25–30 s | Follow three faster sweeps | Include sustained changes at higher speed. Exclude ambiguous windows. |

1. Drop windows crossing releases, invalid coordinates, gaps over 64 ms, the first 500 ms after a phase change and 350 ms after a new contact. Require at least 20 usable windows per class, sufficient coverage of at least two hold cues, both sweeps and prompt agreement. Offer retry and baseline play when measured data is insufficient.
2. Compute robust hold jitter as median radial distance from each hold's median position. Estimate comfortable deflection from the noncentral holds. Guard zero scale with an epsilon. Preserve identical game gain for every mode.
3. Use an 80 ms trailing window for net displacement, path speed, straightness, reversals above the noise floor and radial spread. Guard zero-time divisions and use only observed samples. Never delay an event to wait for a future sample.
4. Standardize on the training data, clip extremes and fit a class-balanced L2-regularized logistic regression with an intercept. Review performance by held-out cue or repeat. Fit motion separately using ridge regression on paired settled hold windows when available.
5. For the current touch response combine turn probability, multiscale drift, a fast path for large steps and an extra 240 ms straight-line check for small sustained corrections. The latter can raise the cutoff floor up to 3.25 Hz. Smooth each axis with `alpha = 1 - exp(-2 * pi * cutoffHz * dtSeconds)` and blend by strength. Reset on release, cancellation and re-grip. Check that quiet holds settle without new move events.
6. Keep the tuned One Euro reference at minimum cutoff 0.8 Hz, beta 1, derivative cutoff 2 Hz and a 16 ms quiet grace. Evaluate all filters at full strength against the same data. Use Raw as the turn timing anchor.
7. Save only versioned touch model parameters, normalizers, quality and hand/rotation metadata with explicit permission on a personal device. Provide current-slot deletion and global opt-out with erasure. Reject malformed, incompatible or nonfinite profiles. Keep recordings, sensor readings and motion coefficients in memory.

**Model gate.** A clean drag, slow deliberate change, jitter-only hold, center rest, fast reversal, missing motion and release must each have a regression test. A classifier that simply smooths everything fails this gate even if wobble improves.

### C. Motion, performance and evidence • Mathew P Hans

**Motion capture**

1. Register gyroscope and accelerometer listeners only during active capture or play. Request an initial 100 Hz with zero batching latency, record the real rate and use bounded queues. Keep all filtering functional when a sensor is absent. Stop listeners in pause and after use.
2. Android touch event uptime and sensor elapsed realtime have different origins across sleep. At session start and after resume compute the offset between `elapsedRealtimeNanos()` and uptime converted to ns. Map each touch into sensor time before subtracting the run origin. Keep the latest available reading per sensor at or before that touch. Reject future events. Begin with a 30 ms maximum age and record the older reading's age. Test offset drift and gaps.
3. Remap axes for each display rotation. Acceleration includes gravity. Use settled 400 ms windows and check whether the six sensor axes predict touch residuals across held-out hold cues. Keep touch running continuously. Missing, stale or unreliable pairs must use the touch fallback. Never interpret a missing reading as measured zero.
4. Attach the resolved motion or null to each recorded sample in memory. Report pairing coverage separately from the fraction of samples corrected by Motion. Compare the two personal lanes on the same trace when corrections occur. Record a lack of motion evidence when the extra lane is suppressed.

**Evaluation records.** The app can copy the per-lane summary as CSV and the device report as text. For formal tests also record the code revision, course, source, seed or anonymous trace ID, external labels, split, timing units, grip, orientation, profile version, live settings, measured cadence, requested and observed display rate, device and OS. Keep labels outside `Sample`. Use synthetic fixtures in Git and exclude private profiles or identifiable records from submissions.

**Frame testing.** Use **Device** to request the same-resolution mode closest to 60 Hz and the highest available mode. Check the observed display rate during each run. If the top setting is unstable, try the intermediate rates offered for the session. Report only the rates tested. No iQOO refresh rate is assumed.

From the ready screen, reopen **Device** and tap **Run 90 s display check**. A fixed two-lane Switchback replay warms up for 30 s and measures drawing for 60 s. Use **Copy display check** for each run. Repeat three times per setting in alternating order, keeping brightness, power and thermal conditions comparable. Disable recording during timed checks. Target at least 95% of requested FPS with p95 frame interval below 1.5 frame periods in every run. Record insufficient frame coverage explicitly. Plan a separate 10-minute thermal soak for finalists.

Use live drives for sensor coverage, touch rate, inference and event-to-draw timing. Copy each **Device** report before the next drive. Keep display Hz, drawn FPS, missed deadlines or estimates and callback losses separate. Event-to-draw is a software proxy. Physical touch-to-photon delay needs a separate optical measurement.

## 5. Fair evaluation and release decision

### Dataset and protocol

The [synthetic matrix checks](../checks/MatrixChecks.kt) exercise both courses with paired, unrelated, braced and missing motion. Their scripted cases are regression fixtures. Keep them separate from the archived V2 figures and the following prospective evaluation protocol. Free-play summaries are exploratory. The app reports matched crossings separately. Its 1 ms analysis grid cannot improve the phone's input accuracy.

- Make a clean intended stick trajectory with a known hold, slow correction, sharp turn and release. Generate deterministic perturbations of varied amplitude, direction, oscillation frequency, phase, drift, irregular sampling and occasional missing samples. Include no-jitter controls, correlated phone motion, unrelated phone motion and braced-phone cases. Label all such data as simulated.
- Use separate episodes for calibration, development and final evaluation. Suggested seed sets are 1–10, 101–110 and 201–230. For the evaluation set run each seed under all four motion conditions. Keep a manifest of the full matrix and any failed runs. Do not reuse the tutorial or rename a development run as held out.
- For each episode instantiate four independent filters, feed identical touches and motion availability, and use the same tick schedule and course duration. Compare at similar turn delay by tuning on development data only. Freeze the parameters and decision rule before evaluating. If a test set informs changes, reserve a fresh set for confirmation.
- Keep replay performance separate from live steering. A person can correct their path in live play. A replay measures how the same controls propagate through each algorithm.

| Measure | Definition and reporting |
|---|---|
| Hold wobble | For each labelled stable hold, sample output on the same time grid. Compute the square root of mean squared 2D distance from that hold's output mean. Report in stick-radius units. Also report mean offset from the intended vector so a stable wrong direction is visible. |
| Turn response | Project the output change onto the intended turn axis. Find the first time it reaches 50% of the known change and remains there for 20 ms. Use the same criterion for raw. Pair by turn and subtract raw crossing time. Report signed median and p95 in ms, count non-crossings and list time resolution. Use event or interpolated output times. The course's 5 ms score clock is too coarse. |
| Course result | Report passed, missed and pending gates out of five, completion fraction and time among finishers. Count a timeout as incomplete. Include all seeds. |
| Motion gain | Compare touch plus motion directly against touch only, stratified by grip and sensor availability. Show the matched delay, wobble difference and missed-gate totals. |
| Runtime | Event-to-first-draw median/p95, inference p95, actual FPS, sensor and touch rates, jank and thermal drift. Keep this separate from algorithmic turn delay. |
| Effort | With consent, collect a 1–7 effort rating, 1–7 responsiveness rating, mode preference and one open observation. Report sample count and paired differences. |

**Proposed engineering targets**

- Raw at zero strength matches the input exactly. No motion survives a release. A frozen trace must reproduce positions and scores across rendering rates.
- Aim for at least 15% lower median hold RMS than tuned One Euro, with no increase in missed gates, no reduction in completion and fewer misses on sufficiently challenging traces. If both modes clear all gates, report a ceiling effect. Keep the geometry fixed for that test set.
- Aim for median added turn delay no greater than one measured display period and p95 no greater than two. One period is 16.67 ms at 60 Hz, 8.33 ms at 120 Hz and 6.06 ms at 165 Hz. Flag measurements too coarse to resolve this. Report non-crossings alongside percentiles.
- Ship motion as the preferred option only if it improves hold RMS over touch alone at comparable delay without worsening gates. Otherwise default to touch, show the ablation and retain motion as experimental. If personalization loses to the baseline, say so and keep the reference available.
- Target less than 1 ms p95 for per-sample inference on the tested phone. Verify offline start, no crash on repeated rotation or interruption, no sensor work in the background and no personal data in logs.

**Player feedback.** On a personal test phone, invite willing adults who already experience difficulty holding a direction. Explain the prototype, what is recorded, their right to stop and how to delete data. Do not ask for diagnoses or induce tremor. Offer practice, then alternate the order of raw and assisted runs between volunteers. Keep grip, course and rest comparable. Record aggregate feedback only with consent. If recruitment does not happen, report engineering evidence and leave the impact claim open.

## 6. QA, fallback and submission

| Failure | Owner and immediate response |
|---|---|
| Model unstable or calibration incomplete | Joseph rejects the profile and preserves the prior valid one. Dathan offers retry or baseline play. |
| Sensors absent, unrelated or stale | Hans logs the reason. Joseph uses the warm touch-only path with no sudden jump. |
| Replay differs by refresh rate | Dathan checks event order, time origins, release and fixed ticks before presenting a score. |
| No high-refresh mode or slow device | Hans reports measured rates. Dathan simplifies drawing while keeping inputs and physics unchanged. |
| Deadline pressure | Keep a real calibrated touch filter, fair baseline, one replay and verified numbers. Cut cosmetic extras first. If motion cannot be verified, explicitly label it pending. |

**Build and device checks.** Follow the [README verification instructions](../README.md#verification). Use the debug app and matching test APK. The v0.3.0 instrumentation must isolate QA preferences and profiles across activity recreation, leaving player settings and files untouched. Confirm the success marker and retain failure stages. Older Xiaomi and emulator checks cover previous builds.

Start on the available Android phone, then repeat on a second phone with another refresh mode. Test both landscape orientations, both hands, both layouts, narrow displays, cutouts, 1.3x font size, background/return, a second finger, repeated fast resets, stationary holds, interrupted calibration, disabled sensors and airplane mode. On a personal test device, verify opt-in restore, mismatched slots, deletion and erasure using disposable profiles. At the final, repeat the relevant matrix on the supplied device with saving disabled. Keep development-phone numbers labelled with their actual hardware.

**Round 2 evidence map**

| Published weight | What the reviewer should receive |
|---|---|
| Technical merit and feasibility • 35 | Reproducible repo, calibration fitting on the phone, causal inference, tests, frozen evaluation manifest and failure cases. |
| Innovation • 20 | The combined touch/motion ablation against a tuned One Euro reference, including when motion adds nothing. |
| Business viability • 20 | Start with an opt-in joystick SDK for small mobile game studios. Offer an integration pilot. Measure engineering time, voluntary usage and player effort before proposing licensing or an OEM deal. |
| Phone readiness • 15 | A real Android run with offline inference, graceful fallback, timing evidence and a supported-mode check. |
| Team video • 10 | A concise three-person demonstration with readable captions, one continuous live interaction and honest result labels. |

**Suggested 90-second video**, subject to the portal limit. Dathan shows the doorway challenge and the hold/turn prompts for 25 seconds. Joseph explains the fitted model and identical-input comparison for 30 seconds. Hans shows the results, sensor fallback and device performance for 25 seconds. Dathan closes with the integration path for 10 seconds. Mark any sped-up calibration footage. Include an uncut run separately if allowed.

**Submission checklist**

- [ ] Confirm all three names are on the registered team and check the exact deadline. Use the registered lead for submission.
- [ ] Verify a clean build and install from the chosen revision. Include run instructions, dependencies, attribution, test command, sample fixture, results and limitations.
- [ ] Check that the deck, video and results refer to the same build, phone and test split. Remove personal data, secrets and unauthorized branding.
- [ ] Check evaluator access to the repository, team video and pitch deck. Submit through Reskilll before the cutoff and retain the confirmation. No public release is required by this plan.
- [ ] If invited on Dec 22, confirm attendance during Dec 22–23. The Bengaluru final is Dec 26–27. Respect the loan device rules, NDA, HackTracker and announced freeze.

**Final 30-hour allocation if selected.** Hours 0–3 for setup and baseline on the iQOO 16. Hours 3–12 for real sensor alignment, profile tuning on development runs and frame pacing. Hours 12–20 for clean evaluation and the thermal soak. Hours 20–25 for accessibility fixes and regression checks. Preserve the last five hours for artifact verification, evidence capture and rehearsal, adjusted to the announced freeze. Respect the event's privacy rules and keep any personal volunteer data off competition devices.

## 7. References

- [Builders Cup programme, prototype eligibility and scoring](https://iqoobuilderscup.reskilll.com/) and [official terms, rounds and build rules](https://iqoobuilderscup.reskilll.com/terms/).
- [iQOO 16 display specifications and support caveat, note 13](https://www.iqoo.com/en/products/iqoo-16).
- [Android MotionEvent](https://developer.android.com/reference/android/view/MotionEvent) and [SensorEvent](https://developer.android.com/reference/android/hardware/SensorEvent) for event history, clocks and axes.
- [Android display rate guidance](https://developer.android.com/media/optimize/performance/frame-rate) and [FrameMetrics](https://developer.android.com/reference/android/view/FrameMetrics).
- [Casiez, Roussel and Vogel, One Euro Filter, CHI 2012](https://gery.casiez.net/1euro/) for the speed-adaptive reference.
