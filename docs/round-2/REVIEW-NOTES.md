# Round 2 part B: review notes

Branch: `claude/round-2-cline`, cut from `origin/claude/project-thread-fvng3n` at d185946.
Work is in step order, one review section per review point. Nothing was pushed to `main`, no release or
tag was made, `behaviour/VERSION` is still 23, and `.github/`, signing and keys were not touched.

## Review 1 (after step B4: the picker, the catalogues, the screens, Suggest)

### The state at the start
`./gradlew :core:test --max-workers=1` was run once before any change: 500 tests completed, 3 failed
(the three `UpdateServerTest` tests that need `bash` and `openssl`, expected on Windows), 1 skipped.

### Step B1: the option picker and "Write it from my picks"
Commits (7be1b70, 550e8e1, 43c2da3). The spec's three commits were made in a slightly different order so
that every commit is green on its own: the `field_from_picks` job, the prompt file and
`Behaviour.OPTIONAL_PROMPTS` (with the app's own default text) had to land together, because
`writeFromPicks` cannot work or be tested without the job and the optional prompt.
- `core/.../FieldFromPicks.kt`: `CompanionEngine.writeFromPicks(draft, field)` as specified. Picked ids
  are read from `draft.picks[field]`, sorted into part order, unknown ids skipped, capped at the first 12
  in part order. The same 12 are the prompt lines and the `OptionFit.text` fallback (the spec capped only
  the fallback at 12; both use the same list). The reply is trimmed, one surrounding markdown fence is
  unwrapped the way `ProfileDraft.clean` unwraps one, and it is capped at 400 characters at a word.
  Blank/bad reply or any exception returns the plain join. `CancellationException` is rethrown, as in every
  other helper here; that is the one place the function can throw, and only when the caller's scope is
  cancelled.
- `core/.../Behaviour.kt`: `OPTIONAL_PROMPTS = mapOf("field_from_picks_system" to "...")`, loaded after
  `PROMPTS` with the file's text when present; `Behaviour.PROMPTS` is unchanged.
- `behaviour/...`: `prompts/field_from_picks_system.txt` and the `field_from_picks` job (1214 with 1017
  behind it, 200 tokens, 0.5, reasoning off).
- `app/.../ui/OptionPicker.kt`: `OptionPicker` as specified. Search shows matching picked chips first and
  then fitting matches, in part order, at most 20; empty results show `Note("Nothing matches that.")`.
  Sections show picked chips then the window of 8; `More` takes a new random seed and hides the ids the
  current window shows. Choices not spelled out in the spec: when nothing unseen is left for a part,
  `More` leaves the window as it is (no new string invented); in search, room-in-part disables unmatched
  unselected chips the same way a section does.
- Tests: `FieldFromPicksTest` (6 tests, including a fenced reply and a cap-reached fallback) and one line
  in `GroundworkTest.everyPromptIsFullyFilled` (`e.writeFromPicks(...)` on a card with picks).

### Step B2: the option catalogues
Commits (311be16, 2abdc47, e33de54, c1ed3d3, 15c8ff6, 080e3a6). Every file is `"status": "complete"`.

| File | Parts | Options |
|---|---|---|
| `options_work.json` | 8 (job 36, field 31, workplace 32, setup 33, seniority 33, feeling 32, commute 30, side 30) | 257 |
| `options_personality.json` | 6 × 31 | 186 |
| `options_values.json` | 6 × 31 | 186 |
| `options_interests.json` | 11 × 30 | 330 |
| `options_biography.json` | 8 × 31 | 248 |
| `options_home.json` | 6 (place 31, with 30, neighbourhood 31, how_long 31, inside 31, pets 31) | 186 |
| `options_family.json` | 7 × 31 | 217 |
| `options_friends.json` | 6 × 31 | 186 |
| `options_appearance.json` | 16 (22–24 each) | 368 |
| `tags.json` | 25 new tags in each of the 8 groups | 270 → 470 |

- **Cross-file links and commit order.** `OptionCatalogTest.everyRepoCatalogueLoadsAndPassesTheValidator`
  runs on every commit, and it fails on a reference to an id that is not yet in the repo. So each
  cross-file link was written in the commit that brought in the file it points at:
  `work_setup_night_shifts` far `home_with_young_kids` with the home catalogue; `home_with_parents` far
  `family_parents_died`, `home_lives_alone` far `family_big_joint`, `values_duty_elder` near
  `family_role_elder`, `interests_people_gatherer` near `friend_dynamic_planner` and three biography
  near links (`biography_setback_parent`, `biography_turning_parent_ill`,
  `biography_setback_family_quarrel`) with the family and friends catalogues. All 14 must-include pairs
  are present, and `theMustExistOptionsAndFarLinksHold` checks every pair both ways round.
- **`sets` on options** are written as strings (`"sleepShift": "6"` and `"0"`), because
  `OptionItem.sets` is `Map<String, String>` in the protected `OptionCatalog.kt`; the spec's example
  shows them as numbers. `work_setup_night_shifts` is the only option with a non-zero setting.
- **Example option ids** from the spec are all kept (`work_job_pastry_cook`, `look_hair_colour_black`,
  etc.), the seed ids of `options_work.json` and `options_appearance.json` are unchanged, the `setup`
  part is relabelled "Hours and schedule", and the seed appearance options are re-homed to their new
  parts with their `far` links kept.
- **Tags: three spec examples had to be changed.**
  - `com_long_voice_notes` (label "long voice notes", prompt "You send voice notes that go on a bit…")
    would fail the banned-word check on tag prompts (`voice note` is banned there). The test must not be
    weakened, so the tag is `com_long_audio_messages`, label "long voice messages", prompt "You send
    audio messages that go on a bit, and you know it."
  - `val_fairness` already exists (`fairness matters`), the label `plant parent` already exists
    (`qui_plant_parent`) and `soc_host` already exists in the seed, so those examples became new distinct
    tags: `val_stands_up_for_others`, `int_window_plants`, `soc_hosts_everyone`.
- **Tag label fixture.** `GroundworkTest.tagVocabularyHangsTogether` fails on any tag label not listed
  in `core/src/test/resources/fixtures/tag-labels.txt`, so the 200 new labels (lower-case) were appended
  to that fixture. No assertion was changed.
- **Safety pass.** All options and tags were written to the safety list and scanned again for a word
  list (teen, childlike, nude, explicit, diagnoses, slurs, brands and so on). The one hit is a biography
  sentence about the companion's own teenage years ("A younger sibling arrived when they were a
  teenager"), which describes an adult's past, not a young companion. Faith options stay neutral and
  respectful; skin tone, hair and features are never tied to a city, region or heritage; appearance
  options describe adults only.
- Tests added to `OptionCatalogTest`: `theMustExistOptionsAndFarLinksHold` and
  `everyCompletePartHasItsFloor`. `TagsTest` passes unchanged.

### Step B3: the pickers on the screens
Commits (f286fbd, 381b440).
- `OptionPicker.kt` gained `PickedField`, a small wiring hook (no rules): it passes `all[field]`,
  `card.picks[field]`, `ImageSanitiser.ageOf(card.age)` and `card.relationshipKind` to `OptionPicker`;
  `onToggle` adds or removes one id keeping the saved order; `onClear` empties the list; `Write it from my
  picks` compares the text at tap time with the text when the reply comes back and keeps the person's
  typing, showing `Note("Your own words are still there; the draft wasn't used.")` when it changed.
  Nothing is saved by the picker.
- Pickers sit under Work (basics), Personality, Values and Interests (personality) and Life so far, Home,
  Family and Friends (their story) in first run and in Who they are. On Who they are the picker sits
  directly under the `SuggestField` and above `FieldHistory`; the personality tag picker is untouched.
  First run's steps, saving and advancing are unchanged.
- With an older behaviour release (no catalogue files) `OptionPicker` returns early and the screens look
  as they do today.

### Step B4: Suggest, improved
Commits (666aca1, 4ef2f8c, d370ffd).
- `core/.../SuggestContext.kt`: `suggestField(draft, field, shown = emptyList(), seeds = emptyList())`
  returns up to six ideas, drops anything in `shown` (case-insensitive) and duplicates in the batch.
  The user message gains the `OPTIONS ALREADY ON THE PICKER (for inspiration, suggest different things):`
  block with `- <label>: <text>` lines and, when `shown` is not empty, the `ALREADY SUGGESTED (do not
  repeat):` block; the closing line now reads `SUGGEST SIX SHORT OPTIONS FOR <field>.`. The seed block
  is left out when there are no seeds (fields without a catalogue). `seedOptions` is `internal` as the
  spec says and samples through `OptionFit.fitting`, round-robin across the file's parts, 12 lines.
  Because the app module cannot see `internal` members of `:core`, a one-line public wrapper
  `CompanionEngine.optionSeeds(draft, field)` calls it with every pick on the draft, and the screens use
  that.
- `field_suggest_system.txt` is the spec's new text; `models.json` `field_suggest` temperature is 0.9.
- `SuggestField` in `Common.kt`: six idea buttons, a `More ideas` button beside the existing `×` that
  passes everything shown on this field this session; while a call runs the button reads "Thinking…" and
  is disabled; a call that returns nothing new shows `Note("No new ideas this time.")` (the first call
  keeps "No ideas this time."), and the cap line is unchanged. The callback type is now
  `suspend (List<String>) -> List<String>`; the shaping fields on `LifeScreen` compile unchanged.
- The old test `suggestFieldSendsTheDraftAndTakesThreeOptions` pinned the old three-idea behaviour; it is
  now `suggestFieldSendsTheDraftAndTakesSixOptions` (seven-option reply, six returned) with every old
  assertion kept plus one for the absent `ALREADY SUGGESTED` block. New tests:
  `sixIdeasComeBackDifferentFromTheSeedsAndShown`, `seedsSpreadAcrossPartsAndRespectTheFilter`.

### Open questions for the owner or reviewer
1. `work_setup_night_shifts` far `home_with_young_kids` is in as the spec requires (item 3), though the
   spec's own section 6 point 7 notes the pair is hard together rather than impossible.
2. Option `sets` values are strings; the spec example shows numbers. Changing that needs the protected
   `OptionItem.sets` type.
3. Spec tag examples `com_long_voice_notes`, `val_fairness`, `soc_host` and `int_plant_parent` clash with
   the repo or its tests (see above); the replacements are listed there.
4. The spec writer's suggestion 2 (passing `allowedSets` to the validator in the repo test) was not
   added: the step's test list does not ask for it and no `sets` key other than `sleepShift` is used.
5. `OptionPicker`'s `More` does nothing once nothing unseen is left for a part; no "that's all" string
   was specified, so none was invented.
6. `writeFromPicks` rethrows `CancellationException` (every helper here does) while the spec says "never
   throws"; that only happens when the caller's scope is cancelled.
7. In `SuggestField` both buttons read "Thinking…" while a call is running.

### Last results
- `./gradlew :core:test --max-workers=1`: 510 tests completed, 3 failed (the three Windows-only
  `UpdateServerTest` failures), 1 skipped.
- CI: run 159, `commit: d370ffd627430cddbf527cfc81d832d954e4d58435c5b9eeb66bb76e6eb7806d`, `result: success`.
  (Runs 151, 155, 157 and 158 were also green, covering every push of B1 to B3.)

**Stopped at review point 1, waiting for the owner to say continue.**

