# Companion Android · Build evidence

[Process](build-process.md) · [Queue](build-queue.md) · [Full briefs](implementation-briefs.md)

## Starting point · 24 December 2026

- **Next** · B01.1, unsupported profile version regression. No implementation work completed in this planning pass. Preserve the existing local Round 5 edits. Product code baseline `b4fc9b8`.
- **Core** · Fresh `.\gradlew.bat --offline :core:test --rerun --console=plain` completed in 2m 25s. XML totals show 920 passed, 0 failed, 0 errors and 1 skipped LiveProbeTest. No live credentials in the test process.
- **Android** · `.\gradlew.bat --offline -PwithApp=true :app:assembleDebug --console=plain` failed before compilation. SDK `E:\Android\Sdk` lacks `android-35`. Use SDK Platform 35 before B02. Device, prototype, backup and installed guide checks remain open.
- **Planning** · Four direct `deepseek-flash` requests on selected requirements and fictional examples. 11,035 input and 2,786 output tokens. Displayed USD balance $8.82 before and after. Exact charge unknown. No OpenRouter calls. Reviewed and corrected the drafts against existing decisions, including multiple jobs, help privacy, cap refusal and all six read orders.

## B01.1 · 24 December 2026 · verified

- **Baseline → candidate** · `b4fc9b8` → local diff. PRD “Opening an older or newer save” and the S00 installation/data check.
- **Changed files** · `core/src/main/kotlin/com/companionapp/core/CardMigration.kt`, `Engine.kt`, `Readiness.kt`, and `core/src/test/kotlin/com/companionapp/core/CardMigrationTest.kt`; this log and the B01 queue checkbox.
- **Failure before → after** · The new old-shaped v99 regression failed before implementation because `migrateData()` returned `true`. It now passes; old- and current-shaped v99 cards return `false` with zero attempted writes/provider calls and exact snapshots unchanged. Malformed markers have a distinct recovery reason; fresh, current, versionless legacy, invalid-JSON, rollback, and deliberate one-time retry controls pass.
- **Commands and counts** · Focused CardMigration/Entry/EntryReview/ReadinessProbe/RestoreRecovery/StoreTransaction run: 52 tests, 0 failures. Fresh `./gradlew --offline :core:test --rerun --console=plain`: 927 tests, 0 failures/errors, 1 skipped (`LiveProbeTest.probes`). `git diff --check` and `git diff --cached --check` pass. Fictional fixtures only; no provider or paid review calls.
- **Android** · No app/UI changes. SDK Platform 35 is missing at `E:\Android\Sdk`; no Android build or device evidence. B02 still owns startup holding, recovery routing, workers, and notification routes.
- **Next action** · Install Android SDK Platform 35, repeat the debug build, then resume `python -X utf8 scripts/round5.py` for B02. Do not publish or use live keys.

## B02.1–B02.3 · 24 December 2026 · verified

- **Baseline → candidate** · `b4fc9b8` → local diff; B01 and unrelated Round 5 planning edits preserved. B02 connects the profile guard to startup, routing, recovery, workers, notifications and share entry points.
- **Changed files** · `CardMigration.kt`, `Engine.kt`, `Readiness.kt`, `Entry.kt`, their core tests, `CompanionApp.kt`, `Root.kt`, `RecoveryScreen.kt`, `ExchangeScheduler.kt`, `Notifier.kt`, `OutreachAlarm.kt`, and the share readiness gates; this log and the B02 queue checkboxes.
- **Failure before → after** · Unsupported/malformed saves no longer migrate or overwrite data; a future marker remains `UnsupportedVersion` even when the newer schema cannot be decoded. Supported conversion failures roll back and remain on Retry/restore until a deliberate successful retry. Pending restore records hold readiness and stale routes; a marker appearing after the store opened now closes the store, recovers the files and restarts through startup verification instead of incorrectly retrying migration.
- **Commands and counts** · Focused `CardMigrationTest` passed (17 tests). Fresh `./gradlew --offline :core:test --rerun --console=plain`: 931 tests, 0 failures/errors, 1 existing skip (`LiveProbeTest.probes`). `ANDROID_HOME=/c/Users/Chinmay/AppData/Local/Android/Sdk ./gradlew --offline -PwithApp=true :app:assembleDebug --console=plain`: `BUILD SUCCESSFUL`. `git diff --check` and `git diff --cached --check` passed. Fictional fixtures only; no live keys, provider calls, publishing or paid calls.
- **Android** · Correct SDK is `C:\Users\Chinmay\AppData\Local\Android\Sdk` with `platforms/android-35`; the earlier failure was the forced `E:\Android\Sdk`. Disposable AVD `Medium_Phone_API_37.0` (`emulator-5554`, API 37) only: clean install, v1 upgrade twice with unknown-property preservation, unreadable card, invalid/quarantined restore, pending-review priority, and interrupted preview recovery were exercised. A future v99 card with an undecodable `replyPace` object shows “This save needs a newer version of Companion”; Check again leaves the `kv` snapshot byte-for-byte equal. A forced SQLite final-version-write failure remains on the failed-conversion screen after repeated Retry, with identical before/after logical database snapshots. A valid preview record created after startup and resumed produces “Finishing a restore”; Retry removes the record and returns to Chat. Physical device `RZCX90HRSAM` was not used.
- **Independent review** · Offline child review found three issues (future/undecodable classification, retry-delivery app gate, and false Retry success); all were fixed with a regression/device check. Re-review found no remaining concrete B02 safety defect. Remaining untested risks are automated coverage of the process-restart race and every partial file-replacement combination; the core recovery suite already covers interruption checkpoints, and the late-marker restart was device-tested.
- **Next action** · B02 is complete; stop at this B-number boundary. Do not start B03 in this handoff. The next queue assignment is B03.1 (stable entry IDs and revisions).

## B03.1 · 24 December 2026 · verified

- **Baseline → candidate** · B02 verified candidate → local B03 diff. PRD “A field of their own” and technical “What survives a restart” / stable field and entry identity.
- **Changed files** · `Week.kt`, `WeekEdit.kt`, `LinkReturn.kt`, `CardImport.kt`, `Backup.kt`, and new `core/src/test/kotlin/com/companionapp/core/B03IdentityTest.kt`; this log and the B03.1 queue checkbox.
- **Failure before → after** · Week entries had no per-entry revision and some allocation paths could reuse removed IDs; supplemental entries could not be moved or have a field renamed without losing their identity. Entries now support ID-based lookup/move/rename, monotonic authored-change revisions, duplicate-activity refusal, and high-water marks for activity/custom/side IDs. Same-label entries are edited or moved only by ID; order and past-status metadata retain their existing exact-undo behavior.
- **Commands and counts** · Focused B03 identity run: 4 tests passed. Focused week/import/AD3/B03 run passed. Fresh `./gradlew --offline :core:test --rerun --console=plain`: 935 tests, 0 failures/errors, 1 existing skip (`LiveProbeTest.probes`). Android debug build passed with the correct Platform 35 SDK. `git diff --check` passed. Fictional fixtures only; no provider or paid calls.
- **Android** · Clean install on disposable `emulator-5554` reached First Run. The real import flow rejected a card containing two `act_1` activities with “more than one activity with the same ID (act_1)” before loading it. Core engine reopen tests prove moved/renamed supplemental entries and repeated-label week entries retain IDs, targets and revisions after restart. The external `WeekLinks` reset on card replacement is compile-checked; its populated-link device journey remains unverified.
- **Next action** · Resume B03.2: separate private creation/edit drafts from published values, including failed private writes and retry without typing. Do not publish or use live keys.

## B03.2 · 24 December 2026 · verified

- **Baseline → candidate** · B03.1 verified candidate → local B03.2 diff. PRD “Editing after creation” and technical “Save, Cancel and interruption checks”.
- **Changed files** · `DraftWriter.kt`, `EditingDraft.kt`, `WhoTheyAreScreen.kt`, and new `core/src/test/kotlin/com/companionapp/core/B03DraftTest.kt`; this log and the B03.2 queue checkbox.
- **Failure before → after** · A failed private write could drop the only pending snapshot, and restore rejected every saved-base change. Failed writes now remain flush-retryable without another submit; independent saved fields merge into the recovered draft, while true overlaps remain visible and block Save until the owner chooses the newer saved values. Missing default JSON fields no longer create false conflicts.
- **Commands and counts** · Focused B03 draft/AD1/FirstRun tests passed (B03DraftTest: 4 tests). Fresh `./gradlew --offline :core:test --rerun --console=plain`: 939 tests, 0 failures/errors, 1 existing skip (`LiveProbeTest.probes`). Android debug build passed. Fictional fixtures only; no provider or paid calls.
- **Android** · On disposable `emulator-5554`, a saved `neighbours` / `they/them` card plus a private `flatmates` / `Pune` draft produced a conflict only for `relationship`; the recovered editor retained `they/them` and `flatmates`. “Use saved values” resolved the draft to `neighbours` / `they/them` / `Pune` in storage while the published card stayed `neighbours`.
- **Next action** · Resume B03.3: publish linked values, History and draft retirement atomically, with operation-ID retry after a lost acknowledgement. Do not start B04.

## B03.3 · 24 December 2026 · verified

- **Baseline → candidate** · B03.2 verified candidate → local B03.3 diff. PRD “Editing after creation” and technical “Save, Cancel and interruption checks” / “What survives a restart”.
- **Changed files** · `Evolution.kt`, `ShapingScreens.kt`, `EvolutionTest.kt`, and new `core/src/test/kotlin/com/companionapp/core/B03PublishTest.kt`; this log and the B03.3 queue checkbox.
- **Failure before → after** · Apply could commit card/History before the UI cleared private state, and an already-applied retry returned `null`. Apply/Drop now run private-copy retirement in the same store transaction as draft status; an applied draft ID plus its `changeId` returns the original `ChangeSet` without publishing again. A failure after History rolls back card, History, status and private keys; the open draft can be edited to `neighbours` and retried. Failed discard leaves the draft recoverable.
- **Commands and counts** · Focused `B03PublishTest`: 3 tests passed; affected shaping, conflict, undo and draft-review suites passed. Fresh `./gradlew --offline :core:test --rerun --console=plain`: 942 tests, 0 failures/errors, 1 existing skip (`LiveProbeTest.probes`). `git diff --check` and `git diff --cached --check` passed. Fictional fixtures only; no provider or paid calls.
- **Android** · `ANDROID_HOME=/c/Users/Chinmay/AppData/Local/Android/Sdk ./gradlew --offline -PwithApp=true :app:assembleDebug --console=plain`: `BUILD SUCCESSFUL` with Platform 35. On disposable `emulator-5554` only, the installed APK applied fictional `draft.b03.publish`: `relationship=flatmates`, one History entry (`cs3`), draft `applied` with `changeId=cs3`, and zero `draft.who_are.*` / `draft.picker_nav.*` keys remained. Device fault injection and lost-acknowledgement retry remain core-only evidence; physical device `RZCX90HRSAM` was not used.
- **Open risk / next action** · B03.4 cancellation, late-write rejection and unrelated-work preservation remain open. Resume `python -X utf8 scripts/round5.py` for B03.4; do not start B04.

## B03.4 · 24 December 2026 · verified

- **Baseline → candidate** · B03.3 verified candidate → local B03.4 diff. PRD “Editing after creation” and technical “Save, Cancel and interruption checks”.
- **Changed files** · `EditingDraft.kt`, `Evolution.kt`, `Common.kt`, `WhoTheyAreScreen.kt`, `ShapingScreens.kt`, and new `core/src/test/kotlin/com/companionapp/core/B03CancelTest.kt`; this log and the B03.4 queue checkbox.
- **Failure before → after** · Global private-prefix clearing could erase unrelated work, queued writes could recreate a cleared draft, and editor Discard ignored flush failure and left linked reviews open. Closed visit tombstones now reject late writes; explicit new visits replace only closed/absent records. Reviews carry their originating visit ID/revision, and Apply/Drop/editor Discard retire only that visit and its dependent reviews in one transaction. Edit/discard generations invalidate late suggestions and review creation; failed flush, exception, or changed revision leaves the draft recoverable with a Retry message.
- **Commands and counts** · Focused `B03CancelTest`: 5 tests passed; `B03PublishTest`: 3 tests passed. Fresh `./gradlew --offline :core:test --rerun --console=plain`: 947 tests, 0 failures/errors, 1 existing skip (`LiveProbeTest.probes`). Android debug build passed with Platform 35. `git diff --check` and `git diff --cached --check` passed. Fictional fixtures only; no provider or paid calls.
- **Android** · On disposable `emulator-5554` only, Drop retired both `visit-1` reviews and its private copy while `visit-2` stayed open, with unchanged card and zero History. Editor Discard closed `visit-1` at revision 8 for the same reason. A disposable SQLite trigger rejecting closed writes produced “Couldn't discard that. Your draft is still here; try again.” and preserved `visit-1` at revision 7; removing the trigger and retrying closed it successfully. Physical device `RZCX90HRSAM` was not used.
- **Open risk / next action** · Physical-device, TalkBack, and process-death race checks remain unverified. Resume `python -X utf8 scripts/round5.py` for B03.5 Undo with newer independent/conflicting edits; do not start B04.

## B03.5 · 24 December 2026 · verified

- **Baseline → candidate** · B03.4 verified candidate → local B03.5 diff. PRD “Editing after creation” and technical “Save, delivery and Undo”.
- **Changed files** · `Evolution.kt`, `LinkState.kt`, `Common.kt`, `ProfileScreen.kt`, and new `core/src/test/kotlin/com/companionapp/core/B03UndoTest.kt`; this log and the B03.5 queue checkbox.
- **Failure before → after** · The away-and-back regression failed before implementation: Undo saw the final value equal to its After value and overwrote the later edit. New patches capture per-field After versions; Undo preserves newer independent fields, reports active later same-field writes, and detects away-and-back even when the value matches. Version drift is allowed only when all later recorded edits to that field were already undone, preserving sequential Undo. Older patches default to value-based behavior. History and snackbar Undo now show skipped-field conflicts.
- **Commands and counts** · Focused `B03UndoTest`: 4 tests passed; affected Undo, field-history, evolution and link suites passed. Fresh `./gradlew.bat --offline :core:test --rerun --console=plain`: 951 tests, 0 failures/errors, 1 existing skip (`LiveProbeTest.probes`). Android debug build passed with Platform 35. `git diff --check` and `git diff --cached --check` passed. Fictional fixtures only; no live keys, provider calls, publishing or paid calls.
- **Android** · Installed `app-debug.apk` on disposable `emulator-5554` only. A fictional `Bath → Leeds → Bath` History fixture (`cs1`–`cs3`) showed “Undone. Kept City, because this field has changed shape.” after Undo of `cs1`; the database retained `city=Bath`, `cs1.undone=true`, and `cs2`/`cs3` active. Independent, conflicting, transaction-path and legacy cases are core-verified; the device replay covered away-and-back. Physical device `RZCX90HRSAM` was not used.
- **Open risk / next action** · B03 is complete; stop at this B-number boundary. Physical-device, TalkBack and process-death checks remain unverified. Next action: resume `python -X utf8 scripts/round5.py` for the first B04 assignment; do not start B04 in this handoff.

## B04.1 · 25 December 2026 · blocked at repair limit

