# Parallel development and handoffs

Use [personal-plan](personal-plan.md) for product decisions, the [queue](build-queue.md) for required outcomes and the [briefs](implementation-briefs.md) for dependencies. The [checkpoint](handoff.md) governs ownership. The audit baseline is 3fd1289. Refresh source references against the assigned revision before sending work.

## What can run together

Local Codex is the only repository writer. Use the [55 assignment cards](assignments.md) to divide the work. Local teams may prepare scenarios, tests or proposed changes independently. Local Codex runs the tests and integrates one change at a time. Combine small related changes when the same example proves them. The [resource plan](off-peak-plan.md) limits DeepSeek to optional isolated local assistance. The parallel plan grants no permission to send jobs or run a paid crew.

| Start when | Independent outputs | Wait before integration |
|---|---|---|
| Current checkpoint | B05 navigation script, B16 import cases, B16 interruption cases, B06 sample privacy cases | Verify B05 first per checkpoint. Agree replacement semantics before changing shared storage. B06 needs B02/B04 foundations. |
| B05 destinations reproduced | B04.1 comparison evidence, B04.3 interruption matrix, remaining B05 inventory and guide routes | Reconcile creation and edit drafts before extending the editor. Retain Editor B. Keep unavailable comparisons open. |
| B05 verified | B07 shared records alongside B06 provider checks. Prepare B08 fixtures from bookshop examples. | B08 needs B07 IDs and dated links. B09 needs both editors. |
| B07–B08 stable | B09 conversation scenarios alongside B06 adapter and charging regressions | B10 needs B06–B09. Establish which evidence remains eligible after correction or deletion before downstream work. |
| B10 verified | B11 Helper and B12 Chat can proceed independently against the same evidence rules | B11 also needs B05/B06. B12 needs B06/B09. Serialize any shared router or draft changes and retest both callers. |
| B12 verified | B13 dated events alongside remaining B11 work and B15 recovery fixture design | B13 needs B08–B10 too. B14 follows B13 and B12. B15 follows B08, B10, B12 and B14. |
| B11–B15 complete | B16 format round trips, recovery, deletion and offline update fixtures alongside guide route inventory | Reconcile all stores before closing B16. Run integrated B17 after B16. Keep unsupported physical checks open. |

## Shared contracts

These are observable rules. Use existing state and transaction boundaries wherever they satisfy the rule. The lead owns changes to shared files and resolves disagreements before dependent work starts. Each team returns its fixture and expected observations to the next team.

| Owner and shared files | Contract and evidence passed forward | Check again in |
|---|---|---|
| B04–05 · Root, ProfileEditSession, ChatDraft | Identify a draft by its owner and journey. Navigate by stable target and revision. After failed save, distinguish newer visible text from recoverable text. Back never publishes. Return a nested-route fixture and an old callback after discard. | B07, B11, B12, B17 |
| B16 · Evolution, Backup, LinkState, RestoreRecovery | An identity decision precedes replacement. Explicit update survives a rename. A fresh start invalidates the prior identity even with identical names and IDs. Inspect archived copies, grants and scheduled work separately. Update, switch and restore each need their own durable boundary. | B05 drafts, B10 retrieval, B12 replies, B14 alarms, B15 files |
| B06 · ProviderRoles, SpendLedger, transport adapters | Recheck purpose, role assignment, content eligibility and allowance immediately before sending. A stale response cannot publish. A real charge can still settle once. Return attempted, dispatched, published and settled counts separately. | B10–12, B14–16 |
| B07–09 · People, WeekEdit, Timetable, Engine | Share stable links. Date a real change, retract an error, preserve private reactions and leave uncertainty explicit. Manual preferences survive tag removal. Return a fact timeline and expected permissions per person, date and setting. | B10, B12–15 |
| B10 · MemoryClaims, ForgetDetail, Exclusions | Retain readable originals where required. Derive outbound and reusable evidence from eligible sources. A changed-then-restored value cannot validate an old response by text alone. Return an allowed/blocked marker pair and independent evidence for the same time. | Helper, quotes, Diary, pictures, discovery and sharing |
| B11–12 · HelperReview, ProfileEditSession, Engine, StagedRetry | Recheck reviewed targets and dependencies before publication. Failed writes preserve old state. Successful retries apply once. Persist Helper acceptance with its private draft. Publish Chat replacement and dependent changes together. Local save retry consumes no new attempt. | B13–16 and interrupted journeys |
| B13–14 · DayAccount, ReminderDesk, OutreachAlarm | Browsing cannot advance life. A wake checks the current occurrence, expiry and permission. Commit message and completion together. A system alert is a separate result. Return a fixed-clock replay and the expected Chat and notification counts. | B15 pending shares, B16 restart |
| B15 · PictureMoments, Images, Scout | Separate original, attempt, staged bytes, committed media and released attachment. Bind temporary content to its owner. Retry local persistence without regeneration. Return the file inventory after crash, Undo, expiry and deletion. | B16 inventory and B17 combined journey |

**Collision rule.** If two proposed changes touch the same file or invariant, integrate the prerequisite first, refresh the second job against the new revision and rerun both sets of controls. For example, settle B06 dispatch and B10 content eligibility before editing Engine for B12. If a newly planned field changes backup behaviour, add its B16 expectation in the same assignment. Avoid speculative infrastructure for future fields.

