# A2 · A selection stays under my finger

**Outcome** · Identical controls in setup and later editing. Only one topic mounts at a time. Typing, picking and searching are offline. No suggestion or writing call until explicitly requested.

**Start here** · UI OptionPicker, CharacterParts.PersonalityTags, Common.SuggestField, FirstRunScreen, WhoTheyAreScreen. Core OptionCatalog, OptionFit, Tags, TagPick, FirstRun. Android CompanionApp and behaviour loading. Existing fitting excludes selected IDs, search prepends them, normal browsing moves them up, More excludes only the last window. Diagnose visual displacement separately from persisted loss.

1. At the top show the topic name, number chosen and **View chosen**. This opens a sheet grouped by question, including custom and unresolved imported values. Don’t insert another growing chip cloud above the list. Keep **Done** visible above the keyboard.
2. Each question shows eight stable choices at first. **Show 8 more** appends unseen IDs, retaining position. Keep a fixed checkmark slot so checking cannot reflow neighbours. A second tap deselects in place. Preserve layout for rapid taps, scroll, rotation, reopening the chosen sheet and clearing search. Restore by question and item ID. Announce label, checked state and group to TalkBack.
3. Build order once per visit from direct matches to current structured facts, then near matches, then authored order. Freeze already visible IDs. Refresh unopened sections and new suggestions when inputs change. Expose **Refresh ideas** to explicitly reorder. For dependent questions, reveal below the parent without stealing focus. Retain hidden selected details in View chosen.
4. Search across the current topic, not chat or the web. Label e.g. “Find a course, job or activity”. Match normalized labels, aliases and text in that order. Return stable, paged, grouped results with no hidden 100-result ceiling. Empty result offers **Add “[text]”** in the current question. Keep custom details local to this profile. Changing the search must never change a selection.
5. A genuine single choice uses radio semantics. Show “Replace X with Y?” when other details depend on X, otherwise swap visibly with Undo. An incompatibility names both sides. Show Replace, Cancel and Keep both for plausible combinations. Never allow “none” and an affirmative option in the same scope. Cross-field resolution removes the actual blocking ID in its owning field. Undo restores the whole action, including dependent picks.
6. Tag effects use the same preview in both editors. Display concrete effects such as “Reply pace · steady → quick”. Apply through planTagPick, record prior values and source. Latest explicitly approved tag wins. Removing it restores the previous applicable value only if no later manual edit intervened. For a routine clash keep the current hours and show why. A tag with no setting says “Guides how they write”. Never imply every tag changes timing.
7. Keep one ordered edit stream per draft. Each tap acts on current state. Persist discrete actions off the UI thread in order, coalesce typing for at most 250 ms, flush before navigation, Save and background. Never claim saved until durable. Keep recovery data separate from the committed card. Back from a dirty existing profile offers Save, Keep editing and Discard. Save failures preserve the draft. Treat exceptions separately from empty changes in WhoTheyAreScreen. Late AI results remain previews tied to the original draft revision.

**Performance decision** · Index the active catalogue once by ID, part, normalized words, prerequisites and reverse conflicts. Rebuild on behaviour change. Compute selected context once per draft revision. Lazily render visible rows. Avoid per-chip reads, per-part all-file scans, synchronous whole-draft writes and reloading every field on store notifications. Measure before optimizing startup. Preserve existing behaviour update validation.

**Acceptance** · On a named mid-range Android phone or named emulator, compare identical build types before and after. Use 10 cold launches and 30 warm topic opens. Record P50/P95 from tap to interactive options, input to visible result and missed frames for 50 taps with 0 and 150 picks. Targets are cold list within 800 ms from topic tap, warm P95 ≤200 ms, check P95 ≤100 ms, search P95 ≤150 ms. Record startup separately. No device means unmeasured. No phantom deselection across A→B→A, 25 rapid checks, page 3, conflicting choices, commit, killed process after save, reopen and export/import. Test tag removal after a manual override and a failed Save. Assert zero provider calls.