- **Assignment** · Compare both editor options on device with the same name, unnamed Bio, 150 picks, custom entry and unsent quote; record focus, latency, lost state, effort and choice before extending.
- **Baseline → candidate** · B03.5 verified candidate → local diff. The retained change is a lazy per-catalogue ID index in `OptionCatalog.kt` plus `largePickConflictCheckCompletesWithinFiveSeconds` in `OptionCatalogTest.kt`; the unsuccessful second repair was reverted. `build-log.md` is updated; B04.1 remains unchecked.
- **Failure before → first repair** · The 150-pick regression failed at 8870 ms against its 5000 ms bound. On disposable `emulator-5554`, both 150-pick editor paths stalled and logcat reported 1390 skipped frames; zero-pick controls opened correctly. The lazy index made the focused regression pass at 1202 ms and the creation editor responsive. Fresh core run: 952 tests, 0 failures/errors, 1 existing skip (`LiveProbeTest.probes`). Platform 35 `app-debug.apk` build passed; diff checks passed.
- **Device after first repair** · Creation retained `Mina`, the Bio, `Interests · 150 chosen`, `• Pressed leaf`, and `Unsent quote draft`; the custom detail accepted focus. Process restart preserved the data but resumed `Personality and tags` instead of `Interests` because both topics share legacy step 4. Edit Chat showed `Fictional quoted reply` and `Unsent quote draft`, but its 150-pick form returned no UI hierarchy after 3 seconds and rendered only after a longer wait; logcat still reported 142 skipped frames. The unsent-quote return and final comparison were therefore not completed. Physical device `RZCX90HRSAM` was not used.
- **Second repair attempt** · A whole-form regression failed before the attempt at 758 ms. A single-pass catalogue lookup improved it to 625 ms; an additional pair early-exit attempt measured 1001 ms and failed its 500 ms bound. That attempt was reverted; the retained focused regression and full core suite pass again. No further workaround was tried after the repair limit.
- **Open risk / next action** · Independent review is needed for the remaining whole-form conflict-check hotspot (`OptionFit.fitting`, `pickedConflicts`, `Facts.contradictions`, and `OptionRules.partOf`) using the invariant, small excerpt, observed timings, zero-pick controls and attempted fixes. Provide that review or clarify the intended comparison, then resume `python -X utf8 scripts/round5.py` for B04.1. Do not start B04.2 or record an editor choice yet. Fictional fixtures only; no live keys, provider calls, publishing or paid calls.

## B04.1 · 25 December 2026 · comparison clarified, still blocked

