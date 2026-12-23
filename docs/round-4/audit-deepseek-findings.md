# Companion · DeepSeek V4.1 Flash · implementation audit findings

**Date:** 2026-12-20
**Checkout:** `E:\GitHub\companion-app`
**Commit:** `31a40e518d80398f148187ee88e0375a24d3dffd0dada2e782a0d89507918012` (`main`, `origin/main`)
**Working tree:** dirty before and after this audit. No tracked file was edited, no fix was made, no commit or external call was made. This report is the only file added by me.
<<<<<<< HEAD
**Environment:** Windows; JDK 17.0.21.1 (Temurin); `ANDROID_HOME=C:\Users\Chinmay\AppData\Local\Android\Sdk` (platforms/build-tools/platform-tools present; no `emulator` package, `adb devices` empty).
=======
**Environment:** Windows; JDK 17.0.21.1 (Temurin); `ANDROID_HOME=C:\Users\user\AppData\Local\Android\Sdk` (platforms/build-tools/platform-tools present; no `emulator` package, `adb devices` empty).
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56

**Dirty paths present before the audit (retained):**

```text
M app/src/main/AndroidManifest.xml
M app/src/main/java/com/companionapp/Backup.kt
M app/src/main/java/com/companionapp/CompanionApp.kt
M app/src/main/java/com/companionapp/SqliteStore.kt
M app/src/main/java/com/companionapp/share/ShareAndroid.kt
M app/src/main/java/com/companionapp/ui/ClosenessScreen.kt
M app/src/main/java/com/companionapp/ui/Common.kt
M app/src/main/java/com/companionapp/ui/DataScreen.kt
M app/src/main/java/com/companionapp/ui/FirstRunScreen.kt
M app/src/main/java/com/companionapp/ui/GrowthScreens.kt
M app/src/main/java/com/companionapp/ui/OptionPicker.kt
M app/src/main/java/com/companionapp/ui/PicturesScreen.kt
M app/src/main/java/com/companionapp/ui/SettingsScreen.kt
M app/src/main/java/com/companionapp/ui/ShareScreen.kt
M app/src/main/java/com/companionapp/ui/StableOptionPicker.kt
M app/src/main/java/com/companionapp/ui/WhoTheyAreScreen.kt
M core/src/main/kotlin/com/companionapp/core/Data.kt
M core/src/main/kotlin/com/companionapp/core/Engine.kt
M core/src/main/kotlin/com/companionapp/core/Entry.kt
M core/src/main/kotlin/com/companionapp/core/Evolution.kt
M core/src/main/kotlin/com/companionapp/core/Facts.kt
M core/src/main/kotlin/com/companionapp/core/HistoryText.kt
M core/src/main/kotlin/com/companionapp/core/ImageGen.kt
M core/src/main/kotlin/com/companionapp/core/LifeEngine.kt
M core/src/main/kotlin/com/companionapp/core/MemoryKeeper.kt
M core/src/main/kotlin/com/companionapp/core/Model.kt
M core/src/main/kotlin/com/companionapp/core/OptionRules.kt
M core/src/main/kotlin/com/companionapp/core/SelectiveContext.kt
M core/src/main/kotlin/com/companionapp/core/SettingsText.kt
M core/src/main/kotlin/com/companionapp/core/Shaping.kt
M core/src/main/kotlin/com/companionapp/core/Store.kt
M core/src/main/kotlin/com/companionapp/core/TagEffects.kt
M core/src/main/kotlin/com/companionapp/core/TagPick.kt
M core/src/test/kotlin/com/companionapp/core/CompanionShareTest.kt
M core/src/test/kotlin/com/companionapp/core/ScoutTest.kt
M docs/round-4/implementation-handoff.md
M docs/round-4/progress.md
?? app/src/main/java/com/companionapp/share/LinkV2Provider.kt
?? app/src/main/java/com/companionapp/share/ReceiveChangesV2Activity.kt
?? app/src/main/java/com/companionapp/ui/AdditionalDetailsUi.kt
?? core/src/main/kotlin/com/companionapp/core/DraftWriter.kt
?? core/src/main/kotlin/com/companionapp/core/LinkCapabilities.kt
?? core/src/main/kotlin/com/companionapp/core/LinkJson.kt
?? core/src/main/kotlin/com/companionapp/core/LinkReturn.kt
?? core/src/main/kotlin/com/companionapp/core/LinkSender.kt
?? core/src/main/kotlin/com/companionapp/core/LinkSnapshot.kt
?? core/src/main/kotlin/com/companionapp/core/LinkState.kt
?? core/src/main/kotlin/com/companionapp/core/LinkV2.kt
?? core/src/main/kotlin/com/companionapp/core/UsNotes.kt
?? core/src/test/kotlin/com/companionapp/core/LinkForwardTest.kt
?? core/src/test/kotlin/com/companionapp/core/LinkReturnTest.kt
?? core/src/test/kotlin/com/companionapp/core/LinkSnapshotTest.kt
?? core/src/test/kotlin/com/companionapp/core/LinkWireTest.kt
?? core/src/test/kotlin/com/companionapp/core/Round4GapClosureTest.kt
?? docs/round-4/audit-catalogue.tsv
?? docs/round-4/audit-deepseek.md
?? docs/round-4/audit-mistral.md
?? docs/round-4/audit-week.tsv
```

`docs/round-4/audit-catalogue.tsv` and `docs/round-4/audit-week.tsv` were already present (Mistral audit outputs); I did not touch them. The A7–A8 link work is present as uncommitted/untracked production and test sources, so AD8 and AD9 were run in full rather than marked MISSING. No production source changed during this audit; if Codex changes these paths, repeat the affected probe and section.

## Baseline evidence

Commands run from the repository root before any probe:

| Command | Exit | Fresh result |
|---|---|---|
| `gradlew.bat :core:test --offline --console=plain` (test-results XML deleted first) | 0 | 121 XML suites, **847 tests, 0 failures, 0 errors, 1 skipped**; `BUILD SUCCESSFUL in 4m 12s` |
| `gradlew.bat -PwithApp=true :app:assembleDebug --offline --console=plain` (`ANDROID_HOME` set) | 0 | `BUILD SUCCESSFUL in 43s` (debug APK; cached tasks) |
| Included `UpdateServerTest` | 0 | 3 tests, 0 failures, 0 skipped (Git Bash/OpenSSL/python3 prerequisites were satisfied here) |

The one skipped test is `LiveProbeTest.probes()` (deliberately skipped; live probes disabled). No build-environment failure occurred.

## Independent failure probes

<<<<<<< HEAD
The implementation was left untouched. Probes were added to a separate disposable copy of the current working sources at `C:\Users\Chinmay\AppData\Local\Temp\companion-audit-probe` (including the dirty/untracked changes), in `core/src/test/kotlin/com/companionapp/core/AuditProbeTest.kt`, and run with `gradlew.bat :core:test --tests "*AuditProbeTest" --offline --console=plain`. Assertions encode the expected behaviour from the local Round 4 briefs, so failures below are audit evidence, not edits to the implementation.
=======
The implementation was left untouched. Probes were added to a separate disposable copy of the current working sources at `C:\Users\user\AppData\Local\Temp\companion-audit-probe` (including the dirty/untracked changes), in `core/src/test/kotlin/com/companionapp/core/AuditProbeTest.kt`, and run with `gradlew.bat :core:test --tests "*AuditProbeTest" --offline --console=plain`. Assertions encode the expected behaviour from the local Round 4 briefs, so failures below are audit evidence, not edits to the implementation.
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56

| Probe | Expected under the brief | Observed (JVM, temp copy) | Verdict |
|---|---|---|---|
| P1 unreadable card + pending turn startup | No provider work while the card is unreadable | `Entry` route `Unreadable`; `recoverPendingWork()` returned a due time; `runDueExchange()` made **2 provider calls** | FAIL |
| P2 rapid second Send after composer cleared | Only one explicit Send submits | `receiveUserMessage("")` stored a second blank USER row: `[[real message], []]` | FAIL |
| P3 different-person import after a tag ledger exists | Old person's tag provenance is cleared | Ledger for `replyPace=quick` remained after `LinkState.replaceForNewPerson` + `saveCharacter(Noor)` | FAIL |
| P4 noted conflict with a pick | Disputed note/pick pair is not both active until resolved | Both `They no longer run…` and the `work_baker` fact remained in active facts | FAIL |
| P5 exact retry after editing an older visible message | Changed source builds a new snapshot | `retry=true`, `seq=1`, staged bytes did **not** contain `EDITED-OLDER-MESSAGE` | FAIL |
| P6 TOO_LARGE refusal after acknowledged baseline | Baseline edit tokens stay valid | `tokenBefore=e4`, `tokenAfter=e30`, `tokenMatches=false` | FAIL |
| P7 return `String` containing a lone surrogate | INVALID | `Ok` packet with `memory=a?b` (silent UTF-8 replacement) | FAIL |
| P8 forwarding at exact 16 MiB and +1 byte | 16,777,216 accepted; one more `TOO_LARGE` | `exactBytes=16777216`; oneBeyond `TooLarge` | PASS |
| P9 300 KiB multilingual history + exclusions | Fits; draft/future/deleted/notice rows excluded | 377,536 bytes; markers absent; `日本語`/`😀` preserved; strict JSON parses | PASS |
| P10 return subset shapes (memory-only, note-only, voice change with empty-changes memory/note) | APPLIED | all three APPLIED | PASS |
| P11 busy week vs deliberately empty day | Busy day keeps occupied periods; empty day still represented | Wed `[free, studying, free]`, Sat `[free, at work, free]`, empty `[free]` | PASS |
| P12 malformed native card previews | Refused gracefully; not usable | cases 1/2 refused; case 0 numeric name coerced to `name=123`, `usable=true` | PASS (with low caveat D17) |
| P13 legacy student-weekends + tutoring save twice/empty/export | Stable IDs, unassigned ambiguous workplace, no resurrection | `act_1..act_4` stable; unassigned hospital workplace; empty week emitted no facts and no export leak | PASS |
| P14 imported supplemental detail + local detail counter | Fresh local ID unique | imported `ad1`; local next ID also `ad1` | FAIL |
| P15 stale generated draft and `Facts.notes` | Stale generated text not presented as authored notes | `state=STALE`; `Facts.notes` returned `Generated stale paragraph.` | FAIL |
| P16 interruption inside `FirstRun.finish` after card write | Whole transaction rolls back | threw; card=null, version=null, draft byte-intact | PASS |
| P17 Entry routes (empty/draft 2/6/valid/corrupt × key absent/present, restored) | Expected destinations; unreadable card never overwritten; restore revokes opt-in | all routes matched; blank save refused; stored corrupt bytes intact; restore revoked background | PASS |

