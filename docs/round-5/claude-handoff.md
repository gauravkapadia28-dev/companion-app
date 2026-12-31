# Claude Code Web Handoff — Companion Round 5, B04.1

> Historical handoff. See the [26 December results and outstanding blocker](build-log.md#device-results-and-decision) before resuming. Both candidates now run through MainActivity.

## Project Objective
Build Companion Android app following docs/round-5/ PRD and technical planning. Current milestone: B04.1 (compare two editor approaches on device).

## Authoritative Documents
- `docs/round-5/build-process.md` — Build process and consultant procedures
- `docs/round-5/build-log.md` — Authoritative evidence log
- `docs/round-5/implementation-briefs.md` — Task boundaries
- `docs/round-5/technical-planning.md` — Technical rules (see "Which Android parts to reuse")
- `docs/round-5/prd.md` — Product requirements

## Current Milestone and Stopping Point
**B04.1 — BLOCKED at genuine unresolved blocker.**

The task is to compare two editor approaches:
- Candidate A: Existing FirstRunScreen + WhoTheyAreScreen (separate forms)
- Candidate B: One shared Compose editor connected to both callers

**Stopping point:** Sol consultant decided to **defer selection** because the comparison methodology has a fundamental flaw — Candidate B is hosted in a separate debug Activity that doesn't go through the same startup/readiness/navigation path as Candidate A.

## Verified Milestones
- B01–B03 complete (verified in build-log.md)
- B04.1 debug harness and fixtures created and verified working
- Preliminary cold/warm open measurements collected (3 runs each)
- DeepSeek Flash analysis completed
- Sol consultation completed (decision: defer selection)

## Important Implementation Decisions
1. **Debug-only harness** in `app/src/debug/` source set — absent from release builds
2. **Fixture seeding** for two matched states: creation (no active character, FirstRun draft) and editing (active Mina + Chat with quoted reply)
3. **Candidate B shared editor** in `SharedEditor.kt` — minimal Compose editor with Name, Bio, Interests picker
4. **Harness Activity** `B041HarnessActivity` — debug-only comparison UI

## Unresolved Blockers and Reproduction Steps

### Blocker 1: Comparison Methodology Flaw
Candidate B is hosted in `B041HarnessActivity` (separate Activity), while Candidate A uses `MainActivity` → `Root` → `FirstRunScreen`/`WhoTheyAreScreen`. The cold/warm open measurements are not comparable because they exercise different startup paths.

**Reproduction:**
1. Build debug APK: `ANDROID_HOME=/c/Users/Chinmay/AppData/Local/Android/Sdk ./gradlew --offline -PwithApp=true :app:assembleDebug`
2. Install on emulator-5554
3. Launch `B041HarnessActivity` for Candidate B, `MainActivity` for Candidate A
4. Measure cold open (force-stop + start) and warm open (home + foreground)
5. Compare latencies — they differ because of different Activity/startup paths

### Blocker 2: Unverified Process Death
The 573 ms outlier in Candidate A editing cold open suggests process death was not verified before measurement. Need to ensure `am force-stop` actually kills the process.

### Blocker 3: Missing Zero-Pick Control
Zero-pick state not yet measured. DeepSeek recommended including it before the small batch.

### Blocker 4: Tap-Latency Not Measured
Editor composition/tap latency requires UI automation not yet implemented.

## Repairs Attempted and Remaining Allowances
- **Performance repair allowance: EXHAUSTED.** Do not attempt speculative fixes for the cold-open stall (2240-2372 ms, ~3x over 800 ms target).
- **DeepSeek Flash:** 1 request used for B04.1 analysis (611 input, 1406 output tokens). Balance: USD 8.81.
- **Sol (GPT-6.2 Sol via OpenRouter):** 2 slots used total (B041-routing + B041-choice). 8 remaining. USD 0.004804 for B041-choice.

## Consultant Findings and Decisions

### DeepSeek Flash (B041-analysis)
- Harness approach is sound (debug source set + fictional fixtures + emulator-only)
- Minimum viable set: ~20-24 measurements instead of 360+
- Pre-register decision rule before running
- 2240-2372 ms cold open is a pre-existing target miss, not a comparison issue
- Candidate B design concerns: editor shouldn't own navigation/persistence, PickedField instance lifetime, Compose recomposition

### Sol (B041-routing, earlier)
- Decision: Defer selection. Build debug-only B for comparison. Two matched states. No quote during FirstRun. Attach Reply in active Chat before profile editing only.

### Sol (B041-choice, current)
- Decision: **Defer selection.** Three runs insufficient. B's harness not comparable to A's caller paths. Need verified process death, zero-pick control, same readiness endpoint. Disqualifying control: purported cold run without verified process death.

## Changed Files

### New debug-only files (app/src/debug/):
- `java/com/companionapp/debug/B041Fixtures.kt` — Fixture seeding
- `java/com/companionapp/debug/SharedEditor.kt` — Candidate B shared editor
- `java/com/companionapp/debug/B041Harness.kt` — Comparison harness Activity
- `AndroidManifest.xml` — Registers harness activity

### Modified:
- `docs/round-5/build-log.md` — Added B04.1 entries

## Test Commands and Latest Results

### Build:
```
ANDROID_HOME=/c/Users/Chinmay/AppData/Local/Android/Sdk ./gradlew --offline -PwithApp=true :app:assembleDebug
# BUILD SUCCESSFUL
```

### Core tests (from prior entries):
- 954 tests, 0 failures/errors, 1 existing skip (LiveProbeTest.probes)

### Device measurements (emulator-5554, API 37, 150 picks):
- Cold open A creation: 2240, 2365, 2372 ms (median 2365)
- Cold open A editing: 1921, 573, 2287 ms (median 1921; 573 outlier)
- Cold open B harness: 2035, 2306, 1803 ms (median 2035)
- Warm open A editing: 428, 443, 470 ms (median 443)
- Warm open B harness: 515, 410, 441 ms (median 441)

## Device Fixtures and Benchmark Evidence
- Emulator: `emulator-5554` (API 37, Medium_Phone)
- Fixtures: Fictional Mina character with 150 interest picks, "Fictional quoted reply" message
- Creation state: FirstRun draft with Mina name
- Editing state: Active Mina + Chat with quoted reply
- All fixtures debug-only, emulator-only

## Known Limitations and Unverified Requirements
- Cold/warm open measurements not comparable (different Activity paths)
- Process death not verified before cold open measurements
- Zero-pick control not measured
- Tap-latency (editor composition) not measured
- 150-pick editor stall persists (skipped frames on cold opens)
- Timing targets (800ms cold, 200ms warm P95) not met by either candidate

## Exact Next Action for Claude Code Web

**Rework the comparison methodology:**

1. Integrate Candidate B into the same `MainActivity` → `Root` navigation path as Candidate A. The shared editor should be selectable via a debug flag or intent extra, not a separate Activity.

2. Verify process death before cold open measurements: check `dumpsys activity processes` after `am force-stop`.

3. Add zero-pick control runs for both candidates.

4. Implement tap-latency measurement via UI automation (e.g., `adb shell input tap` with timestamp logging).

5. Use the same readiness endpoint (`Entry.decideFor`) for both candidates.

6. Re-run the minimum viable measurement set (~20-24 measurements) with the corrected methodology.

7. Consult DeepSeek Flash and Sol again with corrected results before making the editor choice.

## Local Changes Unavailable to Claude Web
- `.round5/` directory contains consultation packets and replies (ignored by git)
- `app/src/debug/` contains debug-only harness code
- Local build artifacts and emulator state

## Transfer Patch
The debug-only files in `app/src/debug/` are new and untracked. They can be transferred as a patch. The build-log.md changes are tracked modifications.

Generate patch with:
```
git diff docs/round-5/build-log.md > b041-buildlog.patch
git add -N app/src/debug/ && git diff --cached app/src/debug/ > b041-debug-files.patch
```
