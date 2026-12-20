# Companion · DeepSeek V4.1 Flash · implementation audit

> Follow docs/round-4/audit-deepseek.md in this checkout. Audit AD1–AD9 independently, including the specified failure probes. Write docs/round-4/audit-deepseek-findings.md. Preserve the implementation. Report findings for Codex and stop before repairs.

At 31a40e5 work reached A6. A7 and A8 were queued. Check the live tree first. Audit implemented work now. If the new link is absent, give AD8 and AD9 one MISSING entry each, state the missing production entry points and keep those cases open for a later pass. Never substitute old v1 tests for v2 evidence. If those steps landed, run the full sections. Mistral owns authored catalogue semantics and product copy. You own execution, coverage and data integrity.

## Execution rules

Work one numbered section at a time. Read the corresponding local brief and directly relevant functions and tests. Record the result in the report before moving on. Resume from the first incomplete row after a context reset. Inspect the implementation through normal entry points. A helper called only from tests is evidence of a wiring gap. For each critical operation follow the initiating action, validation, mutation, persistence, reload and user-visible result. Compare existing tests to the changed code. Identify assertions weakened to accommodate regressions and scripts that assert their own answers.

Run baseline suites before probes. Record commands, exit status and counts of tests, failures, errors and skips from fresh XML. Separate environment failures from application failures. Use synthetic fixtures and offline fakes. Where a current test misses the risk, run small disposable probes in a separate temporary local copy of the current sources, including relevant working changes. Keep tracked files and existing tests intact. Record reproduction steps and compact probe inputs. A failing probe is evidence to investigate, never a reason to change production code during this audit.

Use an existing disposable local emulator if available. Record API, build and device details. Never install on a personal device, reset personal data or weaken production trust. If unavailable, complete all source, build and local simulation work. Mark each remaining Android-only assertion BLOCKED. Label evidence as source, JVM, Android or simulated peer. Codex owns the real two-app exchange later.

## AD1 · Baseline and entry

Run gradlew.bat :core:test --offline and gradlew.bat -PwithApp=true :app:assembleDebug --offline from root with the installed Android SDK. Check UpdateServerTest prerequisites where relevant. Compare source changes from 778ac50 to HEAD for A5–A6 and inspect earlier A1–A4 directly. Compare current progress with the body of implementation-handoff.md. Its opening summary has lagged the later sections.

Exercise Entry.decide, Root, saved navigation, FirstRun.finish and engine.saveCharacter. Use empty, draft steps 2 and 6, clean saved person, corrupted person, restored person with key present and absent. Record resulting route and job or provider calls. A blank fallback from an unreadable card must never overwrite the stored object. Interrupt finish before and after the transaction, double tap Start chatting, reject a Boolean save and reopen. Verify card, version and draft commit together. Type before adding a key. Back, failed check and a late successful check preserve unsent text. Only explicit Send submits once. Check registration of workers and their actual execution conditions, including restored pending work.

## AD2 · Picker, draft and tag mechanics

Use A2, PickerVisit, PickerActions, OptionSearch, StableOptionPicker, CharacterParts and both editors. Exercise A/B/A before persistence returns, search A then clear, selection on page 3, cross-field replacement with two blockers, Cancel and Undo. Compare visible slot, checked IDs, current draft, last durable version and reopened card. Test a stale write completing last, stale AI suggestion after edit-away-and-back and an exception on Save. Test tag steady → quick → slow → manual patchy → remove both. Repeat without the manual step. Check hours, phone state, draft ledger on finish, reset, import and second person. Check actual rendering of qualifiers before selection and old hidden choices in View chosen. Mistral judges text.

Check debounce, scroll preservation, Back with unsaved edits and draft recovery against A2. On an emulator use the same build type and 0 and 150 picks. Measure 10 cold launches, 30 warm opens and 50 checks. Record input-to-check and search P95, frames, parse count, UI-thread writes and provider calls. Compare A2 thresholds. If an earlier build cannot be reproduced, report absolute measurements only.

## AD3 · Import, restore and restart

Trace Backup.stage/commit, RestoreRecovery, CompanionApp startup, SqliteStore and all schedulers. Use OLD and NEW markers for card, photo, chat, job and grant. Cancel preview, swap source content after preview, refuse a malformed card, import native and generic V2, then interrupt replacement before and after each photo rename, DB swap and durable commit. Verify restart produces a complete OLD or NEW pair including a first install with no prior files. An exception caught in the same process is weaker than restart from recorded state. Inspect unreadable recovery escape routes, rollback failure, disk-full, remaining SQLite sidecars, worker racing restore and a late image callback. Never let an old grant or queued generation activate on restored data.

## AD4 · Week, provenance and consumers

Follow A3, A4 and A5a. Construct a legacy compound student/weekend job plus a tutoring choice. Save twice, edit one of two similarly named jobs, detach hours, remove the last activity, export and re-import. Assert stable IDs, correct owners, no inherited timetable, no resurrection via archived picks. Check WeekEditor versus WeekEdit and WeekLegacy. Verify actual frequency controls for authored and automatic legacy interests, including old sometimes meaning Often. Check optional filters, hidden selection recovery and eligibility changes at runtime.

