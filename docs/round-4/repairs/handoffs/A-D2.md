# A-D2 · DeepSeek V4.1 Flash · choosing a week to living it

Status: **complete for implemented scope**. The reviewed catalogue corrections (SHOW_FULL, LABEL, the eight
`work_job_*` SPLITs, the 30 authored legacy `interests_depth_*` meanings), the reviewed week-content
corrections, the context-sensitive week editor paths and the activity-grouped Routine and hours controls are
implemented. Core: `:core:test --offline --rerun-tasks` **896 tests, 0 failures, 0 errors, 1 skipped**
(pre-existing gated `LiveProbeTest`; A-D1 baseline 883 + 13 new: `AD2EditorialTest` 4,
`AD2EditorialCasesTest` 5, `AD2RoutineDraftTest` 4). App: `-PwithApp=true :app:assembleDebug --offline`
succeeds. Unresolved editorial cases are listed separately below. No protocol change, no weakened
safeguard, no version bump, no commit/push/sign/publish.

## Status per task

| Task | Status | Where |
|---|---|---|
| Apply verified LABEL and SHOW_FULL rows with qualifier visible before selection, including search results | done | `options_*.json` (751 `qualify:true`, 18 labels), `week_content.json` sides (16 labels + `qualify`), `WeekContent.kt`, `WeekEditor.kt` side chip qualifier |
| SPLIT requires explicit old-reader path and tested new ID | done (8 work splits + 8 week-choice splits + between-jobs) | `options_work.json`, `week_content.json`, `WeekLegacy.kt`, `WeekSearch.kt`, `WeekContent.kt` |
| Restore authored legacy meanings without displaying obsolete duplicates as new choices | done | `work_job_student` restored to `Still studying`/`They're still studying.`; 30 depth ids restored `legacy:true` verbatim from `778ac50^`; old ids hidden unless selected, still resolvable/exportable |
| Do not infer old vs new by age/date; leave REVIEW rows intact and list them | done | No age/date branch added; all 103 catalogue REVIEW, 15 week REVIEW, copy REVIEW/UNCERTAIN rows untouched and listed below |
| Old→edit unrelated field→export→import for every legacy ID | tested | `AD2EditorialTest.everyLegacyIdSurvivesOldEditUnrelatedFieldExportImport` (all 50 legacy ids) |
| Ambiguous student records use editorial rule; generated depth mappings checked | done | old `work_job_student` no longer implies college; 900 generated auto-depth mappings still resolve with old wording |
| Plain activity choices and combinations; study/course/place/feelings, paid work/workplace/feelings, care/search/volunteer/retirement/time-off questions | done/wired | `week_content.json`, `WeekActivityEditor` (optional questions, free text, Skip, Done/Edit) |
| Avoid forcing employers/invented hours; free text, Skip and visible Edit | done | `WeekEditor.kt` (`Skip for now`, `From earlier setup` legacy details with Remove, `Done`/`Edit`) |
| Selected chips stay in place with a check | done | per-visit stable option order in `WeekActivityEditor` |
| Load local catalogue once; reuse parsed data/indexes; preserve visit order; no network/provider on open/search/select | done (cached index + no-provider test; catalogue still loaded with Behaviour startup) | `WeekSearch.entriesCached`; `AD2EditorialCasesTest.zeroAnd150PickControlsMakeNoProviderCallOnOpenSearchSelect` |
| Routine grouped by stable activity ID with Add hours, Varies, No fixed hours | done | `RoutineDraft.kt`, `LifeScreen.kt` `RoutineHoursScreen` |
| Regular commitment with Assign/Clear; Clear detaches without deleting | done | `WeekLinks` (`modes`, `ownerOf`, `withoutBlock`, `unlink`, `setMode`, `remapKey`), `RoutinePlanner`, `RoutineBlockCard` |
| Varies adds no fabricated timetable | done/tested | `RoutinePlanner.setVaries` |
| Changing to No fixed hours previews affected recurring blocks (keep unlinked or remove) | done/tested | `noFixedPreview`/`applyNoFixed` + AlertDialog Keep unlinked / Remove blocks / Cancel |
| Rename preserves links; removing activity explains orphan choices and supports Undo | done/tested | links keyed by activity id; `WeekEdit.removalPreview` lines; UI Undo restores plan + routine + links + replan |
| Never map by label/list position; unlinked legacy blocks remain editable; no write until reviewed Save | done | persistent `blk_n`/`act_n` ids and key remap; unlinked group editable/assignable; draft state until Save review |
| Reuse validation, end-exclusive, overnight splitting, replanning; student/café tests; overlap/adjacent/overnight/no-fixed/illness/timing; zero provider | done | `RoutineCheck`, `LifeEngine.applySchedule`; `AD2RoutineDraftTest` + existing timetable tests preserved |
| Editorial cases, 0/150 picks controls, old search aliases, zero-provider assertion | done | `AD2EditorialCasesTest` (5), `AD2EditorialTest` (4), `AD2RoutineDraftTest` (4) |
| Copy corrections from editorial `copy.tsv` (non-REVIEW) | done | `DataScreen.kt`, `FirstRunScreen.kt`, `WhoTheyAreScreen.kt`, `StableOptionPicker.kt`, `LifeScreen.kt`, `WeekEditor.kt` |