- **Scope** · B03.5 verified. Resumed `python -X utf8 scripts/round5.py`. [The comparison](technical-planning.md#which-android-parts-to-reuse) is adapting FirstRunScreen and WhoTheyAreScreen versus one shared editor connected to both. Creation and editing are required journeys for each candidate. Both current screens already call PickedField, but have separate form and navigation state. Prior measurements cover only the current implementation. No choice yet.
- **Quote return** · On the existing fictional Mina fixture on emulator-5554, long-press Fictional quoted reply and select Reply. Verify both the Replying to Mina banner and Unsent quote draft. Open Mina → Edit details, wait for Who they are, then Back twice without saving. The message and draft remained, but the reply banner disappeared. Reattach and verify the banner, open Mina’s profile only, then Back once. Same loss. The original message in history alone does not prove a quote is attached. ChatScreen.kt keeps replyingTo in local remember state and reads its ID for Send. Nothing sent. This failure does not require the large form.
- **Performance review input** · WhoTheyAreScreen.Fields eagerly composes multiple PickedField calls. Each separately remembers Facts.contradictions for the entire card before filtering. Each call to pickedConflicts checks 11,175 unordered pairs for 150 distinct catalogue picks, with partOf lookups inside exclusive. This is a static observation, not a device profile. Verify the actual StableOptionPicker path before attributing open time to fitting. Prepared and previewed the ignored local packet `.round5/B04-1-diagnosis.txt` offline. No external review or paid call, no further repair, no app or test changes.
- **Next** · Obtain independent review of that packet before the remaining evidence-backed repair. Repeat the quote control and both journeys on both candidates with the matched fixture and [device benchmarks](technical-planning.md#what-must-still-be-verified). Record focus, recovery, effort and timings before choosing. B04.1 stays open. B04.2 has not started.

## B04.1 · 25 December 2026 · independent diagnosis complete, repair pending

- **Usage** · One direct DeepSeek Flash request, 3,257 input and 763 output tokens. USD 8.81 displayed before and after, exact charge unknown. No OpenRouter request. Local packet and response in `.round5/B04-1-diagnosis.txt` and `.round5/B04-1-diagnosis.reply.md`.
- **Checked against source** · Flash identified repeated whole-card checks. WhoTheyAreScreen.Fields has nine PickedField call sites, each with a separate remember in OptionPicker.kt. With all nine active, 150 distinct catalogue picks imply 100,575 pair checks for contradictions alone versus 11,175 for one pass. This count does not establish the share of device latency. StableOptionPicker also calls PickerVisit.start and refreshes via withNewEligible, which calls start again. That path directly checks exclusive and farHint. No call to the legacy OptionPicker was found in app/src.
- **Corrections to review** · PickerVisit.start already computes pick sets and prose tokens outside its part loop. Facts.conflictKey only formats a string. A picks-only key would miss authored note changes. Filtering solely by field could hide the other side of a conflict. Grouping by identical predicates is unsafe for complementary rules such as no pets versus owned pets.
- **One remaining repair** · Restore the 500 ms whole-form regression against the active open path first. Measure the baseline, then share the raw Facts.contradictions result once in Fields keyed by the full card and catalogue. Retain per-field matching and kept-resolution filtering. Check note-only edits, cross-field visibility, ledger changes, zero and 150 picks, and the existing 5 s test. Repeat device checks before judging latency. No repair attempted in this review. Quote loss and candidate comparison remain open. B04.2 untouched.

## B04.1 · 25 December 2026 · reviewed repair applied, device timing still open

- **Limit and cost** · Used the one post-review repair. One additional direct DeepSeek Flash implementation request, 1,394 input and 1,317 output tokens, displayed USD 8.81 before and after. Exact charge unknown. No OpenRouter or live app calls. Do not repeat either paid packet.
- **Repair** · OptionRules, OptionCatalog and PickerVisit narrow potential blockers and check far edges in both directions with the original verdict. WhoTheyAreScreen shares raw contradictions by full card and catalogue, while OptionPicker keeps field matching and ledger filtering. Root holds a scoped reply ID across child routes and ChatScreen resolves the current visible message. This covers navigation only. Restart persistence, photos and exact topic return remain unverified or unresolved.
- **Regression** · OptionCatalogTest exercises all nine fields with 150 interests, including start, refresh, conflicts and repeated contradictions even without UI sharing. New 500 ms regression failed at 940 ms before and passed at 124 ms focused and 59 ms in the full suite. Added checks for ordered conflict pairs and directed cross-field hints. Retained the 5 s check. Offline focused run 36 passed, Platform 35 debug APK built. Fresh offline `:core:test --rerun` 954 tests, 0 failures/errors, 1 existing skip (LiveProbeTest.probes). Working and staged diff checks passed.
- **Device reproducer** · Upgraded fictional Mina on emulator-5554 API 37, confirmed 150 interests. Long-press Fictional quoted reply → Reply with Unsent quote draft present. Profile → Back retained banner and draft. Dismissal stayed dismissed across a profile visit. With reply attached, Mina → Edit details → wait 3 seconds → request hierarchy returned Who they are. Back twice retained both banner and draft on both runs. Choreographer logged 117 skipped frames during Gradle and 55 on repeat after Gradle exited. These are individual observations, not benchmark percentiles. No Send or Save. Left the fictional reply attached.
- **Next** · Resume B04.1 only. The same-stall repair allowance is exhausted. Collect the matched device comparison under [Which Android parts to reuse](technical-planning.md#which-android-parts-to-reuse) and [phone checks](technical-planning.md#what-must-still-be-verified). Keep the current implementation as candidate A. A minimal shared-editor comparison through both callers is candidate B. Do not extend production onboarding or attempt another speculative stall fix. If timing still blocks progress, use the build-process escalation rule or hand off the reproducer. No choice or checkmark until verified. B04.2 remains untouched.

## B04.1 · 25 December 2026 · blocked before matched comparison

- **Scope** · Preserved the reviewed performance and reply repairs. The supplied tree still has no runnable minimal shared-editor candidate. A temporary isolated debug host was compile-checked and removed because it could satisfy the required creation journey only with activation or a test-only workaround; no harness or onboarding change was retained.
- **Checks** · `./gradlew.bat --offline :core:test --tests '*OptionCatalogTest' --console=plain`: 16 tests, 0 failures/errors. Platform 35 `:app:compileDebugKotlin`: `BUILD SUCCESSFUL`. `git diff --check` and `git diff --cached --check` passed. No matched device benchmark, editor choice, or B04.1 checkmark was recorded.
- **Blocker** · FirstRun creation requires no active character, while an attached unsent Chat quote requires an active Chat. The same fixture cannot exercise creation and an attached quote through the current routes without B04.2 activation or a test-only fixture/route workaround. The earlier 117/55 skipped-frame observations are individual readings, not the required percentile benchmark, and the remaining stall prevents claiming the timing targets.
- **Next action** · Provide or authorize a runnable candidate B and a creation fixture/route with an attached quote, or clarify that quote return is edit-only. Escalate the remaining stall with the existing reproducer rather than repeating a repair or paid review. Resume `python -X utf8 scripts/round5.py` for B04.1; B04.2 remains untouched.

## B04.1 · 25 December 2026 · fixture decision resolved, measurement pending

- **Consulted** · Direct Flash drafted the tool and analysed the matrix (two calls, 591 input and 2,281 output tokens total, displayed USD 8.81 before and after). Sol via OpenRouter reviewed the decision once, packet B041-routing, 294 input and 314 output tokens, USD 0.003728. Nine local slots remain. Six offline consultant checks passed. No new app or benchmark results.
- **Decision** · Defer selection. Build runnable debug-only B using one shared editor through both callers. Use the [two matched states](technical-planning.md#which-android-parts-to-reuse). No quote during FirstRun. Attach Reply in active Chat before profile editing only. Do not repeat the routing consultation or the exhausted performance repair.
- **Resume** · Define resets and measurement protocol, then implement the comparison on emulator-5554. No release fixture, production activation or eligibility bypass. Stop the affected run for a control breach, mismatched state, draft or focus failure, unrecoverable stall or missing measurements. Preserve evidence. Obtain independent judgement on the matched results before selecting. B04.1 unchecked, B04.2 untouched.

## B04.1 · 25 December 2026 · debug harness and fixtures created, initial measurement

- **Scope** · Resumed B04.1 using the resolved Sol fixture decision (packet B041-routing). Created debug-only comparison harness and resettable fictional fixtures in `app/src/debug/` source set. No production code changes, no B04.2, no performance repair attempts.
- **Changed files** · New debug-only files: `app/src/debug/java/com/companionapp/debug/B041Fixtures.kt` (fixture seeding), `SharedEditor.kt` (Candidate B shared Compose editor), `B041Harness.kt` (comparison harness Activity), `app/src/debug/AndroidManifest.xml` (registers harness activity). All in `app/src/debug/` — absent from release builds.
- **Fixture seeding verified** · On emulator-5554: creation fixture seeds FirstRun draft with Mina name and 150 interest picks; main app shows "Continue setting up Mina". Editing fixture seeds active Mina character + fictional "Fictional quoted reply" message. Uses real option IDs from `app.behaviour.options["interests"]`.
- **Build and install** · `ANDROID_HOME=/c/Users/Chinmay/AppData/Local/Android/Sdk ./gradlew --offline -PwithApp=true :app:assembleDebug`: BUILD SUCCESSFUL. Installed on emulator-5554. Harness Activity `B041HarnessActivity` launches successfully.
- **Initial measurement** · Cold open (force-stop → activity visible): 2622 ms. Logcat captured "Skipped 88 frames!" and "Skipped 76 frames!" during cold open — consistent with prior individual observations (117/55), confirming the performance stall persists. These are single observations, not percentiles.
- **Harness capabilities** · Candidate selector (A existing / B shared), state selector (Creation / Editing), pick count selector (0 / 150), reset fixture and launch editor buttons. Candidate A launches MainActivity (existing FirstRun/WhoTheyAre flows); Candidate B shows the shared editor directly.
- **Editing fixture verified** · On emulator-5554: editing fixture seeds active Mina character with 150 interest picks and fictional "Fictional quoted reply" message. Main app launches to Chat showing Mina with the quoted reply bubble. Both matched states (creation + editing) verified working.
- **DeepSeek Flash analysis** · One direct request, 611 input and 1,406 output tokens, displayed USD 8.81 before and after. Key findings:
  - Harness approach is sound (debug source set + fictional fixtures + emulator-only isolation correct).
  - Cold open must not include fixture seeding cost — verify seeding happens before timed launch.
  - Skipped-frame count is diagnostic only, not a target metric. Targets are wall-clock (cold/warm P95) and input latency (check/search P95).
  - 150 picks is the stress point; 0-pick can be skipped for v1 decision.
  - Minimum viable set: ~20-24 measurements (3 cold opens per candidate per state at 150 picks, 3 warm opens per candidate per state, 10 taps per candidate per state) instead of 360+.
  - Pre-register decision rule before running: e.g., "Candidate B wins if median cold 150 ≤ Candidate A median cold 150 × 0.9, and warm P95 ≤ 200 ms on both states."
  - Critical: 2240-2372 ms cold open is ~3× the 800 ms target — a pre-existing Candidate A target miss, not a comparison issue. The comparison informs which editor to keep, not whether the target is met.
  - Candidate B design concerns: editor should not own navigation/persistence; PickedField instance lifetime; Compose recomposition on 150 items; debug-only API surface should match production; adoption cost visible.
- **Next** · Run the minimum viable measurement set (~20-24 measurements). Pre-register decision rule. Report raw runs + medians. Then consult Sol for independent assessment. B04.1 remains unchecked pending matched evidence.

## B04.1 · 25 December 2026 · preliminary matched measurements complete

- **Measurements** · Minimum viable set executed on emulator-5554 (API 37), 150 picks, fictional fixtures:
  - **Cold open, Candidate A creation**: 2240, 2365, 2372 ms (median 2365 ms); 1 skipped-frame event each run.
  - **Cold open, Candidate A editing**: 1921, 573, 2287 ms (median 1921 ms); 573 ms is an outlier (possible warm resume). 1 skipped-frame event on runs 1 and 3.
  - **Cold open, Candidate B harness**: 2035, 2306, 1803 ms (median 2035 ms); 1 skipped-frame event each run.
  - **Warm open, Candidate A editing**: 428, 443, 470 ms (median 443 ms); 0 skipped-frame events.
  - **Warm open, Candidate B harness**: 515, 410, 441 ms (median 441 ms); 0 skipped-frame events.
- **Finding** · Both candidates show similar cold-open (~1800-2400 ms) and warm-open (~410-515 ms) latencies. All cold opens exceed the 800 ms target (~2.5-3× over); all warm opens exceed the 200 ms P95 target. Differences between candidates are within run-to-run noise. The performance issue is broader than the editor approach — it affects app startup/resume regardless of candidate. Tap-latency (editor composition) measurements not yet taken; require UI automation.
- **Sol consultation** · Packet B041-choice, reported USD 0.004804. Decision: **Defer selection**. Three runs per condition cannot establish equivalence or P95 compliance. Candidate B's standalone harness is not comparable to Candidate A's caller paths unless it exercises equivalent work and uses the same readiness endpoint. The 573 ms outlier warrants checking launch state (verified process death), not discarding. Need to: verify debug harness absent from release, validate equivalent caller work, include zero-pick control, use same readiness endpoint. Disqualifying control: a purported cold run without verified process death invalidates the comparison. Stop without selection on control breach, state mismatch, draft/focus failure, unrecoverable stall, missing measurements, or inconclusive evidence.
- **Blocker** · The comparison methodology has a fundamental flaw: Candidate B is hosted in a separate debug Activity (B041HarnessActivity) that does not go through the same app startup, readiness check, and navigation path as Candidate A (which uses MainActivity → Root → FirstRun/WhoTheyAre). This makes the cold/warm open measurements non-comparable. Additionally, the 573 ms outlier in Candidate A editing cold open suggests process death was not verified. Tap-latency measurements require UI automation not yet implemented. The performance repair allowance is exhausted.
- **Next** · Genuine unresolved blocker reached. Preserve evidence. The comparison needs: (1) Candidate B integrated into the same MainActivity/Root navigation path as Candidate A, (2) verified process death before cold open measurements, (3) zero-pick control runs, (4) tap-latency measurement via UI automation. These require significant rework. B04.1 remains unchecked. B04.2 untouched.

## B04.1 · 26 December 2026 · matched editor trials · e833cbe → local changes

- Both candidates now enter MainActivity and Root. The debug activity only seeds a blank emulator. A keeps separate forms, B shares Name, Bio and the custom detail display between callers. Both use the caller's draft writer and open the same Interests picker. B needs one field layout change versus two in A, but its smaller field inventory does not establish equivalent full-editor startup cost. Neither candidate adds a second draft.
- Run `python scripts/b041.py --serial emulator-5580 --disposable` only on a disposable emulator. This clears the debug app between cases. Use `--smoke` for one short case. The script separates launch from topic tap, verifies process exit and warm PID continuity, checks the typed name, and measures check and search responses through UI-thread draw. Frame counters come from gfxinfo. The first draw excludes display presentation time. Timed edit launches preselect the stack and quote, so they cannot prove real reply navigation or restart.
- Run `python scripts/b041_quote.py --serial emulator-5580 --disposable --candidate A` and repeat with B. This path enters ordinary Chat with no attached reply. Before repair B retained the banner and text through profile and editor, including dismissal controls, then lost only the banner on force-stop. ReplyDraft now stores a pointer scoped to person, installation and store generation. Unavailable messages are ignored. Switching clears the pointer.
- Baseline offline core suite 953 passed, one LiveProbeTest skipped. After repair ReplyDraftTest and AD1RepairTest passed 8/8. Offline debug and release builds passed including release vital lint. Inspected both APK manifests and DEX for B041HarnessActivity, B041Fixtures, fixture marker and Comparison. All present in debug and absent in release. Measured debug SHA-256 `10cc433a4d58c5c15c555d75cba39fdd6ec64f01cde3607a95faa9874ad1d603`. No provider calls from the app or publishing.

### Device results and decision

On a disposable B041 sdk_gphone64_x86_64, Android 17 API 37, 4 cores, 4096 MB, 720×1600, 280 dpi, software graphics, window and transition scales 1.0, both A and B passed actual Reply, profile return, Edit details return, dismissal with both returns and reattachment followed by force-stop and restart. Unsent text remained throughout. Earlier interrupted attempts on a larger display and the tap lost to the launch window are excluded. All eight cases below come from one uninterrupted run, in table order. Creation retained typing focus. Names, Bio, custom entry, and ordered picks survived cold starts and picker returns. No accessibility sign-off.

Times are median/P95 in ms. Startup is measured separately from the cold topic tap. Back includes shell injection. Search uses one character. [Raw runs](b041-runs.json) include 10 launches, 10 cold opens, 30 warm opens and returns, 50 toggles and 50 searches per row. Frames are triples of total, janky and missed vsync counters for the 10 cold launches including startup, then warm, toggle and search including clear. The final column sums missed vsync counts across those stages.

| Form | Caller | Picks | Startup | Cold | Warm | Back | Toggle | Search | Missed |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| A | creation | 0 | 3824.5/5560 | 492.5/850 | 120/233 | 128.5/217 | 37/74 | 54.5/92 | 90 |
| B | creation | 0 | 4419.5/4630 | 585.5/629 | 195.5/335 | 122.5/175 | 69/118 | 98.5/120 | 145 |
| A | editing | 0 | 7848/8786 | 575/690 | 174/347 | 829.5/1604 | 60.5/83 | 77/105 | 210 |
| B | editing | 0 | 4859.5/5518 | 568.5/615 | 180.5/366 | 125/151 | 71/125 | 94/139 | 165 |
| A | creation | 150 | 2532/4860 | 487.5/1182 | 136/258 | 96.5/164 | 44.5/70 | 55.5/73 | 91 |
| B | creation | 150 | 2180/2378 | 474/509 | 141.5/311 | 65.5/101 | 46.5/76 | 55/74 | 77 |
| A | editing | 150 | 4031/4300 | 374.5/419 | 125.5/263 | 434.5/739 | 42.5/67 | 51/71 | 145 |
| B | editing | 150 | 2421.5/2673 | 484/527 | 145/257 | 76.5/96 | 51/78 | 57/73 | 78 |

**B04.1 remains blocked.** Every warm P95 exceeded 200 ms. A exceeded 800 ms cold in both creation cases. Only B with zero selections exceeded 100 ms toggle P95. All searches met 150 ms. B returned faster in editing but renders fewer fields. Variable host memory and fixed A-first order limit comparisons. The independent Flash review (388 input, 276 output, USD 2.35 displayed before and after) suggested interleaving. Its cold and search conclusions contradicted the samples and were rejected. The previous decision to defer selection stands. The previous performance repair allowance is exhausted. Next diagnostic is an interleaved A/B/B/A trace of the shared warm picker path under stable host load with equivalent fields. Keep activation and dependent work pending.

### Review follow-up

An independent code review found that a failed dismissal could still hide the banner. Root now changes the live selection only after a successful write. Added a simulated full-disk dismissal and retry test. The final offline core suite passed 957 tests with one skipped LiveProbeTest, zero failures and zero errors. Debug, release and release vital lint passed. Rechecked release isolation and repeated both complete reply journeys successfully on reviewed debug APK `d44c1c5577207099c21daedefab99bff942f1801b6b140b19d5edb42c393b5b9`. The timing table remains from the earlier APK. The temporary AVD was removed.

## B04.1 · 26 December 2026 · reopen diagnostic ready, device run needed

- **Baseline → candidate** `c673b61` → `3bb124fab3d571df5eb20cae2801f7b493a70db5ad9a950e81c45e2b8d4e1e9c`. Debug-only timing hooks in the picker path
  (`EditorProbe.kt`, `OptionPicker.kt`, `StableOptionPicker.kt`, debug `SharedEditor.kt`),
  runner `scripts/b041_trace.py` and `scripts/test_b041_trace.py`. No production behaviour
  change intended. The release source set still supplies no probe. `scripts/b041.py` stays the
  acceptance check, and its launches do not pass `diag`, so its fields are laid out as before.
- **Method** Editing fixtures at 0 picks (worst baseline P95) then 150 picks, each in blocks
  A B B A B A A B, a new process per block, one discarded warm-up and 15 measured reopens, two
  row toggles after each. Marks cover tap, click, composition, picker measure and placement,
  first row draw, `PickerVisit.start`, conflict and ledger reads, navigation reads and saves,
  the refresh effect, row count and UI-thread scheduler wait. Android trace sections carry the
  same names. The decision rule is in the runner's docstring and was fixed before any timing.
- **Seen in the old samples** 47 of the 59 warm opens over 200 ms were among the first 10 of
  each 30 (`b041-runs.json`, all eight cases). Process warm-up is a rival cause to rebuilding.
  The runner reports medians by position and compares toggles at equal positions.
- **Verified here** `python -X utf8 scripts/test_b041_trace.py` 12 passed, including host-load,
  warm-up, rejection and lost-block controls on a fake device. `scripts/test_round5_codex.py`
  6 passed. Kotlin syntax check, and a type check of the debug editor against small stand-in
  declarations. `git diff --check` passed. One read-only second review; its warm-up confound,
  placement gap and log-clearing findings are fixed.
- **Not verified** No Android SDK or emulator here: the app was not compiled or run, the core
  Gradle tests were not run (no core source changed) and no timing exists yet.
- **Next** Run the command under [Resume here](handoff.md#resume-here) on a disposable
  emulator. B04.1 stays unchecked. B04.2, B04.3 and B05 wait for it.

## B04.1 · 27 December 2026 · diagnostic read, one repair made

- **Authorisation** The owner allowed one evidence-backed performance repair cycle on
  27 December (IST), keeping all acceptance criteria.
- **Evidence** `b041-trace.json`, run on `8872b55`, returned at `1c69709`. Both fixtures
  `not_rejected`. Reopens over 200 ms: 28 of 120 at 0 picks, 71 of 120 at 150; P95 351 and
  445 ms. Composition plus picker measure and placement covered a median 0.78 and 0.86 of the
  slow ones. Conflict checks (10 ms at 150 picks) and `PickerVisit.start` (2.5 ms) were small.
  The first reopen after a process start had medians of 232 and 380 ms, falling to about 110
  and 175 ms by opens 9 to 15. Even those later opens had P95 of 262 and 330 ms, so warm-up is
  not the whole cause.
- **Repair** `8872b55` → `18e01e0d92046dd40fe66a1ebde9d5a9100fe574e2167a987a1af8662236b95c`. A picker opened on its own composes the search field and
  four choices before the first draw, then the remaining rows, other questions and footer on the
  next frame. This applies to first-run topics and the comparison editor's picker screen, through
  `LocalDeferPicker`. The "Who they are" form composes its inline pickers as before. A restored
  scroll position or search also composes at once, so a shorter first frame cannot clamp it.
- **What the targets see** The benchmark's endpoint, the first choice drawn, is unchanged. Part
  of the work now follows that endpoint. The diagnostic reports `full_ms`, the time until the
  rest is laid out, so both can be read.
- **Verified here** `python -X utf8 scripts/test_b041_trace.py` 16 passed, including per-editor
  target judging, a missing row not passing and every verify stage on a fake runner.
  `scripts/test_round5_codex.py` 6 passed. Kotlin syntax check, debug editor type check against
  stand-ins, `git diff --check`. A second read-only review found that the deferral would have
  moved the closed editing form's work past the benchmark's `ready` mark; it is now opt-in.
- **Not verified** The app has not been compiled or run with this change. No timing, core test,
  TalkBack or physical-device result exists for it. No claim that any target is now met.
- **Next** Run the command under [Resume here](handoff.md#resume-here). B04.1 stays unchecked.

## B04.1 · 27 December 2026 · repair checked on device, editor choice pending

- **Run** `b041_verify.py` on `97d97d4`, clean tree, disposable API 37 emulator. Returned at
  `714a135` as `b041-verify.json` and `b041-trace-after.json`. Core tests passed, the benchmark
  completed all eight cases with no missing rows, and quote return passed for A and B.

Median/P95 in ms. Targets are P95: cold 800, warm 200, toggle 100, search 150.

| Form | Caller | Picks | Cold | Warm | Toggle | Search |
|---|---|---:|---:|---:|---:|---:|
| A | creation | 0 | 291/405 | 75.5/123 | 39.5/71 | 53.5/66 |
| B | creation | 0 | 360.5/635 | 96.5/125 | 61/150 miss | 58/89 |
| A | editing | 0 | 297.5/390 | 88/222 miss | 31.5/53 | 46.5/67 |
| B | editing | 0 | 217/251 | 74/108 | 42/64 | 60.5/88 |
| A | creation | 150 | 360/449 | 91/273 miss | 56.5/80 | 56.5/80 |
| B | creation | 150 | 342.5/386 | 97.5/186 | 56/71 | 58/77 |
| A | editing | 150 | 346/375 | 106.5/179 | 55/91 | 54/75 |
| B | editing | 150 | 341/364 | 92.5/167 | 56.5/71 | 55/88 |

- **Before and after** The 26 December baseline missed warm P95 in all eight cases. Now six
  of eight meet it. In the diagnostic (editing caller, A and B pooled), P95 to the first choice
  went from 351 to 135 ms at 0 picks and 445 to 217 ms at 150. The whole picker, `full_ms`,
  was laid out at median 164 and 224 ms, P95 267 and 402 ms. Before the repair the first draw
  was the whole picker, at median 141.5 and 216 ms. So the first choices appear sooner and the
  complete list takes about as long as before. The two runs had different host load.
- **B's miss** Toggle P95 in creation with 0 picks also missed on 26 December (118 ms). The
  repair does not touch toggles. A and B run the same picker code while toggling, so the source
  does not explain the difference. B always runs after A. Cause unknown, per-tap samples stayed
  on the test machine.
- **Comparison** Focus: typing kept focus in creation for both. Lost state: none seen in name,
  Bio, custom entry, ordered picks, unsent text or reply quote. Effort: one field layout change
  for B against two for A, though B's fixture shows fewer fields, so full-editor startup cost is
  not established. Accessibility: not checked.
- **Choice** Not made. Neither editor meets every timing target. The owner decision is under
  [Resume here](handoff.md#resume-here). No further repair was attempted.

## B04.2 · 27 December 2026 · code written, app not compiled

- **Decision** Owner approved editor B and B04.2 through B05 with the three B04.1 items open
  (see [Resume here](handoff.md#resume-here)).
- **Changed** S00/S01: Welcome Skip and Continue setup, Start over confirms. Character screen
  with Name, Bio with a word count, More about them, Next and Skip along the guided path,
  Edit details. Drafts record screen, topic and field and reopen there. A second Start
  chatting tap does not save again. One field list and renderer serve creation and Who they are.
- **Checked** `:core:test` offline, 0 failures, 1 skipped (live probe).
- **Unchecked** App compile, device behaviour, focus, keyboard, Back, TalkBack.
- **Not built from S01** Gender has no card field. No picture on Character. No separate Retry
  button for a failed draft write. An overlong Bio is counted and kept, without paste undo.

## B04.3 · 27 December 2026 · code written, app not compiled

- **Changed** The attached but unsent photo is kept beside the unsent text and quote, per
  person. Who they are reopens at the same place while its private draft is unfinished.
  Creation reopens the topic and field (B04.2).
- **Checked** `:core:test` offline, 0 failures, 1 skipped.
- **Unchecked** Settings detour, restart, Back and photo on a device.

## B05 · 27 December 2026 · code written, app not compiled

- **Changed** One field list for creation and editing, with Suggest, written choices, skip and
  custom details. Details take tags and can move between topics. Offline search by wording, tag
  and person, opening the exact passage. Bundled guide with checked destinations, reached from
  Chat, Settings, Who they are and creation; it opens over the screen so the draft stays put.
- **Checked** `:core:test` offline, 985 tests, 0 failures, 1 skipped (live probe).
  `test_b05_verify.py` and `test_b041_trace.py` pass. No app sources have syntax errors.
- **Unchecked** App compile and every screen. Run
  `python -X utf8 scripts/b05_verify.py --serial emulator-5554 --disposable --reuse`.
- **Not built** A person filter matches names written in the text; explicit person links belong
  to B07. Tags exist on custom details and personality tags, not on field passages. Custom field
  names (S14) are not built. The guide has no AI answers, which need B06 providers.

## B04.2 verified and B04.3–B05 partial · 27 December 2026 · 1ee12c8

- Android compilation at 4fb3029 failed at five references to the missing FirstRun.State.field.
  Added a default empty field ID, preserved the first focus event in memory until content
  exists and checked that Bio receives focus after process restart. Old drafts without the
  field decode unchanged. Tests cover switching and clearing focus and focus alone on a blank card.
- Offline debug build passed. B04StartTest passed 13/13 including one publication on a double
  tap. The full core run reported 987 tests, 986 passed, one skipped, no failures or errors.
  All three offline verifier tests passed.
- [Device report](b05-verify.json) from a clean checkout, Android 17 API 37 disposable emulator,
  720×1600. Ran `python -X utf8 scripts/b05_verify.py --serial emulator-5554 --disposable`.
  All eight steps passed. Verified Back after Skip, resume of an unnamed Bio with focus,
  missing-name handling, activation, unsent text through restart and Help, and search → passage
  → results. Checked the fictional database in memory after force-stop. The saved card held
  the Bio and name, the creation draft was gone, the composer still held the unsent text and
  there were zero messages.
- Additional device control after resetting the fixture app only. Skip connection, type only
  Mina, start chatting, restart and confirm Chat. Database had Mina, empty Bio, zero messages
  and no creation draft. This separate control covers the name-only case beyond the script.
- Only B04.2's queue line closes. Still open are nested edit and Settings interruption with
  photo and quote, full field coverage, tag and person search, moved/deleted results, all Help
  routes, accessibility and the existing timing issues. The previously listed missing features
  remain unimplemented. No paid calls, publishing or production data.

## Integration baseline · 27 December 2026 · ae2ebce and 826aab3

- Local Codex is the only writer on `work/round-5-integration`. Start at the
  [integration checkpoint](handoff.md). No app changes or merge in this checkpoint.
  The common base is `e833cbe`. A merge simulation identified 17 conflicts and a separate
  loss of the debug harness manifest. Both PRs remain separate.
- Built PR 29 at `826aab3` in a clean detached checkout with SDK 35 using
  `.\gradlew.bat --offline --no-daemon --max-workers=2 "-Pkotlin.compiler.execution.strategy=in-process" -PwithApp=true :app:assembleDebug --console=plain`.
  Passed in 3m 47s with 39 tasks executed. No PR 29 release, core rerun or device check here.
- Claude Code Web Opus Medium reviewed PR 30 statically. The earlier B04.2 check established
  activation and zero messages. It missed the assumed bond, so that gate is open again.
  The old eight-step report remains evidence only for the original checks.
- The revised runner checks the fictional database after activation, separates the name-only
  case from Bio, follows the field link and both Back operations and checks nested draft recovery.
  A failed core suite, a failed device step or an incomplete run cannot give a passing result.
  Offline Python discovery passed 34 tests. Simulated CLI runs returned 0 on success and
  1 on either a failed suite or failed journey. No paid API calls.
- Device setup note for Windows. The installed older avdmanager warned about SDK XML v4
  and generated `target=android-0` for `system-images;android-37.0;google_apis_playstore;x86_64`.
  On that invalid configuration Android's display and snapshot services crashed with
  `hasReadColorBufferDma`. Disregard those interrupted runs. For a new disposable AVD
  check its own .ini target is `android-37`, PlayStore.enabled is yes, and use 720×1600,
  280 dpi, 4096 MB and software graphics. Never change a personal AVD for these checks.
- **PR 30 negative controls** on the corrected disposable API 37 emulator. Reused the
  [previously built debug APK](b05-verify.json) after matching its SHA-256. Ran focused
  Python journeys against the installed APK, without rebuilding or overwriting that report.
  The seven steps through Help passed. All three review findings reproduced.
  1. After Skip → Mina → Start chatting → restart, the card failed the unspecified bond
     assertion. Empty Bio, zero messages and no remaining creation draft passed.
  2. From a saved profile, search for sea and go to the Bio field. Focus passed.
     After hiding the keyboard, Back opened Mina's page instead of the passage.
     Query, filter and scroll restoration remain unverified.
  3. Creation → Interests has two buttons labelled Add a detail. The one below Refresh
     ideas opens the supplemental dialog. Verified Sea_glass and coast in the two inputs
     before Home → force-stop → launch. Interests returned without the dialog or values.
     Rotation, paste, the saved editor and the local reply prompt remain unverified.
- Next, reconcile the shared state and test these failures again on the combined candidate.
  Keep B04.2, B04.3 and B05 open. No production data, paid work or changes to main.

## Combined build · 27 December 2026 · 6c3192b + 826aab3

- Integrated PR 29 into the PR 30 baseline on the integration branch. See the
  [decisions](handoff.md#integration-decisions) for retained behavior and the archived plan.
  The resolved tree includes fixes for all three B04/B05 reproductions. Device verification follows.
- The first full run exposed stale debug APIs, mismatched topic names and the old
  friendship analogy in the bundled prompt. The neutral path now changes the template
  before inserting authored text. Existing explicit bonds and pinned prompt fixtures are unchanged.
- Windows SDK 35, offline Gradle with `--max-workers=2 -Pkotlin.compiler.execution.strategy=in-process -PwithApp=true :app:assembleDebug :core:test :app:assembleRelease --continue`.
  Passed in 8m 43s. XML totals of 1,340 include 1,339 passes, one skipped LiveProbeTest,
  no failures or errors. Both APKs built and release lint passed. KeysScreen has a deprecated
  KeyboardOptions constructor warning. No signing or release. Python discovery passed 34/34.
- Debug APK SHA-256 `c4e8da8765349e32c6b18959b7b6aff6ef00646606a7726b5043448310318a43`.
  Unsigned release SHA-256 `d49e37d08f67bf2499b6f14bd0b35039ccc321b2edcaea172cc7f983b95b5e03`.
  No paid calls. Remaining device and product checks stay open.

## Combined device verification · 27 December 2026 · 7525b12

- Both source tips are ancestors. Installed the debug APK from the successful combined
  build above on a new disposable API 37 emulator, with a 720×1600, 280 dpi override.
  Ran `scripts/b05_verify.py`'s `run_cases` after checking the clean SHA, APK hash, successful
  Gradle log and XML counts. Used separate fictional fixtures and preserved the earlier report.
  [12 of 12 passed](b05-integration-verify.json). No live keys or paid calls.
- Name only and resumed Bio both produced Mina, the expected Bio, no greeting, no creation
  draft and no imposed relationship. BondWordsTest also verified the local prompt for an
  unspecified and an explicitly chosen close friend. B04.2 closes.
- From a saved profile, search for sea → passage → focused Bio → Back → passage → Back
  returned to the same query and result. This one-result run does not establish scroll
  position with many results or filters.
- The unconfirmed Interests detail, tag and tag focus survived a force-stop and reopen.
  At 241 characters the text stayed visible with a limit notice. Additional checks on
  the same APK confirmed all characters and the tag after landscape and portrait rotation.
  In the saved editor, force-stop → chat → Edit details reopened the unconfirmed dialog
  with its tag focused. Cancel stayed cancelled after the next restart.
- Long input used adb keystrokes, not the clipboard. Remaining coverage includes literal
  paste, B04.3's Settings interruption with quote and photo, B05's broader inventory,
  accessibility and later batches. See the [next assignment](handoff.md).

## B05 · profile search review of fa30f25 · 27 December 2026

- Kept the topic, search and field state per editor stack entry, including over a child
  screen. Pop, reset and return to the person page retire the corresponding saved state.
  Indexed meeting as How you met and wired focus in creation and saved-profile editing.
- Offline debug build passed. All 35 tests in B04StartTest, B05SearchTest, ProfileDetailsTest
  and IntegrationDraftTest passed, including the film club regression. Python discovery
  passed 34 tests. No full core or release rerun for this patch.
- Fresh disposable API 37 emulator. Debug SHA-256
  `262f22eba5ef4f3c03012f5e8fd0c759a6d9b8097f3f8930549f426119b24833`.
  Help → Open Search profile → Back → Routines → Back stayed on the topic list.
  The following test needed to scroll up to Search after the list kept its offset.
  Reran from Chat after adjusting the runner. Bio passage return, meeting search and
  focus, and saved Bio activation checks passed. Separately reopened the private edit,
  searched film_club, opened the field and Save review, then backed out through the
  focused field and passage to the same query and result. Did not apply the review.
  Added this sequence to the runner after the separate check. No full uninterrupted
  runner pass is claimed. No live calls. Creation-side meeting focus was not device tested.
- Keep broader B05 acceptance open. The review also flagged an older same-name import
  ambiguity before first sharing. Check that separately under B16.

## B04.3 · S15 · 27 December 2026 · f218c50 plus ChatDraftTest

- On a fresh API 37 emulator, install the offline debug APK (SHA-256 `262f22eba5ef4f3c03012f5e8fd0c759a6d9b8097f3f8930549f426119b24833`). Skip connection. Seed the stopped debug database with one fictional incoming message (`Nine_works`) and unsent text (`Blue_sky`). Long-press the message, choose Reply, then use Photo and Done to select a synthetic blue PNG. No provider credentials on the emulator.
- Verify the editable caption, quote preview and image thumbnail together. Open Settings, return with Back, then open Settings again and force-stop there. Check the stopped database for just the original message, its ID in the draft and the caption and image path. Restart and recheck the composer. With no key, Send must leave the draft intact and add no message.
- Offline Gradle with `-PwithApp=true :app:assembleDebug :core:test --rerun` passed. XML totals were 1,341 passed and one live probe skipped. All 12 ChatDraftTest cases and 34 Python tests passed. The new test checks the entire draft after a missing-file refusal, replaces the attachment, resumes, verifies the sent image, caption and reply ID, and checks clearing and a second tap. No production changes.
- Astra reviewed and integrated one crew.py draft. One blind check passed and one was inconclusive. The integrated test uses the resume result directly and compares the full saved draft. Only ChatDraft.kt, ChatDraftTest.kt and the fictional task went to deepseek-flash. Three off-peak requests at 15:55 UTC, no retries. A locked ledger reserved $0.17 per dispatch before sending, up to three, with output limited to 8,192 tokens per call and transport retries disabled. Reported usage of 128 cached, 13,163 uncached and 11,116 output tokens gives $0.008644434 at [published rates](https://api-docs.deepseek.com/quick_start/pricing/).
- All device steps above passed. With the app stopped, move its private JPEG aside and restart. Choose photo and Remove were both available with caption and quote intact. Picking the fixture again restored the preview with a new path and the same quoted ID. Successful send and a person switch remain core-only checks.

## B05 · Exact sentence return · 27 December 2026

- Starting at `237129d`, opening the standalone “Cat.” in “The Cat. Cat.” could highlight part of the first sentence. Removing the standalone copy left a false match. ProfileSearch now walks the same sentences the index uses, counts exact copies and falls back to the last surviving exact copy. ProfileSearchScreen adds an underline to the existing colour highlight.
- B05SearchTest covers earlier substrings, deletion, duplicate positions after a move and removal, negative occurrence numbers and combined tag/person filters with single-filter distractors. Offline debug assembly and core tests passed (1,346 passed, one live probe skipped). No device or TalkBack claim for this change.
- Astra integrated three deepseek-flash contributions and simplified the underline, tightened the filter test and added fallback coverage. Both blind checks returned inconclusive verdicts. Local review and tests determined acceptance. Five off-peak calls using only search sources, the sentence splitter and fictional examples. Usage was 384 cached input, 39,106 uncached input and 28,718 output tokens ($0.023097852). A locked ledger reserved $0.17 per attempt before dispatch with a five-attempt ceiling and no transport retries.

## B05 · 27 December 2026 · passage device check on 1840d5f

- Fresh API 37 emulator in airplane mode during search. Offline debug assembly and all 14 B05SearchTest cases passed. Installed APK SHA-256 50CBBA3EDE783C0562A95E1F0FE65E8524C33CA066E4D12E6D34F30F195FEBF8 matched the build output.
- Created Mina through setup and seeded only the disposable debug database. In Edit details → Search profile, blue + Kim showed only Kim collects glass, excluding blue Jo collects glass and red Kim collects shells.
- Cleared both chips and searched Sea across 30 numbered Bio sentences (0–29). Scrolled to Sea glass 15. and visually confirmed only that sentence was underlined and highlighted. Go to this field opened Life story. Prepended New. and returned to the same sentence with updated context. Back restored the row at [42,1009][239,1051], identical to its original bounds. Reopened it and replaced Bio with Green Sea glass 15. Back showed the removed or rewritten notice without a field action.
- Access inventory so far. FirstRunScreen opens search without cast. WhoTheyAreScreen passes cast. ProfileSearch.index covers name, relationship, meeting, userName, city, age, pronouns, work, appearance, personality, values, interests, biography, home, family and friends plus supplemental details, cast and personality tags. Check the separate profileEntries and profileFields search path against the editor and guide before closing B05. Moving a supplemental detail across fields has core coverage only.
- crew.py used fictional journal text only for one test plan and two checks. Three off-peak Flash calls, 128 cached and 2,773 uncached input tokens, 3,416 output, estimated $0.002465934. The emulator results above were checked locally.

## B05 · Cross-field move and access inventory · 1840d5f

On the disposable RunThree API 37 emulator in airplane mode, the installed APK matched the preceding check. Searched glass, opened the blue Family detail Kim collects glass and followed Go to this field. Changed Jo's blue detail to identical wording. Moved the first detail to Interests. Back showed Interests · detail. Go to this field opened Interests with the blue detail. Removing it and going Back showed the removed or rewritten notice with no field action. Back again restored glass and a single matching blue Family detail at [42,1037][313,1079]. This checks the editing session only. Persistence after saving and scroll restoration across a long reordered list remain unverified.

scripts/crew.py supplied a fictional test plan and two checks (pass and inconclusive). Used the duplicate control with the app's passage view. Three off-peak Flash calls, no retries, 128 cached input, 2,732 uncached input and 2,296 output tokens ($0.001787784).

Offline :core:test passed 34 cases across B05SearchTest, B05GuideTest, GuideTest and ProfileDetailsTest with zero skips.

### Field and route audit

FirstRunScreen opens ProfileSearchScreen with no cast. WhoTheyAreScreen supplies cast and returns to the editor. Chat quick Help routes profile_search through WHO_ARE and initialSearch. ProfileSearchScreen calls only the cast overload. It indexes sentences, additionalDetails by ID, cast and tags. Matching a name in prose cannot distinguish two people with the same name.

| Inventory | TopicContent and passage search | Remaining checks or gaps |
| --- | --- | --- |
| S01, S04 | Basics name, age, pronouns and Bio. Life so far shares Bio and adds choices. | Separate gender, event records and shaping links lack independent passage targets. |
| S02 | Relationship choice, userName and meeting. Default relationship suppressed. | Meeting uses Field directly. Check Suggest parity, periods and nicknames. |
| S03 | Appearance prose and choices | No separate passage targets for measurements, variants, outfits or temporary picture instructions. |
| S05 | City and home prose | Individual stays and addresses lack their own results. |
| S06 | Personality, tags and values | Check separate habits, goals and conflict responses. |
| S07–S08 | Friends and family choices, prose, supplemental details and cast in editing | Verify linked records and same-name selection. |
| S09–S10 | Interests and work prose, picks, WeekSection and supplemental details | Structured interests and jobs lack individual passage targets. |
| S11–S12 | HowTheyTextFields and HoursFields use separate controls | Voice samples, limits and routine items absent from the passage index. |
| S13 | Suggestions and previews belong to the editor | Check explicit acceptance and cancellation for every input type. |
| S14 | ProfileDetails and the second ProfileSearch.search overload cover profileFields and profileEntries | No Android caller for this overload. Add stable-ID destinations, Unfiled, rename history and duplicate-label handling. |

TopicContent.textWithChoices adds PickedField and earlier versions. OptionPicker gates AdditionalDetails by ADD_TOPICS. This audit identifies search coverage and gaps. It does not certify skip, free typing, Suggest or repeated inputs across both flows.

Root opens GuideDialog from Chat. EditorGuide.resolve handles routines, reply_pace and edit_details aliases and returns null for unknown links. FirstRunScreen opens details with no navigation callback. Editor, Settings, Keys and Chat's extended Help use GuideScreen. Root disables links without a person or in KEYS. guideRoute maps typed destinations. GuideTest and B05GuideTest cover ambiguity and unknown links. Verify each destination on device and Back with a selection, including Keys isolation, before closing B05.

## Entry format

Copy this block per handoff. Group consecutive checks on the same revision. Leave a clear next action.

~~~text
Bxx.step · date · verified / blocked / in progress · baseline → candidate or local diff
PRD sections and changed files
Failure before → observable result after · negative control
Commands, counts, failures and skips · Android device/build/evidence or unverified
Independent review, provider usage and fixes if applicable
Open risk or decision · next action
~~~

### B05 · custom search from c9cc9c6
Both Android callers use the shared search adapter. Saved results use current IDs and locations, with visible numbering for identical rows. The identical-title assertion failed before numbering. Final offline :core:test and :app:assembleDebug with -PwithApp=true passed. Flash produced and reviewed fictional tests only. Device navigation, restart and Help remain open.

### B05.2 · 28 Dec 2026 · 3fd1289 plus local regression

The [fictional walkthrough](first-pass.md) passed on a disposable read-only API 37 emulator. Initial fixture transfers failed to populate the card. Repeated from a clean activation and verified the database bytes before launching. Both numbered entries opened their own notes, both empty custom fields opened, and Back restored the query and row coordinates on all four visits. After force-stop and seeding entry two as Unfiled, cold launch showed only Slate under that filter and Amber again after clearing it. No Android editor move or save was exercised. Keep B05.2 open.

Offline Gradle with -PwithApp=true passed :app:assembleDebug and :core:test. The five focused suites (B05SearchTest, WeekSearchTest, SharingForgottenTest, RestoreRecoveryTest, PoolTest) passed 56 tests before and 57 with the new card reload regression. Full core passed 1,348 with one live probe skipped. No app code changed. Three local read-only reviews supplied B06.5 and B16.2–3 test proposals. No provider calls.

### B05.2 · 28 Dec 2026 · ac7619a

On a disposable API 37 emulator, seed the [same fictional records](first-pass.md) with a PERSON link to c1 on both entries. From Who they are → Search profile → Meadow (2 of 2), verify Slate. Open Move detail, cancel and reopen. Choose the second Meadow field. Back twice, Save, check the review and Apply. Stop the process, inspect the database, cold start, reopen the second hit and repeat for Unfiled. After another cold start, filter Unfiled and open Slate. Both moves passed. Entry two went a → b → Unfiled at versions 0 → 1 → 2. Entry one stayed in a with Amber at version 0. Both retained bird and c1. Creation remains read-only on this search route. Editor deletion and stale result navigation remain open.

The first incremental Android compile reported unresolved UI symbols. A repeat offline build with unchanged source passed. With -PwithApp=true, :app:assembleDebug and 43 tests across ProfileEditSessionTest, FirstRunTest, B05SearchTest and WeekSearchTest passed. Full :core:test passed 1,349 with one live probe skipped. Python discovery passed 38. ProfileEditSessionTest.movingOneTwinCannotSilentlyOverwriteANewerSiblingNote verifies the stale Save is blocked twice, then explicitly keeps the newer saved list and reapplies the move without losing Rust or the unrelated city change.

Crew 1 job b05-move-01 used the supervised round5_crew.py entry point with a fictional prompt only. Four Flash requests ended at the output limit. A manually shortened instruction under the same cap produced the fixture and a separate Flash tester accepted it. The lead adapted it to the real session API and ran it locally. Six requests accounted for $0.008635, no holds, pilot total $0.019662. Use the bounded launcher for paid work. Direct crew.py calls bypass the ledger.

### B05.2 · 28 Dec 2026 · 27fd36e

Disposable API 37, fictional Mina. Seed two Meadow Finch entries under the same field with notes Amber and Slate, tag bird and a person link. Link Sketch to both and the second entry to Finch in the Bio. Search Finch, select bird and open result two. The preview showed Slate, bird, the person link, incoming Sketch and the Bio passage. Cancel preserved Slate. Confirm Delete with Keep note in Unfiled. The stale passage showed a removal message. System Back restored Finch and bird with only Amber matching.

Save opened review. Force-stop before Apply and inspect the database. Both original IDs and Slate were still present. Cold start, reopen the editor, Save and Apply. Force-stop again. The Bio, Amber and its tag and link remained, Sketch linked only to Amber, the deletion record named two and the new Unfiled note had ID pe1. A cold search for Slate with Unfiled opened that note. No live app calls. First-run wiring, editing the Bio from preview, dropping the note and combined person-filter return still need device checks.

Offline debug build and 53 focused tests passed. Full core passed 1,350 with one live probe skipped. Python discovery passed 38. ProfileEditSessionTest.deletingTwinKeepsNoteUnderNewIdAndOnlyPublishesOnApply covers stale references on both sides of Apply. Crew 1 job b05-delete-01 used a fictional prompt and separate Flash tester, two requests at $0.002143 combined, no holds. Pilot total $0.021805. Publication blocked by missing GitHub authentication.

### B05.1 · 28 Dec 2026 · df1254b

Both editor lists share Add a detail and the existing private draft owner. A typed name filters existing fields. Choosing Create field is explicit. Text alone goes to Unfiled. Entry notes and comma-separated tags remain separate from the text. Field creation happens with a detail. Standalone field management, person and story linking, topic shortcuts and starting from selected Bio text remain open.

On disposable API 37, first-run Mina entered Finch, Amber, bird, Meadow and chose Create field. After restart the first implementation restored the words but disabled Done. The codec omitted the null destination and restored a different default. FirstRunTest.typedNameAndExplicitNewFieldStayDistinctAcrossRestart failed before repair. The corrected model separates the creation flag from the non-null ID. Installed over the interrupted draft, corrected the test input and stopped and reopened again. Done worked. Added Sketch with just text. Unfiled showed only Sketch. After Start chatting the stopped database contained Finch with Amber and bird in pf1 and Sketch unfiled.

In Edit details, entered another Finch with Slate and explicitly created a second Meadow. Restarted before Done and confirmed the restored input. Added Heron to Meadow (2 of 2). Save and Apply left the first two entries unchanged and put both new ones in pf2. After force-stop and cold start, searching Heron opened the correct passage. All fixture data entered through UI.

Offline debug build and full core passed 1,353 tests with one live probe skipped. Python discovery passed 38. Crew 1 b05-create-01 cost $0.002489 across two Flash requests, no holds, pilot total $0.024294. The tester missed a mismatch between selected and removed IDs. Local tests check removing the chosen field and the unrelated twin separately. No publication because GitHub credentials remain unavailable.

### B05.1 · 28 Dec 2026 · 0341fab

Manage fields is shared by both editor lists. On disposable API 37, created an empty Meadow during first run, restarted before activation and reopened it. Activated Mina. Added fictional records to the stopped debug database for duplicate and nested field checks. Previewed removing the first Meadow, checked the two Finch notes and nested Sketches, cancelled, renamed the second Meadow to Orchard and moved it to Life story. Removed the first Meadow into Orchard and chose Save then Apply. Search for Meadow after cold restart returned both Finch entries and Heron under Orchard with the former name.

Stopped database checks confirmed exactly one of each original entry ID. Sketches moved up with York still linked to the second Finch. A first raw comparison treated an omitted empty links property as different from an encoded empty array. Rechecked all four link lists and their exact targets, plus tags and notes. No link loss. Typo correction, removal into Unfiled and parent cycle rejection were checked in core. These variants still need device coverage. Offline debug build passed. Full core passed 1,355 with one live probe skipped. Python discovery passed 40.

Parallel trial on fec698b used two fictional Crew 1 workers with separate scratch directories, one tester at a time and the shared pilot ledger. The two initial reservations were made within the same millisecond. b05-remove-01 returned a reviewed case for $0.001234. b05-rename-01 stopped at the output limit for $0.005090. No paid retry. Local tests cover both cases and the missing Apply boundary in the proposed removal check was exercised on device. Pilot total $0.030618 with no holds. The runner now reports individual failures without losing a successful sibling result. Direct crew.py and Crew 2 remain outside the metered path.

Route audit at this revision. ProfileDetailActions is on both editor lists. OptionPicker and the work topic still use AdditionalDetails for supplemental lines. The Character and Life story Bio callers ultimately pass strings through SuggestField and Field in Common.kt. Selection offsets are unavailable there. Next cover a selected Bio passage and topic filing while keeping the same private draft owner. GitHub authentication unavailable.

### B05.1 · 28 Dec 2026 · 0b6b933

API 37 with a fictional first-run draft. Selected the second Finch in Dawn_Finch_Dusk_Finch, chose Add selection as a detail, edited the detail to Finch_saved and restarted before Done. The draft restored Finch_saved and the original Finch source. Added Chess in Interests under a new School field. Search showed Interests › School. Back returned to Interests. After activation, the database retained the unchanged Bio, the source prefix Dawn_Finch_Dusk_, an Unfiled entry and one School field under INTERESTS.

From the existing editor's Family topic, added Photos to Interests › School. Search found Photos there and Back returned to Family. After Save and Apply, Chess and Photos shared pf1 and the Bio reference was intact. IntegrationDraftTest also checks shifted, ambiguous and missing sources. The form allows unlinking. Explicit choice among ambiguous matches, person links, separate settings routes and the broader B05 inventory remain open.

Offline debug passed. Core passed 1,357 with one live probe skipped. Python discovery passed 40. Parallel Crew 1 jobs b05-topic-01 and b05-bio-01 used four Flash requests costing $0.003978 together, no holds, pilot total $0.034596. Both tester verdicts failed the exact quotation check. Local tests used the actual empty Unfiled ID and contextual source matching. No independent pass claimed. The owner now handles GitHub.

### B05.1 · 28 Dec 2026 · e2545b1

On a disposable API 37 emulator with fictional data, opened Ticket and chose the second Finch in two identical Bio paragraphs. Linked the second Leela and the second Finch detail in Meadow. Opened the linked detail and returned to Ticket. After Save and Apply the stored passage began at offset 97 and the links targeted person p2 and entry two.

After a cold start, Ticket plus rail matched only with the second Leela selected among the two people. See passage in Bio highlighted the second occurrence. Removed the Bio reference and both links. Back returned to the same filters with no match. After Save and Apply, storage retained the Bio, all three entries, the Slate note and rail tag with no source or links on Ticket.

Offline debug built. Core passed 1,359 with one live probe skipped. Python discovery passed 40. Core tests cover reconfirmation after a Bio change and rejecting missing draft targets. On-device Bio revision, linking at creation and deletion without retaining a note remain open.

Two parallel Crew 1 workers proposed fictional tests with serialized independent review. The tester accepted the duplicate link scenario and could not verify the unexecuted Bio proposal. Device evidence above comes from local execution. Four Flash calls across b05-source-01 and b05-links-01 cost $0.005165 together. Pilot total $0.039761 of $2 with no holds.

## 28 Dec 2026 · B05 offline link and passage controls

Against 3598e07, three parallel fictional graph proposals supplied 15 snapshots ($0.003211). Local replay checked every snapshot independently and against ProfileDetails. Three further Crew 1 proposals supplied Kotlin tests for Unicode offsets, overlapping matches and revised identical passages. A serialized review requested a missing-text control. One supervised crew correction added it ($0.015536 including the three proposals and reviews). Local integration mapped fictional names to the core API. The ledger includes $0.255555 of $2 including a prior $0.18 hold.

A temporary test-only first-match substitute failed the overlap and identical-passage cases as expected. Restored production resolution passed all 17 offline tests across BioPassageRegressionTest, ProfileLinkTraceTest and ProfileDetailsTest. No app changes or device claims. Continue the B05 device checks in the handoff. No queue rows closed.

## 28 Dec 2026 · B05 search delegation trial

At 85a1c1c, four independent Flash jobs chose data, operations and Kotlin assertions for fictional search contracts. Three exhausted the response limit. Narrower contracts recovered all three. One reviewer accepted a note ID for a folder rename when the prompt omitted the ID type. Another flagged an unspecified false flag. Both went back for supervised correction. The adapter rejected the final folder review for missing quote evidence. Local review verified the corrected folder IDs and tightened result comparisons to sorted lists. Nine jobs cost $0.037626 including incomplete responses.

ProfileSearchMatrixTest checks alias filtering after detach, exact tag versus prefix matching, rename history versus typo correction across moves, and Unfiled filtering with identical entries. A test-only adapter that ignored aliases and Unfiled, retained typo labels and repeated tag instead of untag failed all four. Restoring it passed 21 tests including ProfileDetailsTest, BioPassageRegressionTest and ProfileLinkTraceTest. No device or actual join/split claim. B05 remains open.

For future supervised fixtures, give each worker only the methods it needs, type IDs by role, specify both flag values and request one short test with exact expected IDs. Keep parallel proposals and serialized review. Verify with local controls even on a reviewer pass.

## 28 Dec 2026 · Crew 1 response budget

At e377f4b plus these changes, the Flash helper cap rose to 16,384. Three fictional search tasks that exhausted 8,192 tokens entirely on reasoning returned drafts at 9,474, 10,529 and 13,965 output tokens. The drafts assumed that a moved note inherits its former folder's labels. After clarifying that only the current folder contributes label history, crews corrected all three. Two passed review. The prefix correction omitted its fixture header and was manually reviewed as raw Kotlin after adapter rejection. Six jobs cost $0.046257 including reviews. The shared ledger accounts for $0.339438 including the earlier hold. No reserve or spending limit changed.

Disabling moves only in the test adapter failed all three new cases and two existing cases. Restoring moves passed all 24 focused Kotlin tests. Python discovery passed 41, including the per-phase usage boundaries and worst-case reservation check. Device checks remain open.

## 28 Dec 2026 · Short Crew 1 briefs for saved destinations

At d5199ce plus three new ProfileSearchMatrixTest cases, compact fictional briefs requested one test with 3–5 assertions per job. The three writers used 1,694–2,887 output tokens. All passed serialized review without repairs. Total estimated cost including reviews was $0.007800. These jobs differ from the broader search tasks, so the results support trying short briefs first without lowering the 16,384 ceiling.

Local checks encoded and decoded folder and entry references across moves, rename, equal IDs of different kinds, removal and same-label recreation. Disabling move and both deletions in the test adapter failed all three additions and five existing cases. Restored controls passed all 27 focused Kotlin tests. These checks do not establish Android navigation or close B05.

## 28 Dec 2026 · B05 Chat Help destinations

At 5466e1b with the new runner step, built debug offline and verified the installed APK SHA-256 b24e704ac4b7daf435e88fc03fd8d11a7fab9a562bbd8b269b59967ff77e42eb on read-only RunThree API 37. With fictional Mina and unsent see_you_at_nine, opened Chat Help and Make them reply later twice. Both choices appeared each time. Open Routine and hours reached Routine and hours. Open How they text reached How they text. System Back returned to the draft each time. Force-stop and relaunch retained it. No message sent or settings edited.

Two short parallel Crew 1 proposals for the walk and negative controls cost $0.005666 including reviews. Adapted to installed labels and the existing runner. Python discovery passed 42 including swapped screens and missing draft controls. Only the new journey ran on device. The earlier full reports remain tied to their original builds. Keep B05 open for the other routes and identity checks.

## 28 Dec 2026 · B05 joined identities and separation

The new regression reproduced two original IDs rather than the single active join. Two parallel fictional Crew 1 cases ($0.006921 total) informed the both-order and stale-filter checks. At 639f32d the editor links new entries to the active join, searches both older IDs and rejects filters for inactive identities. Pending attribution offers original individuals only. Members still inside another join are not guessed. A separate test-only change at 731a8ba waits for a failed write before retrying. A fast failure previously let flush run twice before the first assertion. Offline debug built and 1,376 core tests passed with one live skip.

Read-only RunThree API 37, fictional stopped database. A first fixture transfer returned the disposable app to setup. Recreated Mina, verified the fixture checksum before loading and checked saved records after force-stop. On the intermediate build e26e359e03a0a2cb4fda1a1cd1430b928085967f0a0d68060ade24a1fbfc82ca the joined Tara filter found Lantern and Kite. Removed the missing entry link on Umbrella and linked the joined person. Save and Apply stored Both, neither original ID. Separate again with Leave open restored the two filters individually, leaving Umbrella pending. Identical choices and lack of attribution controls then prompted the final changes.

On 639f32d APK f11cac4897890d41da9875d31f5978497f8d2bc48347210d2de4585a557b831c, assigned Umbrella to Tara (2 of 2) from Unfiled. Save and Apply stored Right alone with Ivory and cleared pending. Reopened by person after restart. Delete without Keep note, Back from the stale passage, Save and Apply removed the detail without an Ivory copy. Cold restart showed Kite only under the second Tara. Another seeded join displayed Iris (1 of 2) with West Shore and Iris (2 of 2) with East Shore. Assigning Shell to the second during separation stored East only.

At 639f32d the seeded Feather detail referenced the second Finch with identical six-word contexts. Edited the Bio in Character and searched Feather before Save. Both passages were offered again. Selected the second and applied. The stored source start equalled the final occurrence, its revision matched the edited Bio and the Plum note survived.

## 28 Dec 2026 · B05 saved Life Story links

At 4393a20, Add a detail and saved details link to existing shaping events by ID. A read-only story opens over the detail. Entry editing does not publish changes to an event. An incoming card cannot introduce a local story ID. Only an existing entry and event pair may survive a same-owner update. No change to full backup restore. Creating a new story from a mark and the wider B07 shared record journey remain open.

Three parallel fictional crews plus one supervised import correction cost $0.014182. The first import proposal incorrectly retained the old target on replacement. Integrated cases exercise the real editor, deleted draft target, reselection, Apply, deleted saved target, recreation with the same title and three import controls. Offline debug built, 1,378 core tests passed and one live test was skipped.

RunThree API 37 APK 46e24e9ce794f17ac4deb2066b24edf55e20763adb8044c236baba4ab5edc8fd. Seeded two events titled Rain. Add a detail, GardenGate, Rain (2 of 2) opened Garden alone. System Back restored GardenGate. Done, Save, Apply stored only rain2. After cold restart search reopened Garden. Back to detail returned to GardenGate. Removed rain2 from the stopped fixture. Search offered Remove unavailable story link and no Open story. Explicitly removed the stale link and chose the remaining Rain. It opened Station. Save and Apply stored only rain1.
## 29 Dec 2026 · B05 installed Help

RunThree API 37, fictional data. At 4393a20 all 12 quick Help destinations returned to the unsent Chat draft. Field Help lost the selected last character of Mina. A direct replacement without Help worked. At 514f6ab full Help uses a dialog. Both toolbar Back and system Back (after typing hours) restored the selection. Replacing the final character produced MinX and then Mina.

At 514f6ab (APK 8efa9f8977a447ce3eb53391a6ec35afe94165fce4b48da2e66f09fdf4e4ca45), searched the full guide from Chat and followed links to all 38 distinct destinations. Checked Their past by the event search prompt and Who they are by its resumed Character field. Returned to LanternDraft after each. Settings returned to Models and spending with either Back. Key Help showed local instructions with no input or Open link. Both Back controls returned to Keys. This checks the UI only. Quote, photo and transport assertions remain open.

Offline tests cover the three old aliases including edit_details, unsupported IDs, and both destinations for reply later. The two distinct Android routes were also checked on 5466e1b. Debug built, 1,381 core tests passed, one live test skipped and 42 Python tests passed with the new route and draft checks.

At 78f8ded creation and editing share Hours and How they text. City stays under Basics during creation and Home after activation. See the [field inventory](editor-inventory.md). RunThree APK 65d950eb10adb4297f893415d23150a57242d0c4af698db5360cf8eac71f076d passed independent gender and pronouns checks after draft restart, activation and restart. The stored card left the other value blank. APK 060345a260de1eeb407f2ad8d7014d301fadc3ee854f7beae97bc61bac3755dc passed unnamed Bio selection replacement after Help, and kept an unsent quote, photo and text through full Help, both reply later routes and cold restart. Both checks preceded the redundant key link guard in GuideScreen. No real key or photo was used.

## 29 Dec 2026 · Search and draft interruption

[22 API 37 checks](b05-editor-verify.json) passed on clean 45f7e90. At 2afe859 the Bio counter and save guard use the same definition for standalone punctuation and nonbreaking spaces. Debug and 1,382 offline core tests passed, one live test skipped.

On 2afe859 with the new debug search fixture (RunThree APK 7e242ce58055ce58b6d72c79dbae7371fa64ea050ac5f3463a5c4bbde888c874), two additional focused checks passed separately. With 36 results, Lantern and amber, moving a middle row between two Shelf fields kept its bounds and changed the current shelf. After deletion its successor occupied the same vertical position. At the bottom the scroll limit contracts by one row. This is in-session evidence only.

The Settings detour followed by force-stop and restart restored the unsent body, quote ID, stored reading position and identical photo bytes. Repeating after Remove photo kept the quote and text, cleared the path, removed the file and sent nothing. Rotation and a revised quote remain separate checks. Two fictional Flash proposals ran concurrently. The composer review lacked a supporting excerpt and assumed a discard control, so the local check used actual photo removal. The identity proposal supplies a delayed-write scenario for B16. Its cancellation control needs to cancel replacement itself.

## 29 Dec 2026 · B05.2 combined search

RunThree API 37 debug APK a1042661efef9a676ca69c582187aeeac66044c8c2767d9ccc659e140d99557d. Search Lantern, amber and Leela removed the unlinked distractor. Scrolled to two Lantern pair rows in Shelf. Opened Copper and Slate separately. Back restored both bounds, including Slate after moving it to the second Shelf. Apply and cold restart retained twinCopper in east and twinSlate in west, with each original note, amber and reader link. Reopened Slate, confirmed the second Shelf current and moved it to Unfiled. Apply and restart retained its ID and cleared only its field. Filtered Unfiled reopened just Slate. Deleting showed the unavailable message, then empty filtered results. Apply and restart left Copper alone with its original ID, parent, link and note. Reopened Copper. A separate automated run verified unchanged position on move and successor position after deletion with all three filters.

42 Python tests passed. The bounded review prompt now explicitly requires a continuous verbatim fixture excerpt for a pass. The existing exact evidence check remains mandatory.

## 29 Dec 2026 · B05.1 suggestion review

Shared fields offer fitting catalogue wording offline where available. Suggest opens the choices and Ask AI is explicit. Full wording opens for editing and preview. Multiline fields can append or replace. A Bio selection restricts replacement to that range. Changed text invalidates outstanding review state. No provider request was exercised.

Two parallel fictional Flash tests, serialized reviews and one supervised correction. The first review missed an invalid null expectation for an ordinary range ending in whitespace. The corrected and stale-edit cases passed. Offline core passed 1,384 with one live skip. After refining panel state and checking catalogue wording separately, debug and 44 focused tests passed.

RunThree API 37 APK 18f052958d716dd6ca15caf3a5c3227bc70a259761535cef09dad1f3a0faaf47. Selected the final red in red_blue_red. Ready-made preview preserved the prefix. Cancel left the Bio intact. Edited the suggestion to green and replaced the selection. Restart restored red_blue_green. Append added the previewed new line. Switching off append and replacing left just the chosen wording after restart. Saved-profile and list-specific checks remain open.

## 29 Dec 2026 · Saved Bio and B05.4

RunThree API 37, 1f243bd. Appended an offline idea to the activated Bio and backed out of review. The stored character still had the original text after stopping the app. Reopening the editor restored the exact proposed Bio. Save and Apply followed by restart showed the addition once and kept the name.

Temporary debug APK 82f151f00a7d6a5133f006bbe70bec11b6ad1242354256842f8c93f6dbae68ac. Instrumented all four application OkHttp builders (OpenRouter, both Web clients and Images) with a first interceptor counting and blocking execution. A synthetic request against example.invalid from the debug fixture hit the interceptor once and threw before transport. Count remained one after Chat Back by both paths, Settings and Keys Help by both paths with the unsent composer intact, then editor selection replacement with both Back paths and a local query. Zero additional app HTTP attempts observed. This covers those clients and actions only. Restored sources and rebuilt normal debug. No raw logs retained in the repository.

## 29 Dec 2026 · B05 list suggestions

Their past uses a single-item review for People and What brings it up. Add another previews an append. Numbered replacements preserve other names, separators and spacing. A proposal containing commas must be edited down to one entry. Two parallel fictional Flash test proposals passed serialized review. Integrated checks cover empty slots, duplicate names, invalid indices, trailing separators and blank or multiple proposals. Debug and 46 focused tests passed.

API 37 temporary debug APK f01d2c443b52fc2bea19430c63ae3eb86ca5f190edaa51d2556880a78322f010 replaced the event suggestion response with a six-second delayed fake. Editing Ash,Ash to Ash,AshX while waiting prevented the late Rowan suggestion appearing. With the original twins restored, the next request offered Rowan and Cedar. Preview showed Ash,Ash, Rowan. Replace 2 showed Ash,Rowan and confirmation put exactly that in People. This tested the edit before saving the event. Restored the normal source and rebuilt standard debug.

## 29 Dec 2026 · B05.1 · d3d75c0

Offline FirstRunTest 12/12 and ProfileEditSessionTest 20/20. In a fresh session on the same store, the unknown Interests ID and free prose survived adding cycling and removing tea. Apply kept the exact card and discarding yoga restored it. A backwards selection of the last repeated word produced 2,001 words. The private draft reopened intact. The Save guard reported one excess word. Correction to 2,000 passed review and Apply. These are core checks.

RunThree API 37, normal debug SHA-256 5d933969a287a0a4783be4a8b99612d427020384bff35a2e07054e5c394f885f. Replaced an older installed APK before testing. Character restored 31, nonbinary and they after force-stop. In review skipped Age, Family and Bio and applied Gender and Pronouns. Stopped database retained Mina, empty Age and Family and the prior Sea glass Bio. Restart showed both accepted values. Entered 42 in Age, backed out twice and chose Discard. Restart showed empty Age and both accepted values again. With a collapsed caret inside Bio the ready-made review offered append and replace only.

### B05.1 · Crew 2 · 29 Dec 2026 · 03b96a1

Both initial test jobs hit max_output_tokens without patches. The detail correction exhausted 16 requests on Windows patch formatting and produced no applicable file. Astra takes over that test after its one correction, using the reviewed field-position check and removing the incorrect onboarding sequence.
The typo correction returned no file at max_output_tokens after scratch Git inspection. Astra takes over this test too. Worker guidance now explains the empty history and Windows file writing. Limits unchanged.
The fix and its one correction both hit max_output_tokens without a patch despite narrower guidance. Astra takes over the isolated fix and fake-client checks. Use the Crew 2 fixed check runner for local files. No rejected job counts as accepted.

- Crew 2 rejected b05-detail-suggest-test-01/02, b05-fields-typo-test-01/02 and b05-detail-suggest-fix-01/02. Together 52 requests, $0.069803 estimated, zero holds, zero accepted patches. Pilot total $1.186709. No retry of these jobs.
- Local code 1d85596. RunThree API 37 baseline 09956a13 failed with No Suggest control for The detail. APK 9000ad1ec7fa5bb51d33d3c36f089f1540aa4f899f103de516b2c7af9786f3b2 passed scripts/test_detail_suggest.py in saved editing. Ask AI was available and untouched. Close retained Finch and Unfiled, Cancel returned to the topic list. Both hosts use ProfileDetailDialog. Only the explicit action invokes the request. No live request or creation device pass claimed.
- RunThree baseline scripts/test_field_typo.py passed. In-memory reads of the fictional private draft after creation, Cancel and confirmation showed identical Meado on cancel, then Meadow with the same ID and parent, one version increment and no former label. The saved card stayed unchanged. Reopened list contained one Meadow. The first comparison incorrectly required a static version. Full rerun passed with the increment required.
- Crew 2 fixed offline runner passed debug and 13 SuggestContextTest cases including detail text and exclusion of saved and sibling data. 13 FirstRunTest and 20 ProfileEditSessionTest passed with the existing pending FirstRunTest edits. 27 offline Round 5 Python tests passed.
- B05.1 remains open. RunThree saved Relationship at 1d85596 had Suggest only for What they call you. Both bond and meeting use plain inputs in creation and editing. Note, tags, field names, voice samples and never lists also have plain inputs. Check applicable suggestions, separate prepared choices and free entry. Keep nested events in B07 and picture and schedule work in B08.
- B04.1 prior A/B runs cover focus, unnamed Bio, name, custom entry, 0/150 picks and actual quoted draft return. See the 26 Dec comparison for effort and timing. A matched duplicate custom field is unproven. Keep B and leave performance open. B04.3 prior typed-input and Settings checks do not prove clipboard paste, interrupted existing-item edits, failed save retry or exact cursor recovery.

### B05.1 · Relationship · 29 Dec 2026

Crew 2 rejected b05-relationship-test-01 after RunThree disproved its label ordering. Correction b05-relationship-test-02 failed a positive fixture with all three controls because it inspected only the first Suggest. Astra takes over the regression after the one correction.

At e3c1455 the shared bond and both meeting editors use SuggestField. Crew 2 rejected b05-relationship-fix-01 for direct requests in composition and an unresolved helper. Accepted b05-relationship-fix-02 (792164f01e0a) after serialized review. Six Flash requests across four jobs cost an estimated $0.003402 with no holds. One accepted patch. Pilot total $1.190111.

RunThree API 37 failed scripts/test_relationship_suggest.py at 1d85596 with Missing bond Suggest. Debug APK d94e98b8f96ac1528ed147fa50cb655e3aca3ff692a2d4cc3e15335e2744bb9b passed both saved editing and creation. For each host, opened Suggest for Orchard and Finch, confirmed Ask AI was available without tapping it, then closed. Only relationship and meeting changed in the stored drafts. Tone was unchanged. Discarded the private saved edit. FirstRunTest 13, ProfileEditSessionTest 20 and SuggestContextTest 13 passed offline including the pre-existing FirstRunTest edits. Live help and other fields remain unverified.

### B04.3 and B05.1 · next reproductions · e3c1455

RunThree creation, Interests, existing additional detail ad1. Force-stop restored both edited strings and tag focus. Rotation moved focus to words once and kept tag focus twice. After typing K at the end of ZamberY, force-stop and restart, typing P yielded PZamberYK instead of ZamberYKP. Cancel retained one original Lantern with tag amber, ID ad1, version 0. Cursor recovery is broken. Intermittent focus loss remains open. How they text showed plain Emoji they use and How they laugh with no Suggest.

### B04.3 and B05.1 · parallel work · 29 Dec 2026

Crew 2 cursor correction b04-existing-cursor-fix-02 passed restart, cancellation, ID and mid-word replacement but failed on API 37 rotation. Tag selection 1..2 collapsed to 2..2, yielding amXber instead of aXber. Astra takes over the remaining selection issue after one correction. Preserve the reviewed offsets and TextFieldValue implementation.

Integration exception. RunThree saved Edit details routed to HowTheyTextScreen rather than HowTheyTextFields. It showed the edited voice values but no Suggest. Its two input lines were outside the approved export and outside the assigned patch. Astra wires the existing reviewed helper at that host locally. The separate write-failure risk stays under independent verification.

At 003474e, b04-existing-cursor-test-02 and b05-voice-test-02 passed review, syntax and API 37. Baseline e3c1455 yielded PamberK instead of amberKP and lacked emoji Suggest. The first test proposals (-01) provided no cursor edit and used horizontal coordinates for voice. The first fixes b04-existing-cursor-fix-01 and b05-voice-fix-01 failed line validation. Accepted b05-voice-fix-02 after its supervised correction. Across the checks and repairs 10 requests cost an estimated $0.007251, zero holds, three accepted patches, cumulative pilot $1.197362.

RunThree APK ad6edee2ebc9dd3dba91d27215971373be4fd41de0c7f1a4cc03cf02a17964c4 retained selections 1..2 in words after restart and tags across landscape and portrait. Replacement and Save produced a single ad1 at version 1. A separate end-of-tag restart produced amberKP. Cancel preserved the entire card. In creation, both voice controls preserved typed answers on Close and only the two chosen values changed. APK 41fbd2183cd89981d444620e44697c2be7dc0c3a697d514ad617030a4081f094 added the saved-screen integration. Both saved controls preserved free entry through Close, unchanged numeric values and unchanged stored card before Discard. Neither host tapped Ask AI. Offline debug and 67 core passes across six classes with the pending FirstRunTest edits. Clipboard paste, saved detail rotation, samples and never lists stay open.

Audit b05-voice-save-audit-01 misread the unconditional reloads. The corrected b05-voice-save-audit-02 was rejected at closure because the saved-screen integration had changed its input. No audit sign-off. Independently compiled the actual empty-edits branch at e3c1455 with a fictional throwing write and successful control. The failure reloaded haha over hee and showed Nothing to save. Success saved hee. Voice is outside the editableFields list. Samples are inside it and normally take the mechanical draft path. A null draft was not reproduced. The direct write failure is still open at 003474e.

### B05.1 · voice write · 29 Dec 2026 · ef5e922

The save excerpt at 003474e matched the approved audit lines at e3c1455. Rejected b05-voice-write-fix-01 when the extracted branch returned Saved after a null result. Accepted b05-voice-write-fix-02. Two requests, estimated $0.000932, zero holds. Cumulative pilot $1.198294. The compiled Kotlin probe exercised the actual direct branch with fictional dependencies. It passed thrown and null writes, retry, settings-only failure, partial success, newer edits and cancellation. These were injected failures in isolation. Offline debug APK a8cb6cf4f7341d3f53de2c9777703f2040e704627fdcafe6cfa2e2235d20ba3a on RunThree API 37 changed only voice, preserved all sibling voice values and retained the saved laugh after cold restart. The unrelated effects and applyDraft paths were not changed. Scrolled to Samples in saved How they text and confirmed no Suggest before Never call me.

### B05.1 · Samples and limits · 30 Dec 2026

RunThree baseline ef5e922 failed b05-sample-test-01 between Samples and Never call me. b05-limits-audit-01 missed the omitted creation control. Closed b05-limits-audit-02 against the pinned inputs after checking both callers. b05-sample-fix-01 returned no edits and b05-sample-fix-02 closed the test class too early. Astra takes over the sample integration after one correction.
RunThree passed creation limits. Saved How they text showed separate Captain, Quartz and Skipping values under address, words and guidance. The shared NeverFields replaces the incomplete creation controls. Offline debug build passed (b05-limits-fix-01).

### B05.1 · Sample suggestions and habits · 30 Dec 2026

After the two sample proposals failed, local integration wired the shared multiline suggestion control into both hosts. SuggestContextTest passed offline including prompt isolation. Debug build passed. RunThree API 37 showed Suggest below Samples in both hosts without a live request. Saved multiline text and Quick/Often survived cold restart. The first typed letter was absent before saving, so this verifies persistence of the displayed text only. After resetting the disposable fixture, cancelling the creation wake picker kept 07:30 and 23:45. Saved routines use a separate screen.

Parallel Flash helpers and two supervised corrections cost an estimated $0.001520 with zero holds. Pace ignored the second choice and its correction supplied no edit. Schedule used a partial wait then passed a node to a label API. Local integration adapted the checks after both corrections, including the explicit Cancel button. Device checks passed. Numeric edits and schedule changes remain open.

### B05.1 · Creation numeric and schedule checks · 30 Dec 2026

Owner reply “go ahead” approves the requested Flash export of relevant TopicContent.kt, Common.kt, FirstRunScreen.kt and fictional b05_verify.py excerpts and resulting test proposals for independent review within the $2 pilot. For this batch only, Astra may run reviewed worker checks on disposable RunThree and verify results. No Astra code changes or debugging. Logs and app data stay local.

At 3a7f947, b05-creation-message-range returned no edits and Crew 2 blocked retry. Rejected b05-creation-hours-confirm (0eff1603d000) for navigation outside scope and missing separate readback. Two parallel calls, estimated $0.001021, zero holds. Automatic approval review blocked the additional external audit before dispatch. No patches applied or RunThree verification performed. Both checks remain open.

Owner reply “Yes” approves supervised DeepSeek corrections and independent review calls for both creation checks using the same scoped excerpts and proposals within the existing $2 pilot.

Rejected b05-creation-hours-confirm-r-4641dc79. Flash reported insufficient picker and invocation details and returned no edits. One call, estimated $0.000411, zero holds. Crew 2 stop after failed correction. Numeric correction passed offline preflight only. No reviewable output or device runs. Both checks remain open.

### Crew 2 infrastructure · 30 Dec 2026

Owner reply “Yes. I've been begging you to do this repeatedly.” approves Astra investigation, redesign, implementation and testing of Crew 2 infrastructure only, including supervisor scripts, workflow tests and operating instructions. No application or journey implementation.

Completed the infrastructure exception on d99615d plus this change. Added interface preflight, distinct missing-context and syntax outcomes, hash-bound worker review and correction drafts, and opt-in offline unittest controls. All 53 Round 5 tests passed with fictional fixtures and a local mock relay. No paid calls, application changes or device checks. Live worker performance remains unverified. B05.1 stays open. The Astra infrastructure exception ends here.

Owner reply “yes” resumes B05.1 for the prepared b05-creation-message-range-correction alone under existing export and pilot limits. Schedule verification stays open.

Offline preflight passed at c3d7459. Automatic approval review blocked dispatch before execution pending explicit approval of the private excerpts and DeepSeek destination. No paid call or device run.

30 Dec 2026 · Standing Round 5 Crew 2 Flash approval recorded verbatim in handoff.md. Numeric correction d14a16e0b905 returned a proposal. Independent audit b05-creation-message-range-co-audit-d14a16e blocked on finding validation (proposal citation used a filename with @proposal). Unaccepted reviewer concern about field pairing with extra visible inputs. Two calls, $0.002673 accounted, zero holds. Stopped without retry, integration or device checks.

30 Dec 2026 · Owner reply “I'M BEGGING YOU TO. YES.” authorizes Astra to remove the Crew 2 off-peak restriction, update peak-rate accounting and test those launcher and batch changes, preserving the $2 cumulative cap and all other safeguards. No application changes under this exception.

Completed the launcher exception. Crew 2 Flash uses doubled rates at peak and across the safety margin, with a 540,000-byte prompt ceiling to keep the $0.18 hold and $0.25 job cap. Legacy paths unchanged in eligibility. All 56 offline tests passed including mocked peak relay and parallel budget checks.

At f0ee388 two parallel Flash jobs finished in 18.8 seconds. b05-saved-detail-rotation returned 235be13db786. b05-creation-detail-paste omitted scripts/test_b051_creation_paste.py and was rejected. Independent rotation audit blocked on invalid citation (proposal instead of @proposal). Three calls, $0.009759 accounted, zero holds. No integration, device acceptance or retry.

30 Dec 2026 · Owner requested essential checks only. Rejected both malformed audits without replay. Rotation proposal rejected for the reported wrong-dialog false positive. Supervised correction b05-saved-detail-rotation-r-30f597d5 failed Python syntax in test_b051_saved_rotation.py line 6 (unterminated string). One call, $0.007566 accounted, zero holds. No application or device changes. Stopped under Crew 2.

### B05.1 · Saved voice history · 30 Dec 2026

Two parallel Flash proposals at 1458085 and one supervised correction cost $0.008446, zero holds. Integrated b05-saved-voice-history b7ef3b8c4c85 unchanged. Offline SavedVoiceHistoryTest passed 1/1 with zero skips. The saved card retained maxBubbles 5 → 2 across engine reopen with sibling values and schedule intact. Undo restored the original card across another reopen. The creation correction still threw an exception instead of exercising Boolean refusal and was rejected. No device or creation acceptance claimed.

Owner reply “Approved.” · B05.1 only. Reopen exhausted checks with fresh supervised DeepSeek assignments and run remaining device checks on disposable RunThree including navigation, rotation and isolated fictional paste. DeepSeek owns code and repairs. Preserve privacy safeguards and cumulative $2 cap.

### B05.1 · Shared field routes complete · 30 Dec 2026

RunThree API 37, installed debug APK SHA-256 629accea3bceb4c4464d38fcf025c591cc16744ac81f10d09828859f59a8605f matched the local APK. Changed minimum words 2 → 5 and wake 07:30 → 08:30 in one creation draft. Cold restart retained 08:30 and 23:45. Returning to How they text showed 5 and 16. Activated fictional Mina and reopened saved How they text with 5 and 16 intact.

Creation Interests → Add a detail. Long bursts of simulated keystrokes produced partial text, so the fixture was completed in short chunks and checked exactly before cutting. Android Cut emptied the field. Android Paste restored all 241 fictional characters exactly and showed a one-character excess notice. Cancelled. In saved Interests the unconfirmed Finch and coast survived portrait → landscape → portrait with tag focus throughout. Restored automatic rotation and cancelled. Fast synthetic typing remains a separate observation.

Reused the recorded create/rename/cancel, Unfiled move and removal, choice, unknown ID, skip, prose and suggestion checks, including FirstRunTest 13 and ProfileEditSessionTest 20 with local pending edits. Two parallel Flash tests and one compiler correction cost $0.004460, zero holds. DraftRecoveryTest passed refusal, recovery and activation. PrivateDetailBoundaryTest passed private reopen, selection, correction and cancellation. The B05.1 device exception ends here. Nested record work remains in B07/B08 and comprehensive Helper coverage in B11.

### B06.1 · Role replacement · 30 Dec 2026

Two parallel tests and two supervised corrections, $0.016698 accounted with zero holds. RoleDelayTest (0dac39b3d489) passed offline. Same-instance Help reads completed while Chat verification was pending. Abandonment and cancellation preserved the assignments, fictional search key, unsent text and photo path on reopen. This covers the role coordinator, not Android rendering. RoleWriteRecoveryTest stopped on a fixture count of three writes against one expected after two setup assignments.

Owner reply “Yes, and stop asking me such things. Use parallel crews as and where possible. Modify the processes to accomodate for it. Keep ChatGPT usage minimal. MINIMAL. As little as possible without skipping quality of output. Refine outputs using crew(s) only.” Approved reopening B06.1 with a fresh supervised DeepSeek test and running the offline provider suites. Apply this direction to equivalent worker-only rework without another routine sign-off.

ProviderRolesTest 12, AD3KeyPromotionTest 7, B04UnsentTest 3, RoleDelayTest 1 and RoleWriteRecoveryTest 1 passed offline without skips. Reopening after failed Help replacement retained the exact key map, role assignments and unsent text and photo path. Successful replacement changed Help while preserving Chat, search and the draft. Fresh worker calls cost $0.011428 with zero holds. Rejected inconsistent fixtures and excluded a scanner-flagged proposal from export. Accepted b06-help-recovery 83b4de948e9c unchanged. Store reopen and delayed role reads were simulated in core. No live provider, device restart or UI timing claim.

Owner reply “Approve those two local changes and offline tests” permits Astra to change only the $3 pilot setting in scripts/round5_codex.py and the Crew 2 proposal-count limit in scripts/round5_batch.py and run offline launcher tests. The scanner blocked both source files on their own detection patterns. DeepSeek owns integration changes and test edits.

Completed the launcher exception. Three concurrent Flash proposals ran under the shared ledger. Flash delivered variable-width integration and budget and workflow tests. The offline fixture at 65f1655 failed the plan drift guard and the worker corrected the fictional plan. Restored the existing legacy limit message after its test failed. Final offline Round 5 suite passed 57/57 including three proposals with one shared check and the $3 cumulative reservation boundaries. Capacity work cost $0.043591 with zero holds. No app changes.

### B07 · Guest correction and separation · 31 Dec 2026

At cac3785 plus b07-outing-links 9324ba5f3957 and b07-separation-reopen 321c929e1780, OutingLinksTest and SplitRecoveryTest passed offline. Covered correction of one guest after reopen and interrupted split in both join orders, with one unresolved note excluded from replies. Residence fixture rejected for mismatched wording after correct Delhi context. Batch and correction $0.008224 with no holds. Android editor behavior remains open.

### B07.1–2 · Shared records and bond history · 30 Dec 2026

At 2479a77 plus b07-bond-reopen eb590ee279f4, BondReopenTest passed 2/2 offline with same-store reopen and Undo. Reused 29 passing PeopleTest, BondHistoryTest and HomesTest cases. Scope review b07-nested-boundary 8b1e5ef36893 located free-text story names at LifeScreen.kt 754 and occurrence dismissal at VisitsScreen.kt 136. Device draft loss unconfirmed. Two guest proposals and corrections rejected for compile or fixture failures. Preserve B07.1 and rotation gaps. Flash $0.021246 with zero holds.

### B06.4–5 · Model choice and comparison · 30 Dec 2026

At cca0e8c the debug build and 80 focused offline tests in 15 suites passed without skips. PoolLossTest 1/1 passed separately with b06-pool-loss 9ddaf64aeeb3 for the same long model ID before and after losing eligible endpoints. The selected route review b06-ui-privacy 83c39cb4b8f8 reported no actionable privacy issues in sample dispatch, explicit selection or visible call details. The review was static. Device wrapping, Back timing and saved selection across restart are open. No live app requests or real data. Supervised Flash work from the B06.2 correction through this check accounted for $0.239742, zero holds. Rejected and incomplete proposals remain local.

### B06.2 and B06.3 · Offline provider checks · 30 Dec 2026

Trial selection debug assembly passed with b06-accept-trial 1d11d8da9fe1. Separate action for successful replies only. Device persistence not exercised.

TwoRecipientsTest passed offline with b06-seed-integrity-r-871de2c6 93bcaa1ae9d6. Verified actual seeded message retention and removed dependence on mock response order.

Comparison preflight assembled offline with b06-before-comparison 418960c5f84c. Editable starter, recipient IDs and estimated USD before sending. Separate application and device verification pending.

EstimateTest passed offline with b06-estimate-core 179bc39ed2af. Preflight reservation changes with the sample and recipient count without a provider request.

PreviewRefusalTest passed offline with b06-allowance-refusal b95481f81664. Insufficient positive allowance refused comparison before transport.

ProviderReturnTest 3/3 passed offline with b06-abandon-r-53b01024 afb497152bff. Abandon before late completion performed zero checks or writes. B06.2 combines these controls with SharedWireTest, ProviderRolesTest, ScoutTest, PoolTest, MemoryTest, ImageGenTest and EmptyKeyTest. Back simulated at the verification boundary.

TwoRecipientsTest 1/1 and ProviderReturnTest 2/2 passed offline with b06-seeded b6ba6046607d and b06-return 27784f91d6c6. Seeded fictional Bio, Chat, pinned memory and plan markers excluded. Verified unlisted default and non-chat classifications, positive verification count. Reuse AD3 abandonment evidence.

Offline debug assembly passed for b06-sample-gate 30c08cb3449f and b06-current-choice 671340c3451e. Waiting edits require a separate preview. Chooser labels the current model and failed pool checks. No device interaction claimed.

Recent calls debug assembly passed with b06-visible-history 2bfb02908464. Failure label omits stored error text, including older records. Device evidence still open.

EvolutionTest 27/27 and InitiativeAndEvolutionTest 2/2 passed offline with b06-studio-contrast-r-4d22f398 63e36d4a660d. Explicit edited character retained its distinct sandbox. Subsequent plain sample excluded that edit.

EmptyKeyTest 2/2 passed offline with b06-empty-key 5169d2872d96. Blank chat keys made zero calls and a fictional nonblank credential reached local transport.

PinIsolationTest 2/2 passed offline with b06-pin-isolation 823b75447a1d. Failed and successful explicit selections attempted only the pinned model. Blank credential and unavailable UI checks open.

TwoRecipientsTest 1/1 passed offline with b06-two-recipients 562452105c09. Two mock recipients received only the edited user sample, no private marker, with unchanged Chat. Comparison UI and broader compatibility remain open.

SafeCostsTest 4/4 passed offline with b06-safe-costs-r-3e7edacd 93a368a65e15. Checked safe reasons, refusal, unresolved charge and successful billing. Existing records and UI remain unverified.

SharedWireTest 4/4 passed offline at f7b20d1 plus b06-shared-wire-r-1959b536 3c8d8d74ae3c. Shared Chat and Help, decoded request and independent fetch credential with missing-key denial. Reused earlier adapter and cancellation checks. Device Back and unlisted job coverage remain open. Flash also reproduced a competing model after pin failure, a persisted marker on failure, daily context in comparison and one request for a blank key. Failed proposals isolated locally.

At 83f9711 another 23 checks passed offline without skips. PoolTest 17 and ModelNamesTest 2 cover model selection and naming. Four focused cases covered DeepSeek web transport, disabled jobs and service errors, zero retention on the wire and embedding order with zero retention. These do not establish full adapter isolation, unavailable pin presentation, history redaction or sample-only comparison.

Owner reply “YES AND STOP ASKING ME” approved the reviewed source excerpts and fictional fixtures for both DeepSeek Flash jobs within $3. Parallel dispatch cost $0.020345 with zero holds. ProviderRolesTest 12, OpenRouterAuditTest 5, ImageGenTest 13 and SpendLedgerTest 11 passed. Accepted b06-allowance 56bea7111ae8 unchanged. AttemptRecoveryTest passed 3/3 offline without skips for timeout recovery, duplicate late settlement and unresolved holds. Reused SpendLedgerTest for racing requests and refusal. Rejected b06-transport 7c96d00805ba on Kotlin compilation. Automatic approval review blocked the supervised correction before dispatch. B06.2 remains open.

### B07.1 and B07.4 · Story and residence reopen · 31 Dec 2026

At 79c588a plus `b07-story-created-id-reopen` (`a28a0048c5e0`), the offline check passed for an allocated story ID, its person link after re-edit and reopen, and isolation of a different story with the same title. Nested visit and cross-editor device acceptance remain open. Rejected `b07-residence-structured-reopen` and correction `f50f6ab3b019` for inconsistent fixture assertions. Flash accounted for $0.006146 with zero holds across both dispatches. The owner approved a one-time Gradle dependency download into the checkout-local cache. The actual test ran offline.

At 286be2b, `b07-visit-return-device` and `b07-visit-readback-executable` ended after their supervised corrections. One correction lacked an executable device entry point and the other failed Python syntax. No patches applied or device claims. B08.1 `b08-next-picture-choice-audit` (`87916a34d7f4`) confirmed the post-keep return precedes the only completion reset, while the next preview reads the retained choices. Reuse PictureRequestTest for the default core prompt. Post-keep runtime reproduction remains open. Flash accounted for $0.016451 with zero holds across this work.

At 286be2b plus `b08-interest-local-search-reopen-r-7983579a` (`1bab4f672de2`), the offline regression compiled, reopened the two saved records and failed on the missing result for the edited interest excluded from web. It remains applied locally. Rejected both repair pairs for compilation, record identity or preservation of existing search behavior. The final proposal removed existing person and tag indexing. No repair applied. Flash accounted for $0.012166 with zero holds. Keep B08.2 open.

### Morning handoff · 31 Dec 2026

At 5aaa88c, 51 tests passed in WeekTest, TimetableTest, RelationshipDepthTest, TagApplyTest, TagEffectSequenceTest, HurtAndTagTest, VoiceChecksTest and ChatScreensTest. Another 213 passed in the 17 selected memory, Helper, chat, retry, day, proposal, reminder, outreach, picture, restore, inventory, link, update and sync suites. Both offline batches reported zero skips. The known B08.2 regression was outside the selected suites.

Two fresh parallel Flash batches accounted for $0.006112 with zero new holds. `b10-source-reopen-control` returned invalid JSON. `b15-local-save-reopen-control` lacked the intact saved-picture control. `b08-search-stable-records` returned an unchanged edit. `b08-bookshop-siblings` compared incompatible link formats. No worker patch integrated. Keep B07 device acceptance, the B08 repair and unverified B10/B15 behaviors open.

At 1a6a00a three supervised B08.2 assignments and their corrections ended without an integrable patch. `b08-interest-hit-roundtrip` omitted a required file on correction. `b08-search-local-record-kinds` fixed the test fixture but introduced malformed Kotlin. `b08-interest-reopen-passages` changed tag behavior and missed the cross-kind collision in its fixture; its correction returned an unchanged edit. The existing failing regression remains in the working tree. Flash accounted for $0.013843 with zero new holds.

### Conversation handoff · 31 Dec 2026

Owner request: “Backup any context that isn't in the plan or the files already as a handoff document.” Scope is a conversation-only addition to the shared handoff and this approval record.
Completed the shared handoff entry and verified its presence.

### B08.2 · Local interest search repair · 31 Dec 2026

Owner adopted `docs/round-5/proposed-personal-build-amendment.md` and transferred direct development ownership on `work/round-5-integration` (write, test, and verify directly without Crew 2 / DeepSeek Flash dispatch).

Updated `ProfileSearch.kt` to add `Kind.INTEREST`, index current structured interests via `Interests.of(card)` (leaving tags, filters, and `Interests.searchSignal` unchanged), and open by unique ID (`singleOrNull`, `field = null`) so removed, retired, or duplicate IDs return missing passage. Expanded `InterestLocalSearchReopenTest.kt` to cover reference round-trips, shared-ID collision with `Kind.DETAIL`, retired/ambiguous cases, and a fake-web lookup verifying only the permitted interest reaches outbound prompt/search.

Verified offline at `16cdf67` plus local working-tree changes:
- `:core:test`: 53/53 passed, 0 failures, 0 skips (`InterestLocalSearchReopenTest` 3, `B05SearchTest` 16, `InterestsTest` 11, `ProfileSearchMatrixTest` 10, `FirstRunTest` 13) using `.round5/gradle-user`.
- `:app:compileDebugKotlin`: `BUILD SUCCESSFUL` with 0 errors using `C:\Users\Chinmay\.gradle` and `ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk`.

Device/UI checks for B08.2 (editing and searching on Android, verifying missing-passage UI without saved-detail actions) remain open.

### Batch 1 · B08.1, B06, and B11.2/B11.3 fixes · 31 Dec 2026

Following parallel Helium audits at `68d95bb`:
- **B08.1**: Added `PicturePrompt.clearAfterRun(choices, keptAny)` and updated `PicturesScreen.kt` to update `picked`/`heldChoices` together and reset in `finally` after any kept picture (handling post-keep stops, caps, and navigation cancellation while preserving choices on pre-keep failure).
- **B06**: Fixed `GrowthScreens.kt` disclosure copy parentheses and surfaced `RoleText.callProblem(it)` on sample/comparison failures; trimmed/rejected whitespace-only keys in `OpenRouter.kt` (`embed`, `keyInfo`, `endpoints`, `generateImage`, `generationCost`) and `Web.kt` (`DeepSeekWeb.post`); checked `!modelOverride.isNullOrBlank()` in `OpenRouter.plan`; added `recheck` and `recheckForgotten` to `Router.generateImage`; replaced raw exception messages with safe status reasons in `ModelPool.kt` (`safePoolReason`) and `RoleText.callProblem` in `TestingScreen.kt`; enforced day-rollover guard and consistent locking in `SpendLedger.settle`; trimmed key in `ProviderRoles.lastFour`.
- **B11.2/B11.3**: Checked `preferNotToSay` before `FIX`/explicit asks, sanitized `leaveAlone` topics and `preferNotToSay` fields out of `HelpRequests.build` context and `details(...)` in `Helper.kt`; called `helper?.discard()` inside `ProfileEditSession.retire`; wired person-scoped `HelperReviews` into `ProfileEditSession` in `WhoTheyAreScreen.kt`.
- Tests added/extended: `PictureRequestTest.kt`, `EmptyKeyTest.kt`, `SafeCostsTest.kt`, `SpendLedgerTest.kt`, `HelperTest.kt`.

Verified offline:
- `:core:test`: 122/122 passed across 13 suites (`PictureRequestTest`, `PicturePrivacyTest`, `PoolTest`, `SafeCostsTest`, `SpendLedgerTest`, `ProviderRolesTest`, `OpenRouterAuditTest`, `TwoRecipientsTest`, `SharedWireTest`, `EmptyKeyTest`, `PinIsolationTest`, `HelperTest`, `ProfileEditSessionTest`); after fixing the new `SpendLedgerTest` rollover assertion to inspect raw `KEY_HELD`, `SpendLedgerTest` passed 12/12, and after removing an always-true warning in `ModelPool.kt`, `PoolTest` (17/17) and `SafeCostsTest` (5/5) passed.
- `:app:compileDebugKotlin`: `BUILD SUCCESSFUL` with 0 errors.

Device/UI verification for B08.1, B06, and full Android Helper review actions/UI (B11.3) remain open.

### Batch 2A · B15.3 durable picture save recovery · 31 Dec 2026

At `fce8339`:
- **`Images.kt`**: Atomic `.tmp` write + `renameTo` in `saveGenerated` (preventing truncated files in `images/`) plus `stageGenerated`/`readStaged`/`deleteStaged` under `filesDir/picture_staging/`.
- **`PictureMoments.kt`**: Added `KEY_UNSAVED`, `UnsavedState` (`NONE`/`LOCAL_SAVE_READY`/`UNAVAILABLE`), durable staging metadata, `unsavedState(id)`, `hasUnavailableChat()`, and `UNAVAILABLE` copy. Failed saves stage bytes outside `images/` and recover locally across fresh `PictureMoments` instances with zero regeneration; unrecoverable lost bytes report `UNAVAILABLE` with no automatic paid retry.
- **`Engine.kt` / `CompanionApp.kt`**: Wired staging callbacks.
- **`ChatScreen.kt`**: Hid local Save button and displayed `PictureMoments.UNAVAILABLE` when a failed chat picture's bytes did not survive restart.
- **`Data.kt` / `docs/review/data-inventory.md`**: Registered `picture_unsaved.*` under chat wipe/backup inventory.
- **`PictureRequestTest.kt`**: Added `stagedFailedSaveRecoversAcrossProcessRestartWithoutRegeneration` and `unstagedFailedSaveShowsUnavailableAfterRestartWithoutRegeneration`.

Verified offline:
- `:core:test`: 26/26 passed, 0 failures, 0 skips (`DataInventoryTest` 14, `PictureRequestTest` 10, `PictureTakesTest` 2).
- `:app:compileDebugKotlin`: `BUILD SUCCESSFUL` with 0 errors.

Device/UI verification for B15.3 process death and storage-full recovery remains open.

### Batch 2B · B16.2 import identity & B16.3 restore/ZIP integrity · 31 Dec 2026

At `49263b9`:
- **`Evolution.kt`**: Added `ImportMode` (`UPDATE`/`FRESH_START`), `ImportDiff`, `previewImportDiff(incoming)`, and explicit `importCard(imported, mode)`. `UPDATE` preserves identity, grants, Chat/Memory/Life, and valid associations even on rename while pruning dangling intra-card `HOME`/`ACTIVITY`/`ENTRY` links; `FRESH_START` strips `PERSON`/`EVENT`/`homes.people.personId`/`WeekLinks`, calls `LinkState.replaceForNewPerson`, and omits the old companion's History patch (`changeId = null`).
- **`FirstRunDialogs.kt` / `DataScreen.kt`**: Added `confirmLabel` to `ImportPreviewDialog` and replaced the conditional name/link dialog with the 3-way **Update this companion / Start fresh / Cancel** flow (with current/incoming diff summary and backup offer before fresh-start replacement).
- **`Backup.kt`**: Validated duplicate IDs across `SupplementalDetails`, `WeekEdit`, `ProfileDetails`, `BondHistory`, and `interestEntries`; isolated `FRESH_START` by cancelling workers/alarms, closing `LinkProviderStreams`, clearing staging, wiping `CHAT`/`MEMORY`/`LIFE` and photo files, revoking background opt-in, and bumping `storeGeneration`; switched `unpack()` to `java.util.zip.ZipFile` over a temp archive to reject entry-boundary truncation (missing EOCD/Central Directory); guarded schedule resumption in `commit()` catch when `app.store` was already closed.
- **`RestoreRecovery.kt` / `CompanionApp.kt` / `Engine.kt`**: Stopped swallowing `markRestored()` errors in `finishCommit()`; split `peekRestored()` from `clearRestored()` so `CompanionApp` only clears the marker after `initialize()` finishes applying the restore boundary; expanded `Engine.unresolvedWork()` to cover `pendingDelete()`, `image.request`, `image.ask_pending`, `PictureMoments.KEY_UNSAVED`, `SpendLedger.KEY_HELD`, active `Reminders`, and pending `Outreach` openings.
- **Tests**: Added `CardImportIdentityTest.kt`, extended `RestoreRecoveryTest.kt` (`peekRestoredSurvivesCrashUntilClearRestoredRuns`, `unresolvedWorkDetectsPendingOutreachReminderHoldAndUnsavedPicture`, `zipFileRejectsArchiveTruncatedAtEntryBoundary`), and updated `UndoKeepsNewerTest.kt` for Option A (`FRESH_START` leaves no History patch; renamed `UPDATE` tests failed-History-write rollback).

Verified offline:
- `:core:test`: 68/68 passed across 7 suites (`CardImportIdentityTest`, `CardImportTest`, `SharingForgottenTest`, `RestoreRecoveryTest`, `DataInventoryTest`, `UndoKeepsNewerTest`, `LinkForwardTest`; 0 failures, 0 skips).
- `:app:compileDebugKotlin`: `BUILD SUCCESSFUL` with 0 errors.

Android UI/device walkthroughs for the 3-way import dialog, backup-before-fresh-start flow, and interrupted restore/switch recovery remain open.

### Wave 3A · B07, B08.3–4, B09, and B10 fixes · 31 Dec 2026

Following parallel Helium audits at `e33e799`:
- **B07**: Updated `People.kt` (`rename` fallback to `joins[].own.name` for typo-renames; `settle` `firstOrNull` fallback when sub-join cast members are missing), `LifeScreen.kt` (`StorySheet` clears `whoId` when `who` changes), `HomesScreen.kt` (`PlacesScreen` resolves `personId` via `life.records.people()` and `HomeSheet` matches `allIds`), and `ClosenessScreen.kt` (`rememberSaveable` on `asking`/`noteText`).
- **B08.3–4**: Updated `VisitsScreen.kt` (combined `work`+`biography` prose warning on mistake correction, hide `This and future visits` for one-off extras, include `activity.isNotBlank()` in `OnceSheet` `dirty`), `ScreenForms.kt` (reject `future = true` on one-off extras), and `WeekEditor.kt`/`LifeScreen.kt` (use `TimetableEdit.isPastAt` when `lastDay` is set so overnight last shifts stay active).
- **B09 & B10**: Preserved `ledger.routine` in `TagEffects.apply`; added optional `TagLedger` provenance check in `TagText.tagSetting` and wired `tagLedger` into `HowTheyTextScreen.kt` `SetBy`; moved `reviseUnshown` inside the `saveCharacter` transaction scanning `store.messagesBetween(now, Long.MAX_VALUE)` and invoked it from `Evolution.kt` Undo when word limits change; updated `Recall.kt` to check `guard.states("${m.about}: ${m.text}")`.
- **Tests**: Added targeted cases in `PeopleTest.kt`, `ScreenFormsTest.kt`, `HurtAndTagTest.kt`, `VoiceChecksTest.kt`, and `ExclusionsTest.kt`.

Verified offline:
- `:core:test`: 101/101 passed across 10 suites (`PeopleTest`, `HomesTest`, `TimetableTest`, `ScreenFormsTest`, `TagEffectSequenceTest`, `TagApplyTest`, `HurtAndTagTest`, `VoiceChecksTest`, `MemoryClaimsTest`, `ExclusionsTest`; 0 failures, 0 skips).
- `:app:compileDebugKotlin`: `BUILD SUCCESSFUL` with 0 errors.

Device/UI checks remain open until B17.

### Wave 3B · B12, B13, and B14 fixes · 31 Dec 2026

Following parallel Helium audits at `35bb9d3`:
- **B12.1**: Updated `Engine.transcript()` to fall back to `store.message(targetId)` (still checked through `guard.usable(...)`) when a quoted original falls outside the recent window; updated `ChatScreen.kt` `BackHandler` to call `composer.readingAt(from.messageId, from.offset); keepDraft()` immediately after `scrollToItem`.
- **B12.4**: Added `chatVersion` to `Router.Line` in `OpenRouter.kt` and checked `ProviderRoles.chatVersion(store) != line.chatVersion` in `recheck(...)` so A→B→A chat-service switches abort mid-chain.
- **B12.5**: Added `rewindAt: Long` to `PreparedRetry` (`StagedRetry.kt`/`Engine.kt`) captured at `writeRetry` and reused in `commitRetry` so `StagedStore.applyAnswer()` sees consistent post-rewind timestamps when the clock advances before retry commit.
- **B13.3 / B14.4**: Added `Outreach.KEY_TOGGLE_VERSION` (and registered it in `docs/review/data-inventory.md`), checked toggle version + `engine.settings().outreach` after `collectIdeas` and `write` in `Outreach.plan()`, and cancelled undelivered `KIND_OPENING` bubbles (`deliverAt > now`) when `Outreach.saveSettings` turns `outreach` off.
- **Tests**: Added targeted cases in `ChatDraftTest.kt` (500-back distant quote + exclusion), `StagedRetryTest.kt` (clock advance between failed save and retry commit), `OutreachTest.kt` (mid-plan off→on toggle + typing-interval cancellation), and `RemindersTest.kt` (Wednesday-at-9 strictly before `21:15`).

Verified offline:
- `:core:test`: 127/127 passed across 8 suites (`ChatDraftTest`, `ChatEngineTest`, `StagedRetryTest`, `RetryTest`, `DayAccountTest`, `OutreachTest`, `RemindersTest`, `DataInventoryTest`; 0 failures, 0 skips).
- `:app:compileDebugKotlin`: `BUILD SUCCESSFUL` with 0 errors.

Device/UI checks remain open until B17.

### Wave 4 · B17 full offline candidate verification · 31 Dec 2026

Candidate code at `3493e7e` on `work/round-5-integration` (prior commits from this takeover: `68d95bb`, `fce8339`, `49263b9`, `e33e799`, `35bb9d3`, `3493e7e`):
- Aligned 2 stale pre-existing test assertions (`DecisionTimeoutTest.kt:110`, `ExperienceJourneyTest.kt:897`) with `SpendLedger.FAILED` redaction (`"Request failed"`).
- **Full offline `:core:test`**: **1,454 passed, 0 failed, 1 skipped** (1,455 total).
  - Sandbox full run: 1,450 passed, 1 skipped, 5 failed (2 stale cost-error assertions above + 3 `UpdateServerTest` Git Bash `msys-2.0` `0xC0000022` sandbox failures).
  - Re-runs: `DecisionTimeoutTest` + `ExperienceJourneyTest` passed offline in sandbox; `UpdateServerTest` passed 3/3 offline outside sandbox.
- **Offline `:app:assembleDebug`**: `BUILD SUCCESSFUL` → `app/build/outputs/apk/debug/app-debug.apk` (43,507,305 bytes).
- **Offline `:app:assembleRelease`**: `BUILD SUCCESSFUL` → `app/build/outputs/apk/release/app-release-unsigned.apk` (28,631,152 bytes) after clearing stale `app/build/kotlin/compileReleaseKotlin` incremental cache.
- **Offline `:app:lintRelease`**: Reported 13 errors and 25 warnings (`app/build/reports/lint-results-release.html`); all 13 errors are pre-existing Compose BOM 2024.12.01 `ProduceStateDoesNotAssignValue` false positives where `value = ...` is assigned inside the `produceState` lambda (0 errors from Round 5 changes).

Remaining B17 checks (emulator/hardware-only): S00–S17 UI walkthrough and installed guide destinations on emulator, owner journeys A & B on clean/upgraded fictional installs, emulator/device benchmark measurements, physical phone notification/reboot/battery delivery, and deferred TalkBack.