Probe totals: 17 methods, 8 PASS and 9 FAIL; failures are reproducible JVM facts listed above. No tracked file or existing test was modified.

## Defects, ordered by consequence

The three most consequential findings are D1–D3.

### D1 · An unreadable card does not stop generation; startup recovery calls the provider — **Critical**
- **Owner-facing symptom:** the recovery screen says the saved person cannot be read and “nothing is being generated”, but a pending/unanswered turn is made due and the app still calls the model on startup with a blank character fallback.
- **Smallest synthetic reproduction:** save `CharacterCard(name="Mira")`, call `receiveUserMessage("are you there?")`, overwrite `KEY_CHARACTER` with `"{broken-card"`, create a fresh engine over the store, call `recoverPendingWork()` then `runDueExchange()` with a counting fake client. Probe P1: `route=Unreadable`, `recoverPendingWork=1800000000000`, **`providerCalls=2`**.
- **Expected:** A1.1/A1.2: an unreadable card is a recovery state; keep background work suspended, make no provider call and do not replay work. Only an explicit Retry/restore or user Send may proceed.
- **Actual:** `CompanionApp.initialize()` only gates scheduling on `Entry.backgroundAllowed` (`CompanionApp.kt:168-184`), never on `engine.storedCardUnreadable()`; `engine.migrateData()` runs first (`CompanionApp.kt:136`), and `recoverPendingWork()?.let { scheduler.schedule(it) }` runs unconditionally (`CompanionApp.kt:175-178`). `Engine.character()` hands out the blank fallback (`Engine.kt:153`), so exchange proceeds.
- **Likely cause:** readiness is checked only by `Root` for screen routing; startup/worker execution and `recoverPendingWork` do not consult `Entry.Destination.Unreadable`.
- **Affected data:** chat messages, cost/call records, possible provider spend; stored corrupt card bytes themselves remain intact (P17 confirms `saveCharacter` refusal).
- **Proposed correction:** before migrations/scheduling/recovery in `CompanionApp.initialize()`, and in worker/recovery gates, treat `storedCardUnreadable()` as a stop state: cancel WorkManager/`OutreachAlarm`, skip `recoverPendingWork`, `memoryScheduler.schedule`, `OutreachAlarm.schedule` and in-app exchange scheduling. Keep recovery Retry/Restore accessible without opening the live store.
- **Regression assertion:** probe P1 asserts zero provider calls and no due scheduling for a corrupt card with a pending turn; a worker-facing gate test should assert `backgroundAllowed` alone is insufficient when `storedCardUnreadable()` is true.

### D2 · Exact forward retry reuses stale staged bytes after an older visible message is edited — **Critical (unintended disclosure of edited-away text) / High**
- **Owner-facing symptom:** after an unconfirmed Sync, the owner edits an older visible chat message and taps Sync again. The app claims to resend the same transfer, but the staged bytes contain the old text and omit the edit; the changed source is never rebuilt.
- **Smallest synthetic reproduction:** `LinkEnv`, add two visible messages (deliverAt 10 and 20), `planSync` (seq 1), record `RESULT_CANCELED`/no STATUS (unknown delivery), edit/update the *older* message text to `EDITED-OLDER-MESSAGE`, `planSync` again. Probe P5: `retry=true seq=1 containsEdited=false`.
- **Expected:** Link v2 L2 and A7.1: an exact retry only while the source is unchanged; a changed source, vanished staging or expired attempt requires a new full snapshot with a larger sequence and a new transfer ID. Edited/deleted/private data must not survive through old staged bytes.
- **Actual:** `LinkSnapshot.sourceSignature` (`LinkSnapshot.kt:26-39`) fingerprints only the card, field versions, memories/records, and **the single newest** shared message's `id/deliverAt/editedAt/text.length` (`LinkSnapshot.kt:33-34`). Editing/deleting/redacting an older message (or changing its text without changing the newest row) leaves the signature equal. `LinkSender.planSync` (`LinkSender.kt:136-145`) then reuses the old staged bytes (`prior.sourceRevision == sig`).
- **Likely cause:** the “lightweight” signature covers only the tail row rather than a digest of the visible shared history / consistent snapshot.
- **Affected data:** all shared chat rows after the first edited/deleted/privately changed row; old staged bytes can disclose text the owner edited away; the peer learns an outdated view.
- **Proposed correction:** make the source revision cover the same coherent history set used by `LinkSnapshot.pack` (bounded digest over visible shared message IDs, deliver time, editedAt, deletedAt, text hash/length), or verify the captured store revision/read view plus a final history digest before accepting an exact retry; if different, build a new sequence/transfer and remove the old staging.
- **Regression assertion:** probe P5 (new sequence, new transfer, payload contains the edited text and not the old one) plus deletion/redaction/hidden-message variants in `LinkSnapshotTest`/`LinkForwardTest`.

### D3 · Structural edits bypass Check what this changes because only `bibleEdits` is consulted — **High**
- **Owner-facing symptom:** changing picks, the typed week, appearance, schedule seed, draft provenance or profile in **Who they are** and pressing Save writes immediately with no “Check what this changes” review and no conflict recheck when `bibleEdits` is empty.
- **Smallest synthetic reproduction:** in `WhoTheyAreScreen.save()`, make a change to `picks` (or `week`, `appearance`, `schedule`, `fieldDrafts`) while leaving editable text fields unchanged. `EffectiveFactsTest.structuralStudioEditIsOneHistoryItemAndBibleEditsStaysTextFields` (and probe P13 for a typed week) show `Evolution.bibleEdits(before, after)` is empty while `Evolution.structuralChanges(before, after)` contains `picks changed`/`their week changed`/`appearance changed`, etc.
- **Expected:** A5a: “Save through an explicit change review”; “Evolution.bibleEdits operates on configured text fields. It can be empty when picks, activity structure, tags or routine links changed. Compute structural differences independently and keep a single History item”; “Confirm an empty bibleEdits cannot bypass review.”
- **Actual:** `WhoTheyAreScreen.kt:135-137` computes only `val edits = ev.bibleEdits(before, after)` and immediately runs `ev.saveCardAndRoutine(...)` when `edits.isEmpty()`. `Evolution.structuralChanges` (`Evolution.kt:1396-1405`) is defined but has **no production caller** (only `EffectiveFactsTest` references it). The `draftFromEdits`/review path at `WhoTheyAreScreen.kt:158-217` is never reached for structural-only edits.
- **Likely cause:** the A5a structural-change helper was added but not wired into the save decision.
- **Affected data:** card picks, week activities, appearance, schedule seed, field drafts, profile source; History still records one entry, but consequence analysis/conflict review is skipped and profile/schedule consumers may not be refreshed through the review path.
- **Proposed correction:** compute the union of text edits and `structuralChanges` to decide whether a change review is required; when structural changes exist, either build a draft/review path that carries the structural payload (or an explicit local review of known direct effects) before `saveCardAndRoutine`, and keep `bibleEdits` limited to text fields for the model/draft payload.
- **Regression assertion:** a UI/core test asserting a picks-only or week-only save enters review (not `saveCardAndRoutine` directly), shows `structuralChanges` lines, and refuses/requeues review when the saved base changes.

### D4 · Note/pick conflicts are flagged but the disputed facts stay active — **High**
- **Owner-facing symptom:** after importing or editing a note that explicitly replaces a choice, both the choice assertion and the conflicting note are sent to the model/export as active facts. The picker shows the conflict, but downstream consumers ignore it until the owner manually resolves.
- **Smallest synthetic reproduction:** `CharacterCard(name="Mira", work="They no longer run the early shift at a neighbourhood bakery.", picks=mapOf("work" to listOf("work_baker")))` with `repoBehaviour()`. Probe P4: `Facts.contradictions` returns `note_and_pick`, and `Facts.fieldFacts(...).filter { it.active }` contains **both** `They no longer run…` and `They run the early shift…`.
- **Expected:** A5a table (“Imported note contradicts one pick”): keep both visible, **block the disputed detail from active use until resolved**; unrelated facts still work; `Use my words` removes the conflicting pick and `Use choice` archives the sentence only after review. A5a contradictions are conservative flags and must not silently delete text, but must block disputed data from active prompts.
- **Actual:** `Facts.fieldFacts` (`Facts.kt:228-268`) never consults `Facts.contradictions`; only `superseded` flags from `Facts.isSuperseded` (memory corrections) mark facts inactive. `SelectiveContext.select` (`SelectiveContext.kt:264-270`) filters only `it.active` (so `superseded`); both conflicting facts pass to prompts, `profileSource`, `publicText`, export and `LinkSnapshot.collectFacts` (`LinkSnapshot.kt:165`).
- **Likely cause:** contradiction detection is only used by the picker UI and `LinkCapabilities.conflictedFields`; the resolver has no “blocked/conflicted” state.
- **Affected data:** all consumers of `Facts` (selective replies, suggestions, profile hash/source, export, normal Sync, link snapshot) can receive contradictory assertions.
- **Proposed correction:** add an explicit blocked/contradicted marker in `EffectiveFact` (or exclude disputed pairs from active facts) derived from `Facts.contradictions`, while keeping the text visible in the editor and History; clear it only by the existing explicit resolutions (Keep, Use my words, archive/edit). Ensure unrelated facts remain active.
- **Regression assertion:** probe P4 should assert the conflicting pair is not simultaneously active; add mixed-field cases with an unrelated fact still included.

