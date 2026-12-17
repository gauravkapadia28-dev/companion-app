# Review notes

Write a section here at each review point (see docs/round-1/deepseek-spec.md, section 1): what each step built, anything chosen or skipped and why, open questions, the last `:core:test` result and the last CI `result:` line.

## Before step 4 (already built)

- Steps 1 to 3, the retry engine (`retryPlan`, `retry`) and `BehaviourVersionPinnedTest` are in. Last `:core:test`: all passing. Last CI run on this branch: success.
- Not built yet from step 11: reactions prompting a reply, delete with Undo, quoting by relevance, single-emoji check, `noteReply` for reaction and retry outcomes.

## Review 1 (after step 5)

Built:
- **Step 4, usual hours become the routine** (commit 981cc52). `LifeEngine.usualHours()` reads one `UsualHours` per set of days from the routine's own sleep blocks (a blank-kind block whose phone is "asleep" counts as sleep) and attaches work blocks to the group whose days contain them; the seed stands in when there is no routine, or no sleep or work block. `setUsualHours(group)` writes sleep and work times into the blocks for that group's days (adding a sleep or work block when the routine has none at all), moves the morning block that began at the old wake time to the new one and trims it to the next block, refuses with `HoursResult.Clash(what)` (naming the block it runs into) changing nothing if anything still overlaps, copies the main group into `card.schedule`, and calls `replanFrom(today)`. With no routine yet it edits the seed only. The write goes through `Evolution.writeUsualHours`: a `Tx` that snapshots the routine record and patches the schedule seed on the card, so History lists it ("Usual hours") and Undo restores both. New `UsualHours`/`HoursResult` in `Life.kt`, plus `UsualHours.shifted(minutes)` for step 5. Tests: `UsualHoursTest` (8).
- **Step 5, tags take effect** (commit 9a6fccd, this one). `Timing.noticeDelayMs(state, now, pace)` scales only the notice and glance parts (quick 0.5, slow 2, patchy a fresh skewed draw 0.4 to 3 around 1); the asleep branch never draws a pace factor, so the wake-up delay is identical at every pace; the 500 ms floor stays; pacing off and crisis still skip the delay. `Engine.receive` passes `character().replyPace`. `Slips.apply(..., corrections)` drops the correction bubble when `card.fixTypos` is off (exchange and `polishOpening` pass it). `Outreach` reads `card.textsFirst`: rarely plans at most one opening a day and only on a day draw of 0.4, kept by date in the store (`outreach.rare_day`) so the midday replan gets the same answer, and raises `minScore` by 0.15; often lowers it by 0.1; sometimes is unchanged; the Settings cap, quiet hours and the two-unanswered pause are untouched. Feelings: `InnerState.advance` settles the baseline toward a resting point from `card.usualMood` (bright +0.12, low-key -0.12, even/changeable 0) and `feel()` doubles mood shifts for changeable; with mood off the baseline is still forced to 0. New `applyTagSets`/`TagSetChanges` in `Tags.kt`. Tests: `TagEffectsTest` (9) and `SimulationHarnessTest.tagEffectsOverAWeek` (the addition step 5 asks for; no existing harness test was changed).

Chosen or skipped:
- Hours groups are keyed by the sleep blocks' days; work blocks attach to the group whose days contain them (exact match first, then the smallest superset), so all-days sleep plus Mon-Fri work is one group with workDays Mon-Fri, and weekday/weekend sleep gives two groups. A work day-set that fits no group becomes a group of its own with the seed hours.
- `HoursResult`: `Ok` is a data object; `Clash(what)` carries the other block's `what` text. The overlap check runs only over blocks the edit touched; a moved morning block is checked first and never named as the clash, so a late wake names "at work" rather than the morning block.
- `TagSetChanges` holds the card with the values applied (fields directly; `emojiRate` and `usualWordsMax` on the voice profile), `sleepShift` (minutes) and `phoneAway` (evening/random) for the routine writer, `setBy` (tags.json key to the tag label that set it) and a note when tags were removed. Picking order decides ties: the last label in `added` wins. `sleepShift` and `phoneAway` are returned, not applied; step 20/25 apply them through step 4's writer (the night owl test shifts the group with `UsualHours.shifted` and calls `setUsualHours`).
- The rare day chance and the two `minScore` offsets are new `OutreachConfig` fields with the spec's defaults.

Open questions:
- With `textsFirst = rarely`, a midday replan may replace the morning's single draft with a new single opening (still at most one a day, but it spends a second write call); keeping the morning draft instead would be the alternative. Nothing blocking.
- On this Windows machine, `:core:test` fails 5 tests that also fail at the base commit 1cd5061 (checked by stashing): `GroundworkTest.replyPromptMatchesGolden` (core.autocrlf=true puts CRLF in the golden file while the prompt is LF), `UpdateServerTest` x3 (it runs `bash`), `SimulationHarnessTest.outreachGatesOverThreeMonths` (hits the 1-minute runTest limit here). CI on Linux is the green check.

Tests: `:core:test` — 364 tests, 359 passed, 1 skipped, 5 failed (the five machine-only failures above). New tests all pass: `UsualHoursTest` 8, `TagEffectsTest` 9, `SimulationHarnessTest.tagEffectsOverAWeek`.

CI: run 105, commit 981cc52 (step 4), `result: success`; run 106, commit 8460059 (step 5 and this note), `result: success`.

### Review 1 outcome (reviewer)

Verdict: **continue to step 6.** Steps 4 and 5 match the spec, nothing protected was touched, and the choices above are accepted as written.

Fixed on this branch:
- `setUsualHours` overlap check now handles blocks past midnight: a sleep from 23:30 to 09:45 was compared only on one day, so it could run into the next morning's commute or work without a clash when no morning block was there to catch it. It now compares each pair shifted by a day as well. New test `UsualHoursTest.aSleepPastMidnightThatRunsIntoWorkIsRefusedWithNoMorningBlock`.
- Windows: `.gitattributes` keeps `behaviour/**` and `core/src/test/resources/**` LF on every machine, which fixes `replyPromptMatchesGolden` there (after pulling, with nothing uncommitted in those two folders, run `rm -rf behaviour core/src/test/resources && git checkout -- behaviour core/src/test/resources` once so the files are written again with LF). `outreachGatesOverThreeMonths` now has a five-minute `runTest` timeout. `UpdateServerTest` needs `bash` and `openssl` and stays a Linux/CI-only check; on Windows, treat those three failures as expected.

Open question answered: for a rarely card, a midday replan replacing the morning's single draft is fine (still at most one a day; the extra write call is at most one a day). Leave it.

For the next steps: keep `applyTagSets` returning changes only (step 20 and 25 apply them). In step 6, `VoicePolisher` currently uses both `neverWords` and `neverDo`; restrict it to `neverWords`.

## Review 2 (after step 11)

## Review 3 (after step 27)
