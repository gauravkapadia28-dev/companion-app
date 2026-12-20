# A-N1 editorial preparation summary

## Scope and status

- Session A-N1; no prerequisite handoff was used.
- Editorial preparation only: no product files, audit reports, live services, or runtime behaviour were changed or claimed.
- Work was filtered locally in batches: 30 MISSING rows, FAIL replacement groups, generic and legacy-combined UNCERTAIN rows, week rows by row type/verdict, then cases and AM4 copy.
- The pre-existing working-tree changes were preserved. The only preparation outputs are the four TSVs and this summary; the session handoff is separate.

## Output tables and totals

| File | Data rows | Columns | Coverage |
|---|---:|---:|---|
| `editorial/catalogue.tsv` | 947 | 11 | Exactly one row per baseline FAIL (221), MISSING (30), and UNCERTAIN (696); no drift. |
| `editorial/week.tsv` | 262 | 10 | Every input week row keyed by `row_type` and `stable_id`: PASS 201, FAIL 38, UNCERTAIN 14, MISSING 9. |
| `editorial/cases.tsv` | 172 | 6 | 116 week-source cases and 56 catalogue-source cases; all required split, legacy, directed-query, side, and persona coverage. |
| `editorial/copy.tsv` | 15 | 3 | AM4 current strings, locations, and replacements/review dispositions, including Save, draft, and skipped-answer behaviour. |

### Catalogue actions

| Action | Rows |
|---|---:|
| SHOW_FULL | 751 |
| REVIEW | 103 |
| LABEL | 13 |
| KEEP | 42 |
| SPLIT | 8 |
| LEGACY | 30 |

### Week actions

| Action | Rows |
|---|---:|
| KEEP | 201 |
| SPLIT | 26 |
| REVIEW | 15 |
| SHOW_FULL | 16 |
| LABEL | 3 |
| LEGACY | 1 |

The 201 PASS week rows are explicit KEEP/no-change rows. The 39 IDs shared by the catalogue and week audits carry cross-references in both tables. Cases include all 46 `old_job` rows, all 30 `old_side` rows, all 10 directed searches, all six personas, every non-PASS week row, and PASS week-choice rows with an actual old meaning.

## Mechanical validation

- Local inline Python TSV validator: **VALIDATION PASS**, error count 0.
- Strict UTF-8 decoding passed for all four TSVs. Every data row has the declared column count: catalogue 11, week 10, cases 6, copy 3.
- Catalogue coverage and uniqueness passed; original labels, original assertions, and baseline verdicts match the input rows. All 30 MISSING authored IDs are preserved verbatim with their original assertions.
- Week key coverage and uniqueness passed; all PASS rows are KEEP and all UNCERTAIN week rows are REVIEW. No empty proposed display, proposed fact, forbidden inference, or reason remains.
- All 16 non-circular `old_side` FAIL rows contain the exact week-supplied replacement label and the full original assertion. The maximum replacement-label length is 40 characters.
- Length checks passed: maximum proposed label 40, maximum new assertion 53, and maximum qualifier 82 characters. Legacy wording was not truncated.
- Case IDs are unique. Required coverage checks passed for splits, 30 missing legacy IDs, legacy-combined rows, directed queries, side qualifiers, and six personas. Copy checks passed for Save/draft language, skipped-answer editing, and the explicit AM4 corrections.
- Cross-reference checks passed for shared IDs. New catalogue IDs are either existing IDs or explicit editorial proposals; no product ID was implemented.
- No Gradle, Android, device, ranking, selection, eligibility, import/export, or live probe was run. This is a mechanical editorial validation only.

## Review rows

### Catalogue REVIEW rows (103)

These rows retain their original label and assertion unchanged; no production change is authorized by REVIEW.

