# Mistral Round 4 product audit - AM1-AM5

**Baseline:** `31a40e518d80398f148187ee88e0375a24d3dffd0dada2e782a0d89507918012` (`31a40e5`)  
**Audit date:** `2026-12-20T02:28:47Z` (UTC)  
**Scope:** independent, read-only product audit of meaning, breadth, discoverability, and visible wording. No product fix, commit, release work, external message, production data, credential, paid request, click-through, device run, or runtime claim is included.

## Priority findings

1. **High compatibility risk - 30 legacy-only interest-depth IDs are absent from the current catalogue (MISSING).** The old IDs are listed in `audit-catalogue.tsv`; the current legacy-depth resolver only reconstructs generated `interests_depth_auto_*` IDs. Saved/imported-pick behaviour is for AD4, so this is not reported as proven data loss. Restore or explicitly preserve the original IDs and assertions, then test old-profile round trips.
2. **High - work identity and legacy projections change or duplicate meaning (FAIL).** `work_job_student` changed from `Still studying` / `They're still studying.` to `College student` / `They're a college student.` without an old-label alias or separate ID. Seven compound job projections also duplicate or misassign assertions, including automatic teaching for a postgraduate and paid work for a volunteer. See D2 below and `audit-week.tsv`.
3. **High - the returning-after-break choice saves the wrong search meaning (FAIL).** `week_search_aim_returning` says `Is returning to work after a break.` although its label and the job-seeker scenario require looking for work after a break. Use a separate ID with the corrected meaning and retain the old assertion as legacy. See D3 below.

No critical finding is claimed: no data loss, unintended disclosure, or unapproved charge was demonstrated by this source-only audit.

## Evidence and coverage

### Verdict rules

- **PASS:** demonstrated within the stated source/evidence type.
- **FAIL:** a reproducible source violation of the audit's label/assertion, ID-semantics, or visible-meaning rule.
- **MISSING:** an absent required row, ID, or path, with the reason and decisive follow-up recorded.
- **BLOCKED:** unavailable prerequisite; none is counted as passed.
- **UNCERTAIN:** an unresolved editorial, presentation, or runtime suspicion. The 696 UNCERTAIN catalogue rows are keyword/editorial candidates, not confirmed defects.

The catalogue's confirmed FAIL set uses the Round 4 rule that a short label must not silently commit a number, date, named schedule, place, person/relationship, cause, emotional judgement, or job implication. A visible `qualify=true` assertion is a qualifier; a group heading is not treated as a qualifier for a new concrete fact. Legacy combined rows are not automatically failures: their old-profile presentation is left to AD2.

### AM1 catalogue totals

`audit-catalogue.tsv` has **2,310 rows**: 2,280 current authored rows plus 30 legacy-only rows. There are no duplicate `(field, stable_id)` keys, no current label over 40 characters, and no current assertion over 90 characters.

| Field | Current authored | Legacy-only | PASS | FAIL | UNCERTAIN | MISSING |
|---|---:|---:|---:|---:|---:|---:|
| appearance | 368 | 0 | 312 | 24 | 32 | 0 |
| biography | 299 | 0 | 150 | 51 | 98 | 0 |
| family | 224 | 0 | 118 | 16 | 90 | 0 |
| friends | 188 | 0 | 105 | 24 | 59 | 0 |
| home | 213 | 0 | 153 | 14 | 46 | 0 |
| interests | 332 | 30 | 191 | 57 | 84 | 30 |
| personality | 194 | 0 | 136 | 4 | 54 | 0 |
| values | 192 | 0 | 107 | 2 | 83 | 0 |
| work | 270 | 0 | 91 | 29 | 150 | 0 |
| **Total** | **2,280** | **30** | **1,363** | **221** | **696** | **30** |

The previous local source used for comparison was `3a16204`, not the audit baseline. The current option JSON files are identical to `778ac50`.

| Field | Current / previous | Added | Removed | Changed label or assertion |
|---|---:|---:|---:|---:|
| appearance | 368 / 368 | 0 | 0 | 0 |
| biography | 299 / 248 | 51 | 0 | 0 |
| family | 224 / 217 | 7 | 0 | 0 |
| friends | 188 / 186 | 2 | 0 | 0 |
| home | 213 / 185 | 28 | 0 | 0 |
| interests | 332 / 330 | 32 | 30 | 0 |
| personality | 194 / 186 | 8 | 0 | 0 |
| values | 192 / 186 | 6 | 0 | 0 |
| work | 270 / 257 | 13 | 0 | 1 (`work_job_student`) |