### D5 · A TOO_LARGE build refreshes edit tokens for the acknowledged baseline — **High**
- **Owner-facing symptom:** after a successful Sync, a later Sync whose profile is too large reports “profile too large, nothing was sent”, but valid change tokens the owner approved in Companion 2 no longer match; a return using the current copy reports STALE.
- **Smallest synthetic reproduction:** `LinkEnv`, `planSync`, accept APPLIED; capture `LinkState.editState().fields["voiceNotes"].token` (e4); call `planSync(..., maxBytes=500)` → Blocked TOO_LARGE; check token (e30) and `LinkCapabilities.tokenMatches(..., tokenBefore)` false. Probe P6: `blocked=TOO_LARGE tokenBefore=e4 tokenAfter=e30 matches=false`.
- **Expected:** A7.3/link-v2: tokens rotate on a new sequence/unchanged snapshot that is actually sent and acknowledged; a profile refusal must leave the previous linked copy and the accepted baseline state intact (`LinkForwardTest.oversizedProfileRefusalKeepsPreviousCopyAndLastSuccess` only checks base/last success).
- **Actual:** `LinkSnapshot.build` generates rotated tokens with `LinkCapabilities.ensure(..., rotate=true, persist=false)` (`LinkCapabilities.kt:186-214`) and calls `LinkState.saveEditState(...)` **after** packing but before inspecting `result` (`LinkSnapshot.kt:62-70`). For a non-concurrent `TooLarge` result it still persists the new token map and counter.
- **Likely cause:** token persistence is not conditional on a successful `BuildResult.Ok`/launch.
- **Affected data:** `companionlink.edit`/field versions; pending/valid return approvals for the current acknowledged base become STALE without any new snapshot existing on the peer.
- **Proposed correction:** persist the new edit state only when a snapshot is actually built and accepted for launch (or restore/retain the previous map on `TooLarge`/`STORAGE`); ensure sequence allocation/refusal semantics remain per protocol.
- **Regression assertion:** after an acknowledged baseline and a `TOO_LARGE` refusal, the old token still matches and a valid return with it applies; next successful sync rotates tokens and receiver review is required.

### D6 · An unverifiable restore leaves only Retry; restoring another backup is unreachable — **High (MISSING)**
- **Owner-facing symptom:** if the restore record cannot be verified, the app opens on “Recovering the last backup” with Retry only. The note says “restore another backup once the app opens”, but the app never opens while the record is unverifiable, and no Restore action exists on that screen.
- **Smallest synthetic reproduction:** put an invalid/unknown phase or delete one copy from a prepared record, then start `CompanionApp`/`StartupRecoveryScreen`. `RestoreRecovery.recover` returns `Outcome.Unverifiable`; `CompanionApp.runStartupRecovery` sets `startupProblem` and returns without `initialize()` (`CompanionApp.kt:78-89`); `MainActivity` shows only `StartupRecoveryScreen` (`MainActivity.kt:31-32`). `StartupRecoveryScreen` has Retry and explanatory text only (`RecoveryScreen.kt:28-49`).
- **Expected:** A1.3: “Stop writes. Preserve both generations and offer Retry or another backup. Never create an empty database over either copy.” A1.1: recovery screen with a safe retry and a way forward.
- **Actual:** Retry re-runs the same decision; there is no in-app path to pick/stage/commit another backup without initializing the live store, and the live store cannot initialize until recovery verifies.
- **Likely cause:** Restore action in `StartupRecoveryScreen` was deferred; handoff acknowledges this as a remaining gap.
- **Affected data:** user is locked out of their existing data/backup recovery path after an interrupted/unverifiable restore; both copies remain preserved.
- **Proposed correction:** add a Restore-from-file action on `StartupRecoveryScreen` that can stage a new backup using only app-owned paths while the live store stays closed, or provide an explicit safe fork (preserve old copies, stage new backup, validate, then initialize) with tests for first-install and prior-generation cases.
- **Regression assertion:** an unverifiable recovery screen exposes a working Restore path that does not create/modify the live DB until a new backup is staged and validated; Retry remains safe and idempotent.

### D7 · Replacing an OpenRouter key overwrites the working key before the check succeeds — **High**
- **Owner-facing symptom:** in Settings → Keys, pressing **Replace**, pasting a mistyped key and pressing **Save and check** stores the new key immediately; if OpenRouter rejects it, the previous working key is gone and the app can no longer answer until the owner re-enters the old key.
- **Smallest synthetic reproduction:** open `KeysScreen` with a saved key, Replace, enter failing key, Save and check. `KeysScreen.saveOrCheck` calls `app.vault.set(key)` at `ModelPages.kt:287` **before** `app.router.checkKey()` at `ModelPages.kt:288`; `KeyCheckText.summary` only updates `orStatus`; the old key is not restored. The dead `KeyStep` in `FirstRunScreen.kt:362-377` has the same ordering but is unreachable.
- **Expected:** A1.2 table: “Check key: … Preserve last working key until replacement succeeds.” On a failed check, retry/replace/back without losing the prior key.
- **Actual:** key persistence is immediate and unconditional; a failed/offline/401/402 check leaves the new bad key active. If the app is killed while Check is in flight, the old key is already destroyed.
- **Likely cause:** key check reads the currently saved vault key instead of testing a candidate before committing.
- **Affected data:** OpenRouter credential in `KeyVault`/SharedPreferences (user must recover externally); chat sends fail until re-entered.
- **Proposed correction:** test the candidate key through a check method that accepts an explicit candidate (or temporarily hold the old key), write to the vault only on `KeyCheck.KeyOk`; keep the old key on any failure/offline/unsure. Delete or wire the dead `KeyStep`, ensuring it uses the same rule.
- **Regression assertion:** with a saved working key, a failing candidate leaves `vault.get()` unchanged and the old key usable; a successful check replaces it; process death during check preserves the old key.

### D8 · Rotation silently drops unsaved editor and picker state — **High (source; device run BLOCKED)**
- **Owner-facing symptom:** rotating the phone while editing **Who they are** (or a stable picker/search/visit) resets the draft to the last saved card and loses unsaved typing/picks; rotation also resets picker query/page/order/Undo. The dirty-navigation dialog never appears because the Activity is recreated.
- **Smallest synthetic reproduction (source):** rotate an Activity with `WhoTheyAreScreen` open after typing a field without Save. `MainActivity` has no `configChanges`; `WhoTheyAreScreen` keeps `saved`/`c`/`openedCard` in `remember` (`WhoTheyAreScreen.kt:70-77`), and `StableOptionPicker` keeps `visit`/`query`/`searchPage` in `remember` (`StableOptionPicker.kt:77-101`). Recreated composition reloads `saved = engine.character()` (committed) and initializes `c = saved`; unsaved edits are gone.
- **Expected:** A2: “Preserve layout for rapid taps, scroll, rotation, reopening the chosen sheet and clearing search. Restore by question and item ID”; A2.1: “Store only compact navigation IDs and the last scroll key there. Persist draft recovery data privately”; A6 phone check explicitly includes rotation.
- **Actual:** no `rememberSaveable` for the dirty card/picker state or scroll keys; only `Root`'s route stack uses `rememberSaveable`. DraftWriter in first run flushes on dispose, so first-run text generally survives, but the open mode/topic resets and Who-they-are dirty state is lost.
- **Likely cause:** UI state was not split into recoverable compact keys + durable draft, and rotation was not tested.
- **Affected data:** unsaved text/picks in the existing profile editor, picker visit/search state; no committed data is overwritten.
- **Proposed correction:** keep the draft card in a recoverable private draft record (or SavedStateHandle/`rememberSaveable` compact keys plus persisted draft), save picker visit IDs/page/query/scroll anchor and the open screen/topic; do not write the committed card on rotation. Re-test the declared phone/large-font/keyboard/TalkBack/rotation flow on a device/emulator.
- **Regression assertion:** rotate with dirty edits and with a search page/Show-more visit open; the same edits, checked IDs, visible order, page and scroll position return; Back still prompts.

### D9 · A rapid second Send after clearing the composer submits a blank user message — **Medium**
- **Owner-facing symptom:** double-tapping Send can add an empty user bubble to the chat (and a second submission path); the composer clears on the first tap, but the click handler has no blank guard.
- **Smallest synthetic reproduction:** with a valid key, call `receiveUserMessage("real message")` then `receiveUserMessage("")` (what the second click does after `draft=""`). Probe P2: `userMessages=[[real message], []]`. The UI handler is `ChatScreen.kt:532-554`; `onClick` reads the current draft but only the Button's stale `enabled` parameter guards it, and `Engine.receiveUserMessage`/private `receive` (`Engine.kt:421-424`, `661-...`) accepts blank text and adds a Message row.
- **Expected:** A1: “Only explicit Send submits once”; blank text does not submit; the second tap is ignored.
- **Actual:** `Engine.receive` has no blank rejection; `ChatScreen` calls `receiveUserMessage(draft, ...)` without re-checking `draft.isBlank()` inside onClick. The same race exists for a photo send (the second click can submit an empty text message after `pendingPhoto` becomes null).
- **Likely cause:** state is updated after the call but the click handler is not idempotent/guarded against an empty or concurrent submission.
- **Affected data:** messages table gets an empty USER row; due/exchange logic may include it; no extra provider charge was observed with an already-due turn, but a second turn/double count is possible with slower input/accessibility activation.
- **Proposed correction:** reject blank `receiveUserMessage`/`receiveUserImage` captions with no message row; disable/guard the Send handler (`if (sending || (draft.isBlank() && pendingPhoto == null)) return`) and atomically clear/claim the draft before calling the engine. Also reject blank in core as defense in depth.
- **Regression assertion:** double-tap Send with nonblank and with a pending photo yields exactly one user/exchange submission; direct `receiveUserMessage("")` leaves no row and no due time.

