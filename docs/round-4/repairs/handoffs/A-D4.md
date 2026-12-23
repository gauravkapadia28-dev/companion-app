# A-D4 · DeepSeek V4.1 Flash · integration

Status: **complete**. Final local regression pass run fresh: `:core:test --offline --rerun-tasks --console=plain --no-daemon`
is **133 suites, 920 tests, 0 failures, 0 errors, 1 skipped** (the pre-existing gated `LiveProbeTest.probes()`), counted
from the fresh `core/build/test-results/test/*.xml` after deleting the old XML. `-PwithApp=true :app:assembleDebug
--offline --console=plain --no-daemon` succeeds. The nine audit probes and L01–L07 are permanent regressions with healthy
controls and all pass; the one missing integration evidence (memory-correction capture record and capture/nightly
fake-provider deltas counted separately from normal chat, AD6-12 / prep G4) was added as `AD4IntegrationTest` (3 tests),
plus a permanent recheck of the A-D2 catalogue counts and legacy mappings. No reproducible regression introduced by the
repairs was found (no production code changed here). No weakening of `SimulationHarnessTest` or any fixture threshold; no
version bump, commit/push/sign/publish, live service, real key or personal data.

## Status per task

| Task (implementation.md A-D4) | Status | Where / evidence |
|---|---|---|
| Run link-checks.md locally (L01–L07) with fake peer | done | `LinkCasesTest` 9 tests: `l01ApplyOnceReplayWithoutMutationChangedBytesInvalid`, `l01bPartialFirstAndReplayReportTheSameCountWithoutMutation`, `l02LostResultThenMiddleEditOrDeleteForcesAFreshSnapshot`, `l03TooLargeLeavesS7UsableUnresolvedBlocksAndAckInvalidates`, `l04ReceiptUnchangedAfterUndoAndNewSyncOldBaseStaleNewGrantDisables`, `l05IdentityChoicesRestoreAndRetiredGrants`, `l06ByteLimitsAreInclusiveAndMalformedReturnsNeverSubstitute`, `l06MultilingualHistoryAcceptedAndLoneSurrogatesRejectedWithoutSubstitution`, `l07FieldConflictRejectsWholeOperationChatAloneDoesNot` |
| All nine failing audit probes as permanent regressions + healthy controls | done (verified green) | P1 `ReadinessProbeTest` (4 tests incl. healthy five-state, different-store and stale-generation controls); P2/P3/P4/P15 `AD1RepairTest` (4); P5/P6 `LinkConsistencyTest` (11 incl. unchanged-source retry control and P5b equal-length edit); P6 also `LinkCasesTest.l03`; P7 `LinkCasesTest.l06` + `LinkWireTest` + `LinkReturnTest.r09`; P14 `AD3ImportTest` (5 incl. duplicate and import+return-add controls); P15 also `EffectiveFactsTest` |
| Verify memory correction capture and nightly fake-provider deltas separately from normal chat | done (new) | `AD4IntegrationTest.memoryCorrectionCaptureRecordsTheCorrectionSeparatelyFromNormalChat`, `AD4IntegrationTest.nightlyProviderDeltasAreCountedSeparatelyFromNormalChat` |
| Run full offline commands in prompts.md | done | commands and XML counts below |
| Recheck catalogue counts and affected old mappings | done (new permanent recheck + independent count) | `AD4IntegrationTest.reviewedCatalogueCountsAndLegacyMappingsHold`; counts below; A-D2 tests all green |
| Record device-only work for Codex | done | list below |
| No weakening `SimulationHarnessTest` or changing fixture thresholds | confirmed | `git diff --stat` for `SimulationHarnessTest.kt` and `AcceptanceTest.kt` is empty; both run green (10 and 9 tests) |
| Fix reproducible regressions introduced by these repairs only | none found | full fresh suite green before and after the new test; no production file edited in this lane |

## Changed paths (this lane)