## Changed paths (this lane)

Behaviour data:
- `behaviour/settings/options_appearance.json`, `options_biography.json`, `options_family.json`,
  `options_friends.json`, `options_home.json`, `options_interests.json`, `options_personality.json`,
  `options_values.json`, `options_work.json` — surgical patches: `qualify: true` on 751 SHOW_FULL rows;
  18 label replacements; 8 work SPLIT old ids marked `legacy:true` (+ authored `Still studying` restore)
  and 8 new ids added; 30 authored legacy interest-depth ids restored; old labels kept as `aka` aliases.
- `behaviour/settings/week_content.json` — 16 side labels + `qualify`; 8 week-choice SPLITs (old defs
  `legacy:true`, new ids added); `work_job_between_jobs` legacy + new `work_job_between_jobs_only`; eight
  `work_job_*` existing choices under their proper kinds; starter references corrected; aliases added.

Core production:
- new `core/src/main/kotlin/com/companionapp/core/RoutineDraft.kt` — `RoutineGroup`, `NoFixedPreview`,
  `RoutineDraft`, `RoutinePlanner`.
- `WeekEdit.kt` — `WeekKindsHours`; `WeekLinks` `modes` + link helpers; `WeekRoutine.nextBlockId`/
  `normTime`; care title.
- `WeekLegacy.kt` — `SPLIT_JOB_IDS`; split-aware `mappedActivities`/`splitActivities`; legacy combined/
  teaching/parent details in `Other week details`; seniority retired legacy detail; `exportProjection`.
- `WeekContent.kt` — `WeekChoiceDef.legacy`, `WeekSideDef.qualify`; legacy choices hidden from
  `optionsFor`; new split job ids hidden from `job_role`; legacy duplicate-label check skipped.
- `WeekSearch.kt` — legacy items hidden from new results, split ids take predecessor order, cached local
  index, word-root rule tightened (`books` never matches `bookkeeping` by prefix), bundled kind tie order.
- `HoursCopy.kt` — student detection includes new college/postgraduate ids.
- `LifeEngine.kt` — `applySchedule(routine, links)` reviewed Save (routine + links + `replanFrom`).

App production:
- `ui/LifeScreen.kt` — `RoutineHoursScreen` replaced: Sleep + each activity + Regular commitment groups,
  Add hours/Varies/No fixed hours, draft-only with reviewed Save/Discard/Undo, `RoutineBlockSheet` day
  chips/start/end/phone, Assign/No-fixed dialogs; old `Usual hours`/generic add-block UI removed.
- `ui/WeekEditor.kt` — stable option order, visible legacy/earlier choices with Remove, Skip for now,
  draft-only copy, side qualifier line, hours mode notes, removal Undo restores routine + links + replan.
- Copy files: `ui/DataScreen.kt`, `ui/FirstRunScreen.kt`, `ui/WhoTheyAreScreen.kt`,
  `ui/StableOptionPicker.kt`.