### D10 · Draft tag ledger survives a different-person import — **Medium**
- **Owner-facing symptom:** after importing a card for a different person, removing a tag on the new person can restore values/routine hours recorded for the previous person because `draft.tag_ledger` was never cleared.
- **Smallest synthetic reproduction:** save Mira, write a `TagLedger` with `replyPace=quick` via `TagEffects.write`, import a different-name card (core steps: `LinkState.replaceForNewPerson` + `engine.saveCharacter(Noor)`). Probe P3: ledger still contains `replyPace=quick`. The app path `Backup.applyImportedCard` (`Backup.kt:248-261`) calls `LinkState.replaceForNewPerson` (`LinkState.kt:231-240`) and `saveCharacter`, neither touches `TagEffects.KEY_LEDGER`; only `DataWiper.wipe(LIFE)` clears it (`Data.kt:169`).
- **Expected:** A2.7/A3 “Check hours, phone state, draft ledger on finish, reset, import and second person”; provenance belongs to the current draft/person, separate from the committed card.
- **Actual:** the ledger is a single global `draft.tag_ledger` key not scoped to the person; import/rename/second-person paths keep it. `TagEffects`/`WhoTheyAreScreen` load it without checking the card identity or baseline.
- **Likely cause:** ledger storage was added globally with only the life-wipe path clearing it.
- **Affected data:** `draft.tag_ledger` (reply pace, mood, emoji/words, sleep shift/phone away), affecting later tag-removal restorations for the wrong person.
- **Proposed correction:** clear/rebind the ledger when a card is replaced/imported as a new person (and on reset), or store provenance keyed by person/installation generation; validate ledger baselines against the current card before applying. Add import/rename/second-person tests.
- **Regression assertion:** probe P3 asserts empty ledger after a different-person import; a rename of the same person retains only its own ledger; same-person tag removal still restores as before.

### D11 · Return `String` extra accepts an unpaired surrogate after silent replacement — **Medium**
- **Owner-facing symptom:** a malformed return packet containing a lone UTF-16 surrogate is not rejected; it is accepted with `?` substituted into an approved memory/text value, so the stored data differs from what was approved.
- **Smallest synthetic reproduction:** `LinkV2.parseReturn("{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"r1\",\"base\":7,\"changes\":[],\"memory\":\"a\uD800b\"}")`. Probe P7: `Ok(... memory=a?b)`. `LinkV2.parseReturn(text: String)` (`LinkV2.kt:123`) converts with `text.toByteArray(Charsets.UTF_8)`, which replaces an unpaired surrogate; `ReceiveChangesV2Activity.kt:35` does the same on the Intent extra before calling `LinkReturn.apply`.
- **Expected:** link-v2 return schema/L4: “Reject unpaired surrogates, NUL and other controls except newline and tab” and never silently normalize/truncate approved values.
- **Actual:** the byte parser correctly rejects escaped `\ud800` (LinkWireTest), but the Android path is always a `String` extra converted with a lossy encoder, so a lone surrogate can become `?` (or a replacement character) and pass `validApprovedText`. The converted bytes also do not represent the exact approved payload fingerprint.
- **Likely cause:** conversion from Android `String` to UTF-8 happens before strict validation and uses the default replacement action.
- **Affected data:** memory, notes, change values and relationship note accepted from the receiver; fingerprint/receipt bound to the altered bytes.
- **Proposed correction:** validate the Java string (reject unpaired surrogates) before encoding, or encode with `CodingErrorAction.REPORT` and return INVALID on encoder error; use the same exact bytes for validation and fingerprinting. Apply the same rule to `parseReturn(String)` so tests and the Activity path agree.
- **Regression assertion:** probe P7 returns INVALID; valid surrogate pairs/emoji and composed/decomposed accents still pass and preserve exact values; 32 KiB pre-decode boundary remains measured on the exact bytes.

### D12 · Imported supplemental details can collide with locally allocated detail IDs — **Medium**
- **Owner-facing symptom:** a native card containing a returned/local supplemental detail (`ad1`, …) is imported into a store with no `detail.next_id`; adding a new detail locally or accepting a return allocates the same ID (`ad1`) in that topic.
- **Smallest synthetic reproduction:** card with `SupplementalDetail("ad1", "Collects concert tickets", …, "companion2")` exported via `CardExport.toV2`, re-imported via `CardImport.preview`; store has no counter. Probe P14: imported `ad1`; `store.nextId(LinkReturn.DETAIL_NEXT)` yields `ad1`. Local UI uses `store.nextId` at `AdditionalDetailsUi.kt:70-71`; returns use it at `LinkReturn.kt:203-204`.
- **Expected:** A8: each added detail has a unique stable local object ID so edit/remove/conditional Undo identify exactly one item; imports preserve IDs without creating collisions.
- **Actual:** `applyImportedCard` does not advance `detail.next_id` past imported detail IDs; `SupplementalDetails.add` appends without uniqueness check; `edit`/`remove` match by ID across the list.
- **Likely cause:** ID counter is separate from card data and only shared by local/return writers, not import.
- **Affected data:** card `additionalDetails`; duplicate IDs make edit/remove/Undo ambiguous and can remove/alter the wrong detail (including one approved in Companion 2).
- **Proposed correction:** on card save/import, reconcile `detail.next_id` (and any other local ID counters) to at least the highest numeric suffix in all topics, or generate IDs that cannot collide with imported IDs (and still satisfy `wireId`); enforce uniqueness in `SupplementalDetails.add`.
- **Regression assertion:** after importing a card with `ad1`, the next local/return detail gets `ad2+`; edit/remove/Undo each affect exactly one item; repeated import/export round-trip keeps IDs.

### D13 · Stale AI previews are lost or can bypass the revision guard — **Medium**
- **Owner-facing symptom:** if the owner edits while “Write it from my picks” is in flight, the late draft is discarded rather than kept readable with one-tap overwrite disabled; if the values happen to return to the captured values, the preview is marked fresh with the *current* revision. Older `SuggestField` suggestion buttons stay one-tap overwrite after the field is edited away and back.
- **Smallest synthetic reproduction (source):** `PickedField.writeDraft` (`OptionPicker.kt:271-292`) captures `typedBefore/picksBefore`, awaits `write()`, compares only current values, then sets `previewRevision = draftRevision` (`OptionPicker.kt:283`) using the post-await revision. `stale` at `OptionPicker.kt:339-340` compares `draftRevision != previewRevision`; an in-flight edit-away-and-back does not produce a stale preview. When values differ, lines 286-289 set `keptOwnWords=true; preview=null` (draft is lost). `SuggestField` (`Common.kt:80-143`) keeps `options` clickable (`onChange(option)` at `Common.kt:128`) without tracking the draft revision.
- **Expected:** A2.2: “Stale AI preview, including edit away and back: Keep it readable. Disable one-tap overwrite. Offer Copy or regenerate.” A2.7: “Late AI results remain previews tied to the original draft revision.”
- **Actual:** late result is either dropped or marked fresh at completion; staleness tracks only post-completion changes. Suggest buttons remain active after edits.
- **Likely cause:** revision captured too late (`draftRevision` after the suspend) and stale-result handling chooses discard rather than keep-as-preview.
- **Affected data:** field prose/preview acceptance; newer edits can be overwritten by a stale suggestion/preview; user loses a readable draft.
- **Proposed correction:** capture `val revisionAtTap = draftRevision` before `write()`; keep the result as a stale, readable preview with Use/Edit disabled, Copy and Regenerate available; only mark current when `draftRevision == revisionAtTap` and values match. For `SuggestField`, bind suggestions to the value/revision at request time and disable overwrite when the field changed.
- **Regression assertion:** edit a field (or another card field) while the request is in flight, both edit-away-and-back and edit-to-different; stale preview remains readable, cannot overwrite, can be copied/regenerated; a fresh result applies normally.

### D14 · Stale generated prose is still returned as “own notes” — **Low/Medium**
- **Owner-facing symptom:** after picks change and a generated paragraph becomes stale, the picker still labels that paragraph as the owner's own words (“Your own words in this field stay…”), although active facts correctly exclude it.
- **Smallest synthetic reproduction:** card with `interests="Generated stale paragraph."`, picks `interests_music_guitar`, and `fieldDrafts["interests"]=FieldDraft(sourceIds=listOf("interests_music_gigs"), revision="old")`. Probe P15: `state=STALE`, `Facts.notes(...)` returns `[Generated stale paragraph.]` while active facts exclude it.
- **Expected:** A5a table (“A source disappears”): stale generated text stays in history and is offered Update draft/Edit as my words; it is not active fact and must not be presented as an independent authored note. `Facts.notes` should return authored notes only when the draft is not current/stale generated content.
- **Actual:** `Facts.notes` (`Facts.kt:198-202`) returns sentences for both `NONE` and `STALE`, only excluding `CURRENT`; `PickedField` uses it for `ownNotes` (`OptionPicker.kt:319`).
- **Likely cause:** `notes` treats “not current” as authored instead of distinguishing stale generated prose.
- **Affected data:** picker display/ownNotes wording; active facts are already safe.
- **Proposed correction:** have `Facts.notes`/a dedicated authored-notes helper exclude stale draft prose (or return it under a clearly labelled stale-draft list); keep the stale text visible through the existing stale-draft controls/history.
- **Regression assertion:** stale draft prose appears in the stale draft UI/history, not in “own notes” or active facts; `Keep as my words` turns it into an authored note explicitly.

### D15 · The A5b routine/activity timetable controls are absent from the UI — **High (MISSING)**
- **Owner-facing symptom:** the owner cannot create or assign named activity blocks from **Their week**/Routine as A5b describes. `Routine and hours` still shows the old “Usual hours” cards plus a generic per-day block editor (`Add a block`); there is no “Sleep followed by each activity”, “Add hours”, “Varies”, “No fixed hours”, “Regular commitment · Assign · Clear”, day-chip/start-end/phone-per-activity editor, draft-only editing until Save, or way to link/unlink a routine block to an activity. `WeekEditor` only displays an existing `Routine link:` note and `WeekLinks` is written on removal/type change, never created by a control.
- **Evidence:** source only (UI); `LifeScreen.kt:197-273` (`RoutineHoursScreen`, `Usual hours`, `Weekly routine`, `Add a block`, `BlockSheet`), `WeekEditor.kt:390-408` (display only), `WeekEdit.kt:11-23` (`WeekLinks.link/write` exists, no UI caller), handoff A5b “Remaining gaps” explicitly lists these controls as not done. Core APIs are covered by `TimetableClockTest`, `UsualHoursTest`, `WeekRemovalTest`, `Round4GapClosureTest`.
- **Expected:** A5b “Routine and hours shows Sleep followed by each activity, with Add hours, Varies or No fixed hours… Link through persistent activity and block IDs. Until saved, edits are draft only…”; AD5 explicitly says unavailable controls are MISSING even if core APIs work.
- **Actual:** only generic blocks can be added/edited/deleted immediately; no activity ownership/summary grouping or link control. The student/café two-activity UI cannot be authored end-to-end.
- **Proposed correction:** implement the activity-grouped routine UI using `WeekRoutine.key/refs/ensureIds`, persistent block IDs, draft edits committed on Save, and explicit Assign/Clear/link actions; surface `Regular commitment` for unbound legacy blocks and Varies/No fixed hours; keep existing blocks editable/migratable.
- **Regression assertion (device/Compose):** a fresh UI test builds the Mira Mon/Wed study + Sat café week, shows “Architecture · …” and “Café · Saturdays 8–2 · phone away”, assigns/clears a block, confirms draft-only until Save, and verifies live availability after Save/reopen.

