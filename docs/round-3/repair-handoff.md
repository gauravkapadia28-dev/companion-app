# Round 3 repair handoff — for Codex independent review

Date: 2026-12-19
Workspace: `e:\GitHub\companion-app`
Scope: implement `docs/round-3/repair-plan.md` (F-01..F-18, R-01..R-09, Codex extra checks) without changing the Round 3 boundary list.

No commit, push, merge, release, version bump, schema change, signing change, or live provider call was made.

## 1. Verification summary

| Check | Result | Notes |
|---|---|---|
| Baseline `:core:test` (no extra tools on PATH) | 623 tests, 3 failed, 1 skipped | The 3 were `UpdateServerTest` environment failures (Git Bash absent from PATH). |
| Final `:core:test` | **668 tests, 0 failed, 1 skipped, 95 classes** | Skipped test is `LiveProbeTest` (live provider probe). |
| Final Android debug build | **BUILD SUCCESSFUL** | `:app:assembleDebug`, `app-debug.apk` 36,955,196 bytes. |
| Environment-separated `UpdateServerTest` | **3/3 pass** | With Git Bash, `openssl`, and `python3` on PATH. |

Commands used:

```powershell
# Core suite (Git Bash + OpenSSL + a temporary python3.exe shim on PATH)
.\gradlew.bat --no-daemon --console=plain :core:test
# Environment-separated update test
.\gradlew.bat --no-daemon --console=plain :core:test --tests com.companionapp.core.UpdateServerTest
# App compile/package
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat --no-daemon --console=plain -PwithApp=true :app:assembleDebug
```

Final test counts were read from `core/build/test-results/test/TEST-*.xml` (95 test classes, 668 tests, 0 failures, 1 skipped). The temporary Python shim lives only in `build/repair-tmp/bin` and is a build-directory artifact, not source.

Environment limits:
- No emulator package and no AVD are installed (`adb.exe` exists, `emulator.exe` and `~/.android/avd` do not). UI behaviour is compile-verified and core-tested but not device-run.
- No live provider calls were made; live model quality/refusal behaviour is unverified.
- `UpdateServerTest` remains environment-sensitive: without Git Bash/OpenSSL on PATH it fails as at baseline. Its CRLF-fragile revoked-list assertion was replaced by a semantic revoked-list check.

## 2. Finding-by-finding status

### F-01 — Force-reply pipeline and bounded compose
**Status: implemented.**
- `Engine.kt` has one final-check path applied to every candidate, including a forced re-compose; bounded `MAX_COMPOSE_CALLS = 6` prevents unbounded recompose loops.
- Honesty, link, length, continuity and slips checks run on the final candidate.
- A forced request whose final filtered output is empty (including a link-only re-compose stripped by `guardLinks`) now emits a recoverable failure notice instead of silence (`Engine.kt:993-997`).
- Tests: `ForcedReplyReliabilityTest` (including new link-only case), existing `ReplyControlTest`.
- Residual: composition is still model-driven; the bound prevents runaway calls but a weak model can consume up to 6 compose attempts.

### F-02 — Durable forced turns, pending work and recovery
**Status: implemented; one state interpretation to confirm in review.**
- Durable `exchange.force_turn` and `exchange.pending_turn` (`PendingTurn`) keyed to the intended user turn; recovery runs at startup (`recoverPendingWork`).
- Reaction cue is consumed only when delivery succeeds; force survives failure/cancel/cap and clears on completion or abandonment (orphan target).
- `CompanionApp` wires recovery; `ChatScreen` derives progress from durable state (`turnInProgress`, `forcedWaitingNow`, `forcedTurnPending`) instead of only Compose memory.
- Forced turns are delivered immediately (no typing/between delays); pacing resumes on the next turn.
- Tests: `ForcedReplyReliabilityTest`, `ForcedRecoveryTest` (cancellation, cap, Try again, orphan, process restart, persisted reply, cue, duplicate side effects on memory/loops/friction/costs/picture request).
- Review note: if a forced turn fails and the user later sends an unrelated message without tapping Try again, the still-unanswered forced target remains the force target until that message is answered. This is deliberate (the intended turn is still unanswered) but worth confirming against product expectation.