The 30 removed IDs are exactly the legacy-only rows in the TSV: `interests_depth_deep`, `_dabbler`, `_one`, `_two_things`, `_seasonal`, `_weekend_only`, `_always_beginner`, `_expert`, `_quiet_obsession`, `_late_starter`, `_reads_about_it`, `_all_the_gear`, `_asks_the_experts`, `_hobbies_come_and_go`, `_family_shared`, `_career_tied`, `_no_time`, `_sundays_saved`, `_long_project`, `_teaches_it`, `_competes`, `_private_hobby`, `_morning_routine`, `_collects_everything`, `_travels_for_it`, `_online_community`, `_learns_hard_way`, `_keeps_it_small`, `_someday_list`, and `_masters_one_skill`.

### AM2 week totals

`audit-week.tsv` has **262 rows**: 46 old jobs, 30 old sides, 8 entrances, 8 starters, 10 directed searches, 151 bundled choices, 6 personas, 1 legacy projection, and 2 planning-gap cases. The required old-job/old-side/starter/search base is **94 rows**.

| Row type | Rows | PASS | FAIL | UNCERTAIN | MISSING |
|---|---:|---:|---:|---:|---:|
| old_job | 46 | 38 | 8 | 0 | 0 |
| old_side | 30 | 8 | 17 | 5 | 0 |
| entrance | 8 | 6 | 0 | 2 | 0 |
| starter | 8 | 7 | 1 | 0 | 0 |
| search | 10 | 0 | 1 | 1 | 8 |
| week_choice | 151 | 138 | 9 | 4 | 0 |
| persona | 6 | 4 | 1 | 1 | 0 |
| legacy_projection | 1 | 0 | 1 | 0 | 0 |
| planning_gap | 2 | 0 | 0 | 1 | 1 |
| **Total** | **262** | **201** | **38** | **14** | **9** |

The actual bundle contains 8 entrances, 31 questions, 151 choices, 8 starters, and 30 sides. The 46 job IDs and 30 side IDs match the old catalogue exactly; starter references are valid; all seven existing choice meanings match `options_work.json`; all 30 side meanings and old-label aliases are preserved. No week label or meaning limit violation was found.

The planning inventory is not the shipped bundle: `prep/A3-content.tsv` has 156 rows and claims eight existing choice IDs, while the actual bundle has seven. The missing existing ID is `work_job_looking_for_work`; `work_job_mechanic` (label `mechanic`) is explicitly marked `GAP` in prep. Four additional shipped labels are `Works from home`, `Works partly from home`, `appointments`, and `Runs a book exchange`. Both planning gaps have rows in the TSV. Their old-job mapping rows remain PASS: the planning-gap verdict concerns absence from the bundled choice/search flow, not deletion of the catalogue ID.

## AM1 - catalogue findings

### Structural and rendering checks

- All eleven approved SPLIT meanings have a narrow `_only` row and the approved separate detail row where applicable. The old combined ID remains as a legacy row with its original assertion. `family_parents_strict_only` omits the `turned out fine` judgement from the new choice; the old legacy text remains for old profiles.
- The prep inventory has 216 rows but 209 unique IDs because seven REVEAL rows are duplicates. All **198 unique REVEAL IDs** are present with `qualify=true`. In `StableOptionPicker.kt:222-223,275-277,635-638`, the full assertion is passed as detail only when `qualify` is true; `OptionRow` renders that detail before selection. Legacy rows get the generic `Old combined wording kept as saved.` note instead.
- `View chosen` at `StableOptionPicker.kt:403-410` shows labels/review state, not the full assertions. Whether legacy combined rows should reveal their original assertion is therefore an **AD2 presentation question**, not an assumed runtime result.
- Exact duplicate labels include `home_lives_alone` / `home_lives_alone_only` and `friend_circle_one` / `friend_circle_one_only`. These are approved legacy splits, not reasons to delete historical selections. Other near-duplicates are editorial cases in AM3.
- The initial reference extraction found no missing `far`, `near`, or `when.needsAny` targets. The current catalogue coverage check found no duplicate authored IDs.

The eleven approved narrow meanings were checked individually. The narrow rows are source-aligned; every old combined row remains UNCERTAIN for AD2 presentation rather than being counted as a new-selection defect.

