# A5 · The same person on every screen

**Two small passes.** Finish and test the first before opening the second set of files. Existing typed week and local picker are prerequisites. Preserve a single main-app character. No paid calls for conversion.

## A5a · Effective facts

Start in Model, FieldFromPicks, SelectiveContext, SuggestContext and Profile. Define one deterministic read of the current draft or committed card, never a second AI biography. Give every fact field, local source ID, display text and origin. For each field combine active local choices, custom answers and independent notes. Group week facts by activity ID. Preserve ordered IDs, treat duplicate normalized assertions as one and never insert unsupported IDs into a prompt. For unknown imports preserve the original label as editable unverified detail. Invalidate affected outputs on catalogue meaning changes.

- A choice is immediately meaningful. **Write from choices** produces a preview with Use, Edit, Discard and an explicit list of omitted choices. A short draft does not deselect anything. Store the accepted draft's source IDs and revision. Derived prose is a presentation of those facts, not an extra vote. Changing a dependent pick marks that draft stale and excludes stale generated content from active facts until reconciled. Retain the text in history.
- Independent notes remain authored facts. When removing a choice, show any notes in that field beside it. If both exist, require Keep as written, Edit or Archive note on a conflicting edit. Do not guess how to rewrite an anecdote. Offer this same review on legacy mixed fields when edited. Conservative deterministic contradiction checks can flag known exclusive choices, never silently delete free text. Unrelated edits must not force a full-profile review.
- Include pick IDs, resolved text, active notes and grouped week in Profile.sourceOf. Mark outdated once on relevant change. Suggestions see current partial work across topics in either order. Fill the rest considers picked-only fields filled. Protect newer edits from late drafts. Preserve existing selective reply budgets and corrections. The full-context fallback reads the same facts. Scout gets only relevant current interests or work signals under existing privacy rules. Pictures get approved visual details only. V2 export uses resolved public description and actual relationship kind when custom label is blank, plus the native structured extension. Normal Sync uses these same facts.
- Save through an explicit change review. Keep history and conditional Undo with Evolution. Capture the original revision, compare again on apply, and list affected fields on conflict. Don't turn failed consequence analysis into silent unconditional application. Offer Retry or a local preview of only known direct effects. Leave nonlocal suggestions optional.

Test a picked-only interest in suggestion, preview, profile freshness, reply selection and export. Test a stale generated job, retained manual anecdote, notes-only profile, legacy mixed field and out-of-date draft. Assert one relevant fact, no stale alternate and no change to unrelated fields.

## A5b · One actual timetable

Start in Model.SimpleSchedule, Life.RoutineBlock, LifeEngine, HoursCopy, Timing.Schedule, LifeScreen and TheirPage. Current defaults imply a weekday job. Blank days fall back to weekdays in defaultRoutine and retain seed values in edits. Timing's fallback names it “at work”. Fix all paths together.

- For a new card seed only sleep at 23:45–07:30, editable. Unknown commitments are flexible time. Preserve already configured legacy hours, including apparent default matches. Label unbound legacy periods “Regular commitment” with Assign and Clear. Do not reinterpret old hand-authored blocks merely because a card changed.
- **Routine and hours** shows Sleep followed by each activity, with **Add hours**, **Varies** or **No fixed hours**. Select day chips, local start/end and phone Nearby or Away. Multiple blocks per activity are valid. Link through persistent activity and block IDs. Until saved, edits are draft only. The top summary uses grouped routine blocks. SimpleSchedule is compatibility input for legacy records only. No flattening all jobs into the first available work slot.
- Preserve sleep and explicitly saved times, with zero jitter on exact commitments. No fabricated lunch at a workplace or commute. Travel requires explicit travel time and an in-person destination. Split overnight periods across local dates for conflict and live-state checks. Intervals include start, exclude end. Reject equal endpoints, overlap and invalid local times with a named clash. Adjacent periods are valid. Never silently move sleep for a new shift.
- Recompute today and upcoming plans on save via LifeEngine.replanFrom, preserving past events and unrelated manual exceptions. Ensure status, normal reply timing, TagPick changes, outreach and fallback all read the same applicable block. Background life drafts can fill flexible windows only. Recheck pending scheduled openings against current facts before delivery. Never resend an already delivered opening after a replan.

**Clock cases** · Mira studies Mon/Wed 10–12 phone nearby, works Sat 08–14 away and never specified a commute. Wed 10:30 studying. Sat 09:00 busy away. Sat 14:00 flexible. Sun no phantom job. Delete Saturday, reopen, replan and undo. Verify old alerts are not duplicated. Repeat with a remote teacher, retired profile, blank legacy days, a Fri 22–Sat 02 shift with adjusted sleep, midnight, time-zone change and a tag conflicting with sleep.

## A5a · Decide whose words survive an edit

**Hard boundary** · Reuse one resolver at read time. Keep its inputs explicit, including the card being edited, the active catalogue revision and known corrections. Do not let it reach into a globally saved character when asked to render a draft. The resolver emits facts with source IDs. Consumers decide how much to expose. A full snapshot, one conversation turn and a photo have very different audiences.