- `appearance` (5): `appearance_face_narrow`, `appearance_facial_five_oclock`, `appearance_carry_purposeful`, `appearance_carry_grand_sweep`, `appearance_carry_comfort_first`
- `biography` (15): `biography_school_moved_often`, `biography_turning_loss`, `biography_moved_back_to_town`, `biography_relationship_broken_engagement`, `biography_first_job_tutor`, `biography_turning_city_move`, `biography_turning_money_scare`, `biography_moved_returned`, `biography_moved_shared_house`, `biography_proud_first_flat`, `biography_relationship_roommate`, `biography_relationship_first_love`, `biography_relationship_caregiving`, `biography_school_got_scholarship`, `biography_first_job_early_internship`
- `family` (4): `family_parents_strict`, `family_parents_divorced`, `family_obligations_take_leave`, `family_tension_festival_heaviness`
- `friends` (2): `friend_circle_one`, `friend_best_opposite`
- `home` (2): `home_lives_alone`, `home_with_grandparent`
- `interests` (7): `interests_words_quote_notebook`, `interests_food_reads_cookbooks`, `interests_collecting_books`, `interests_depth_walks_daily`, `interests_depth_documentaries_often`, `interests_depth_swimming_weekly`, `interests_depth_crosswords_daily`
- `personality` (7): `personality_first_impression_chatty_start`, `personality_best_warmest`, `personality_contradictions_thrifty_one_thing`, `personality_care_shows_up`, `personality_stress_asks_help`, `personality_stress_rises`, `personality_stress_keeps_light`
- `values` (39): `values_matters_honesty`, `values_matters_freedom`, `values_matters_status`, `values_matters_kindness`, `values_matters_learning`, `values_matters_craft`, `values_matters_loyalty`, `values_matters_fairness`, `values_matters_peace`, `values_matters_children_future`, `values_matters_creativity`, `values_matters_community`, `values_matters_comfort`, `values_matters_adventure`, `values_matters_food_people`, `values_matters_promise`, `values_matters_routine`, `values_matters_nature`, `values_matters_roots`, `values_matters_laughter`, `values_wont_wastefulness`, `values_ambition_climbing`, `values_ambition_big_title`, `values_ambition_own_team`, `values_ambition_teach_one_day`, `values_ambition_do_some_good`, `values_ambition_shop_that_lasts`, `values_ambition_no_managing`, `values_ambition_learn_trade`, `values_ambition_known_for_it`, `values_ambition_grow_family_business`, `values_ambition_enough`, `values_ambition_creative_career`, `values_ambition_govt_service`, `values_ambition_years_abroad`, `values_ambition_promotion_lifts_team`, `values_duty_partner_family`, `values_outlook_goes_at_festival`, `values_outlook_no_afterlife`
- `work` (22): `work_feel_steady`, `work_feel_leaving`, `work_feel_stuck`, `work_feel_climbing`, `work_feel_quietly_done`, `work_feel_proud`, `work_feel_tired`, `work_feel_means_something`, `work_feel_second_thoughts`, `work_feel_proud_team`, `work_feel_small_joys`, `work_feel_head_down`, `work_feel_thriving`, `work_feel_family_business_weight`, `work_feel_grateful`, `work_feel_loves_colleagues`, `work_feel_weekend_dread`, `work_feel_quiet_ambition`, `work_side_business`, `work_side_none`, `work_side_partner_books`, `work_side_blog`

### Week REVIEW rows (15)

`old_side:work_side_business`, `old_side:work_side_catering`, `old_side:work_side_partner_books`, `old_side:work_side_land`, `old_side:work_side_blog`, `entrance:week_entrance_job`, `entrance:week_entrance_independent`, `search:search:school`, `search:search:home`, `week_choice:week_ind_offer_wedding_films`, `week_choice:work_side_translation`, `week_choice:week_location_home`, `week_choice:week_location_varies`, `persona:persona:remote_freelancer`, `planning_gap:work_job_mechanic`

### Copy REVIEW/UNCERTAIN rows (6)

