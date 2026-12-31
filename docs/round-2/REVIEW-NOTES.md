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

## Review 2 (after step B8: How they look and the picture steps)

State at the start: review 1's last result (510 tests, CI run 160 success at 1c5c1a4). `behaviour/VERSION` is still 23,
MIN_APP_BUILD is still 149, and `.github/`, signing and keys are untouched.

### Step B5: How they look
Commits (d4f03b2, 19f7a1c, 965e6dd).
- `core/.../AppearanceSheet.kt`: `line(card, options)` flattens `card.appearance` to one line and folds in the
  picked appearance options (`OptionFit.text` split at ". "), skipping any phrase already contained in the text
  (case-insensitive, so a pick saying "Short dark hair." is not added twice). Joined with ". ", one trailing full
  stop, capped at 300 characters at a word (trailing punctuation dropped before the stop is re-added), and the
  image prompt's own fallback `"An ordinary-looking adult."` when everything is blank. Picks whose ids aren't in
  the catalogue add nothing. It never parses or edits names — the sanitiser replaces those later, as before.
  `AppearanceSheetTest` covers all of this (6 tests).
- `FirstRun`: `STEP_LOOKS = 3` inserted between basics and personality, the later steps shift by one,
  `CHARACTER_STEPS = 5`; `characterStepNumber` now runs 1 to 5. `FirstRunTest`'s old `STEP_HOURS` count moved from
  4 to 5 (the renumbering, not a weakened assertion) and a new test walks the five steps in order.
- `FirstRunScreen`: "How they look" is step 2 of 5 (counts on the other steps read 1 of 5, 3 of 5, 4 of 5,
  5 of 5). It has the note, `SuggestField("How they look", appearance, minLines = 2)`, the appearance picker
  with "Write it from my picks", and `TextButton("Skip for now")` that advances without filling anything.
- `WhoTheyAreScreen`: a "How they look" section between Basics and Personality with the same Suggest, picker
  and `FieldHistory`; `whoFieldLabels` and `SuggestFields.NAMES` are unchanged (`appearance` is not one of the
  shaping fields).
- `CompanionImages.buildPrompt`: before the descriptions it now starts with `HOW THEY LOOK`, the sheet line, and
  `Start from HOW THEY LOOK; use the descriptions only for what they agree on.`. The one test that pinned the
  old request text (`promptUsesTheDescriptionsAndOnlyTheAllowedCardFields`) now expects that header; nothing else
  in the function moved.

### Step B6: Pictures settings
Commits (832e1a2, bfd8b9e, e5d54c7).
- `UserSettings.imagesEnabled: Boolean? = null`, `imagesMaxUsdPerImage: Double? = null` (null = the behaviour's
  block, so old saved settings load and pictures ship off).
- `core/.../PictureSettings.kt`: `config(settings, base)` applies the two overrides, the limit being
  `min(base, asked)` clamped to at least $0.005; `summary(on, today, cost)` gives `"Off"` or
  `"On · 2 today · $0.02"`. `PictureSettingsTest` (3 tests) covers the switch, the limit only going down, and
  the summary.
- `Engine.imageMaker` is one lazy `ImageMaker`; it re-reads the settings on every call through the config thunk and
  passes the same effective config to `router.generateImage`, so the switch and limit take effect at once.
- `SettingsText.pictures` + the "Pictures" row on Settings (after Looking things up, before Models and spending),
  with today's count from `sentToday(true) + sentToday(false)` and today's `image_gen` cost from the store's
  recent calls.
