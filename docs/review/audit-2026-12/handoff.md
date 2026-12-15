# Handoff: audit fixes and next plans (15 Dec 2026)

Branch `claude/wizardly-archimedes-m5ol6x`, PR #23 (not merged). All core tests pass after each batch.

## Done (in PR #23)
- Bridge off switch, its test, and the report row for PR #22.
- Audit fixes 1 (backup, scout privacy, API errors, budget race), 2 (cancellation, "done only after success", cap retry, capture
  cursor), 3a (life simulation slips, tombstones), 3b (reactions, compose moves, HTTPS redirects, small parsing), and 3c (outreach,
  date parsing, memory settings).
- Findings: `findings.md`. CI security plan: `ci-plan.md` (not built yet; it needs the owner's GitHub settings clicks).
- The audit spent $5.31 through OpenRouter, $3.94 of it before the first top-up.

## Next: budget $3.35 (owner, new key), run in this order, one autopilot run each
- `brief-D.md`: edit and delete messages (yours and the companion's), originals kept, edits teach style (Off/Light/Normal/Strong).
  Files: core Model.kt, Store.kt, Engine.kt, MemoryKeeper.kt, Loops.kt, UserSettings.kt, plus app SqliteStore.kt and
  ui/ChatScreen.kt, ui/SettingsScreen.kt. App files compile only on CI: check CI after pushing.
- `brief-E.md`: clear old records. `brief-F.md`: safe ids and transactions. `brief-G.md`: field-level undo and proposal fixes.
- Run each with:
  `REVIEW_BUDGET_USD=<cap> REVIEW_LEDGER=<fresh ledger> BUILD_OUT=<scratch> python3 scripts/review/autopilot.py build docs/review/audit-2026-12/brief-X.md <files>`
  Give it only the files it needs: each extra big file costs on every fix round. Batch 2 cost $2.43 because it had nine large files.
- Orchestrator: keep Claude use minimal (the weekly limit is almost gone). Read only the tail of `summary.md`, check that any changed
  existing tests match the intent, commit, and push.

## Update (15 Dec 2026, later)
- Briefs D, E, F and G are built, tested and pushed to PR #23, and CI is green. Cost: D $0.81, E $0.40, F $0.92 (one run crashed
  partway, then a review-only run), G $0.31. Total $2.44 of $3.35.
- F's fix loop chased a stale incremental build (AbstractMethodError on Store.nextId). `./gradlew :core:clean :core:test` cleared it.
- autopilot.py now retries an empty answer with more max_tokens, and no longer crashes on endpoints that refuse reasoning off.
- Still open: the CI security plan (`ci-plan.md`) needs the owner's GitHub settings clicks.