Tests (new): `AD2EditorialTest.kt` (4), `AD2EditorialCasesTest.kt` (5), `AD2RoutineDraftTest.kt` (4).
Tests (adjusted deliberately, reasons in comments): `OptionCatalogTest.kt`, `OptionDetailsTest.kt`,
`OptionQualityRepairTest.kt`, `WeekContentTest.kt`, `WeekEditTest.kt`, `WeekProofTest.kt`,
`WeekSearchTest.kt`, `WeekSidesTest.kt`, `WeekTest.kt`, `ProfileDurabilityTest.kt`,
`ReplyContextHarness.kt`, `ReplyContextBaselineTest.kt` (college-student fixture uses new id; selective
wire pin 10202→10205). No other existing test was touched.

## API / data compatibility notes

1. **New catalogue ids** (part `job`, `legacy:false`): `work_job_college_student`,
   `work_job_weekend_work`, `work_job_tutor_only`, `work_job_postgraduate_only`,
   `work_job_weekend_tutor_only`, `work_job_care_only`, `work_job_between_jobs_only`,
   `work_job_volunteer_only`. Old combined ids stay with `legacy:true`; old `work_job_student` is
   restored to authored `Still studying` / `They're still studying.`.
2. **Legacy resolution path:** `OptionRules.find`/`OptionFit.text`/`OptionSearch` (selected) resolve every
   old id; browse/search never offer legacy items afresh; export/import preserves legacy picks losslessly
   (verified for all 50). `WorkHoursCopy` and `WeekLegacy` understand old and new student ids.
3. **`WeekLegacy.exportProjection`** now writes the new split ids for new choices
   (`work_job_weekend_work`, `work_job_tutor_only`, …); old profiles' picks still project to
   `work_job_student`/split assertions and archive originals. Old app versions will not recognise the new
   ids in `picks["work"]` (structured V2 card extension round-trips them).
4. **`WeekLinks`** gained `modes: Map<String,String>` (`regular`/`varies`/`no_fixed`) with defaults,
   serialized under the existing `week.routine_links` key; one owner per block.
5. **`WeekContent`** gained `WeekChoiceDef.legacy` and `WeekSideDef.qualify`; `WeekSearch.search` uses a
   synchronized single-entry index cache keyed by content/options identity.
6. **`LifeEngine.applySchedule`** writes routine + links + `replanFrom(today)` in one call; it does not
   create an Evolution history entry (UI shows immediate Undo; same write path as the old block sheet).

## Before / after observations

- **Catalogue:** before 751 SHOW_FULL ids hid their stored assertion behind a chip label; after the data
  marks `qualify` and both `StableOptionPicker` browse/search and week side chips show the full stored
  assertion before selection. Before `work_job_student` silently meant college; after the old id means
  `They're still studying.` and the new `work_job_college_student` is the tested college choice.
- **Week content:** before `week_study_takes_placements` saved `Does clinical placements.` etc.; after new
  ids save the reviewed wording and old ids stay legacy-only. Sides show reviewed labels + full assertion.
- **Week editor:** selected chips keep their visit order; `From earlier setup` details are visible and
  removable (old authored wording never silently disappears); Skip/Done/free text/Edit paths exist; open,
  search and select make zero provider calls (0 and 150 picks tested).
- **Routine:** before only generic immediate blocks existed; after Sleep → activities → unlinked Regular
  commitments, Add hours/Varies/No fixed hours, draft-only with reviewed Save, renaming keeps links,
  Clear detaches without deleting, No fixed previews affected blocks, removal explains and undoes.
  Student Mon/Wed 10–12 + café Sat 08–14: live state BUSY_NEARBY Wed 10:30, BUSY_AWAY Sat 09:00, FREE
  Sat 14:00/Sun 09:00, no commute/Sunday job; busy-nearby/away/free reply timing checks pass; illness
  overrides in-person shift without remote conversion; overnight tail carried to Saturday; one-minute
  overlap refused with block name, adjacent allowed.

## Commands and results

```powershell
.\gradlew.bat :core:test --offline --rerun-tasks --console=plain --no-daemon
# BUILD SUCCESSFUL — 896 tests, 0 failures, 0 errors, 1 skipped (pre-existing gated LiveProbeTest)
# XML: AD2EditorialTest 4, AD2EditorialCasesTest 5, AD2RoutineDraftTest 4

<<<<<<< HEAD
$env:ANDROID_HOME='C:\Users\Chinmay\AppData\Local\Android\Sdk'
=======
$env:ANDROID_HOME='C:\Users\user\AppData\Local\Android\Sdk'
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56
.\gradlew.bat -PwithApp=true :app:assembleDebug --offline --console=plain --no-daemon
# BUILD SUCCESSFUL
```

