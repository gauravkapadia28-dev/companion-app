# Round 3 repair log

Resumable log for the repair round described in `docs/round-3/repair-plan.md`, implemented from
`docs/round-3/deepseek-repair-prompt.md`. Companion-app only; no live provider calls; no version, schema,
signing or publish change.

## Starting state

- HEAD: `3a16204a899733d1b0f5d8bc4d84327173c0cb7ed6837ac9d5c2decc2ab3af9d` (`main`, tag `build-192`).
- Working tree: 39 tracked modifications + 16 untracked round-3 code/test files (including
  `SelectiveContext.kt`) + `docs/round-3/`; preserved exactly as found. Inventory in
  `docs/round-3/repair-start-inventory.txt`.
- `behaviour/VERSION` = 24, `behaviour/MIN_APP_BUILD` = 191 (unchanged); `SqliteStore.SCHEMA_VERSION` = 4.
- Tools: Java 17.0.21.1 (Temurin), Gradle 8.11.1, Python 3.13.12, Git Bash and openssl at
  `C:\Program Files\Git\usr\bin` (off PATH), Android SDK at `%LOCALAPPDATA%\Android\Sdk`.
- Audit evidence: `docs/round-3/audit-findings.md` (F-01..F-18, R-01..R-09), preserved intact.

## Plan of work

1. Section 1 — trustworthy tests and outbound privacy: F-13 baseline split, F-04/R-04/R-05/R-08 pictures,
   F-05/F-06/F-16/R-01..R-03 decisions and timeouts.
2. Section 2 — reliable reply through interruption: F-01 final validation, F-02/F-18 durable forced turn
   and recovery, Codex immediate-delivery, recovery and measurement checks.
3. Section 3 — profile editing to conversation: F-03/R-09 picks in reply selection and supersession,
   F-07 conflicts, F-08 per-interest depth, F-10 sets, F-11 work follow-ups/hours, F-18 residuals.
4. Section 4 — initiative, sync and test evidence: F-12 source ranking, F-14 scenario evidence, F-09/F-15/F-17
   sync/rollback/validation, R-06/R-07 restore and patterns.
5. Section 5 — final checks and `docs/round-3/repair-handoff.md`.

## Log

- [x] Starting revision and inventory recorded (`docs/round-3/repair-start-inventory.txt`).
- [x] Baseline `:core:test` rerun: 623 tests, 3 `UpdateServerTest` environment failures (`bash` not on PATH), 1 skipped `LiveProbeTest`.
- [x] Section 1 — privacy and trustworthy tests:
  - [x] New shared `Privacy.kt` scrubber (contact, names, proper-name detection, safe attributes, safe reasons, visual-only clauses).
  - [x] F-04/R-04/R-05/R-08: shared `PicturePrompt` builder for chat + profile pictures; `ImagePrompt` word budget reserves Scene/Style; `ImageSanitiser` strict age parsing + section filtering + contact/name scrub; price check no longer uses undocumented status; stop warning added with picture; tests `PicturePrivacyTest`.
  - [x] F-05/F-06/F-16/R-01/R-02/R-03: compact category/opaque-id/safe-attribute decision payload; sanitised reasons; bounded 8 offered candidates with unseen facts kept; all excluded recorded; `NonZdrDecision` allowlist empty + validation/use refusal; bounded decision tries + real deadline; cancellable OkHttp request/body read (`Call.await` + watcher); failed fallback logged without payload; tests `DecisionPrivacyTest`, `DecisionTimeoutTest`, updated `DecisionModelTest`.
  - [x] F-13: historical C0 record kept separate; baseline test explicitly full-card, pinned current full-card sizes/wire bytes, writes separate current report; paired full-card vs selective comparison; ambiguous decision/retry measurements; tests `ReplyContextBaselineTest`, `ReplyContextComparisonTest`, harness.