- New: `core/src/test/kotlin/com/companionapp/core/AD4IntegrationTest.kt` (3 tests).
- New: `docs/round-4/repairs/handoffs/A-D4.md` (this handoff).
- No production, behaviour data, audit report or existing test file was modified. No temporary log files remain.

## What the new integration test verifies

1. **Memory correction capture (AD6 ledger L-04 / AD6-12).** With a job-classifying fake provider and an existing
   Monday interview plan memory, a normal chat exchange ("Actually it's Tuesday — my design interview moved to Tuesday")
   makes exactly 1 read + 1 compose + 1 recall-embedding call and **0** capture/summary/curate calls. After the quiet
   window, `MemoryKeeper.capture()` calls the fake capture once and applies the model's `correct` op as
   `CaptureReport(updated = 1)`: the persisted record has the corrected text, the corrected `event_date` (Tuesday),
   importance 5→6, mentions 1→2, the correcting user message in `sourceIds`, `strength` 10→40 and a fresh embedding;
   the old "on Monday" text is gone from stored memories. The capture delta is separate from chat (+1 capture,
   +1 embedding, read/compose/summary/curate unchanged). Healthy controls: the prompt carried the owner's correction and
   the memory `#id`; an empty second capture makes no provider call; a reopened engine recalls the corrected Tuesday
   memory (never the old date) and makes no capture call.
2. **Nightly fake-provider deltas (AD6-12 / prep G4).** Normal chat makes 1 read + 1 compose and 0 memory-job calls.
   `MemoryKeeper.nightly()` after the 03:30 slot makes +1 capture, +2 day summaries, +1 curation and +1 embedding call
   (2 inputs, one call) while read/compose/decision stay unchanged; the report has `summaries = 2`, `embedded = 2`, no
   errors and the night is marked done. Healthy control: running the finished night again makes 0 provider calls.
3. **Catalogue recheck.** Locks the A-D2 reviewed counts (below), the editorial `catalogue.tsv` action distribution,
   every reviewed row's assertion/label/qualify/legacy status (`work_job_student` restored wording included), the 30
   week sides with 16 qualifying, and all 50 legacy catalogue ids resolving and round-tripping
   `old → edit unrelated field → export → import` with their authored assertion.

## API / data compatibility notes

- No production API or data shape changed in this lane. The new test depends on existing semantics only:
  `CaptureReport`, `MemoryKeeper.capture/nightly/captureDueAt/nightlyDueAt/recallFor` (`windowStartId = Long.MAX_VALUE`
  excludes no memory from recall), `Forgetting.grow` (sets `updatedAt`/`lastUsedAt`), `applyCapture`'s `correct` op
  (importance +1 when omitted, `correctionGrowth`, clears embedding then `embedMissing` re-embeds),
  `OptionFile/OptionItem` (`qualify`, `legacy`, `label`, `text`) and `WeekContent.sides` (`qualify`).
- `AD4IntegrationTest` hard-codes the current reviewed catalogue totals (2318 items, 960 qualify, 50 legacy; 947
  catalogue rows; 30 week sides / 16 qualify). Any later catalogue or week-content edit must update it together with the
  A-D2 editorial tests; that is deliberate so the reviewed state cannot drift silently.
- Prior lane notes remain in force unchanged: A-M1 readiness/`LinkSender` boundaries (bump + adopt + `onRestoredOrReset`
  at every store swap; `BuildResult.Busy` handled in `LinkSender.planSync`; no `LinkProviderStreams.register`, only
  `openBounded`), A-D1 conflict isolation / draft and composer ownership, A-D2 legacy-only resolution and export policy,
  A-D3 completed-restore marker consumption in `CompanionApp.runStartupRecovery` paired with `initialize()`.

## Before / after observations