### D16 · No free-space check before quiescing for restore — **Low (MISSING)**
- **Owner-facing symptom:** on a nearly full phone a restore stage may succeed partially or fail during unpack, then the app still quiesces workers/store before discovering a storage failure; the requirement to check free space before quiescing is absent.
- **Evidence:** `Backup.stage` (`Backup.kt:67-80`) and `Backup.commit` (`Backup.kt:92-134`) contain no `usableSpace`/`freeSpace` check; `RestoreRecovery.prepare` (`RestoreRecovery.kt:143-152`) also has none. The only bound is archive/entry byte limits (`MAX_BACKUP_BYTES`, `MAX_ENTRY_BYTES`). No disk-full probe was possible without a real device.
- **Expected:** A1.3: “Check free space before quiescing the app.”
- **Actual:** failures surface as exceptions and rollback/cleanup; data is preserved, but the check is missing.
- **Proposed correction:** before `stopForRestore`/`Backup.commit`, compare available bytes on the DB/photo paths against staged archive + required sidecars with a safety margin; retain stage and report a plain storage error without quiescing or touching live files.
- **Regression assertion:** a storage wrapper or file-system check reports a clear error and no live file/worker mutation when free space is below the required margin.

### D17 · Native card preview accepts a numeric name as usable — **Low**
- **Owner-facing symptom:** a malformed native `companion_app` extension with `"name":123` previews as usable with `name=123` (lenient migration coerces primitive content) rather than refusing the malformed type.
- **Evidence:** probe P12 case 0: `error=null usable=true name=123`; cases with non-object voice/picks return the graceful “This Companion card couldn't be read.” error. `CardImport.nativePreview` uses `CardMigration.migrate` whose `text()` reads `.content` from any primitive (`CardMigration.kt` helpers).
- **Expected:** A1 Import: refuse malformed cards; show name/sections/unsupported/missing name; never execute text. Type coercion should not silently turn a wrong JSON type into a name.
- **Actual:** numeric/boolean primitive name is accepted and stringified; other malformed shapes are refused.
- **Proposed correction:** require name/string fields to be JSON strings in the native preview (or explicitly document/limit coercion to legacy migration), and return a refusal note for wrong types.
- **Regression assertion:** numeric/boolean/object `name` and nested wrong types are refused with a preview error; malformed cases never throw; valid legacy fixtures still migrate.

### D18 · Returning from an editor resets the underlying page scroll position — **Low (MISSING)**
- **Owner-facing symptom:** A1 says each row on Their page opens the editor and returns to the same scroll position; popping the editor recreates `TheirPageScreen` with a fresh `rememberScrollState()` (`TheirPageScreen.kt:97`), so the page returns to the top.
- **Evidence:** source only; `Root` replaces the composable on push and recreates it on pop (`Root.kt:194-203`), and `TheirPageScreen` has no saved scroll key; device UI BLOCKED.
- **Expected:** A1 “The way back”: each row opens the shared editor directly and returns to the same scroll position.
- **Actual:** scroll state is not retained across the stack transition.
- **Proposed correction:** persist the last scroll key/index per page in the saved route/compact state and restore on pop.
- **Regression assertion:** scroll to the lower rows, open a topic, Back returns to the same scroll position; rotation retains it.

## UNCERTAIN / unverified suspicions
- **Stream revocation race (A7):** `ShareScreen.toggle(false)` calls `LinkProviderStreams.closeAll()` before the asynchronous `LinkSender.setAllowed(false)` (`ShareScreen.kt:86-100`); `LinkV2Provider.openFile` checks live state under `LinkState.withLock` then opens/registers an FD outside that lock (`LinkV2Provider.kt:64-77`). A late open between `closeAll` and the state write can remain registered and readable; an in-flight open after `closeAll` is not closed by `setAllowed`. Not reproducible without an Android `Binder`/provider; decisive follow-up: instrument provider/stream close under revocation, serialize `openFile` with revocation, and close registered streams again after the grant becomes inactive.
- **Late image callback / process death during restore:** source reasoning indicates `BackgroundJobs.stopForRestore` cancels and joins the app scope before any rename, so a non-suspending image tail finishes before swap or aborts the swap; real WorkManager/OkHttp/Android file behavior is device-only and BLOCKED.
- **Android SQLite replay/write counts (A8):** `LinkReturn`/Undo use `InMemoryStore` in core; no app instrumentation test opens the real `SqliteStore` and counts messages/memories/summaries/kv/life rows, changes, or receipts after restart. BLOCKED (no emulator/device); decisive follow-up: run the R01/R07/R08/Undo fixture on `SqliteStore` via androidTest and reopen SQLite after each commit/rollback.
- **Release pairing / caller signer (A7/A8):** `peerSignedWithReleaseKey` pins `ShareContract.certBytes()` (32 bytes from `CERT_SHA256`), manifest/provider flags are present, and `ReceiveChangesV2Activity.trustedCaller` checks package/signer/API34 UID, but no real two-app exchange, wrong-signer caller, or provider UID/URI-grant check was run. BLOCKED; decisive follow-up: isolated non-shipping pair/emulator test with trusted/untrusted callers, exact component, grant expiry and revocation.
- **AD6 ledger L-04 memory capture / phone checks:** `ExperienceJourneyTest` asserts loops/openings/prompts/provider deltas, but not `MemoryKeeper.capture` writing a correction record, nor real worker/alarm/notification flow. Capture/nightly provider deltas remain unaccounted (handoff prep G4). Decisive follow-up: add capture/nightly deltas and device worker checks.
- **A/B/A UI tap race (A2):** core `OptionFit.togglePick` handles A/B/A; Compose passes a `rememberUpdatedState` card through `latest()` (`FirstRunScreen`/`WhoTheyAreScreen`), so two taps in the same frame before recomposition could read a stale snapshot. Not reproduced without an Android UI harness; decisive follow-up: instrument 25 rapid checks on the named emulator and/or use one synchronous draft state owner.

## Case results by section

### AD1 · Baseline and entry

| ID | Check | Verdict | Evidence / observed |
|---|---|---|---|
| AD1-01 | Baseline `:core:test --offline`, app debug build, UpdateServer prerequisites | PASS | 847 tests / 0 fail / 0 error / 1 skip (`LiveProbeTest.probes()`); app `assembleDebug` exit 0; `UpdateServerTest` 3/0/0 |
| AD1-02 | `Entry.decide`/`decideFor` rows: empty, draft 2, draft 6, clean person, corrupt person, restored × key absent/present | PASS | Probe P17 + `EntryTest`; routes `Welcome`, `Draft(BASICS/ROUTINE)`, `Chat`, `Unreadable`; key only recorded, never used as permission |
| AD1-03 | `Root` routing and saved-navigation generation/person sanitising | PASS (source/JVM) | `Root.kt:126-174`, `Entry.stackIsCurrent/stackMatchesPerson`; Compose lifecycle not device-run → device row BLOCKED |
| AD1-04 | `FirstRun.finish` commits card + data version + draft retirement atomically; refused Boolean save rolls back | PASS | `FirstRun.kt:109-121`, `FirstRunScreen.kt:110-134`; Probe P16 interruption after card write rolled all three back; `FirstRunTest` |
| AD1-05 | Blank/whitespace name rejected; Start chatting double tap disabled | PASS (source/JVM) | `FirstRun.finish` blank check; `FirstRunScreen` synchronous `finishing` guard and disabled buttons (`FirstRunScreen.kt:110-134`, `266-278`); JVM blank/refused tests |
| AD1-06 | Unreadable card fallback never overwrites stored object | PASS | Probe P17 `saveCharacter("Blank")` refused and corrupt bytes unchanged; `CardMigrationTest.anUnreadableCardIsNeverOverwrittenWithABlankOne` |
| AD1-07 | Unreadable card keeps background/provider work suspended | **FAIL** | D1; P1 `recoverPendingWork` due + **2 provider calls**; `CompanionApp.kt:136,168-184`, `RecoveryScreen.kt:65-66` |
| AD1-08 | Finish/entry causes no provider call or greeting | PASS (normal path) | Probe P17/FirstRunTest; P1 is the unreadable exception D1 |
| AD1-09 | Type before key; unsent text survives navigation/failed check; late check cannot advance setup; only explicit Send submits once | FAIL | Draft persistence/Connect and no-auto-send PASS (`ChatScreen.kt:109-143,368-375,523-551`); **failed replacement check loses old key D7**; **rapid second Send/blank row D9**; dead `KeyStep` still has old save-before-check ordering (`FirstRunScreen.kt:357-392`) |
| AD1-10 | Worker registration and execution conditions, restored pending work | FAIL | Workers gate `backgroundAllowed` (`ExchangeWorker`, `CaptureWorker`, `NightlyWorker`, `LifeWorker`, `OutreachPlanWorker`, `OutreachReceiver`, `BootReceiver`/schedulers); restored unresolved work marked Review pending (`EntryReviewTest`); **unreadable card is not gated D1** |
| AD1-11 | Restore preview/prepared/rolling_back/committed OLD/NEW pairs, first-install empty prior, crash after each photo/DB/commit step | PASS (JVM file simulation) | `RestoreRecoveryTest` covers preview, cancel, every pre-commit step, crash during rollback, committed/cleanup, unverifiable, corrupt record; real Android renames/process kill/SQLite sidecars BLOCKED |
| AD1-12 | Cancel preview, source file swapped after preview, malformed card refused, native/generic V2 import | PASS (except low D17) | `Backup.unpack` copies bytes once and `commit` uses staged files (`Backup.kt:67-80,160-188`); `CardImportTest`; P12 numeric name caveat D17 |
| AD1-13 | Unreadable-recovery escape route; rollback failure; disk full; remaining SQLite sidecars; worker racing restore; late image callback | FAIL (with MISSING/UNCERTAIN sub-items) | D6 escape (only Retry); D16 disk-free missing; sidecars guarded (`Backup.kt:105-111`, Android BLOCKED); worker cancel/join (`BackgroundJobs.kt:25-39`, `BackgroundJobsTest`, device BLOCKED); late callback UNCERTAIN |
| AD1-14 | Background opt-in fresh/restored off, legacy migration on, restore revokes | PASS | `EntryTest`, P17 restored background false; `CompanionApp.kt:137-152`; device WorkManager/KeyVault not run |

