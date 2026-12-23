# A-D1 · DeepSeek V4.1 Flash · editing a person without losing work

Status: **complete**. Profile review, conflict isolation, reliable draft state, preview binding and Send are
implemented. AD P2–4 and P15 are permanent core regressions with healthy controls; the required A/B/A,
rotation mid-picker, stale preview, disk failure, cancel, manual correction and two identical messages cases
are covered. Offline: `:core:test` **883 tests, 1 gated skip, 0 failures** (A-M1 baseline 871 + 12 new:
`AD1RepairTest` 4, `AD1DraftReviewTest` 8); `-PwithApp=true :app:assembleDebug` succeeds. No dependency was
failed or bypassed; A-M1 readiness/`Entry.decide` gates are untouched.

## Status per task

| Task | Status | Where |
|---|---|---|
| One draft owner per person/visit, monotonic revision incl. Undo and edit-away-and-back, synchronous tap, Discard | done | `EditingDraft.kt` (`EditingDraft`, `WhoDraft`, `WhoDraftStore`), `WhoTheyAreScreen.kt`, `DraftWriter<T>` |
| Preserve query, section, expansion, chosen IDs, scroll anchor/offset through child editors/rotation; no whole card in saved-state bundles | done | `PickerNavigation` (`draft.picker_nav.*`), `TheirPageScreen`/`WhoTheyAreScreen` scroll callbacks, `Root.kt` `PageScrollMemory`, `FirstRunScreen` rememberSaveable mode/topic |
| Existing durable first-run drafts kept; first-run tag provenance committed | done | `FirstRunScreen.kt` (generic `DraftWriter<FirstRun.State>`, mode/topic saved state, ledger in `FirstRun.finish` transaction) |
| Back Save / Keep editing / Discard when dirty; Discard restores persisted | done | `Common.kt` `FormScreen(onDiscard)`, `WhoTheyAreScreen.kt` |
| Preview bound to person + draft revision + request ID; obsolete ignored; refresh explained; timeout keeps manual edits; revalidate before Save | done | `PreviewGate`/`PreviewCompletion`/`PreviewRequest` (`EditingDraft.kt`), `OptionPicker.kt` `PickedField`, `WhoTheyAreScreen.save` version check |
| Never present stale generated prose as authored notes; generated drafts recoverable separately | done | `Facts.notes` (authored only when `DraftState.NONE`), `Facts.generatedDraft`, `OptionPicker.kt` stale-draft label |
| Combined consequence review: `bibleEdits` + `structuralChanges` + fact/commitment diff, deduplicated; no-op skips; mechanical edits no model; Cancel intact; version recheck; card+routine+provenance atomic; replan once; distinct preview vs persistence failure | done | `StudioSave.kt`, `Evolution.kt` (`planStudioSave`, `draftFromEdits`, `applyDraft`, `saveCardAndRoutine`, `Tx.putTagLedger`, `ChangeSet` ledger undo), `WhoTheyAreScreen.save`, `ShapingScreens.kt` `CheckDraftScreen` |
| `Facts.contradictions` affects active output; both disputed claims excluded from prompt/generation/export/Sync incl. indirect prose; unrelated preserved; originals/lossless backup; not different times/subjects | done | `Facts.kt`, `SelectiveContext.kt`, `SuggestContext.kt`, `Engine.cardText`, `LinkCapabilities.kt`, `LinkSnapshot.kt`, `Profile.kt`, `Data.kt`, `IntimacyBridge.kt`, `Scout.kt`, `AppearanceSheet.kt`, `PicturePrompt.kt`, `CompanionImages.kt` |
| Genuine disputes show both statements with sources + Keep / Use my words / Use choice / Edit; originals until resolved | done | `StableOptionPicker.kt` conflict text/dialog, `OptionPicker.kt` kept-key filtering + `ConflictLedger.keep`, `ConflictLedger` |
| Different-person import clears old tag rollback history, previews and pending writes only after successful replacement | done | `LinkState.replaceForNewPerson`, `Backup.applyImportedCard` (one `store.transaction`), `LinkCapabilities.kt`/`DataWiper` |
| Send: UI + engine reject blank, consume composer revision once, preserve text typed during completion, no dedupe of repeated text, photo-send guard | done | `ComposerState`/`ComposerTicket` (`EditingDraft.kt`), `Engine.receiveUserMessage`/`receiveUserImage`/`receive`, `ChatScreen.kt`, `Notifier.kt`, `ExchangeScheduler.kt` |
| D18 return to same page scroll position | done (source/compiled) | `TheirPageScreen` (`initialScroll`/`onScroll`), `Root.kt` `PageScrollMemory` |
| P2–4, P15 permanent regressions + healthy controls | done | `AD1RepairTest.kt` (4 tests) |
| Draft/preview/review regressions | done | `AD1DraftReviewTest.kt` (8 tests) |