| Old combined ID | Narrow row | Separate detail / disposition |
|---|---|---|
| `home_lives_alone` | `home_lives_alone_only`: `They live alone.` | `home_lives_alone_likes`: liking is optional, not automatic |
| `home_place_shared` | `home_place_shared_only`: `They share a flat.` | `home_place_shared_two_others`: exactly two others |
| `home_place_near_station` | `home_place_near_station_only`: `They live near a station.` | `home_place_near_station_walk`: two-minute walk |
| `home_with_young_kids` | `home_with_young_kids_only`: `They live with young children.` | `home_with_young_kids_two`: exactly two |
| `family_parents_nearby` | `family_parents_nearby_only`: `Their parents live nearby.` | `family_parents_nearby_visits`: visits most weeks |
| `family_parents_divorced` | `family_parents_divorced_only`: `Their parents divorced.` | `family_parents_divorced_civil`: separation stayed civil |
| `family_parents_strict` | `family_parents_strict_only`: `Their parents were strict.` | No new `turned out fine` judgement |
| `friend_circle_one` | `friend_circle_one_only`: `They have one best friend.` | `friend_circle_one_enough`: wants no more close friends |
| `biography_grew_up_small_town` | `biography_grew_up_small_town_only`: `They grew up in a small town.` | `biography_grew_up_small_town_city_work`: moved for work |
| `biography_grew_up_army_family` | `biography_grew_up_army_family_only`: `They grew up in an army family.` | `biography_grew_up_army_family_moved`: moved every two years |
| `values_matters_kindness` | `values_matters_kindness_only`: `They value kindness.` | `values_matters_kindness_ranks`: ranks above every other value |

### D1 - legacy-only interest-depth IDs (MISSING, high compatibility risk)

- **Owner-facing symptom:** an old profile can contain an interest-depth ID that no longer has an authored current row.
- **Smallest synthetic reproduction:** take the old ID `interests_depth_deep` from `3a16204:behaviour/settings/options_interests.json` and look it up in the current catalogue and `OptionInterest` resolver.
- **Expected:** the original ID, label, and assertion remain resolvable or explicitly reviewable without silent substitution.
- **Actual source result:** there is no current authored row; `OptionRules.kt:34,64-76,154-159` only reconstructs IDs beginning `interests_depth_auto_`. AD4 must determine the actual imported/saved-pick display and migration behaviour; this report does not claim a device outcome.
- **Likely cause:** removal of 30 authored depth IDs without a resolver for those non-generated IDs.
- **Affected data:** old picks and imported profiles carrying any of the 30 IDs.
- **Correction:** restore the original IDs/resolver with original labels and assertions, or add an explicit legacy mapping that preserves them. Do not substitute a different interest meaning.
- **Regression assertion:** every one of the 30 IDs resolves to its original label/text and survives an old-profile import/export round trip without an unresolved raw ID or silent rewrite.

### D2 - work ID semantics and compound projections (FAIL, high)

- **Owner-facing symptom:** an old student, tutor, caregiver, volunteer, or between-jobs pick can save or display a different or additional fact.
- **Smallest synthetic reproduction:** project each old ID through `WeekLegacy.mappedActivities` and inspect the resulting activities and choices.
- **Expected / actual examples:**
  - `work_job_graduate_student`: expected postgraduate study without automatic teaching; actual projection creates `Study: Is doing postgraduate study.` and `Teaching: They teach a little alongside postgraduate study.`
  - `work_job_volunteer`: expected volunteering without an implied paid job; actual projection adds `Paid work: Works the rest of the week.`
  - `work_job_student_weekends`: study is repeated in the study and job projections; `work_job_college_tutor` attaches the college-course phrase to tutoring; `work_job_weekend_tutor` repeats weekday study in tutoring; `work_job_caregiver` narrows the old parent/relative/at-home assertion into one care activity; `work_job_between_jobs` retains `figuring out the next step`, an active-search implication.
- **Evidence:** `behaviour/settings/options_work.json:130,2293,2307,2320,2331,2344,2366,2387`; `core/.../WeekLegacy.kt:191-253`; `core/.../WeekSearch.kt:31-48,108-130`; the corresponding rows in `audit-week.tsv`.
- **Likely cause:** reusing stable IDs for narrower meanings and a fixed legacy mapping that combines assertions instead of preserving them as separate removable details.
- **Affected data:** old work picks, projected week activities, search paths, and facts derived from them.
- **Correction:** keep old combined IDs/text as legacy; add separate durable IDs for college student, postgraduate-only, volunteer-only, between-jobs-only, and care-only meanings. Split study/work/tutoring assertions without repeating them. Add `Still studying` only as a search alias, not as a new saved fact.
- **Regression assertion:** old and new profiles retain their intended meanings; a postgraduate has no automatic teaching claim, a volunteer has no automatic paid-job claim, and no projection duplicates an assertion across activities.

### D3 - returning-after-break meaning (FAIL, high)

- **Owner-facing symptom:** a person seeking work after a break is offered a choice that says they are returning to work.
- **Smallest synthetic reproduction:** open the `week_search_aim_returning` choice in the interview-practice starter or the job-seeker persona and inspect its stored meaning.
- **Expected:** `Is looking for work after a break.`  
  **Actual:** `Is returning to work after a break.` (`behaviour/settings/week_content.json:155`; starter at line 204).