- **Test total:** A-D3 baseline 917 tests (132 suites) → **920 tests, 133 suites**; +3 new, 0 failures, 0 errors,
  1 gated skip. Fresh XML: `AD4IntegrationTest` 3, `AD1RepairTest` 4, `AD1DraftReviewTest` 8, `AD2EditorialTest` 4,
  `AD2EditorialCasesTest` 5, `AD2RoutineDraftTest` 4, `AD3ImportTest` 5, `AD3KeyPromotionTest` 7,
  `AD3RecoveryTest` 9, `ReadinessProbeTest` 4, `LinkCasesTest` 9, `LinkConsistencyTest` 11, `LinkForwardTest` 11,
  `LinkReturnTest` 17, `LinkSnapshotTest` 7, `LinkWireTest` 5, `Round4GapClosureTest` 11, `SimulationHarnessTest` 10,
  `AcceptanceTest` 9.
- **Catalogue counts (independent Python count + permanent test):** editorial `catalogue.tsv` 947 rows =
  751 SHOW_FULL + 103 REVIEW + 42 KEEP + 30 LEGACY + 13 LABEL + 8 SPLIT; `week.tsv` 262 rows = 201 KEEP + 26 SPLIT +
  16 SHOW_FULL + 15 REVIEW + 3 LABEL + 1 LEGACY. Bundled options: **2318** items, all ids unique (audit
  `audit-catalogue.tsv` baseline had 2310 rows, +8 new work split ids), **960** `qualify:true`, **50** `legacy:true`
  (8 work split + 30 restored interest-depth + 12 pre-existing). 18 relabelled rows (13 LABEL + 5 SHOW_FULL), 3 LABEL
  rows with a stored-assertion qualifier. `week_content.json`: 30 sides (16 qualify), 167 choices (9 legacy = 8
  week-choice splits + `work_job_between_jobs`). Per-field qualify deltas against git HEAD equal the SHOW_FULL rows field
  by field (appearance 51, biography 134, family 101, friends 80, home 56, interests 131, personality 51, values 46;
  work 112 = 101 SHOW_FULL + 3 LABEL qualifiers + 8 baseline `work_side_*` qualify flags not in the editorial batch).
  Note: the pre-A-D2 working tree included earlier uncommitted Round-4 work (git HEAD is older), so the 8 baseline
  `work_side_*` flags and the pre-existing 12 legacy ids are not attributed to A-D2.
- **Affected old mappings:** all 50 legacy ids resolve with their authored label/assertion and round-trip export/import
  after an unrelated edit; all 900 generated per-interest depth mappings still resolve via
  `OptionInterest.legacyItem` (A-D2 tests, green in this fresh run); legacy items are never offered afresh.
- **Probe L-04 before this lane:** `ExperienceJourneyTest` accounted for read/compose/decision deltas only; capture and
  nightly calls landed in an unclassified `other` bucket and no test exercised the capture `correct` op. After: the
  correction record and each capture/nightly delta are asserted with their own counts and healthy controls.
- **Regressions introduced by the repairs:** none reproducible locally — the complete fresh suite (including all
  A-M1/A-D1/A-D2/A-D3 suites and the unchanged simulation/acceptance harnesses) passed before and after the new test; no
  fix to production code was needed or made.

## Commands and results

```powershell
# Final fresh core regression pass (old test-results XML deleted first; counted from XML)
.\gradlew.bat :core:test --offline --rerun-tasks --console=plain --no-daemon
# BUILD SUCCESSFUL in 3m 39s — 133 suites, 920 tests, 0 failures, 0 errors, 1 skipped
#   skipped: com.companionapp.core.LiveProbeTest.probes() (pre-existing gated live probe)
# XML per-suite: AD4IntegrationTest 3 (new), AD1RepairTest 4, AD1DraftReviewTest 8, AD2EditorialTest 4,
#   AD2EditorialCasesTest 5, AD2RoutineDraftTest 4, AD3ImportTest 5, AD3KeyPromotionTest 7, AD3RecoveryTest 9,
#   ReadinessProbeTest 4, LinkCasesTest 9, LinkConsistencyTest 11, LinkForwardTest 11, LinkReturnTest 17,
#   LinkSnapshotTest 7, LinkWireTest 5, Round4GapClosureTest 11, SimulationHarnessTest 10, AcceptanceTest 9

<<<<<<< HEAD
$env:ANDROID_HOME='C:\Users\Chinmay\AppData\Local\Android\Sdk'
=======
$env:ANDROID_HOME='C:\Users\user\AppData\Local\Android\Sdk'
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56
.\gradlew.bat -PwithApp=true :app:assembleDebug --offline --console=plain --no-daemon
# BUILD SUCCESSFUL in 45s (debug APK; no APK delivery)
```