Trace Facts and WeekFacts into Profile, SuggestContext, SelectiveContext including early branches, Scout, pictures and export. Use one distinct marker per pick, manual fact, generated draft, correction, private detail and old job. Capture the final downstream payload. Check picked-only, mixed, stale derived text, archived note and conflicting edit. Confirm an empty bibleEdits cannot bypass review. Simulate two editors modifying different leaves then the same leaf. Preserve unrelated changes. Inspect whether the owner can actually resolve a conflict or recover when the analysis call fails.

## AD5 · Actual timetable

Build the A5b student and café week through the real UI where possible. Check whether the UI can create, assign and clear named activity blocks. Test unavailable controls as MISSING even if core APIs work. Exercise Mon/Wed 10–12 study, Sat 08–14 away, Fri 22–Sat 02 with adjusted sleep, a Sunday crossing, adjacent endpoints and a one-minute clash. Compare display, liveState, fallback, due time and outreach. Clear all hours, restart and replan.

Probe illness during an in-person shift, trip exceptions, generated filler painting over protected commitments, jitter on explicit hours, timezone change with cached plans and removal after an opening is drafted. Check that a shift cannot be resurrected or an already delivered message sent again. Re-evaluate the relaxed SimulationHarnessTest waking-block floor against a genuinely busy week and a deliberately empty one. A valid free day cannot justify losing all occupied periods.

## AD6 · Conversations over time

Reproduce A6 using forward-only dates 8–12 January 2027. Capture decisions before any fake reply. Contrast Mira's studio review with the owner's interview. Move the interview from Monday to Tuesday, verify stale prompts, reminders, thread ownership and pending openings. Check active chat superseding outreach and correction after a draft was written. Inspect how relationship kind, voice and limits change output inputs while closeness stays fixed.

Interrupt after incoming persistence, force marker, request start, first bubble, durable reply before follow-up, and second incoming text. Record incoming IDs, due state, provider-call deltas, visible exchange IDs and charges. Assert no lost force, silent forced turn, duplicate completion or deletion of the newer message. Test forced retry after quiet acknowledgement, link-only output, cancellation and cap deferral. Compare ExperienceJourneyTest assertions with actual engine effects.

## AD7 · Controls and device evidence

For both image paths capture sanitized prompts after changing appearance, verify the two takes and price stop. Check disabled web, images and outreach at execution time, queued jobs after revocation, existing credentials after restore, memory delete and behaviour update rollback. Confirm a malformed catalogue cannot replace the working set. Walk entry → three details → chat → edit at large font with keyboard open, rotation, TalkBack and Back. Report exact unreachable actions. Distinguish device gaps from absent UI source.

## AD8 · Forward link when present

Use a7-send.md and local link-v2.md with link-cases L1/L2/L4. Own the sender only. Check manifest/provider, correct peer, grant lifetime, immediate Off, attempt cleanup, late result and re-enable. Simulate F01–F10. Inspect body bytes for hidden, future, deleted and draft markers. Exercise 4,097 characters, 300 KiB multilingual history, an oversized skipped row followed by a small row and exact 16 MiB plus one. Check counts, consistency during concurrent history changes and handling of missing result versus valid PARTIAL.

## AD9 · Approved return when present

Use a8-apply.md and L1/L3/L4. Own the recipient only. Run R01–R10 under active, stale, restored and revoked grants. Check e4 subset shapes, unknown keys, duplicate operations, 280/281 UTF-16 units and 32 KiB plus one. Inject failure between memory and note. Reopen SQLite and count writes, changes and receipts. Edit the memory and emoji rate, Undo, replay exact bytes. Newer edits must survive and old items must stay undone. Check the receiver performs no AI work and opens no second approval flow.

## Evidence and handoff

Record the actual commit, dirty paths, files inspected and date. If the source changes, identify which results need repeating. Use one row per case with ID, verdict, evidence and the result observed. Use PASS for demonstrated behaviour within the stated evidence type, FAIL for a reproducible violation, MISSING for an absent requirement, BLOCKED for unavailable prerequisites and UNCERTAIN for an unresolved suspicion. Give every missing or blocked case a specific reason and the decisive follow-up. Never count an unavailable check as passed.

For each distinct defect give an owner-facing symptom, smallest synthetic reproduction, expected and actual outcomes, file and symbol with line number, likely cause, affected data, proposed correction and regression assertion. Group repeated symptoms under one cause. Prioritize data loss, unintended disclosure or unapproved charges as critical, broken primary flows or incorrect persistent state as high, recoverable functional errors as medium and minor clarity defects as low. Explain any exception. Put the three most consequential findings first. Keep screenshots and examples synthetic.

Work only in this repository. Use the local Round 4 briefs as expected behaviour. Treat progress, prep and handoffs as claims to verify. Keep the working tree intact. No fixes, production data, real credentials, paid requests, release work, commits or external messages. If you spot an issue owned by the other reviewer, record a one-line pointer and continue your assignment. Codex will consolidate findings, resolve disputed interpretations and plan repairs after both reports.