- **Likely cause:** the label and meaning were authored for different search intents while reusing one choice.
- **Affected data:** the search-aim choice, interview-practice starter, job-seeker scenario, and any facts derived from the choice.
- **Correction:** use a new ID with meaning `Is looking for work after a break.`; retain the old assertion only as a reviewable legacy choice. Do not silently rewrite an old saved choice.
- **Regression assertion:** the choice, starter detail, persona, and search path all distinguish looking for work after a break from returning to an existing job.

### D4 - retired seniority projection loses a judgement (FAIL, high compatibility risk)

- **Owner-facing symptom:** the old retired meaning `They are retired and in no hurry.` is projected only as `Has retired from a previous line of work.`
- **Expected:** the old `in no hurry` judgement remains a separate reviewable legacy detail; a new narrow retired choice need not assert it.
- **Actual source result:** `WeekLegacy.kt:108-116,191-192` selects `week_break_what_retired` and drops the old phrase. The narrow wording itself agrees with `week-content.md`'s safe assertion `Has retired from a previous line of work.`; the compatibility issue is losing the old `in no hurry` assertion. AD4 must verify saved-profile handling; no silent device data loss is claimed here.
- **Correction:** preserve the old seniority assertion as a separate legacy detail and use the narrow retired choice only for new selections.
- **Regression assertion:** old retired profiles retain `in no hurry` as visible reviewable text, while new retired choices do not inherit it accidentally.

### D5 - week choice grammar and context (FAIL, medium)

The following are reproducible wording violations in `week_content.json`; the full meanings are shown in the activity editor (`WeekEditor.kt:490-519`), but the stored sentences themselves are wrong or out of context:

| ID | Actual text | Required correction |
|---|---|---|
| `week_study_takes_placements` | `Does clinical placements.` | New ID/meaning `Completes clinical placements.`; retain old text as legacy. |
| `week_study_takes_reading` | `Does the reading for seminars.` | New ID/meaning `Does the seminar reading.`; retain old text as legacy. |
| `week_ind_busy_deliveries` | `Does deliveries.` | New ID/meaning `Makes deliveries.`; retain old text as legacy. |
| `week_care_help_school_runs` | `Does school runs.` | New ID/meaning `Does the school run.`; retain old text as legacy. |
| `week_home_falls_repairs` | `Does the repairs.` | New ID/meaning `Handles the repairs.`; retain old text as legacy. |
| `week_home_falls_school_runs` | `Does school runs.` | New ID/meaning `Does the school run.`; retain old text as legacy. |

`week_study_takes_models` is a separate context defect: its meaning says `Rebuilds models before architecture reviews.` while `appliesTo` only affects ranking in `WeekContent.kt:111-127`, so the architecture-specific assertion is available outside architecture. Use a generic models choice with meaning `Rebuilds models before reviews.` and keep any architecture-specific assertion on a separate restricted or legacy ID.

**Regression assertion:** every corrected choice renders a grammatical owner-facing sentence; architecture-specific text is not offered as a generic fact outside architecture; old saved text remains reviewable.

### D6 - side chips hide material qualifiers (FAIL, medium)

Sixteen old side rows have a chip label that hides a paid, frequency, place, or quantity qualifier from the stored meaning before selection. The separate `work_side_none` circular-sentence case brings the old-side FAIL total to 17. Examples:

- `work_side_music`: chip `Plays paid gigs`; stored meaning `They play the odd paid gig on the side.`
- `work_side_photography`: chip omits the fee and weekend qualifier; stored meaning includes `for a fee` and `on weekends`.
- `work_side_coaching`: chip `Coaches a school team`; stored meaning adds `on Saturday mornings`.
- `work_side_scrap`: chip omits selling and off-day context; stored meaning says `collect and sell scrap on their off days`.

The chip is label-only; the full meaning appears after selection (`WeekEditor.kt:414-445`). Use the exact replacement labels in `audit-week.tsv` and show the full stored assertion before selection. `work_side_none` also needs a new plain meaning, `They do nothing else regularly.`, because the old sentence `Work is work; nothing on the side.` is circular; use a separate ID for that new meaning and preserve the old one as legacy.

**Regression assertion:** all 16 qualifier-hiding side cases expose their material qualifier before selection, and the new `work_side_none` meaning is plain without changing the old ID's saved meaning.

### D7 - directed search paths and active-search assertion (MISSING/FAIL, medium)

Eight directed searches have missing paths: `college`, `tutor`, `WFH`, `books`, `driving`, `exams`, `home`, and `nurse`. `school` remains UNCERTAIN because actual ranking and age eligibility were not run. `break` is FAIL because `work_job_between_jobs` retains `figuring out the next step`, which asserts an active search.