### AD2 · Picker, draft and tag mechanics

| ID | Check | Verdict | Evidence / observed |
|---|---|---|---|
| AD2-01 | Stable visit order, fixed checkmark slot, 8-row pages/Show 8 more, no reflow | PASS (JVM/source) | `PickerVisitTest`; `StableOptionPicker` renders `visit.visible` with `OptionRow` checkbox slot (`StableOptionPicker.kt:263-277`, `621-628`); device rendering BLOCKED |
| AD2-02 | A/B/A before persistence returns; checked IDs vs visible order; rapid taps | PASS core / UNCERTAIN UI | `OptionFit.togglePick` and `PickerVisitTest` end with B; `PickedField` single `onPicksChange` uses `latest().copy`; same-frame Compose snapshot race unresolved (UNCERTAIN) |
| AD2-03 | Search label→alias→text, stable paged grouped, no 100 ceiling, search A then Clear, page 3 | PASS (JVM/source) | `OptionSearch.results` no ceiling; `PickerActionsTest` 123 hits/pages; `StableOptionPicker` keeps `visit` and resets page only on query change (`StableOptionPicker.kt:84-85,199-230`); separate search scroll anchor MISSING/UNCERTAIN |
| AD2-04 | Cross-field blockers with two owners, Replace/Cancel/Keep both, dependent removal, whole-action Undo | PASS | `PickerActionsTest`, `PickerActions.blockers/replaceAndAdd/removeTogether/undo`; `StableOptionPicker` dialogs (`441-506`); exclusive dialogs Replace/Cancel, review pairs Keep both |
| AD2-05 | Custom details, View chosen with custom/unresolved/Needs review, old hidden choices, qualifying lines | PASS (JVM/source) | `PickerActionsTest.chosen`; `OptionDetailsTest` REVEAL/splits; `StableOptionPicker` shows `text` when `qualify`, hides `legacy` unless selected; `PickerActions.labelOf` resolves legacy/or raw id |
| AD2-06 | Tag steady→quick→slow→manual patchy→remove both; repeat without manual; non-win removal | PASS (JVM) | `TagEffectSequenceTest` all three; `TagEffects.apply` provenance/winner rules |
| AD2-07 | Tag hours/phone restore; draft ledger on finish/reset/import/second person | FAIL | `Round4GapClosureTest` sleep-shift restore + manual-edit guard; same branch handles `phoneAway` (`TagPick.kt:66-88`); reset `DataWiper.LIFE` clears ledger; **different-person import leaves ledger D10 (P3)** |
| AD2-08 | One ordered writer, coalesce ≤250 ms, discrete writes order, flush; stale write completing last | PASS (JVM/source) | `DraftWriter` single-thread queue; `Round4GapClosureTest` writer test; `FirstRunScreen` flush before topic/finish; existing-profile editor has no persisted draft stream (D8) |
| AD2-09 | Stale AI preview after edit-away-and-back; exception on Save; distinct empty vs failed save | FAIL | D13; `WhoTheyAreScreen` catches save exceptions vs null (`137-217`), `FormScreen` dirty Back dialog; profile draft recovery/rotation missing D8 |
| AD2-10 | Rendering of qualifiers before selection and old hidden choices in View chosen | PASS (JVM/source) | `StableOptionPicker` `detail = if (it.qualify) it.text`; `OptionDetailsTest` every REVEAL; `View chosen` uses `PickerActions.chosen`; Mistral owns wording |
| AD2-11 | Debounce/scroll preservation/Back with unsaved edits/draft recovery | FAIL | First-run `DraftWriter` debounce/flush PASS; `FormScreen` Back Save/Keep editing/Discard PASS; **rotation/process death loses Who-they-are dirty state D8**; back-to-page scroll D18 |
| AD2-12 | Emulator performance (10 cold, 30 warm, 50 checks, P95, frames, parse count, UI/write/provider calls) | BLOCKED | No emulator package/device (`adb devices` empty); decisive follow-up: named emulator with same build type, 0 and 150 picks, absolute measurements if old build unavailable |
| AD2-13 | Provider calls zero while typing/picking/searching | PASS (source/JVM) | `OptionCatalog.load` plain read; `writeFromPicks` only explicit button; no provider calls in picker tests; UI not instrumented |

### AD3 · Import, restore and restart

| ID | Check | Verdict | Evidence / observed |
|---|---|---|---|
| AD3-01 | Trace `Backup.stage/commit`, `RestoreRecovery`, `CompanionApp` startup, `SqliteStore`, schedulers | PASS (source) | Inspected `Backup.kt`, `RestoreRecovery.kt`, `CompanionApp.kt:64-190`, `SqliteStore.kt:53-82`, `BackgroundJobs.kt:25-39`, `OutreachAlarm.kt`, `MemoryScheduler.kt`, `ExchangeScheduler.kt`; Android lifecycle BLOCKED |
| AD3-02 | Cancel preview leaves live untouched; preview record cleanup | PASS (JVM) | `RestoreRecoveryTest.cancelPreview…`, `previewOnly…`, `interruptedPreview…` |
| AD3-03 | Swap source after preview / different picker URI | PASS (source) | `Backup.stage` unpacks and validates once; `commit` never reopens URI; stage paths are app-owned (`RestoreRecovery.Paths`) |
| AD3-04 | Native and generic V2 import, missing name, malformed refused, previews | PASS (low caveat) | `CardImportTest`; P12; numeric primitive name accepted as usable → D17 |
| AD3-05 | Interrupt replacement before/after photo rename, DB swap, commit record; OLD/NEW pairs; first install empty prior | PASS (JVM file simulation) | `RestoreRecoveryTest.processDeathAtEveryPreCommitStep…`, `firstInstall…`, `processDeathAfterCommitRecord…`, `crashBeforeCleanup…`; records on disk after death hook, not a second OS process → Android BLOCKED |
| AD3-06 | Rollback failure / unverifiable keeps both copies and stops writes | PASS (JVM source) | `RestoreRecoveryTest.unverifiable…`, `crashDuringRollback…`, `corruptOrUnknownRecord…`; filesystem rename/delete failure not injectable on Windows/device → UNCERTAIN for OS-error cases |
| AD3-07 | Unreadable recovery escape route | **FAIL (MISSING)** | D6; only Retry on `StartupRecoveryScreen` |
| AD3-08 | Disk full before quiescing | **MISSING** | D16; no free-space check before `stopForRestore`/rename |
| AD3-09 | Remaining SQLite sidecars | PASS (source) / device BLOCKED | `Backup.kt:102-111` closes store, rejects nonempty `-wal`/`-journal`, deletes sidecars; real SQLite WAL/shm behavior BLOCKED |
| AD3-10 | Worker racing restore | PASS (core/source) / device BLOCKED | `BackgroundJobs.stopForRestore` cancel+join, WorkManager cancelAllWork + alarm cancel; `BackgroundJobsTest`; real WorkManager timing BLOCKED |
| AD3-11 | Old grant/queued generation on restored data; late image callback | PASS source / UNCERTAIN device | Restore bumps generation and `Entry.onRestoredInstallation`/`LinkSender.onRestoredOrReset` revoke grants; `restored` path suppresses unresolved replay; late image/worker Android paths UNCERTAIN |

### AD4 · Week, provenance and consumers

| ID | Check | Verdict | Evidence / observed |
|---|---|---|---|
| AD4-01 | Legacy compound student-weekends + tutoring, save twice, stable IDs, owners, unassigned ambiguous detail | PASS (JVM) | Probe P13 (`act_1..act_4` stable; hospital workplace unassigned); `WeekTest`, `WeekProofTest`, `WeekLegacy.project/materialize/prepareForSave`; second save identical |
| AD4-02 | Edit one of two similarly named jobs, detach hours, remove last activity, export/re-import, no archived resurrection | PASS (JVM/source) | `WeekChangeTest` identical titles/separate activity IDs; `WeekTypeChangeTest` id kept/stays/reassign/linked hours/Undo; `WeekRemovalTest` remove/detach/empty week/export; P13 empty/export no leak |
| AD4-03 | `WeekEditor` versus `WeekEdit`/`WeekLegacy` wiring | MISSING | `WeekEditor` uses persistent activity IDs, remove/type/undo/sides/promote/custom; no control to create/relink a `WeekLinks` routine link; no UI button for `WeekEdit.markPast`; D15 covers missing routine UI |
| AD4-04 | Authored/automatic legacy interest frequency controls; old `sometimes` = Often (legacy) | PASS (JVM/source) | `OptionDetailsTest` all base interests/legacy depth IDs/frequency change/deselect/specific details; `StableOptionPicker` frequency chips + legacy note (`278-301`); `OptionInterest` legacy resolver |
| AD4-05 | Optional filters, hidden selection recovery, runtime eligibility changes | PASS (JVM/source) | `PickerVisitTest` hard age rule + Needs review selected detail; `OptionSearch` eligibility; `StableOptionPicker` hidden legacy only when selected; `withNewEligible` appends without moving visible IDs |
| AD4-06 | Facts/WeekFacts into Profile, SuggestContext, SelectiveContext early branches, Scout, pictures, export with distinct markers | PASS (JVM/source; D4/D14 tracked separately) | `EffectiveFactsTest` picked-only/stale/notes/legacy/early branches/profile hash/structural; `ExperienceJourneyTest` J1/J8/A6.1; `LinkSnapshotTest.facts…`; source `Facts.kt` consumers; **contradiction active D4**, stale notes D14 |
| AD4-07 | Empty `bibleEdits` cannot bypass review; structural diffs independent; conflict recovery when analysis fails | **FAIL** | D3 (structural edits bypass review); `Evolution.structuralChanges` dead; generic draft conflict tests pass (`EffectiveFactsTest.draftApplyRechecks…`), `WhoTheyAreScreen` failed-analysis preview/Retry exists |
| AD4-08 | Two editors modifying different leaves then same leaf; preserve unrelated changes | PASS (JVM) | `EffectiveFactsTest.draftApplyRechecksTheLatestSavedState…` unrelated city change survives, conflicting field requires review; `WhoTheyAreScreen` base guard refuses stale save |
| AD4-09 | `Facts.notes`/stale draft semantics; archived note excluded from active facts | FAIL | Archived/removed picks excluded from active facts (`Facts.keepAsOwnWords`, `archiveNote`; `WeekTest` archive never reaches facts); **stale generated prose returned by `Facts.notes` D14 (P15)** |