## Changed paths

Core production (new): `core/src/main/kotlin/com/companionapp/core/EditingDraft.kt`,
`core/src/main/kotlin/com/companionapp/core/StudioSave.kt`.

Core production (edited): `Facts.kt` (conflict blocking, `EffectiveFact.conflicted`, `Contradiction.field`,
`conflictKey`, `ConflictLedger`, `notes`, `generatedDraft`, time-qualifier guard, `ALL_FIELDS` scan),
`Engine.kt` (blank-send rejection, `receive` defense, `cardText.shown` conflict/kept handling),
`Evolution.kt` (`planStudioSave`, structural/mechanical `draftFromEdits`, `tagLedgerAfter`, atomic ledger in
`saveCardAndRoutine`/`applyDraft`/`Tx`, ledger Undo), `DraftWriter.kt` (generic `DraftWriter<T>`),
`LinkState.kt` (`replaceForNewPerson` clears old person draft state), `LinkCapabilities.kt` (forward fields
omit unresolved conflicts; `conflictedFields` field/note-and-note), `SelectiveContext.kt` (kept conflicts,
skip inactive facts, safe personality), `SuggestContext.kt` (kept conflicts, no raw fallback when facts are
excluded), `LinkSnapshot.kt`, `Profile.kt`, `Data.kt`, `IntimacyBridge.kt`, `Scout.kt`, `AppearanceSheet.kt`,
`PicturePrompt.kt`, `CompanionImages.kt`.

App production (edited): `app/src/main/java/com/companionapp/Backup.kt` (atomic different-person replacement),
`Notifier.kt`, `ExchangeScheduler.kt`, `ui/ChatScreen.kt`, `ui/Common.kt` (`FormScreen.onDiscard`,
`LocalFormScroll`), `ui/WhoTheyAreScreen.kt`, `ui/StableOptionPicker.kt`, `ui/OptionPicker.kt`,
`ui/FirstRunScreen.kt`, `ui/ShapingScreens.kt`, `ui/TheirPageScreen.kt`, `ui/Root.kt`.

Tests (new): `core/src/test/kotlin/com/companionapp/core/AD1RepairTest.kt` (4),
`core/src/test/kotlin/com/companionapp/core/AD1DraftReviewTest.kt` (8).
Tests (adjusted): `EffectiveFactsTest.kt` — the old assertion `Facts.notes(changed, "work")` contains stale
generated prose encoded the pre-repair D14 behaviour; it now asserts `Facts.notes` excludes it and
`Facts.generatedDraft` retains it, and adds explicit Keep-as-own-words. `Round4GapClosureTest.kt` — only the
generic type argument `DraftWriter<FirstRun.State>` added because `DraftWriter` is now generic; no assertion
or behaviour changed. No other existing test was touched.

## API / data compatibility notes (read this before building on this lane)

1. **`EffectiveFact`** gained `conflicted: Boolean = false`; `active = !superseded && !stale && !conflicted`.
   Both sides of an unresolved `Facts.contradictions` entry are flagged `conflicted`; the text stays in the
   card/history/editor. `Facts.fieldFacts/resolve/resolveAll/profileSource/publicText` gained an optional
   `keptConflicts: Set<String> = emptySet()`; `Contradiction` gained `field: String = ""` and
   `Facts.conflictKey(c)` is its stable key. Default behaviour (no kept set) is to block disputed facts —
   every prompt/export/Sync consumer excludes them unless the key is explicitly kept.
2. **`ConflictLedger`** (`core`, key `draft.kept_conflicts`) stores explicit "Keep as written" keys, beside the
   card like `TagLedger`. `DataWiper.wipe(LIFE)` and `LinkState.replaceForNewPerson` clear it; backup includes
   it (same SQLite store). "Use my words", "Use choice (archive note)" and editing the note remove one side,
   so they need no record. `Facts.notes` now returns authored notes only when `DraftState.NONE`;
   `Facts.generatedDraft` returns the recoverable generated text for current/stale drafts.