- Settings > Pictures (`Screens.PICTURE_SETTINGS = "picture_settings"`, wired in `Root.kt`): the stop notice
  card first (even while pictures are off) with `Turn back on` calling `resume()` and showing "Picture making
  is back on."; the switch "Make pictures of their day" saving `imagesEnabled`; a note for on and one for off;
  "How they're made" with the two model names ("Two takes each: … then …. You keep one."), size and quality
  (the behaviour's `"1K"`/`"low"`, `"default"` if ever blank) and the per-day allowance; "Spending" with the
  per-picture limit field clamped 0.005..0.05, the hard-limit note, today's count in the spend line's style
  (`Today: 2 pictures · $0.02`), "No pictures made today." when none, and the cap note. Nothing on the page makes
  a call.
- `ChatScreen`: the stop notice as a slim card under the header with the same `Turn back on`.

### Step B7: the profile set and take records
Commits (65b8fb1, 953bdab, c0854d4). The spec's last two commits were done as two with a cleaner boundary: the
scenes in core, then the whole screen flow (making and keeping are one flow in the screen).
- `core/.../PictureTakes.kt`: `StoredTake(model, path, costUsd, problem)` and `PictureTakes.save/load/clear` in
  the store under `picture_takes.<id>`; absent or unreadable JSON reads as empty. `PictureTakesTest`.
- `Images.saveGenerated(bytes, prefix = "gen_")`: writes the JPEG into the images folder the way `save` does and
  returns the path, or null when there was nothing to write or the write failed; a name collision gets a counter.
- `core/.../ProfilePictures.kt`: the four fixed scenes (main portrait, a different setting, a candid moment,
  full-length) and `prompt(sheet, scene, age, names)` going through `ImagePrompt.build` then
  `ImageSanitiser.clean`. `ProfilePicturesTest` (4 tests).
- `PicturesScreen`: a "Make their pictures" section above Add with the cost note ("Four pictures… about $0.04…
  You keep one take from each.") and the button, enabled only when pictures are on, not stopped and the set has
  room; exactly one reason shows as a Note (off first, then the stop notice, then full). While a run is going the
  button reads "Making the main picture…" then "Making picture 2 of 4…" and so on. On tap a suspend `makeThem()`
  runs on `app.scope` (a remembered job; leaving the screen cancels it): each scene's prompt through
  `ProfilePictures.prompt`, pictures 2–4 carrying one reference — the kept main as a base64 data URL through
  `engine.imageBytes` — `imageMaker.make(prompt, references, asked = true)`, usable takes saved with
  `Images.saveGenerated`, a take that failed listed as "Couldn't make a take with <friendly model>: <problem>",
  "Couldn't make that picture." when none survived, and the run stops on a refusal, the hard stop (with
  `stopNotice()` as a Note, after the current keep), a cap failure ("Today's cap of $x.xx is reached.", after any
  current keep) or a full set. Take records are saved before the keep dialog, so closing the screen mid-keep
  leaves the takes on disk with their record.
- The keeping dialog ("Keep one of these", no cancel) shows each take at 120dp with its friendly model name; a
  single take still asks. Keeping adds it to the ten (`images.add`), deletes the other file and clears the record,
  with `messages.show("Kept in their pictures.")`; a full set shows "No room left in their ten pictures.", deletes
  every take file and clears the record. The screen deletes take files through `Images.delete` directly.

### Step B8: pictures in the chat
Commits (7158ad0, fd2bc4a, d868319, 5d2db66), plus two small CI fixes (d0c96e3, 329b9dd, below).
- `Message.KIND_PICTURE = "picture"` (not in `canEditOrDelete`). `ReadResult.picture`, parsed from `"picture"`,
  and a line in `read_system.txt` asking for it when they ask for a picture, a selfie or to see them. In
  `Engine.exchange()` exactly one new line after the read: `if (read.picture) store.put("image.request",
  clock.now().toString())` (literal, not replay-guarded, as the spec words it). `Engine.sendPicture(caption,
  exchangeId)` adds a KIND_PICTURE message. Two other Engine additions were needed for the shared instance:
  `saveGeneratedImage` (the app sets `Images.saveGenerated(…, "gen_chat_")`) and the lazy `pictureMoments`.
  `ChatEngineTest.aPictureRequestSetsTheRequestMarker` covers the marker and its absence.
- `core/.../PictureMoments.kt`: `decide(askedToday, askAfter, pendingAsk, userMessage)` (Make under the limit,
  AskFirst at it, and with a pending ask anything but a refusal — a fixed lower-case refusal list — is Make),
  `promptFor(scene)` (appearance sheet + scene through the sanitiser, names replaced, no other card fields),
  `make(id, scene, asked)` (never throws; null on refusal or `notTried`; usable takes saved and recorded under
  `id`), and `keep(id, takeIndex, add)` returning the kept path or the plain reason (`FULL`, `GONE`), deleting
  the other files and clearing the record. `PictureMomentsTest` (5 tests) covers all of it.
- `Outreach`: `outreach_plan_system.txt` gains the `picture` idea kind, one sentence that a picture idea's topic
  is a plain scene line, and `picture` in the output JSON's kind list. `plan()` passes the chosen ideas through
  `capPictures(…, pictureSlotsLeft(d))`: pictures only when `imageMaker.maySendUnasked()`, capped at the day's
  allowance counting non-dropped picture openings already planned; otherwise picture ideas are dropped entirely.
  `deliverDue` (the `when` around `gate`'s answer became an if/else — no behavioural change) sends picture
  openings through `deliverPicture`: `make("outreach_" + id, scene = topic, asked = false)`, and only with a
  take: one KIND_PICTURE message whose caption is the opening's first bubble, takes moved to the message id,
  `Opening.messageIds = [id]`, the why line saved; otherwise the opening is dropped with a plain reason.
  Three new `OutreachTest` tests: the allowance cap (and pictures off dropping them all), the picture bubble,
  and the drop with no takes.
- `ExchangeScheduler.askedPicture(app, out)`, launched on `app.scope` after `deliver()` in both `Replied`
  branches (due exchange and retry): reads and clears the marker; `decide(askedToday = sentToday(true),
  askAfter = the effective askAfterPerDay, pendingAsk = "image.ask_pending" is today, last user text)`.
  Nothing clears the pending ask; AskFirst adds the exact text "That's ten pictures already today. Want another
  one?" as a KIND_TEXT bubble with typing and sets the pending ask; Make uses `"chat_" + last reply message id`,
  a scene from `life.liveState(now)`'s activity and the time of day (never chat text), `asked = true`, and on
  success `sendPicture("", exchangeId = the reply's)` with takes moved to the message id and delivered.
- `ChatScreen`: a picture bubble draws its takes side by side at 140dp; under two takes, "Tap one to keep it in
  their pictures."; tapping calls `pictureMoments.keep(m.id.toString(), index, images::add)`, shows
  "Kept in their pictures." and the bubble then draws just the kept take. A full set shows its message and the
  bubble shows `PictureMoments.GONE` in place of the takes. Picture bubbles take no long-press sheet and no heart
  double-tap; `ChatSheets.MessageSheet` shows no reaction chips and no actions for a picture message.
- **CI fixes.** Runs after c0854d4 and d868319 failed `:app:compileReleaseKotlin` on `PicturesScreen.kt` (the app
  module cannot smart-cast a `:core` val property, `picture.stopNotice`; fixed in d0c96e3 with `let`). Run 167
  failed on `ChatScreen.kt` (`PictureTakes.load/keep` take a String id; the message id is passed as a string
  since 329b9dd). The core tests were green throughout; run 168 (329b9dd) is the green run for B5–B8.

### Open questions for the owner or reviewer (review 2)
1. A picture kept from the chat: the spec says `keep` clears the takes record, so after the app restarts the
   kept picture's bubble shows only its caption (the picture itself is in their ten on the Pictures screen). The
   bubble shows just the kept picture while the screen stays open. If it should always show its kept image, we
   need a message-to-picture link or to keep the record after a keep.
2. Engine gains two small additions beyond the spec's file list: `saveGeneratedImage` (the app's save hook,
   beside `imageBytes`) and the lazy `pictureMoments` so outreach and the scheduler share one instance. Also
   `CompanionApp` now wires `engine.deleteImageFile = Images.delete` (it was never wired in the app before) and
   `engine.saveGeneratedImage`.
3. The asked-picture scene: `LiveState` only carries availability, activity and until (no block or where), so the
   scene is "<time of day>, <activity>" with "free time" as the fallback, still only from life, never chat.
4. After a cap failure with no usable take, both "Couldn't make that picture." and "Today's cap of $x.xx is
   reached." are noted, then the run stops.
5. A full set on the Pictures screen mid-run stops the run after clearing the record; take records exist only
   until the keep step (a closed screen keeps them on disk, as the spec asks).
6. `PictureMoments.make` records only usable takes; a failed take's problem is shown on the screen or in the
   dropped opening's note, never in the record.

### Last results
- `./gradlew :core:test --max-workers=1`: 535 tests completed, 3 failed (the three Windows-only
  `UpdateServerTest` tests), 1 skipped.
- CI: run 168, `commit: 329b9dd11084dbcf888488c96b39cd33a6a2bb1980788806ab5afc4f021d3f24`, `result: success`.
  (Run 161 for 965e6dd was green; runs 162–167 had the two app-compile fixes above.)

**Stopped at review point 2, waiting for the owner to say continue.**

## Review 3 (after step B10: the whole of part B)

State at the start: review 2's last result (535 tests, CI run 168 success at 329b9dd).

### Step B9: Pool status
Commits (e91ac76, ca513c7).
- `ModelPages.kt`: on Models and spending, under the Advanced section, a `SummaryRow("Model pool", summary,
  onClick = onPool)`: `"Not checked yet"` when `app.router.poolKeeper.lastRun() == 0`, else
  `"Checked " + callFmt.format(Date(lastRun))` (the same `d MMM HH:mm` format Recent calls uses). `onPool` is
  wired in `Root.kt` to `push(Route(Screens.POOL_STATUS))`, with `Screens.POOL_STATUS = "pool_status"` (the name
  and string from the section 4 table) and its `when` branch.
- `PoolStatusScreen(app, onBack)`: `TopBar("Model pool")`; the read-only note exactly as specified; the
  `Check now` button (reads `Checking…` and is disabled while a check runs) running
  `poolKeeper.refresh(force = true)` on `app.scope`, with the states re-read from the store (the store's change
  flow bumps `version`, so the cards redraw) and `Note("Couldn't check just now. The nightly check will try
  again.")` on failure; one `Card` per model in file order with the friendly name, `Note(m.id)`, the state line
  (`Note("Not checked yet.")` / `Up · served by <provider> · $<in> in, $<out> out per million` when known /
  `Note(state.reason)`), and `Note("Checked " + checkedAt)` when there is a state; the footer
  `Last full check: …` or `It has not run yet. It runs by itself every night.`; the
  `The model pool isn't on in this behaviour release.` note with no cards when the pool is disabled or empty.
  Nothing else on the page acts; `ModelPool.kt`, `Router.plan` and routing are untouched, and `refresh` is only
  called from Check now. No new core tests (the step asks for none; `PoolTest` covers `PoolKeeper`).

### Step B10: the route and string pass
Commit (7f20a94). No behaviour change; three stale screen doc comments fixed for accuracy (Settings now seven
rows with Pictures named, Pictures' new "Make their pictures" section, Models and spending's new Model pool
row). The walks are in "The three walks" below.

### What part B built, in brief
- **B1** the option picker, `field_from_picks` (optional prompt so older behaviour releases still load) and
  "Write it from my picks"; **B2** the nine option catalogues complete and 200 new tag labels, with the
  must-have options and far links checked; **B3** the pickers on first run and Who they are; **B4** Suggest six
  with seeds, `More ideas` and the new suggest prompt.
- **B5** How they look: the appearance sheet that grounds picture prompts, the new first-run step 2 of 5, the
  Who they are section, and the image prompt request starting from the sheet.
- **B6** Pictures settings: `imagesEnabled` / `imagesMaxUsdPerImage`, `PictureSettings`, one `imageMaker`, the
  Settings row and Settings > Pictures page, and the stop notice in the chat top bar.
- **B7** The profile picture set: take records, generated-file saving, the four scenes, and "Make their
  pictures" with progress, per-take notes, keeping one take (with the takes on disk if the screen is closed
  mid-keep).
- **B8** Pictures in the chat: `KIND_PICTURE`, the `image.request` marker from the read, `PictureMoments`,
  picture openings in outreach planning and delivery, asked-for pictures after a reply (with the "that's ten"
  offer), and the picture bubble with tap-to-keep.
- **B9** The Model pool page: the row under Advanced and the read-only page with Check now.
- **B10** The route walk, the string pass, the compatibility walk, the full runs and these notes.

Nothing outside the step files was changed: `behaviour/VERSION` is still **23**, `MIN_APP_BUILD` is still 149,
and `.github/`, signing and keys are untouched (checked with `git diff --name-only 1c5c1a4..HEAD` and
`git diff --name-only origin/claude/project-thread-fvng3n..HEAD` for those paths). No push to `main`, no release
and no tag was made, and no pull request was opened; all work is on `claude/round-2-cline`.

### The three walks

**1. The route walk.** Run as a code walk (there is no Android SDK or emulator on this machine; `settings.gradle.kts`
only includes `:app` with `-PwithApp=true` and `ANDROID_HOME`, so the app is compiled and run by CI).
- Fresh install: `Screens.FIRST_RUN` → Welcome → Your key → The basics → **How they look** (2 of 5) → Their
  personality → Their story → Their hours → How they text → Finish → (phone setup when writing first is on) →
  chat. `FirstRunScreen`'s `when (state.step)` branches in that order; `FirstRun.next/back` still skip the phone
  step when outreach is off; `resumeStep` keeps a saved `STEP_LOOKS`.
- From the chat: their page (`THEIR_PAGE`) → Who they are (`WHO_ARE`) with every picker (work, personality,
  values, interests, biography, home, family, friends, and appearance under How they look) → `pageRoute`
  maps every `PageTarget` (exhaustive `when`, so a new target cannot be forgotten); Pictures (`PICTURES`) →
  "Make their pictures"; Settings (`SETTINGS`) lists seven rows: Chat, Messages they start, Looking things up,
  **Pictures** (`PICTURE_SETTINGS`, new), Models and spending (`MODELS`), Your data, Developer. Models and
  spending has the **Model pool** row under Advanced (`POOL_STATUS`, new).
- Checked by script: every `Screens` constant has a `when` branch (all 44; `CHAT` is the `else`), every
  `push(Route(Screens.…))` target is a defined constant, and no constant is unreachable (no orphans). Back is
  `pop()` everywhere, so it returns one screen up.
- Note: the first-run and picker paths were not tapped through on a device (none here); the earlier steps'
  compose code is the only thing CI compiles, so a quick manual pass on a phone is still worth it before release.

**2. The string pass.** Every part-B label, Note and button was read against the house rules and against the
spec's wording (the notes match the spec verbatim where it gives text). Findings: none needing a change — no
exclamation marks in system text, British-leaning spellings throughout ("behaviour", "couldn't", "isn't",
"colour" in the catalogue labels), plain sentences. The only edits in the pass were three stale doc comments.

**3. The compatibility walk.**
- A round-1 card (no `appearance`, no `picks`) loads: `AppearanceFieldTest.aCardSavedBeforeTheFieldStillReads`
  decodes an old card JSON and gets the empty defaults; `theContextOnlyChangesWhenTheFieldIsFilled` shows the
  suggest context, the profile hash and the empty-field list are unchanged when the field is empty (so an
  existing profile still reads up to date); `picks` defaults to empty, so all the pickers show nothing picked
  and work from there.
- An older behaviour release (no `options_*` files, no new prompts): `Behaviour` loads with `options` empty;
  `OptionPicker` returns early when a field has no catalogue (`if (file == null) return`), so the pickers are
  gone and `PickedField` draws nothing; `writeFromPicks` returns `""` without a catalogue and falls back to the
  plain joined text when the prompt or reply is missing or bad; `field_from_picks_system` is loaded only
  through `OPTIONAL_PROMPTS` (absent it is simply not there — `FieldFromPicksTest` asserts it is not in
  `Behaviour.PROMPTS`); `ProfilePictures`/`PictureMoments` never run without the pool of options or the app's
  hooks because the UI is gated on `imagesEnabled` (off by default).
- `IntimacyBridgeTest` passes unchanged; the Companion 2 snapshot is byte-identical (it was in every green
  `:core:test` run through the round).

**4. The full runs.**
- `./gradlew :core:test --max-workers=1`: 535 tests completed, 3 failed (the three Windows-only
  `UpdateServerTest` tests), 1 skipped. `./gradlew -PwithApp=true :app:assembleDebug` cannot run here (no
  Android SDK); CI compiles and tests the app on every push instead.

### Open questions for the owner or reviewer (whole round)
The review 1 and review 2 lists still stand; repeated here in short:
1. `work_setup_night_shifts` far `home_with_young_kids` kept as the spec asks, though the spec's own note calls
   the pair hard together rather than impossible.
2. Option `sets` are strings (the protected type); three spec tag examples were renamed to avoid clashes and a
   banned word (review 1, section B2).
3. The spec writer's suggestion 2 (`allowedSets` in the repo validator test) was not added.
4. `OptionPicker`'s `More` and `SuggestField`'s two "Thinking…" buttons behave as noted at review 1.
5. A picture kept from the chat shows the kept image only while the screen stays open (the takes record is
   cleared as the spec says); after a restart the bubble shows its caption. A message-to-picture link would fix
   it if wanted.
6. Engine gained `saveGeneratedImage` and `pictureMoments` beyond the spec's file list, and `CompanionApp` now
   wires `deleteImageFile` (never wired before).
7. The asked-picture scene is "<time of day>, <activity>" from `life.liveState` only, since `LiveState` carries
   no block or place.
8. The pool page was checked by reading it and by CI compiling it; a manual look on a phone (Check now against
   a real key) has not been done here.

### Last results
- `./gradlew :core:test --max-workers=1`: 535 tests completed, 3 failed (the three Windows-only
  `UpdateServerTest` tests), 1 skipped.
- CI: run 171, `commit: 7f20a94f98f7d65f1e459dacf787988ba2e1d3e9447b954b5717608426738ec7`, `result: success`.
  Runs 161, 168, 169, 170 and 171 were green (B5, the end of B8 after two app-compile fixes, review 2's notes,
  B9 and B10's code pass); runs 162–167 had the two app-compile fixes written up under review 2.

**Stopped at review point 3. Nothing further is started until the owner says so.**

## Fixes (phase 1)

All seven fixes from the checklist are on `claude/round-2-cline`; `behaviour/VERSION` is still 23, and `.github/`, signing and keys were untouched.

- **R3** (`79e5920`, CI run 173 `success`): `pendingAskToday` clears any stored value that is not today's date and returns false, the least reading of "an ask from an earlier day ends" (it also ends a value from a later date if the clock moved back).
- **R2** (`db70951`, CI run 174 `success`): the picture-plan line is appended in `Engine.exchange()`'s `extra` builder after the cue line; no prompt file changed.
- **R1** (`90598ed`, CI run 175 `success`): `DataWiper.wipe` has no engine reference, so it gained optional `deleteFile: (String) -> Unit = {}` and `keepPaths: () -> Set<String> = { emptySet() }` parameters (existing callers still compile), and the single app call site in `DataScreen.kt` passes `app.engine.deleteImageFile` and `app.engine.companionImages.all()` paths so "Delete the chat" really deletes unkept take files while keeping any path still in the ten.
- **S1** (`b1f37bf`, CI run 176 `success`): one `sceneFor` rule for asked, outreach and profile pictures; the People list names join the sanitiser's names.
- **S2** (`80b49d3`, CI run 177 `success`): `estimateSetUsd` reads listed prices from `ImageMaker.KEY_PRICE`'s one-day cache; `ImageGen.kt` untouched.
- **S3** (`33e921b`, CI run 178 `success`): `ImageMaker.make` gained `counted: Boolean = true`; only the two `count` calls changed.
- **S4** (`334d9c9`, run 179 `failure` on `:app:compileReleaseKotlin`, then `8d97fd1`, CI run 180 `success`): the checklist's hook passed the `add` lambda as a trailing lambda, which Kotlin binds to the last parameter (`days`), so the hook now passes `add = {...}` explicitly. The `tidyOldTakes` signature and all core tests are unchanged.
- **S5** (`6fe9cea`, CI run 181 `success`): two text-only replacements in `outreach_plan_system.txt`, no em dash remains.
- **S6** (`42be868`, CI run 182 `success`): `OptionPicker` remembers which parts reported nothing unseen and clears that on a chip toggle or Clear; `SuggestField` tracks which of its two buttons is running so only the pressed one reads "Thinking…".



## Behaviour version 24 (Dec 18)
behaviour/VERSION 23 -> 24 and behaviour/MIN_APP_BUILD 149 -> 191 (the build this push makes), with the owner's yes on Dec 18. BehaviourVersionPinnedTest moved to 24. Not merged into main.