- [x] Section 2 — reply through interruption:
  - [x] F-01: single final-check pipeline after every candidate including forced re-compose; bounded compose budget; honesty/link/length/continuity/slips apply; link-only forced reply becomes recoverable failure; tests `ForcedReplyReliabilityTest`, existing `ReplyControlTest`.
  - [x] F-02/F-18: durable turn-scoped force (`exchange.force_turn`), durable pending turn, reaction cue consumed only on success, recovery on startup, tests for cancellation/cap/Try again/orphan/process death/persisted reply/cue; ChatScreen progress derived from durable state.
  - [x] Codex checks: immediate forced delivery (zero typing/between delays, immediate visibility, pacing resumes next turn); recovery duplicate side-effect checks include memory/loops/friction/costs/picture request; tests in `ForcedRecoveryTest`.
- [x] Section 3 — profile editing to conversation:
  - [x] F-03/R-09: picks resolve by stable id into reply-time facts independent of prose summary; deterministic slot/substantive-token supersession replaces change-word overlap heuristic; bounded selected facts; omitted-pick helper + preview note; tests `ProfileFactsInReplyTest`, `FieldFromPicksTest`, `ProfileDurabilityTest`.
  - [x] F-07: `OptionFit.conflicts`/`pickedConflicts`; picker explains conflicts in search/browse/stored cards, explicit Remove + Undo; tests `OptionQualityRepairTest`.
  - [x] F-08: per-interest depth generated deterministically for all 300 interests (existing 32 kept), validated; `OptionQualityRepairTest`.
  - [x] F-10: retired dead `sets` from `options_work.json`; validator runs with `allowedSets = emptySet()` in repo test and `Sync.validate`; `OptionCatalogTest` updated.
  - [x] F-11: job→field `near` links removed; conditional hidden industry part; hours copy adapted for students/non-workers (`HoursCopy.kt`, `FirstRunScreen`).
  - [x] F-18: single-pick replace UX, depth section hidden when empty, token-based multi-word search, Use and edit opens editable draft, stale preview kept/disabled, pick changes stale preview, appearance detail/style/accessories caps removed; friction gate conservative default kept and documented.
- [x] Section 4 — initiative, sync, evidence:
  - [x] F-12: interest source boost, whole-entity cast/URL matching, blank-URL fix; stale-outreach catch-up test; `InitiativeRankingRepairTest`.
  - [x] F-14: S1 chronological; scripted outputs labelled and prompt/state assertions added; D2 fixture explanation/report; `StudentWeekScenarioTest`, `BehaviourScenariosTest`, `PersonalityExpressionTest`.
  - [x] F-09/F-15/F-17: newest compatible eligible tag; ignored equal-version release not penalised; release option validation; `isBehaviourFailure` classification + rollback integration; tests `SyncRepairTest`.
  - [x] R-06: restore quiesces `app.scope`, WorkManager and outreach alarms before DB swap; Android-only risk recorded (no emulator/AVD). R-07: `PressurePattern` validation/literal default; saved rules untouched; `PressurePatternTest`.
- [x] Section 5 — final checks:
  - [x] UpdateServerTest CRLF assertion replaced with semantic revoked-list check.
  - [x] Full core suite with available tools: 668 tests, 0 failures, 1 skipped `LiveProbeTest`, 95 classes.
  - [x] Environment-separated `UpdateServerTest`: 3/3 pass.
  - [x] Android debug build: BUILD SUCCESSFUL (`app-debug.apk` 36,955,196 bytes).
  - [x] `docs/round-3/repair-handoff.md` written.

## Notes

- Build/verification used available Git Bash, OpenSSL and a temporary `python3.exe` copy in `build/repair-tmp/bin` on PATH. Earlier runs without those tools reproduce the 3 baseline `UpdateServerTest` environment failures.
- No emulator package or AVD is present (`adb.exe` exists, no AVD/emulator); UI checks remain device-unverified.
- No live provider calls, version bump, schema change, signing/publish/merge.