`FirstRunScreen.kt:304-306`, `FirstRunScreen.kt:307-309`, `DataScreen.kt:158-160`, `FirstRunScreen.kt:774-776`, `TheirPageScreen.kt:170; WhoTheyAreScreen.kt:407`, `StableOptionPicker.kt:374`

One additional copy row is KEEP with UNCERTAIN reachability: `FirstRunScreen.kt:387` (`Continue anyway`).

## Exceptions and decisions requiring review

- `work_job_volunteer`: the catalogue proposal uses `They volunteer regularly.` for the new choice. The week source also contains a more specific `They volunteer a few days a week.` proposal. The tables use the generic new assertion, preserve the old frequency and paid-work assertion as legacy, and leave any new frequency for owner review.
- `work_side_none`: the catalogue row remains REVIEW/unchanged because its baseline verdict is UNCERTAIN. The week row proposes `They do nothing else regularly.` as a distinct new side choice while retaining the circular old sentence as legacy; the exact new ID and legacy handling remain for owner/AD2 review.
- `week_study_takes_models`, `week_study_takes_placements`, `week_study_takes_reading`, `week_ind_busy_deliveries`, `week_care_help_school_runs`, `week_home_falls_repairs`, `week_home_falls_school_runs`, and `week_search_aim_returning`: the audit rows say `NEW (no legacy ID)` while the findings discuss retaining old text as legacy. The tables propose the specified new wording/IDs but explicitly require legacy-handling review; no old saved meaning was inferred.
- `appearance_facial_five_oclock`, `interests_depth_swimming_weekly`, and `home_with_grandparent` remain REVIEW because shave/beard timing, conflicting frequency, and grandparent/grandmother co-residence wording are ambiguous. Facial-hair and fostering controls prohibit gender or ownership inference.
- `work_job_graduate_student` and `work_job_between_jobs` use consistent contractions across the shared new assertions (`They're ...`); the old combined assertions remain unchanged.
- `planning_gap` coverage is flagged separately: `work_job_mechanic` remains REVIEW for an owner decision, while `work_job_looking_for_work` is LEGACY to restore the existing ID with `They're looking for work right now.`; neither a new role nor a schedule is invented.
- `search:tutor` proposes `work_job_tutor_students` as a distinct stable result for AD2 approval. `search:home` requires an owner-approved home-care path or alternative. `search:school` requires ranking and age-eligibility measurement. All directed-search ranking and selection remain unmeasured.
- The 12 explicitly legacy-combined catalogue rows are: `biography_grew_up_small_town` (SHOW_FULL), `biography_grew_up_army_family` (SHOW_FULL), `biography_first_job_tutor` (REVIEW), `family_parents_nearby` (SHOW_FULL), `family_parents_strict` (REVIEW), `family_parents_divorced` (REVIEW), `friend_circle_one` (REVIEW), `home_place_shared` (SHOW_FULL), `home_place_near_station` (SHOW_FULL), `home_lives_alone` (REVIEW), `home_with_young_kids` (SHOW_FULL), and `values_matters_kindness` (REVIEW).

## Proposed IDs (editorial only)

The following IDs are proposals recorded in the tables, not implemented product changes:

```text
week_care_help_school_runs_new
week_home_falls_repairs_new
week_home_falls_school_runs_new
week_ind_busy_deliveries_new
week_search_aim_looking_after_break
week_study_takes_models_generic
week_study_takes_placements_new
week_study_takes_reading_new
work_job_between_jobs_only
work_job_care_only
work_job_college_student
work_job_postgraduate_only
work_job_tutor_only
work_job_tutor_students
work_job_volunteer_only
work_job_weekend_tutor_only
work_job_weekend_work
```

## Outstanding dependencies

- AD2/AD4 must verify old-profile resolution, import/export and saved-profile behaviour, presentation, ranking, selection, and eligibility as identified in the tables.
- Owner review is required for the exact content and copy exceptions listed above. No ambiguous legacy meaning was resolved by guesswork.
- Runtime verification remains outstanding and is outside this editorial-only lane.