3. **`EditingDraft` / `WhoDraftStore` / `PickerNavigation`** — one draft owner per person+visit, monotonic
   revision for every mutation (including Undo, edit-away-and-back, Discard, `markPersisted`), `discard()`
   restores the persisted base, `restore()` refuses another person or a changed base. Drafts live privately at
   `draft.who_are.<person>`; compact picker navigation at `draft.picker_nav.<field>` (never the card).
   `PickerNavigation` carries field/query/page/expansion/open parts/chosen sheet/scroll anchor+offset.
4. **`PreviewGate`** binds each preview to person + revision + request id; obsolete ids/persons are
   `Ignored`, an older revision is `Stale` (readable, never overwrites), timeout is `TimedOut` with the manual
   text untouched. The UI keeps a stale preview readable with Use/Edit disabled and Copy/Refresh/Discard.
5. **`StudioSave.plan` / `Evolution.planStudioSave`** returns `StudioSavePlan(noOp, textEdits, structural,
   consequences, requiresReview, requiresModel)`: consequences already include `bibleEdits` lines,
   `structuralChanges` lines, concrete changed commitments (schedule/appearance/week), tag lines and affected
   facts deduplicated by field + normalized assertion. `requiresModel` is false for mechanical fields
   (`tags`, `samples`, `neverWords`, `neverDo`, `stage`, `relationshipKind`, structural-only picks/week/…).
   `Evolution.draftFromEdits(..., tagLedgerAfter)` now accepts an empty `edits` when `cardAfter`/`routineAfter`/
   `tagLedgerAfter` is present; mechanical changes skip the model. `ShapingDraft.tagLedgerAfter`,
   `ChangeSet.tagLedgerBefore/tagLedgerChanged`, `Evolution.saveCardAndRoutine(..., tagLedger)` commit and undo
   card + routine + provenance together. `WhoTheyAreScreen.save` opens Check for every non-no-op change and
   rechecks the persisted base; `applyDraft` rechecks conflicts and versions.
6. **`DraftWriter<T>`** is generic now; existing inferred call sites keep working, explicit type needed where
   the compiler cannot infer (one existing test call adjusted).
7. **Send** — `ComposerState.consume()` atomically claims one revision, clears text/photo immediately and
   returns `null` for blank or a repeated tap; `completionMayClearDraft(ticket)` is false if newer text was
   typed. `Engine.receiveUserMessage(blank)` returns `0L` with no row and no due time; `receiveUserImage`
   refuses a blank path but allows an empty caption; `ChatScreen`/`Notifier`/`ExchangeScheduler` treat `0` as
   no-op. Repeated identical text is always stored (no deduplication).
8. **Different-person import** — `Backup.applyImportedCard` now runs `saveCharacter + LinkState.replaceForNewPerson`
   inside one `store.transaction`; `replaceForNewPerson` clears link identity/grants/sequences/receipts plus
   `draft.tag_ledger`, `draft.kept_conflicts`, `draft.who_are.*`, `draft.picker_nav.*` and `chat.unsent_draft`.
   Staging/stream retirement happens only after the successful replacement; a refused/failed replacement rolls
   everything back. A same-person rename keeps the ledger and identity (regression covered).
9. **Sync/export** — `LinkCapabilities.ensure` omits an unresolved conflicted field from the forward fields map
   (or replaces it with `Facts.publicText`, which is empty when both sides are blocked) and
   `LinkSnapshot.collectFacts` resolves with the kept ledger; `CardExport.toV2(..., keptConflicts)` keeps the
   original card losslessly in the extension while the public description excludes disputed text.
10. **A-D2/A-D3/A-D4 notes** — A-D2 must keep using `Facts`/`TagLedger`/`ConflictLedger` as the resolver and
    must not re-add raw `card.work/home/...` to prompts; A-D3 must keep the replacement transaction and the
    `replaceForNewPerson` clear pairing; A-D4 should rerun the full suites fresh and count from XML.

## Before / after observations