### F-03 / R-09 — Picks as reply facts and supersession
**Status: implemented.**
- Selected picks resolve by stable option id into reply-time facts independently of the prose summary.
- Deterministic slot/substantive-token supersession replaces the old change-word overlap heuristic; bounded `MAX_SELECTED_FACTS = 24`.
- `OptionFit.omittedPicks` + picker preview note identify picks too large to include.
- Tests: `ProfileFactsInReplyTest`, `FieldFromPicksTest`, `ProfileDurabilityTest`.
- Residual: fact selection is bounded by design; omitted picks are disclosed, not silently dropped.

### F-04 / R-04 / R-05 / R-08 — Picture prompts, sanitisation, age and price
**Status: implemented.**
- Shared `PicturePrompt.kt` builder used by chat pictures and `ProfilePictures` so both paths reserve a word budget for Scene/Style and never truncate those sections.
- Shared `Privacy.kt` scrubber removes contact details, known names and reasonable proper-name guesses while keeping safe visual clauses.
- Strict `ageOf` parsing; undocumented status no longer affects the price warning; stop warning accompanies generated pictures.
- Tests: `PicturePrivacyTest`, updated `ProfilePicturesTest`, `PictureMomentsTest`, `ProfilePictures`/`ImageGen` suites.
- Residual: proper-name detection is heuristic (excludes common/visual words and possessive suffixes); adversarial names may still slip through.

### F-05 / F-06 / F-16 / R-01 / R-02 / R-03 — Decision privacy, non-ZDR, timeout and logging
**Status: implemented.**
- Decision payload sends bounded candidate set (max 8), topic categories, opaque ids and safe attributes only; reasons in output are sanitised through `Privacy.safeReason`/`reasons`.
- Every excluded candidate is recorded (`excluded` set) for diagnostics; unseen facts are retained rather than dropped.
- `NonZdrDecision` exists with an **empty allowlist** by default; activation with an arbitrary/unlisted model is refused, and `Sync.validate`/use sites validate the configured model. This prevents accidental non-ZDR decision use until the owner explicitly opts in.
- Decision attempts are bounded; total decision time uses a real deadline (`withTimeoutOrNull`), and HTTP calls/body reads are cancellable (`Call.await` + watcher) so timeout/cancellation returns promptly.
- Failed fallback attempts are logged without request payloads.
- Tests: `DecisionPrivacyTest`, `DecisionTimeoutTest`, updated `DecisionModelTest`.

### F-07 — Conflicting picks in the picker
**Status: implemented.**
- `OptionFit.conflicts`/`pickedConflicts` detect conflicting selected options; `OptionPicker` raises them in search, browse and stored cards, with explicit Remove and Undo.
- Tests: `OptionQualityRepairTest` (core); UI compile-verified only.

### F-08 — Per-interest depth
**Status: implemented.**
- `OptionCatalog.withPerInterestDepth` deterministically generates depth options for all 300 interests while preserving the pre-existing 32; generated options pass validation.
- Tests: `OptionQualityRepairTest`, `OptionCatalogTest`.

### F-10 — Retire dead `sets`
**Status: implemented.**
- Removed `sets` from `behaviour/settings/options_work.json`; no JSON option files contain `sets` (checked by search).
- Validator runs with `allowedSets = emptySet()` in `OptionCatalogTest` and `Sync.validate`.
- Tests: `OptionCatalogTest`, `SyncRepairTest`.

### F-11 — Eligibility links and hours copy
**Status: implemented.**
- Removed job→field `near` links that exposed ineligible options; conditional hidden industry part uses `hiddenParts`; student/non-worker hours copy comes from `HoursCopy.kt` and `FirstRunScreen`.
- Tests: `OptionCatalogTest`, `FirstRun`/scenario tests.
- Review note: hidden-part support is data-driven via `hiddenParts`; any additional conditional fields must add their condition explicitly.