`WeekSearch.kt:31-163` indexes jobs, kept sides, and bundled choices; workplace, commute, and location entries are not all indexed. This is a source-index observation, not a ranking measurement. Add search-only paths or aliases for the missing subjects, keep books versus bookkeeping and clinical placement versus paid nursing distinct, and use a narrow between-jobs meaning with no active-search claim. AD2 must measure actual ranking and selection.

### D8 - catalogue labels hide material assertions (FAIL, medium)

The TSV contains 221 confirmed catalogue failures: 220 label/assertion copy cases plus the separate `work_job_student` ID-semantics case in D2. These are row counts, not distinct defect-group counts; D2 and D6 also have week-table counterparts. The field distribution is in the coverage table. Repeated causes are grouped here rather than padded into individual report rows:

- **Numbers and dates:** `biography_relationship_married_young` saves `at twenty-two`; `biography_proud_cooking_for_crowd` saves `forty people`; `home_how_long_longer_than_planned` saves `a year` versus `five` without showing either in the label.
- **Schedules and duration:** `work_setup_open_late` saves `until eleven most nights`; `interests_depth_swimming_weekly` says `three times a week` in the label but `a few times a week` in the assertion; `family_close_weekly_calls` saves `every Sunday evening` beyond the label `Weekly calls`.
- **Place, relationship, cause, emotion, or job:** `appearance_accessory_beaded_necklace` adds `from a market stall`; `family_close_one_side` adds `mother's side`; `biography_school_science_stream` adds `their family chose`; `appearance_style_bright` adds `Loves`; `work_side_music` adds paid gigs.

For every one of these rows, the expected result is an aligned label or a visible full qualifier before selection; the actual source has no `qualify=true` qualifier. Use the row's proposed correction in `audit-catalogue.tsv`: usually preserve the ID/text and add `qualify=true`, or use the exact label replacement where one is supplied. A separate durable ID is required when the proposed choice has a different meaning, not merely a different label.

**Regression assertion:** every confirmed row has an aligned label or a visible qualifier, all labels remain at most 40 characters, all assertions remain at most 90 characters, and old IDs retain their original meanings.

## AM2 - week-specific review notes

- A new postgraduate does not automatically teach; a volunteer has no implied paid job; a schoolteacher is employed; a second course or paid job may coexist. The D2 projection cases violate those distinctions. The new postgraduate meaning also must not claim that the person already has a PhD, receives a stipend, or attends campus (`week-content.md:77`).
- Retired plus studying, job search plus weekend shifts, and care plus night work are ordinary combinations (`a3-week.md:53`); they must not be 'fixed' as conflicts.
- Paid weekend driving and used books are coherent: they do not by themselves imply cab ownership, a platform, bookshop ownership, or avid readership. Do not invent those inferences in search aliases or facts.
- The 48-year-old student, café worker studying architecture, caregiver, and retired learner have coherent existing-label sets. The remote freelancer has no explicit Online/remote location label; this remains UNCERTAIN rather than a newly invented requirement. The job-seeker scenario fails because of D3.
- Duplicate labels `a mix`, `library`, `likes the regulars`, and `school runs` are context-specific paths. `work_side_translation` is the only same-ID cross-context choice/side case and remains UNCERTAIN for AD4.
- Actual ranking, selection, age eligibility, and device behaviour were not run; they remain with DeepSeek/AD2/AD4.

## AM3 - other catalogues

### Combinations and near-duplicates

| Catalogue | Two combinations that should coexist | Practically overlapping pair to review |
|---|---|---|
| appearance | `hair_colour_black` + `hair_colour_silver_streak` (base/accent); `facial_clean` + `accessory_glasses_chain` (optional facial hair/accessory) | `hair_colour_all_silver` vs `hair_colour_white`; editorial overlap, not a confirmed duplicate |
| biography | `grew_up_same_town` + `first_job_shop`; `school_strict` + `relationship_married_young` | `school_scholarship` vs `school_got_scholarship`; `first_job_shop` vs `first_job_family_shop`; legacy `first_job_tutor` vs `first_job_tutoring_student` |
| family | `parents_mother_close` + `siblings_one`; `close_group_chat` + `extended_cousin_group` | `parents_nearby` vs `parents_city_nearby`; `siblings_only` vs `siblings_only_wanted_siblings` |
| friends | `circle_small` + `touch_voice_notes`; `best_school` + `dynamic_planner` | `circle_one` vs `circle_one_only` (approved legacy SPLIT) |
| home | `place_flat` + `with_flatmates`; `inside_plants` + `inside_spare` (explicit COMPATIBLE) | `lives_alone` vs `lives_alone_only` (approved SPLIT); `place_shared` vs `place_shared_house` |
| interests | `music_guitar` + `depth_guitar_weekly`; `outdoors_treks` + `depth_treks_yearly` (base plus detail/frequency by design) | Base/depth overlap is intentional detail, not automatically a duplicate; review the frequency mismatches in the TSV |
| personality | `stress_makes_a_plan` + `stress_calls_a_friend`; `first_impression_quiet` + `best_calm` | `stress_quiet` (`Goes quiet`) vs `stress_shuts_down` (`Shuts down`); overlapping withdrawal, not proven identical |
| values | `duty_elder` + `matters_freedom` (explicit COMPATIBLE); `matters_adventure` + `matters_peace` (explicit COMPATIBLE) | `ambition_climbing` vs `ambition_steady_climb`; `matters_honesty` vs `matters_truth` |