| Input state | Active meaning | Visible to the editor |
|---|---|---|
| Ordered picks only | One assertion per choice per owner, even when prose is blank. | Checked choices. Generated paragraph is optional. |
| Manual notes only | User text with its original spelling, punctuation and paragraphs. | Never synthesize checked chips from keyword matches. |
| Picks and an accepted summary | Picks and any explicitly independent notes. Do not count the summary twice. | Label the text “Drafted from these choices”. Provide Edit and Keep as my words. |
| Edited generated text | Keep it as a user-edited draft linked to its sources. On acceptance show the independent-note choice. | Show omitted selections. Editing grammar alone must not sever the link silently. |
| A source disappears | Remove the active assertion and exclude its dependent stale draft. | Keep the old text in history and offer Update draft or Edit as my words. No auto-generation. |
| Imported note contradicts one pick | Keep both visible, block the disputed detail from active use until resolved. Unrelated facts still work. | Show the exact pair. Use my words removes the conflicting pick. Use choice archives the conflicting sentence only after review. |
| A different past period or a second role | Both facts with separate owners or time qualifiers. | Never collapse two same-named jobs merely because their text matches. |

Do not attempt to infer every contradiction with regular expressions. Flag explicit replacements, saved source links and existing correction rules first. Normalize only for comparison. Whitespace, case and harmless punctuation may deduplicate exact assertions within an owner. Keep negation, quantities, names, tense and time words. “Used to work Saturdays” does not mean “works Saturdays”. A generic interest in coffee is not a former employer.

**Review identity** · A change set captures the person, edited paths, source values, draft revision, derived effects and linked routine IDs. On apply compare against the latest committed state in the same transaction. Unrelated manual changes survive. On a changed path show saved and proposed values and require review again. Evolution.bibleEdits operates on configured text fields. It can be empty when picks, activity structure, tags or routine links changed. Compute structural differences independently and keep a single History item. Do not apply a stale serialized whole card. Suppress invalidation only for true no-ops.

**Downstream checks** · Profile.sourceHash must have a deterministic order, independent of map serialization, device locale and temporary draft IDs. A label correction with unchanged meaning should not dirty a clean profile. A newly selected assertion should. A reordering that changes the lead activity affects only outputs that display a lead. Preserve the clean status of untouched legacy cards when introducing the new comparison. SelectiveContext has early branches for photo, sensitive moments and greetings. Test them individually. Resolve appearance picks for photo context, keep unrelated private biography out of image requests, and avoid sending every profile detail in a greeting. A compact projection in a role prompt must not bypass the existing privacy checks on the actual outgoing provider request.

## A5b · Calendar rules the display cannot decide by itself

Use wall-clock times in the active local zone. Weekday labels mean the day a commitment starts. The editor shows one overnight block, even though interval comparisons use segments on both days. On a daylight-saving gap advance a nonexistent endpoint to the first valid minute. For an ambiguous repeated local time pick the earlier start and later end. If normalization collapses the block, flag it rather than stretching it. A timezone change invalidates future dated plans, never the timestamps of delivered messages.

| Time in the selected week | Expected with Fri 22:00 to Sat 02:00, phone away, sleep Sat 03:00–10:00 |
|---|---|
| Fri 21:59 | No shift. A prior block may end at 22:00. |
| Fri 22:00 and Sat 00:01 | Same commitment identity. Busy away until 02:00. No duplicate “start shift” or false sleep. |
| Sat 01:59 and 02:00 | Busy then free. An adjacent block may start at 02:00. |
| Sat 03:00 and 10:00 | Asleep then awake. No weekday fallback. |

LifeEngine.expandBlock currently treats some after-midnight sleep starts as belonging to the preceding evening. Translate that legacy convention once. Do not advance an explicit Saturday 03:00 sleep to Sunday. Check yesterday’s cross-midnight tail before computing today's free time. Replanning one changed date must reconsider neighbours for crossing periods. A shift ending after midnight on Sunday also needs a Monday overlap check.

**Precedence** · Explicit dated exceptions take precedence over repeating commitments. Existing one-off travel and sick days should change the displayed situation without permanently deleting regular blocks. Never convert a nurse's hospital shift into remote office work automatically. If illness overrides an in-person shift, display the exception as resting or unavailable. Preserve the next normal shift. Planned sleep and protected commitments take precedence over generated filler. Auto-filled lunch, commute or jitter must not clip a session the owner set. Guard against the current duration-sorted paint order overriding it.

**After committing a change** · Record the new routine revision with the edit. Invalidate affected plan dates and identify queued openings referencing superseded facts before delivery. Replan after commit under the existing life synchronization, without holding a database transaction open during scheduling. If the process stops after saving, a revision mismatch forces recomputation on the next read. Never replay an old turn to regenerate a timeline. An old outgoing message remains historical even after a role ends. Test liveState with and without the stored DayPlan and with the failure fallback. All must agree on exact times.

## Mistral worksheets · A5a and A5b

**A5a** · Trace source → resolver → consumer for Profile, SuggestContext, SelectiveContext including early returns, Scout, PicturePrompt and CardExport. Per consumer list actual current symbols, one input with only picks, one stale-draft input, expected included and excluded literal markers, and the closest test file. Include the empty bibleEdits case. No real prompts or user data.

**A5b** · Expand the clock table into input rows with explicit date, local zone, start and end dates, phone state, expected availability and next transition. Use Friday 8 January 2027 in Asia/Kolkata, then repeat crossing Sunday into Monday. Include an adjacency, a one-minute overlap, clear-last-job and a moved sleep block. Map each to the current routine builder, live read and fallback. Output separate A5a and A5b files. No new scheduling assumptions.