### F-12 — Source preference and stale outreach
**Status: implemented.**
- Ranking prefers the requested source (including interest boost); cast/URL matching is whole-entity with blank-URL fix; stale-outreach suppression has a regression test.
- Tests: `InitiativeRankingRepairTest`.

### F-13 — Context measurement evidence
**Status: implemented.**
- Historical C0 record kept separate; `ReplyContextBaselineTest` explicitly measures full-card baseline and pins current full-card sizes/wire bytes, writing a separate current report.
- Paired full-card vs selective comparison; decision/retry measurements are explicitly labelled; `ReplyContextComparisonTest` updated.
- `ReplyContextHarness` shared by both.

### F-14 — Scenario evidence
**Status: implemented.**
- S1 is chronological; scripted outputs are labelled and prompt/state assertions added.
- D2 fixture explanation/report added; two equal-to-base tags and the `phone always dying` random-roll case were documented as fixture artifacts and are asserted only as explained no-ops.
- Tests: `StudentWeekScenarioTest`, `BehaviourScenariosTest`, `PersonalityExpressionTest` (base changed to `fixTypos="on"`).

### F-15 — Behaviour-failure classification
**Status: implemented.**
- `isBehaviourFailure` added and rollback integration wired; classification tested in `SyncRepairTest`.

### F-17 — Option catalogue validation during sync
**Status: implemented.**
- Release option catalogue is validated in `Sync`; malformed files cannot silently vanish from load (covered by `SyncRepairTest` and `OptionCatalogTest`).

### F-18 — Picker residuals
**Status: implemented except friction-gate scope (documented gap).**
- Single-pick replace UX, hidden empty depth section, token/multi-word search, Use-and-edit opens an editable draft, stale preview kept/disabled, pick changes invalidate preview, appearance detail/style/accessories caps removed, forced progress latch.
- Friction gate: the conservative default that suppresses all opening kinds is kept, with a comment in `Outreach.kt`. This is a product decision, not a bug fix; it remains the one intentional scope gap.

### R-01 / R-02 / R-03 — Decision privacy and safe logging
**Status: implemented** (see F-05/F-06/F-16 above).

### R-04 / R-05 / R-08 — Shared privacy, age and picture safety
**Status: implemented** (see F-04 above).

### R-06 — Restore against in-flight work
**Status: partially verified; Android-only risk remains.**
- `Backup.kt` quiesces `app.scope`, WorkManager and outreach alarms before the database swap.
- No instrumented/emulated restore test was added because no emulator/AVD is installed and restore uses Android APIs outside the core JVM harness.
- Recommendation for reviewer: run an isolated fixture restore (never owner data) on a device/emulator with an in-flight exchange, then verify no dangling alarm/worker and no post-swap write.

### R-07 — Pressure patterns
**Status: implemented.**
- `PressurePattern` validates literals and defaults; saved user rules are left untouched.
- Tests: `PressurePatternTest`.

### Codex extra checks
- **Immediate forced delivery:** tested in `ForcedReplyReliabilityTest` (zero typing/between delays, immediate visible bubble, next turn pacing resumes).
- **Recovery duplicate side effects:** covered in `ForcedRecoveryTest` for memory, loops, friction, costs and picture request.
- **Context measurement:** baseline/comparison tests explicitly separate historical/current records and label decision/retry measurements (`ReplyContextBaselineTest`, `ReplyContextComparisonTest`).
- **Real timeout/cancellation:** `DecisionTimeoutTest` uses a delayed fake server; `Call.await` + watcher cancels and closes the response so the test returns promptly.

## 3. Changed production files

Core (`core/src/main/kotlin/com/companionapp/core/`):
- New: `Privacy.kt`, `NonZdrDecision.kt`, `PicturePrompt.kt`, `HoursCopy.kt`, `SelectiveContext.kt` (confirm tracking in `git status`; `SelectiveContext.kt` is untracked on this branch).
- Modified: `Engine.kt`, `OpenRouter.kt`, `OptionCatalog.kt`, `ImageGen.kt`, `PictureMoments.kt`, `ProfilePictures.kt`, `SafetyFloor.kt`, `Sync.kt`, `Voice.kt`, `Outreach.kt`, `Behaviour.kt`, `Decision.kt`, `FieldFromPicks.kt`, `LifeEngine.kt`, `Loops.kt`, `Stance.kt`, `UserSettings.kt`.