Independent catalogue count (Python 3.13, repository root): editorial TSV action tallies, bundled
`behaviour/settings/options_*.json` (`2318` items / `960` qualify / `50` legacy / no duplicate ids, per-field qualify
deltas vs HEAD equal to the SHOW_FULL rows), and `week_content.json` (`30` sides / `16` qualify / `167` choices / `9`
legacy) all matched the A-D2 handoff and the audit baseline (`2310` → `2318` with the 8 split ids). The same checks are
now permanent in `AD4IntegrationTest.reviewedCatalogueCountsAndLegacyMappingsHold`.

Development runs: `.\gradlew.bat :core:test --tests "com.companionapp.core.AD4IntegrationTest" --offline --console=plain --no-daemon`
failed first on two new-test expectations (recall `windowStartId` hid the chat-sourced memory; the editorial
`work_job_student` SPLIT row's original assertion is the old combined wording, restored to "They're still studying." by
A-D2) — both were test-fixture mistakes, fixed in the test only, then green. No production fix was required.

## Outstanding tests and dependencies (device-only work for Codex)

- **Restore with SQLite reopen/receipt counts:** real `SqliteStore` reopen after import, return-add, Undo and a
  recovery-restored DB with message/memory/summary/kv/life row and `companionlink.receipt.*` counts after restart
  (A-M1/A-D3 use `InMemoryStore` + `FileOps` fakes); real ContentResolver archive sizes, WAL/`-wal`/`-shm`/`-journal`
  handling, zip/unsupported-entry errors and free-space volumes.
- **WorkManager/alarms:** real `ExchangeScheduler`/`ExchangeWorker`, `MemoryScheduler` (capture/nightly/life catch-up),
  `OutreachAlarm`/`OutreachReceiver`/`BootReceiver`, exact-alarm/notification access, denied notification permission,
  reboot, and real `SharedPreferences.commit()`/keystore failure for `KeyVault` inside `commitFromRecovery`.
- **UI/accessibility:** TalkBack, soft keyboard with dirty Who-they-are and open Show-more/search, large font, Back,
  rotation mid-picker and mid-draft (scroll/form/picker offsets), process death, rapid Send/A-B-A taps (25 rapid checks),
  the Compose `StartupRecoveryScreen` Retry/Restore-another-backup flow, and Compose Routine/hours screens.
- **AD2 latency matrix:** catalogue open/search/select and Routine edit latency at 0 and 150 picks on a named device;
  core state machines (`WeekSearch` cache, `RoutineDraft/RoutinePlanner`, `WeekLinks`) and zero-provider assertions are
  JVM-verified only.
- **Paired link checks:** two-app exchange with both repaired builds in an isolated trusted environment, including a
  wrong-signer control; preserve production trust pins (compile-checked only here, no live peers).
- **Owner/Codex decisions outstanding from A-D2:** unresolved editorial REVIEW rows and copy rows listed in
  `A-D2.md`/`editorial/summary.md`; `old_side:work_side_none` SPLIT; `week_choice` new-id confirmation; volunteer
  frequency wording; `search:college`/`search:driving`/`search:tutor` paths; `legacy_projection:work_seniority_retired`;
  old-reader compatibility for new split ids in `picks["work"]`; the legacy-preview activity-removal edge; behaviour
  release policy (`behaviour/VERSION` not bumped).
- **Non-goals preserved:** no commit/push/sign/publish/version bump, no live probes, no real keys or personal data, no
  changes to audit reports, `SimulationHarnessTest` or fixture thresholds. The new test file and this handoff are the
  only additions of this lane; the rest of the tree is the prior lanes' state.