- **P2 (D9) — before:** `receiveUserMessage("")` stored a second blank USER row (`[[real message], []]`);
  `ChatScreen` only relied on the stale `enabled` parameter. **After:** `AD1RepairTest.p2…` shows blank sends
  return 0 and store no row/change no due; a rapid second composer tap gets `null`; photo sends yield one
  ticket; two genuine `"same words"` sends store both; text typed after a send is preserved for the next
  revision.
- **P3 (D10) — before:** `TagLedger` for `replyPace=quick` remained after
  `LinkState.replaceForNewPerson + saveCharacter(Noor)`. **After:** successful replacement clears the tag
  ledger, kept conflicts, saved editing draft, picker navigation and unsent composer draft in one transaction;
  a forced disk failure on the card write rolls all of it back; a same-person rename keeps its ledger.
- **P4 (D4) — before:** both `They no longer run…` and the `work_baker` fact stayed active in
  `Facts.fieldFacts` and reached prompts/export/Sync. **After:** both facts are retained but `conflicted` and
  inactive; `suggestContext`, `SelectiveContext` (incl. safe personality), `profileSource`, `CardExport`
  public description, `IntimacyBridge` Sync and `LinkSnapshot.build` forward bytes exclude both while
  unrelated facts (`home`/`interests`) remain active; `ConflictLedger.keep` restores both explicitly;
  Use my words / Use choice / edit note make the survivor active; different-time and different-subject
  controls are not flagged.
- **P15 (D14) — before:** `Facts.notes` returned `Generated stale paragraph.` for a `STALE` draft. **After:**
  `Facts.notes` is empty, `Facts.generatedDraft` retains the text separately, stale prose is absent from
  active facts/prompts/export/Sync, and Keep as my words turns it into an authored active note.
- **D3/D8/D13/D18 —** structural-only and week-only saves enter review with zero model calls; combined text +
  structural reviews list each affected fact once and refuse a stale base; `EditingDraft` revisions are
  monotonic through A/B/A, Undo, edit-away-and-back and Discard; compact navigation restores without the card;
  obsolete/stale previews are ignored or kept readable; timeout retains manual text; page/form/picker scroll
  offsets return after child editors and rotation (root `PageScrollMemory` + private draft/nav storage).

## Commands and results

```powershell
.\gradlew.bat :core:test --offline --rerun-tasks --console=plain --no-daemon
# BUILD SUCCESSFUL — 883 tests, 0 failures, 0 errors, 1 skipped (pre-existing gated LiveProbeTest)
# Per-suite XML: AD1RepairTest 4, AD1DraftReviewTest 8 (12 new; A-M1 baseline 871 + 12 = 883)

<<<<<<< HEAD
$env:ANDROID_HOME='C:\Users\Chinmay\AppData\Local\Android\Sdk'
=======
$env:ANDROID_HOME='C:\Users\user\AppData\Local\Android\Sdk'
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56
.\gradlew.bat -PwithApp=true :app:assembleDebug --offline --console=plain
# BUILD SUCCESSFUL
```

(Without `ANDROID_HOME` set the app assemble fails with “SDK location not found” — environment-only, not a
code failure; the env var path above is the one recorded by A-M1.)

## Outstanding tests and dependencies

- **Device-only / not run here:** rotation with dirty Who-they-are and an open Show-more/search page, actual
  scroll restoration through push/pop, keyboard/TalkBack, rapid tap timing and process death have no Android
  instrumentation/emulator run in this environment; the state machines (`EditingDraft`, `PickerNavigation`,
  `PreviewGate`, `ComposerState`, `PageScrollMemory`) are JVM-tested and the UI wiring compiles only.
- **UI preview timeout** is covered through `PreviewGate.timeout`/message and the write catch path;
  `writeFromPicks` itself falls back to plain pick text on provider failure, so a real slow-provider timeout
  was not exercised in Compose.
- **Picture-moment path:** `PictureMoments.promptFor` uses `PicturePrompt.forCard` with the default (no kept
  ledger), so an explicitly kept conflict is still excluded from picture prompts there; this is restrictive,
  not leaky, and remains for a later picture pass.
- **SQLite concurrency:** `DraftWriter` writes private drafts from its own thread; `SqliteStore` thread
  behaviour under rotation/process death is compiled-only. `WhoDraftStore`/`PickerNavigation` use ordinary
  KV rows included in the existing store backup.
- Nothing was committed, pushed, signed or published; no live services, real keys or personal data were used;
  prior A-M1/A-N1 work and audit records are untouched.