## Decisions for state, conflict resolution and speed

### A2.1 · Separate three kinds of state

- The **draft** owns the ordered selection, notes, settings effects, base revision and unsaved edits. Keep one writer for both the wizard and later editor. A tap sends an ID and action to that writer. Do not construct a replacement card from a composable's captured snapshot. A rapid A, B, A sequence ends with B.
- The **visible order** belongs to this topic visit. Retain a list of IDs per question and a cursor into eligible unseen candidates. Never use the candidate list as the rendered list. OptionFit.fitting currently excludes selected IDs and reshuffles. Joining that result to a separate Selected section recreates the reported disappearance. Resolve each displayed ID against the latest draft for its checkmark. Give rows stable keys including activity and question. Show a vanished catalogue item by saved label in View chosen, with Remove still available.
- **Search** owns its query, results and scroll anchor. Recompute for a new normalized query or catalogue version. Within one query keep checked results in their slots. Clear restores the previous browse anchor, page size and checked state. Reject a late result if a newer query or topic is active. A query is never automatically saved as character prose.

Do not save the entire catalogue, card or result pages in Android saved-instance state. Store only compact navigation IDs and the last scroll key there. Persist draft recovery data privately. After abrupt termination, the latest acknowledged revision must survive. During a typing debounce do not promise unsaved keystrokes are durable. Failed persistence keeps the draft in memory with Retry and a warning before leaving.

### A2.2 · Exact outcomes for ambiguous taps

| Input | Decision | What Undo restores |
|---|---|---|
| Tap checked item with no dependants | Uncheck immediately. Keep chip in place. | Its ID and original position. |
| Tap selected parent with detail | Name affected children and offer Remove together or Cancel. No partial removal. | Parent, attached details, ordering and links. |
| New item clashes with several fields | One sheet lists every blocker grouped by owner. Replace applies all removals and the addition together. | All affected fields and settings as one action. |
| Age, prerequisite or role changes invalidate a saved detail | Keep visible as Needs review. Exclude from active facts until reassigned, cleared or applicable again. Never let a search bypass a hard eligibility rule. | Prior eligibility and original saved choice. |
| Clear in a single question | Label exactly what will clear and count dependants. Never clear the whole field or its notes. Clear topic is a separate confirmed action. | The exact prior scope. |
| Stale AI preview, including edit away and back | Keep it readable. Disable one-tap overwrite. Offer Copy or regenerate. | No mutation took place. |

Use source revisions for tag effects. Example, manual steady → quick tag → slow tag → manual patchy. Removing either tag keeps patchy. Without the final manual edit removing slow restores quick if still active. Removing a nonwinning tag must not reset the winner. Run planTagPick on the actual draft baseline when drafting, with draft hours rather than a different saved character's life. Commit effects once. Rejection leaves tags, hours and settings untouched.

### A2.3 · What to measure before changing caches

Instrument cold catalogue read, parsing, interest expansion, candidate ranking, first frame with actionable options and time to durable save separately. Use the same fixture, build type, device, animation settings and screen on both sides. Disable provider traffic. Count catalogue parses and full-file scans during a ten-character search and 50 taps. No file parse on a normal tap. A key containing the entire mutable pick list invalidates too much. Key immutable indexes to catalogue identity, and selected context to draft revision. Discard in-flight work on catalogue change. If the old list remains visible while updating, never apply an old index position to a new ID.

## Mistral worksheet · A2

Inspect OptionPicker.choose, PickedField, OptionFit.fitting and togglePick, PersonalityTags and FirstRun.pickTags. For each current writer return symbol, source of truth, stale-read risk and intended new owner. Expand the six ambiguity rows into Given, Tap, Expected checked IDs, Expected visible IDs, Persisted IDs after reopen and Undo. Add A/B/A, searching while a previous query completes, and the two tag sequences. Supply a blank before/after timing table with the metrics already named. No invented measurements.