## Outstanding tests and dependencies

- **Device/emulator only:** Compose Routine and hours UI, TalkBack, keyboard, large font, rotation, process
  death, real SQLite restart/receipt counts and the AD2 device latency matrix were not run (no
  device/emulator here). Core state machines (`RoutinePlanner`, `WeekLinks`, `WeekSearch`, `WeekEdit`)
  and the Android compile are verified only.
- **Release policy:** `behaviour/VERSION` was intentionally not bumped (working rules); the bundled
  catalogue/content changed, so the behaviour release/sync policy remains an owner decision.
- **Legacy-preview removal edge:** removing an activity while the week is still a read-only legacy preview
  (before the first card Save) writes links keyed by preview activity ids; the first card save materialises
  `act_n` ids, so those links would need re-assignment. Normal typed weeks and the test suite are
  unaffected; recorded for a later UI pass.
- **Old-reader compatibility:** new split ids in `picks["work"]` are unknown to pre-A-D2 builds (V2
  structured extension keeps them losslessly); owner/Codex should confirm export policy if older builds
  must read new profiles.

## Unresolved editorial cases (left intact / reported separately)

1. **Catalogue REVIEW rows (103)** — unchanged; groups listed in `editorial/summary.md` (appearance 5,
   biography 15, family 4, friends 2, home 2, interests 7, personality 7, values 39, work 22).
2. **Week REVIEW rows (15)** — unchanged: `old_side:work_side_business`, `work_side_catering`,
   `work_side_partner_books`, `work_side_land`, `work_side_blog`; `entrance:week_entrance_job`,
   `week_entrance_independent`; `search:search:school`, `search:home`;
   `week_choice:week_ind_offer_wedding_films`, `work_side_translation`, `week_location_home`,
   `week_location_varies`; `persona:persona:remote_freelancer`; `planning_gap:work_job_mechanic`.
3. **Copy REVIEW/UNCERTAIN (7)** — unchanged: `FirstRunScreen.kt:304-306`, `:307-309`,
   `DataScreen.kt:158-160`, `FirstRunScreen.kt:774-776`, `TheirPageScreen.kt:170` /
   `WhoTheyAreScreen.kt:407`, `StableOptionPicker.kt:374`; plus `FirstRunScreen.kt:387` Keep/UNCERTAIN.
4. **`old_side:work_side_none` SPLIT** — exact new side ID/legacy handling needs owner review; original
   wording left unchanged.
5. **`week_choice` SPLIT rows declared `NEW (no legacy ID)`** — implemented with old ids kept as legacy
   and new ids added (`week_study_takes_models_generic`, `_placements_new`, `_reading_new`,
   `week_ind_busy_deliveries_new`, `week_care_help_school_runs_new`, `week_search_aim_looking_after_break`,
   `week_home_falls_repairs_new`, `week_home_falls_school_runs_new`); owner confirmation of those exact
   new ids/legacy handoff is still requested.
6. **Volunteer frequency** — `work_job_volunteer_only` uses the catalogue generic `They volunteer
   regularly.`; any new frequency remains owner review (old few-days/paid-work wording legacy).
7. **Search paths needing owner approval/measurement** — `search:college` workplace “A city college”
   place path and `search:driving` commute-by-car path are not indexed as selectable results (WeekSearch
   indexes job/side/bundled choices; adding place/commute results needs a save-free path decision);
   `search:tutor` proposed distinct `work_job_tutor_students` was not added (used `work_job_tutor_only` +
   `work_side_tuition`; additional stable ID needs approval). Directed-search ranking/eligibility and
   `search:school` age path remain unmeasured here.
8. **`legacy_projection:work_seniority_retired`** — old `in no hurry` assertion preserved as a removable
   `Other week details` item and archived; owner/AD4 should verify no silent loss on old profiles.
9. **`planning_gap:work_job_looking_for_work`** — existing id remains reachable in search with original
   wording/aliases; entrance `choiceId` remains presentational only; ranking/selection unmeasured.