IDs in this table are abbreviated by removing their authored catalogue prefix (`appearance_`, `biography_`, `family_`, `friend_`, `home_`, `interests_`, `personality_`, or `values_`); the TSV contains the full stable IDs.

### Targeted checks and conflict metadata

- Constructive stress responses are present under `Reaches out` and `Regains balance`; `Withdraws` and `Gets reactive` are separate groups. A current profile may have more than one response; do not infer a contradiction from the group alone.
- Interests have 32 authored `depth` rows. Non-depth chosen interests get frequency chips in `StableOptionPicker.kt:278-291`; depth rows do not. Base interests and depth details can coexist by design, but their frequency wording must be accurate.
- Facial hair is optional: 23 rows, four with `qualify=true`. Clean-shaven and other facial-hair choices are not automatically exclusive under the approved DEFAULT metadata.
- Household members in `home.with` and relatives in `family` are different scopes. `family_close_no_contact` and `family_close_estranged` exist; the `family_parents_nearby` / `family_parents_died` pair is the sole REVIEW pair and must not be presumed to refer to the same subject and period.
- Friends' contact patterns can differ by channel and friend. `friend_touch_voice_notes` + `friend_touch_monthly` is explicitly COMPATIBLE. `friend_touch_no_calls` means never ring, all typing; memes/reels is a channel preference, not proof of no contact.
- Biography contains exact ages, dates, and durations in assertions, including `at twenty-two`, `at thirty-five`, `from class eight`, and `an hour ... each way`; these are catalogue copy issues in D8, not hidden UI date fields.
- `A4-conflicts.tsv` has 89 pairs: 66 DEFAULT, 11 COMPATIBLE, 11 EXCLUSIVE, and 1 REVIEW. `OptionRules.kt` contains the same 11 compatible pairs and the parents-nearby/deceased REVIEW pair. Legacy `far` edges are DEFAULT ranking hints, not automatic exclusion.

Two structural questions remain **UNCERTAIN for AD4**, not confirmed runtime defects:

1. `OptionRules.exclusive` recognizes co-residents only in `home.with`; shared-dwelling choices in `home.place` (`home_place_shared`, `home_place_shared_only`, `home_place_shared_two_others`, and related shared-house/PG entries) are not covered by that branch. A4 requires lives-alone to be exclusive with actual co-residents. AD4 must confirm whether shared-dwelling assertions are excluded at runtime.
2. `PET_NOT_OWNED` includes `home_pets_fostering`, while its text says `They foster a litter of puppies now and then.` No-pets versus fostering may be ambiguous scope. Review the assertion semantics and runtime rule rather than assuming compatibility or exclusion.

`home_place_shared_house` is also a possible near-duplicate of the shared-flat split; it is an editorial review item, not a demonstrated conflict.

## AM4 - language on the way in and back

Static displayed strings were read only in `FirstRunScreen`, `DataScreen`, `TheirPageScreen`, `WhoTheyAreScreen`, `WeekEditor`, `StableOptionPicker`, and `LifeScreen`. No click-through or navigation test was performed.