### AD5 · Actual timetable

| ID | Check | Verdict | Evidence / observed |
|---|---|---|---|
| AD5-01 | UI can create/assign/clear named activity blocks, activity grouping, Add hours/Varies/No fixed hours/Regular commitment Assign/Clear, draft-only until Save | **MISSING** | D15; `LifeScreen.kt:197-273`, `WeekEditor.kt:390-408`; core APIs exist but no UI controls |
| AD5-02 | Mon/Wed 10–12 study, Sat 08–14 away, no commute, end-exclusive, no Sunday job; liveState/fallback agree | PASS (JVM) | `TimetableClockTest.miraStudies…`, `overnightShift…`, `theFallbackReads…`; probe P11 busy blocks |
| AD5-03 | Fri 22–Sat 02 shift + Sat 03–10 sleep + Sun crossing + Monday tail; adjacent endpoints; one-minute clash; equal/invalid named | PASS (JVM) | `TimetableClockTest` SH-01…, `equalEndpoints…`, `replanning…`; `RoutineCheck` used by `planUsualHours`/`BlockSheet` |
| AD5-04 | Display, liveState, fallback, due time, outreach; clear all hours, restart/replan | PASS (JVM/source); UI BLOCKED | live/fallback/due tests; `LifeEngine.replanFrom`; clear/replan UI not device-run; D15 UI missing; `Outreach.gate` uses `liveState` and J6 checked wait/null |
| AD5-05 | Illness during in-person shift; trip exceptions; generated filler painting over protected commitments; jitter on explicit hours; timezone change with cached plans; removal after opening drafted | PASS (JVM/source) | `Round4GapClosureTest.illness…` (resting/unavailable, next shift preserved), `savedBlocks…` (zero jitter/owner protection), `timeZoneChange…`; `ExperienceJourneyTest` J6 trip/removal (wait→null, old plan preserved); delivered opening never resent after replan asserted in J4/J5/J6 source |
| AD5-06 | Re-evaluate relaxed `SimulationHarnessTest` waking-block floor against busy and empty weeks | PASS observation / Codex confirm | Probe P11: busy Wed/Sat each 3 waking blocks [free, work, free], deliberately empty day 1 [free]; floor `1..10` does not hide busy occupied periods, but the test file header says review models must not edit it and the relaxation is in committed history — Codex should confirm the fixture change |
| AD5-07 | Device/emulator timetable and routine UI behavior | BLOCKED | No emulator/device; decisive follow-up: run the student/café build through real UI at 0/150 picks and check controls/replan/restart |

### AD6 · Conversations over time

| ID | Check | Verdict | Evidence / observed |
|---|---|---|---|
| AD6-01 | Friday “how was the review?”: studio project + Friday thread, no grade/owner interview; dinner excludes biography; “my interview” reaches owner’s loop | PASS (JVM) | `ExperienceJourneyTest.j1…` asserts captured pre-fake prompt markers; provider deltas 1 read + 1 compose; excluded ids `appearance:0`, `biography:0`; no invented outcome |
| AD6-02 | Saturday three quick texts, quote target, reaction identity/order, away delay, Get reply now Responding/idempotent, link strip | PASS (JVM) | `j2…`; `replying()` during compose, forced skip timing only, reaction/quote identities, unapproved link stripped; existing `ForcedReplyReliabilityTest`/`RetryNewMessageTest`/`MessageRevisionTest` cover revised/link/empty reply checks |
| AD6-03 | Interruptions I-01…I-06: after user persist, force marker, provider start, first bubble, durable reply, second incoming; provider deltas/charges/IDs | PASS (JVM, I-04 atomic interpretation) | `j3_stops…`, `j3_secondMessage…`, `j3_atomic…`; I-04 multi-bubble transaction cannot expose half reply; I-05 recovery 0 calls/unchanged counts; I-06 second message keeps own turn; handoff records I-04 interpretation |
| AD6-04 | Sunday “Actually it’s Tuesday”: move loop/follow-up/opening, retitle, no Monday reminder, Friday critique untouched, closed loop drop, quiet 0 calls | PASS (JVM) | `j4_sunday…`, `j4_closing…`; opening moved/title/why/followUpId, Monday gate empty, Tuesday delivery; `Outreach.onLoopChanged`; **L-04 MemoryKeeper capture record not asserted → UNCERTAIN** |
| AD6-05 | Tuesday active exchange yields written-ahead opening; quiet/daily limit/catch-up explanations; missed openings expire without flood | PASS (JVM) | `j5_tuesday…`; opening moved past conversation, quiet/limit names, one catch-up and two stale drops; prep ledger expected `dropped` while brief says yield; moved-later accepted, Codex confirm interpretation |
| AD6-06 | Remove Saturday shift/temporary move: today/future/outreach/diary/people/threads; past historical; big move waits approval | PASS (JVM) | `j6_removing…`, `j6_temporaryMove…`; liveState FREE after removal, gate null, old plan/diary kept, Monday plan invalidated, trip WITH_PEOPLE, family/Dev reachable, pending big move not applied |
| AD6-07 | Switch relationship kind, closeness fixed, register/prompt controls, correction, friction, Undo skips later manual changes | PASS (JVM) | `j7…`; bond/stage identical, partner register differs, message length/boundaries/tag override present, correction supersedes old biography, friction gate, Undo skips `work` only |
| AD6-08 | Photograph after hair change: both paths, one request/two takes, price stop, privacy canaries | PASS (JVM) | `j8_photograph…`, `j8_pictureSettings…`; chat/profile prompt and generated prompt contain new hair, exclude old hair/private canaries; two models/one distinct prompt; $0.05 stop/usable take; stored-prompt outdated test `Round4GapClosureTest`; device picture UI BLOCKED |
| AD6-09 | Off web/background, key error naming service, recent calls, restore old grant, behaviour update/rollback ids/unknowns | PASS (JVM/source) | `j9_disabled…`, `j9_restore…`; disabled scout/outreach/bridge no calls; 401 messages name OpenRouter/DeepSeek separately; costs record failures; update/rollback preserve selected/unknown picks; app workers/KeyVault real device BLOCKED |
| AD6-10 | A6.1 change-one-input matrix (question→interview, shift→flexible, friend→partner, privacy photo, selective off) | PASS (JVM) | `j1` second phase, `j7`, `j8`, `a61_selectiveOff…`, `a61_replacing…` (remaining matrix in file passed in full suite); captured prompts asserted before fake answers |
| AD6-11 | Phone check: entry → three details → chat → edit, compact/large font/keyboard, rotation, TalkBack, Back, reachable actions | BLOCKED | No emulator/device; source gaps D8/D15/D18 noted; decisive follow-up on named device/emulator |
| AD6-12 | MemoryKeeper capture/nightly provider deltas (prep G4) | UNCERTAIN | Journeys make no capture/nightly calls; handoff records unaccounted; decisive follow-up add fake-provider deltas for capture/nightly and verify correction record |

### AD7 · Controls and device evidence

| ID | Check | Verdict | Evidence / observed |
|---|---|---|---|
| AD7-01 | Both image paths capture sanitized prompts after appearance change; two takes; $0.05 stop; no stale/unrelated details | PASS (JVM) | `ExperienceJourneyTest.j8_photograph…`, `j8_pictureSettings…`, `Round4GapClosureTest.imagePrompt…`, `PicturePrivacyTest`/`PictureTakesTest`/`PictureMomentsTest`; device PicturesScreen BLOCKED |
| AD7-02 | Disabled web/images/outreach at execution time; queued jobs after revocation | PASS (JVM/source) / device BLOCKED | `j9_disabled…` web/outreach/bridge no calls; `ImageMaker` off no call; Scout `available()` checks `settings.web` and key; workers gate `backgroundAllowed`; real WorkManager after setting revocation BLOCKED |
| AD7-03 | Existing credentials after restore; memory delete; behaviour update rollback | PASS (JVM/source) | Keys excluded from backup (`Backup.write`); `j9_restore…` update/rollback; `MemoryTest` deletion; `SyncRepairTest`/`OptionDetailsTest` malformed rejection; device keystore restore BLOCKED |
| AD7-04 | Malformed catalogue cannot replace working set | PASS (JVM) | `SyncRepairTest.syncRefusesMalformed…`; `OptionDetailsTest.syncValidatesTheAtomicActiveCatalogueSet…`; `BehaviourSync.validate` checks parse/field/active ids/fallback before switch, marks bad and keeps active |
| AD7-05 | Entry → three details → chat → edit at large font/keyboard, rotation, TalkBack, Back; exact unreachable actions | BLOCKED (source gaps known) | No device/emulator; source-level missing actions: activity/routine link/create named blocks (D15), mark-past UI (AD4-03), rotation retention (D8), scroll restore (D18); decisive follow-up named device/emulator + TalkBack walkthrough |

### AD8 · Forward link (sender)