**Inherited findings.** Reproduce [PR 29's unfinished work](../PLAN.md#73-final-audit) on the combined tree. Details and search belong to B05, Helper to B11, Android and final coverage to B17. Exercise renamed people and lost sheet edits in B07–09 and B13, forgotten material in B10, Retry during reminder edits in B12, stale openings in B13, Undo in B14–15, search exhaustion in B15 and returned relationships in B16. Treat old review notes as hypotheses. Keep any unverified external retention claim out of product promises.

## What every isolated agent needs

The [crew runner](../../scripts/crew.py) gives a worker the supplied material and named predecessor outputs. A repository link alone supplies no context. Before dispatch, the local lead must supply the following in the job or attached files.

1. Exact revision, relevant product wording, queue row, settled decisions, prerequisite outputs and a single observable result. Include any local planning text absent from the commit.
2. Relevant callers, implementation, data types, existing tests and fixture helpers. State allowed output paths and which shared interfaces must stay unchanged. If a required definition is missing, return its name and the blocked assertion instead of guessing.
3. Fictional initial state, ordered actions, expected visible result, persisted state, prohibited side effects and a positive control. For interrupted work, specify the last durable write, restart result, late callback and repeated action. For privacy, inspect the final request and any stored diagnostics.
4. One proposed change or test artifact, reproduction steps, exact offline check, expected failure before repair, expected success after it and remaining uncertainty. Distinguish proposed results from observed ones. A passing baseline calls for evidence, not an automatic rewrite.

Give an independent checker the requirements and result. Ask for one counterexample and a way to detect it. The local lead resolves conflicts against the PRD, reruns checks on the combined revision and records the evidence. Use separate jobs for disjoint inputs. Use the runner's needs field for actual predecessor outputs. Never dispatch credentials, raw logs, personal records or unapproved source material.

## First parallel work packages

For the B05 concurrent edit fixture, preview with `python -X utf8 scripts/round5_crew.py`. The local lead can append `--send b05-move-01` once during an allowed window. This runs Crew 1's helper and one separate tester through the Round 5 launcher with one shared Flash job cap. Only the fictional brief and proposed fixture with its proof are supplied. Inspect both reports under `.round5/codex/b05-move-01`. The lead runs any executable regression separately. Keep direct `crew.py` API commands disabled for this plan because they bypass the ledger.

These are specifications for offline test design. They do not authorise remote calls or concurrent repository edits. Kotlin filenames below refer to the existing app, core and core test source trees.

### A · B05 destination and restart

Supply WhoTheyAreScreen.kt, ProfileEditSession.kt, B05SearchTest.kt and the checkpoint's last successful route. Return an API 37 emulator walkthrough with expected labels and record IDs at each step. Create two same-label custom fields and two identical saved entries with distinct notes. Open each search hit, verify its parent and note, then Back to the same query, filters and position. Move one saved entry, save, stop the process and reopen. Verify exactly one moved ID, one untouched sibling, intact notes and no duplicate in Unfiled. Repeat with an intentional move to Unfiled. Report an unreachable control separately from a wrong result.

### B · B16 identity

Supply DataScreen.kt, Backup.kt, CardImport.kt, Evolution.kt, LinkState.kt, SharingForgottenTest.kt and the import decision table. Return a case matrix separating the Android prompt from the core operation. Cross existing link present/absent with update/fresh/cancel for two Minas sharing a person ID. Put a private note and queued message only in the original. Repeat update after rename. Compare identity, note visibility, grant, pending delivery and saved history after reopening. Fresh must reject the old worker. Update must retain unrelated history. Cancel must leave all state unchanged. Identify any assertion that needs Android storage rather than a JVM fixture.

### C · B16 recovery

Supply Backup.kt, RestoreRecovery.kt, RestoreRecoveryTest.kt and the replacement rules from B's input. Return a fault table mapping each injection to an actual function and durable state. Use A and B markers in both database and photo bytes. Include valid restore, truncated input, interruption before and after commit, second restart and a late worker from A. Require A/A before commit and B/B after it. Verify no automatic pending send. Repeat for switching and flag any path without a recoverable boundary. Do not assume restore and switch use the same implementation.

### D · B06 comparison

Supply GrowthScreens.kt, Engine.kt, PoolTest.kt, the selected adapter and its fake transport fixture. Return a request-capture regression design. Put distinct markers in sample, Bio, recent Chat and recalled memory. Compare two selected models with shared credentials against a local fake. Each intended request must contain the edited sample as its only user context. Inspect decoded bodies and diagnostics, allowing required protocol fields. Cancel and budget refusal must emit zero requests. Confirm successful comparison leaves Chat, learning, plans and model choice unchanged. Applying a choice separately must change selection without rerunning comparison.

## Moving from design to implementation

Each first package produces a test specification. For a demonstrated failure, attach the failing fixture, current source and exact permitted files to a repair job. For a simple label fix, one route and assertion may suffice. For identity, privacy, charging and recovery, require the before/after state table and interruption cases before coding. Split a task whenever two workers would otherwise have to invent the same data rule. Resolve that rule once and supply it to both.

Local checks from the repository root, narrowed to affected tests during iteration, then expanded after integration:

~~~powershell
python -X utf8 scripts/round5.py
.\gradlew.bat --offline :core:test --tests '*B05SearchTest' --tests '*SharingForgottenTest' --tests '*RestoreRecoveryTest' --tests '*PoolTest' --console=plain
.\gradlew.bat --offline :core:test --console=plain
.\gradlew.bat --offline -PwithApp=true :app:assembleDebug --console=plain
git diff --check
~~~

Existing suites are controls. Add the new regression to the focused command and record the actual emulator run separately. A build alone proves no navigation, recovery or privacy outcome.