| Button or hint | Affected fragment | Promise and destination named | Possible misunderstanding / disposition |
|---|---|---|---|
| Import character card (.json) | `You see what was found before anything opens.` (`FirstRunScreen.kt:304-306`) | Preview before opening; no destination named | Does not say that import replaces only character details and keeps chat/life. The later confirmation says `Replace details for [name], keep chat and life?` (`DataScreen.kt:198`). Clarify at the first hint if space permits. |
| Restore backup (.zip) | `You see what it replaces before it is restored.` (`FirstRunScreen.kt:307-309`) | Preview replacement scope; backup made on this phone | Distinct from import, but the different preview verbs can blur the two flows. Keep the explicit replacement scope in the restore confirmation. |
| Load a character card | `this app reads back everything, including their voice and samples.` (`DataScreen.kt:143`) | Character-card details; no destination named | Next to the backup note listing chat, memory, life, character, settings, and photos, `everything` can be read as restoring everything. **Correction:** `this app reads back all of their details, including their voice and samples.` |
| Delete the chat / Reset their life | `Their memory of you stays.` / `Delete their routine, people, storylines, diary, closeness and shared history?` (`DataScreen.kt:158-160`) | Chat deletion keeps memory; life reset names shared history | The boundary between `memory` and `shared history` is not explained. Do not infer the underlying wipe behaviour from the strings; clarify the distinction in the next copy pass. |
| Open any topic in any order | `Choices save on this phone as you go; nothing is finished or scored.` (`FirstRunScreen.kt:322`) | Local draft persistence | `WeekEditor.kt:468` and `WhoTheyAreScreen.kt:300` say nothing is saved until Save. **Correction:** `Choices are kept as a draft on this phone as you go; nothing is finished or scored.` |
| Skip for now (family picker) | `Left open for now; nothing is hidden for good.` (`StableOptionPicker.kt:187-196`) | Temporary skip; no destination named | `skippedForNow` is `remember` state (`:96`), not a persisted preference. **Correction:** `Skipped for this visit only; nothing is hidden for good.` |
| Keep one to add them, or Skip it | `Anyone Family and Friends mention who isn't on the list yet.` (`LifeScreen.kt:456`) | Keep adds a suggested person; Skip dismisses it | Skip only filters the current proposals (`:470-474`); the hint does not say whether the person is discarded or stored. **Correction:** `Keep one to add them, or Skip it for this list.` |
| Skip for now (phone setup) | `Skip keeps a reminder at the top of the chat until it's set up.` (`FirstRunScreen.kt:774-776`) | Reminder at top of chat | Destination behaviour was not click-tested. Keep as UNCERTAIN until the reminder is verified; no navigation claim is made. |
| Continue anyway | `sort the key out later in Settings > Models and spending > Keys.` (`FirstRunScreen.kt:387`) | Recovery path named explicitly | The string gives a useful recovery destination, but reachability from chat was not tested. |
| Routine and hours | `These become their routine, which can be changed later in Routine and hours.` (`FirstRunScreen.kt:684`) | Hours become routine; destination Routine and hours | `LifeScreen.kt:224` says `Their routine is drafted from these hours tonight. Until then these are their hours.` **Correction:** `These seed their routine, which can be changed later in Routine and hours.` |
| Start from an example? | `This replaces everything written here about them with a sample character you can rewrite. Nothing is saved until you save.` (`WhoTheyAreScreen.kt:279`) | Replaces form content; no destination named | The `c.copy` call at `:284-286` changes only name, age, pronouns, relationship/kind, userName, city, work, personality, values, interests, biography, home, family, and friends. Appearance, tags, schedule, voice/samples, neverWords, neverDo, and picks are not included. **Correction:** explicitly list the replaced fields and say other settings stay unchanged; nothing is committed until Save. |
| Paid versus local/custom choices | `Optional extra, only for paid work.` / `Add “[query]” in my own words` (`WeekEditor.kt:154-176,499`) | Paid-only optional question; local custom entry | `paid work` can be read as a cost or as excluding unpaid activity, and a custom entry can be mistaken for an immediate commit. **Correction:** use `Optional extra, only for paid employment.` and clarify that local/custom choices remain draft until Save. |
| Edit details | Summary includes `routine` (`TheirPageScreen.kt:170`) | Opens `PageTarget.WHO` | `WhoTheyAreScreen.kt:407` says usual hours live on Routine and hours. No navigation test; mark the destination summary as an unresolved presentation question rather than a confirmed defect. |
| Write it from my picks | Button label only (`StableOptionPicker.kt:374`) | Generates prose from picks | The audited fragment does not establish whether existing prose is overwritten. UNCERTAIN; do not claim data loss without inspecting the callback and testing it. |

## AM5 - ranked corrections

The following are the ten highest-impact changes. Each has a concrete correction and a regression assertion; additional cases are linked to the two TSVs rather than repeated as successful rows.

