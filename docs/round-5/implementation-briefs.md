# Companion Android · Implementation briefs for Mistral 5 Nano

> **Superseded.** Work from [the build plan](../PLAN.md). This page is kept as history.

[Product decisions](prd.md) · [Technical rules](technical-planning.md#stage-4--across-the-app) · [Evidence from the current build](tracker.md#stage-4--across-the-app)

**Start with B01.** All items below are planned. The baseline is Companion Android at `b4fc9b8`. Check the current tree first. Keep unrelated edits. The numbered tasks are a dependency order for building the complete app. The PRD remains the source for visible behaviour.

Use the [build process](build-process.md) and [slice checklist](build-queue.md) to hand off between sessions. Local Android builds need `-PwithApp=true` and SDK platform 35. Core tests run without either.

## First assignment · B01

> Work in companion-app only. Implement B01, the read-only check for supported profile data. Start with a failing JVM test for a readable old-shaped card marked data.version 99. Guard the existing migration entry point before it can write. Run the controls below. Stop after B01. Report changed files, test results and remaining Android work. Use fictional data and no live keys.

**Why first.** The [upgrade experiment](tracker.md#stage-4--across-the-app) found that a readable card can be too new for this app. Current migration can silently lower its version and lose an unfamiliar field from the active copy. New editor work must not make this harder to recover from.

**Read only these parts to start.** [Recovery behaviour](prd.md#opening-an-older-or-newer-save), [CardMigration](../../core/src/main/kotlin/com/companionapp/core/CardMigration.kt#L14), [Engine.migrateData](../../core/src/main/kotlin/com/companionapp/core/Engine.kt#L197), [readiness](../../core/src/main/kotlin/com/companionapp/core/Readiness.kt#L21) and [existing migration tests](../../core/src/test/kotlin/com/companionapp/core/CardMigrationTest.kt). Use the existing test fixture, store and clock. No UI work, schema bump, new storage library or backup-format change in B01.

1. Add tests in the core migration suite. Seed the [v1 fixture](../../core/src/test/resources/fixtures/card-v1.json) with one extra property and a separate version marker of 99. Also test a current-shaped card with that marker. Snapshot the exact active JSON, previous copy if any, marker, settings, routine and pending entries. Record writes even if a later write would restore the original value.
2. Implement one read-only decision shared by the core readiness check and migration entry. Distinguish absent data, supported current data, an eligible older shape, unreadable data and unsupported version. Check the stored marker before any write, including the legacy sleep conversion. Keep the card version independent of the database schema. Preserve the existing precedence for interrupted restore and unreadable data.
3. A future version or malformed explicit marker must block work and leave the snapshot untouched. Return a distinguishable reason for recovery. A missing marker on a genuine legacy save is different. Keep valid versionless upgrades working. Avoid a deadlock where the guard blocks its own supported migration. Do not conflate a fresh install with an incompatible save.
4. Compare two opens. Fresh install still reaches setup. A supported v1 fixture still migrates once, keeps the original and preserves the existing field conversions. Current data remains stable. Invalid JSON stays recoverable. Inject failure before the final version write and confirm rollback. A later deliberate retry of a supported upgrade succeeds once. B02 owns holding the Android startup sequence after failure.

Run from the repository root in PowerShell. Narrow the first run to the new case while developing.

~~~powershell
.\gradlew.bat --offline :core:test --tests '*CardMigrationTest' --tests '*EntryTest' --tests '*EntryReviewTest' --tests '*ReadinessProbeTest' --tests '*RestoreRecoveryTest' --tests '*StoreTransactionTest' --console=plain
.\gradlew.bat --offline :core:test --console=plain
git diff --check
~~~

**Done when** the new regression fails before the change, passes afterwards, both future shapes cause zero writes or provider calls and the positive controls still pass. Report any skipped tests. Check all consumers of a changed result for exhaustive handling. If adding an Android-facing state would break callers, expose the reason separately and keep the existing blocked-work path compatible until B02.

## How to take the next task

Use one numbered item per assignment. For rows with several screens, deliver one linked flow at a time and run the row's combined check before closing it. Read the linked spec and the matching [section row](technical-planning.md#section-by-section-checks). Follow earlier shared contracts instead of rebuilding a second version per screen. Every UI change includes local help routing, Back, focus, accessibility, offline failure and restart checks. No task needs the owner's live conversations, keys or private backups.

Keep a short record with the task ID, baseline commit, files changed, commands and results, what was checked on Android and what remains open. Check actual behaviour before marking a task done. Run the focused tests after changes and the full core suite before integration. For Android work, build `:app:assembleDebug` and replay the affected paths on a disposable installation. Record a missing SDK or device as unverified.

## Safe local foundation

| Task | Depends on | Deliverable and acceptance |
| --- | --- | --- |
| B02 · Startup and recovery | B01 | Connect [CompanionApp](../../app/src/main/java/com/companionapp/CompanionApp.kt#L164), [Entry](../../core/src/main/kotlin/com/companionapp/core/Entry.kt) and [Root](../../app/src/main/java/com/companionapp/ui/Root.kt#L135). A failed migration holds startup, workers and stale notification routes until successful retry. Preserve unrecognised data before converting a supported shape. Restore review still takes priority. Verify a clean install and upgrade in place. |
| B03 · Save and resume | B02 | Implement [stable entry IDs and atomic saves](technical-planning.md#what-survives-a-restart). Keep private creation and edit drafts separate from current values. Interrupt Save and Cancel and replay Undo after a newer edit. No half-published detail, lost draft or resurrected cancellation. |
| B04 · Start locally | B03 | Compare the [editor options](technical-planning.md#which-android-parts-to-reuse) with the same name, Bio and custom field. Use the chosen approach for [First visit to Chat](technical-planning.md#stage-4--starting-with-a-name). Naming gates activation only. Reopen the right topic or the unsent quote and photo. No key or greeting needed. |
| B05 · Common editor and search | B04 | Implement [the field inventory](technical-planning.md#character-field-inventory), typed choices, local suggestions, custom detail, tag search and exact source return. Test two identical labels, one moved entry and one deleted source with web off. Add the guide destination registry. |
| B06 · Provider roles and spending | B02, B04 | Implement [key choices](prd.md#connect-api-keys), privacy eligibility, reservation, settlement, model choice, sample comparisons and redacted diagnostics. Verify each installed adapter against its request contract. Shared keys keep separate contexts. No unexpected fallback, duplicate charge or call on return. |

## Connected character and conversation

| Task | Depends on | Deliverable and acceptance |
| --- | --- | --- |
| B07 · People, events and places | B05 | Build S02, S04, S05, S07 and S08 around shared records. Replay [the two Leelas and the move](technical-planning.md#stage-4--a-shared-past). Split a mistaken join without moving the meeting or losing the unassigned note. |
| B08 · Appearance, interests and commitments | B05, B07 | Implement S03, S09, S10 and S12 locally. Preserve a one-picture outfit, an optional interest, two jobs, a partial shift and one changed dinner. [The bookshop](technical-planning.md#example--the-bookshop) and [dated work](technical-planning.md#fridays-shift-and-mondays-job) must agree across editors. No automatic web or image request. |
| B09 · Behaviour and voice | B07, B08 | Connect S06 and S11 to current relationship, habits and setting overrides. Apply [the same request in two situations](technical-planning.md#two-people-one-request). A tag never silently replaces a manual preference. Replay hurt, apology, expiry and word limits. |
| B10 · Memory and permitted evidence | B06–B09 | Connect [S16](prd.md#s16--memory-manager) to local sources, corrections, explicit Forget, indexing, provider filters and fresh evidence. Check quotes, paraphrases, summaries, background work and a late embedding. Keep the unrelated piano time. |
| B11 · Helper | B05, B06, B10 | Complete [S13](prd.md#s13--helper-and-suggestions) for every inventory row. Draft, organise, fix and explain using the current edit. Interrupt a partial acceptance. Remove a memory while a result waits. Check the helper payload and reopen the review. |
| B12 · Live Chat and Retry | B06, B09, B10 | Connect selection, writing, timing, receipts, reactions, notification routes, quotes and [staged Retry](technical-planning.md#replacing-an-answer-without-losing-the-conversation). Verify an old quote, a cap refusal and a provider change. No unreviewed deletions or repeated learning. |

## Time, media and release

| Task | Depends on | Deliverable and acceptance |
| --- | --- | --- |
| B13 · Today, Diary and changes | B08–B10, B12 | Build [one dated account](technical-planning.md#one-account-of-saturday). Catch up without paid reconstruction. Read in all six orders, change the job, correct only the puzzle and verify history without a saved day plan. |
| B14 · Follow-ups and delivery | B12, B13 | Connect promises, conditions, mutes, quiet hours, background permission and notification release. Run [Wednesday at nine](technical-planning.md#wednesday-at-nine) with a double wake, no signal and an interrupted write. The useful line counts once. |
| B15 · Pictures and discovery | B08, B10, B12, B14 | Wire [analysis, generation and discovery](technical-planning.md#stage-4--a-picture-and-a-web-interest) separately. Verify outgoing bytes and cost per attempt, one-shot choices, safe saves, spending stop and withdrawn shares. |
| B16 · Data and build operations | B11–B15 | Finalise import, export, backup, restore and switching against the completed inventory. Test the existing Companion 2 boundary from this repo only. Verify behaviour updates, rollback, deletion, damaged input and stale workers after restore. Leave inactive-companion behaviour deferred. |
| B17 · Guide and owner verification | B16 | Complete the guide against installed labels and routes. Run [release checks](technical-planning.md#what-must-still-be-verified) and both [owner paths](prototype-review.md#owner-tasks--about-25-minutes). Record failures and repeat affected journeys before declaring readiness. |