| ID | Check | Verdict | Evidence / observed |
|---|---|---|---|
| AD8-01 | Manifest/provider/peer component/signer/UID/grant flags | PASS (source) / device BLOCKED | `AndroidManifest.xml` provider `exported=false`, `grantUriPermissions=true`, transient exported receiver; `LinkV2` exact peer constants; `LinkV2Provider.openFile` package/UID/signer/live-grant/attempt/expiry checks; no emulator/real caller → BLOCKED |
| AD8-02 | Allow/Off, grant lifetime, immediate Off, attempt cleanup, late result, re-enable/sequence/person UUID | PASS (JVM/source); stream race UNCERTAIN | `LinkForwardTest` F06/F09, P3/restore; `setAllowed` revokes/invalidates/staging; late results ignored; **stream revocation race UNCERTAIN**, device BLOCKED |
| AD8-03 | F01–F10 status/result/identity/revocation/duplicate outcomes | PASS (JVM) | `LinkForwardTest` all F01–F10 + PARTIAL; `LinkV2.parseResult` strict pairing; `LinkSender.recordResult` only current attempt/grant; `LinkWireTest` status pairs |
| AD8-04 | Body bytes exclude hidden/future/deleted/draft markers; edited source | FAIL | P9 excludes `FUTURE-MARKER`, `DELETED-MARKER`, `NOTICE-MARKER`, `chat.unsent_draft`; f10 excludes system/reaction/image/future; **edited older visible message restored from stale bytes D2/P5** |
| AD8-05 | 4,097-char field, 300 KiB multilingual history, oversized skipped row then small row, exact 16 MiB + one | PASS (JVM) | `LinkSnapshotTest.typedWeek…` 4097 no forward cap; P9 377,536-byte multilingual; `capacitySkipsALargeRow…`; P8 exact `16777216` accepted, +1 `TooLarge` |
| AD8-06 | Counts/omissions/PARTIAL; consistent snapshot during concurrent history changes | UNCERTAIN (churn sub-case); counts PASS (JVM) | `LinkForwardTest.partial…`, f10; P9; `LinkSnapshot.build` rev0/rev1 retry 4× then `TooLarge`; continuous-change behaviour not probed; `moreMemories`/`moreMessages` count eligible damaged rows once |
| AD8-07 | Missing result vs valid PARTIAL; retry with same bytes/transfer | FAIL | `LinkWireTest` missing/invalid/negative omitted Unknown, accepted PARTIAL; `LinkForwardTest.f02` exact retry; **source edit retry stale D2**, **TooLarge token rotation D5** |
| AD8-08 | Real two-app/release pairing, URI grant/stream revocation, provider vendor | **BLOCKED** | No Companion 2 installation/device/emulator; decisive follow-up isolated non-shipping pair with trusted/untrusted caller, signer pin, exact component, grant expiry/revocation, late callbacks |

### AD9 · Approved return (recipient)

| ID | Check | Verdict | Evidence / observed |
|---|---|---|---|
| AD9-01 | R01–R10 under active/stale/restored/revoked grants | PASS (JVM InMemory) / SQLite BLOCKED | `LinkReturnTest` R01–R10, `Entry.onRestoredInstallation` restored OFF; `LinkReturn.apply` receipt-before-freshness/BUSY/base/tokens; no real `SqliteStore` restart test → BLOCKED |
| AD9-02 | e4 subset shapes/empty-memory/note/voice change | PASS (JVM) | `LinkReturnTest.exactApprovalSubsetFixtureBitsA_B_M_R` (1010/1111/kind, includes `add_interests` e4), P10 memory-only/note-only/voice, r09 memory alone valid; 0000 invalid |
| AD9-03 | Unknown keys, duplicate ops, 280/281 UTF-16, 32 KiB+1, controls/surrogates | FAIL | `LinkWireTest` unknown/duplicate/limits/32 KiB exact+1, `LinkReturnTest.memoryLimit…`; **lone surrogate in String extra accepted D11/P7**; no probe for C1 controls (low suspicion) |
| AD9-04 | Failure between memory and note; rollback/retry; exact replay unchanged | PASS (JVM InMemory) / SQLite BLOCKED | `LinkReturnTest.r08Failure…`, `r08Crash…` (wrapping store); real SQLite transaction/row counts BLOCKED; strict return parser rejects duplicates/unknown |
| AD9-05 | Edit memory + emoji rate, Undo, replay exact bytes; newer edits survive; old items stay undone | PASS (JVM) | `LinkReturnTest.workedUndo…`, `conditionalUndo…`, `forgottenMemory…`; receipt retained; replay UNCHANGED; local emoji change preserved while voice note restored |
| AD9-06 | Supplemental details editable/removable/exported/conditional Undo; ID uniqueness | FAIL | `LinkReturnTest.supplemental…`, `forgottenMemory…`, `Facts`/export test PASS; **import ID collision D12/P14** |
| AD9-07 | Receiver performs no AI work/opens no second approval; atomic one History entry | PASS (JVM/source) | `LinkReturnTest.r01` asserts `client.calls=0`, drafts empty, one `From Companion 2` History entry, no cardPatch/generic undo; `ReceiveChangesV2Activity` no UI/notification/chat/provider call; postCommit only `life.replanFrom` |
| AD9-08 | `ReceiveChangesV2Activity` caller/signer/launched UID, transient/content-free, SQLite reopen/row counts/receipts | BLOCKED (receiver)/PASS source static | Source checks package/signer/API34 launched UID and status-only result; no Android instrumentation/device; decisive follow-up trusted/untrusted Activity + `SqliteStore` reopen and row-count fixture |

## Files inspected

- **Briefs/handoffs (read-only):** `docs/round-4/audit-deepseek.md`, `audit-mistral.md`, `plan.md`, `deepseek-prompt.md`, `a1-entry.md`–`a8-apply.md`, `link-v2.md`, `link-cases.md`, `week-content.md`, `implementation-handoff.md`, `progress.md`, `prep/A6-ledger.tsv`, `prep/A6-journeys.tsv`.
- **Core source:** `Entry.kt`, `FirstRun.kt`, `RestoreRecovery.kt`, `BackgroundJobs.kt`, `Store.kt`, `DraftWriter.kt`, `Engine.kt`, `Evolution.kt`, `Facts.kt`, `Week.kt`, `WeekContent.kt`, `WeekLegacy.kt`, `WeekEdit.kt`, `WeekFacts.kt`, `WeekSearch.kt`, `OptionCatalog.kt`, `OptionRules.kt`, `OptionSearch.kt`, `PickerVisit.kt`, `PickerActions.kt`, `Tags.kt`, `TagPick.kt`, `TagEffects.kt`, `Model.kt`, `Profile.kt`, `SuggestContext.kt`, `SelectiveContext.kt`, `AppearanceSheet.kt`, `ImageGen.kt`, `Scout.kt`, `Outreach.kt`, `LifeEngine.kt`, `Timing.kt`, `Data.kt`, `CardImport.kt`, `CardMigration.kt`, `MemoryKeeper.kt`, `HistoryText.kt`, `SettingsText.kt`, `Shaping.kt`, `UsNotes.kt`, `LinkV2.kt`, `LinkJson.kt`, `LinkState.kt`, `LinkCapabilities.kt`, `LinkSnapshot.kt`, `LinkSender.kt`, `LinkReturn.kt`, `Sync.kt`, `CompanionShare.kt`, `KeyCheckText.kt`, `OpenRouter.kt` (key-check/reading), `Testing.kt`/`Clock.kt` (helpers), plus the relevant tests listed in the tables.
- **Android/app:** `AndroidManifest.xml`, `app/build.gradle.kts`, `MainActivity.kt`, `CompanionApp.kt`, `Backup.kt`, `SqliteStore.kt`, `KeyVault.kt`, `BackgroundJobs.kt` (core), `ExchangeScheduler.kt`, `MemoryScheduler.kt`, `OutreachAlarm.kt`, `share/{LinkV2Provider.kt,ReceiveChangesV2Activity.kt,ShareAndroid.kt}`, `ui/{Root.kt,RecoveryScreen.kt,FirstRunScreen.kt,ChatScreen.kt,Common.kt,OptionPicker.kt,StableOptionPicker.kt,CharacterParts.kt,WhoTheyAreScreen.kt,WeekEditor.kt,LifeScreen.kt,ModelPages.kt,ShareScreen.kt,DataScreen.kt,AdditionalDetailsUi.kt,ClosenessScreen.kt,TheirPageScreen.kt,ShapingScreens.kt,GrowthScreens.kt}`.
- **Tests read/used:** `EntryTest`, `EntryReviewTest`, `FirstRunTest`, `FinishTest`, `CardMigrationTest`, `RestoreRecoveryTest`, `BackgroundJobsTest`, `PickerVisitTest`, `PickerActionsTest`, `TagApplyTest`, `TagEffectSequenceTest`, `TagEffectsTest`, `Round4GapClosureTest`, `Week*Test` (`WeekTest`, `WeekProofTest`, `WeekEditTest`, `WeekChangeTest`, `WeekTypeChangeTest`, `WeekRemovalTest`, `WeekSidesTest`, `WeekSearchTest`, `WeekContentTest`), `EffectiveFactsTest`, `OptionDetailsTest`, `OptionCatalogTest`, `OptionQualityRepairTest`, `SyncRepairTest`, `TimetableClockTest`, `SimulationHarnessTest`, `ExperienceJourneyTest`, `LinkForwardTest`, `LinkSnapshotTest`, `LinkWireTest`, `LinkReturnTest`, `CardImportTest`, `ProfileFactsInReplyTest`, `ScoutTest`, `CompanionShareTest`; plus disposable `AuditProbeTest` in the temp copy only.

## Overall verdict and handoff

- **Baseline is healthy:** full core suite (847 tests, 0 failures/errors, one deliberate live-probe skip) and offline debug APK build pass; `UpdateServerTest` passes with prerequisites present.
- **Local implementation is broad and mostly test-backed**, especially Week legacy/facts, option rules, tag provenance, timetable clock, journey prompts, link wire/return/undo, and controlled prompt privacy.
- **Nine reproducible probe failures and several source-level gaps remain**; the highest-impact repairs for Codex are D1 (unreadable card provider calls), D2 (stale retry disclosure), D3 (structural edit review bypass), D4 (conflicting active facts), D5 (token rotation on refusal), D6 (unverifiable restore dead-end), and D7 (key replacement loses working key). D15 is a missing primary A5b UI flow.
- **Unavailable evidence is not counted as passed:** emulator performance, device UI/rotation/TalkBack/keyboard, real SQLite restore/replay, real provider/WorkManager/Alarm behavior, release pairing/caller signer checks, and real two-app exchange are `BLOCKED` above with decisive follow-ups.
- **No repair was attempted.** The implementation and dirty tree are preserved; this report stops here for Codex to consolidate with Mistral’s audit and plan repairs.


