1. **Preserve the 30 legacy interest-depth IDs (D1).** Restore original IDs/resolver/assertions or an explicit legacy mapping. Regression: all 30 old IDs round-trip with their original text and no unresolved raw ID.
2. **Repair work ID semantics and projections (D2).** Preserve old combined IDs/text as legacy; add separate college-student, postgraduate-only, volunteer-only, between-jobs-only, and care-only meanings; split duplicated study/work/tutoring assertions. Regression: no automatic teaching, paid-job, or active-search claim is introduced.
3. **Correct returning-after-break (D3).** Use a new ID with `Is looking for work after a break.` and retain the old assertion as legacy. Regression: choice, starter, persona, and search path agree.
4. **Preserve retired seniority meaning (D4).** Keep `in no hurry` as a separate legacy detail; use the narrow retired choice only for new selections. Regression: old profiles retain the judgement visibly without making it a new requirement.
5. **Fix week grammar and architecture context (D5).** Apply the exact new IDs/meanings in `audit-week.tsv`; make models generic or separately restrict the architecture assertion. Regression: grammatical sentences and no out-of-context architecture fact.
6. **Expose side-chip qualifiers (D6).** Use the 16 exact qualifier replacement labels in `audit-week.tsv` and show the full stored assertion before selection; handle `work_side_none` separately with a plain-meaning ID. Regression: all 16 chips disclose paid/frequency/place/quantity context before selection, and the new none meaning is plain.
7. **Add missing directed-search paths and narrow between-jobs (D7).** Add search-only paths for college, tutor, WFH, books, driving, exams, home, and nurse; keep books/bookkeeping and placement/nursing distinct. Regression: AD2 measures the intended first/second paths and `break` no longer asserts an active search.
8. **Close catalogue label/assertion gaps (D8).** Apply the row-level qualifier or exact label replacement in `audit-catalogue.tsv`; use separate IDs for new meanings. Regression: all 221 FAIL rows are aligned or visibly qualified, with 40/90 limits intact.
9. **Clarify AM4 commitment and replacement wording.** Use `These seed their routine...`; use `Choices are kept as a draft...`; replace `reads back everything` with `reads back all of their details`; explicitly list the example dialog's replaced fields and say other settings stay unchanged; use `paid employment` for the optional week question. Regression: source-string checks cover draft versus committed language, replacement scope, and paid versus local/custom choices.
10. **Resolve legacy presentation and conflict scope without mass rewriting.** AD2 must verify old combined SPLIT/REVEAL presentation; AD4 must verify shared-dwelling exclusion, fostering scope, school ranking/eligibility, imported legacy IDs, and `work_side_translation`. Regression: old selections remain visible/reviewable and no historical pick is dropped to solve a duplicate label.

### Limits and unresolved presentation questions

- Current catalogue labels and assertions satisfy the 40/90 limits; the week content check also found no label/meaning limit violation. Proposed label replacements were checked and none exceeds 40 characters.
- AD2 must confirm actual qualifier rendering and legacy-row visibility on the device. The source rendering path is evidence, not a device test.
- AD4 must confirm imported-pick resolution, actual conflict exclusion, saved-profile projection behavior, and ranking/selection where noted.
- The following remain editorial questions, not confirmed defects: near-duplicate labels in AM3, shared-house versus shared-flat wording, fostering versus no-pets scope, remote freelancer location wording, `work_side_blog`, and the `Edit details` routine summary.
- If any source file changes, repeat the affected AM1/AM2 extraction and the AM3-AM5 source checks. In particular, repeat ID coverage, qualifier flags, week projection mappings, and displayed-string checks.

## Files inspected

- `docs/round-4/audit-mistral.md`, `docs/round-4/implementation-handoff.md`, `docs/round-4/week-content.md`, `docs/round-4/a3-week.md`, and the relevant Round 4 prep files (`A3-content.tsv`, `A3-jobs.tsv`, `A3-side.tsv`, `A3-starters.tsv`, `A3-search.tsv`, `A4-conflicts.tsv`, `A4-home.tsv`, `A4-family.tsv`, `A4-meaning-*.tsv`, and `a4-details.md`).
- All `behaviour/settings/options_*.json` files and `behaviour/settings/week_content.json`.
- `core/src/main/kotlin/com/companionapp/core/OptionRules.kt`, `WeekLegacy.kt`, `WeekContent.kt`, `WeekSearch.kt`, and relevant picker/option code.
- `app/src/main/java/com/companionapp/ui/FirstRunScreen.kt`, `DataScreen.kt`, `TheirPageScreen.kt`, `WhoTheyAreScreen.kt`, `WeekEditor.kt`, `StableOptionPicker.kt`, and `LifeScreen.kt`.
- Previous local source `3a16204` for ID/meaning comparison; current files were also checked against `778ac50`.

## Working tree and handoff

The audit preserved the pre-existing dirty working tree. No product source file was edited and no commit was made. Temporary audit generator scripts were removed. The deliverables are:

- `docs/round-4/audit-mistral-findings.md`
- `docs/round-4/audit-catalogue.tsv`
- `docs/round-4/audit-week.tsv`

Actual dirty paths at the final status check:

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
?? docs/round-4/audit-deepseek-findings.md
?? docs/round-4/audit-deepseek.md
?? docs/round-4/audit-mistral-findings.md
?? docs/round-4/audit-mistral.md
?? docs/round-4/audit-week.tsv
```

DeepSeek owns code behaviour, routing, saved state, timing, provider inputs, and execution. AD2 owns actual qualifier rendering; AD4 owns imported-pick and conflict behaviour. Those items are pointers for consolidation, not claims made by this audit.