App (`app/src/main/java/`):
- `Backup.kt`, `CompanionApp.kt`, `ExchangeScheduler.kt`, `ui/ChatScreen.kt`, `ui/Common.kt`, `ui/FirstRunScreen.kt`, `ui/OptionPicker.kt`, `ui/PicturesScreen.kt`, `ui/Root.kt`, `ui/SettingsPages.kt`, `ui/WhoTheyAreScreen.kt`.

Data:
- `behaviour/settings/options_work.json`, `options_appearance.json` (and other option files touched by the generator).
- Note: `options_work.json` and `options_appearance.json` show large diffs partly because the generation script rewrote formatting/line endings (CRLF). Semantic content is the intended change (retired `sets`, generated depth options). If reviewers want a minimal diff, re-run the generator with the original formatting or normalize line endings before review.

Tests (core test):
- New: `PicturePrivacyTest`, `DecisionPrivacyTest`, `DecisionTimeoutTest`, `ForcedReplyReliabilityTest`, `ForcedRecoveryTest`, `ProfileFactsInReplyTest`, `OptionQualityRepairTest`, `SyncRepairTest`, `InitiativeRankingRepairTest`, `PressurePatternTest`, `BehaviourScenariosTest`, `DecisionModelTest`, `InitiativeAndEvolutionTest`, `LoopsDedupeTest`, `ProfileDurabilityTest`, `RelationshipDepthTest`, `RepairAndOutreachGateTest`, `ReplyContextBaselineTest`, `ReplyContextComparisonTest`, `ReplyContextHarness`, `ReplyControlTest`, `SafetyFloorTest`, `SelectiveContextTest`, `StudentWeekScenarioTest`, `PersonalityExpressionTest`.
- Modified: `FieldFromPicksTest`, `GroundworkTest`, `OptionCatalogTest`, `PictureMomentsTest`, `ProfilePicturesTest`, `UpdateServerTest`.

## 4. Decisions and gaps for review

1. **Friction gate (F-18):** default remains conservative and suppresses all opening kinds; documented in `Outreach.kt`. No behavioural change; owner/product decision needed if openings should be enabled.
2. **Non-ZDR decision allowlist (F-06):** empty by default. This disables non-ZDR decision routing unless explicitly allowed; confirm that matches the privacy contract.
3. **UpdateServerTest environment:** still requires Git Bash/OpenSSL/`python3` shim on PATH. Do not read a failure without those tools as a regression; the semantic revoked-list assertion itself passes with tools.
4. **R-06 restore:** quiesce implemented, device-level restore concurrency test not run (no emulator/AVD).
5. **UI changes:** compile-verified and core-tested; not exercised on a device. Key UI files: `OptionPicker.kt`, `ChatScreen.kt`, `PicturesScreen.kt`, `FirstRunScreen.kt`, `SettingsPages.kt`, `Backup.kt`, `CompanionApp.kt`, `ExchangeScheduler.kt`.
6. **Generated JSON formatting:** see data note above; consider normalizing CRLF to keep the review diff readable.
7. **Live model quality:** not verified (no live provider calls).

## 5. Rollback

All changes are uncommitted working-tree edits. To roll back a specific area, revert the corresponding files listed in section 3; to roll back everything, restore the tracked files and remove the untracked source/test files (`git checkout -- <files>` / `git clean -n` first). Do not delete docs in `docs/round-3/` if you want the audit trail retained.

## 6. Review ask

Please check:
- F-02 force-target interpretation for the "new unrelated message after failed forced turn" case.
- F-06 empty non-ZDR allowlist as the intended default.
- F-18 friction-gate conservative scope.
- R-06 quiesce ordering in `Backup.kt` and whether a device fixture restore is required before sign-off.
- JSON formatting diff in `options_work.json` / `options_appearance.json`.
