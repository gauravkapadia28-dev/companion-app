# Companion Android · Build queue

[Start or resume](build-process.md) · [Full acceptance criteria](implementation-briefs.md) · [Section checks](technical-planning.md#section-by-section-checks)

Use the [checkpoint](handoff.md) to select the next journey. Group related unchecked lines whose prerequisites have passed. Treat each line as an acceptance requirement. Follow the full brief and PRD. Link shared [evidence](build-log.md) once and tick only proven outcomes. Close each B number after its combined checks pass.

## B01 · Profile version guard

- [x] Complete the [first assignment](implementation-briefs.md#first-assignment--b01) as written. Prove the v99 failure first, then both zero-write cases, rollback, current, missing, malformed and recoverable legacy controls. Stop here for the first handoff.

## B02 · Startup and recovery

- [x] Connect CompanionApp, Entry and Root to the guard. Exercise clean install, upgrade twice, unreadable content and interrupted restore. Restore review keeps priority.
- [x] Hold workers, drafts and notification actions behind recovery. Future saves offer Check again. Failed conversion offers Retry and recovery. Verify original bytes and unknown properties survive.
- [x] Interrupt recovery and restart on Android. Prove only successful recovery and any required review resume ordinary work. Stale routes stay blocked.

## B03 · Save and resume

- [x] Give entries stable IDs and revisions. Prove moves, repeated labels and a restart preserve the intended target.
- [x] Separate creation and edit drafts from published values. Fail a private write. Distinguish recoverable text from newer visible text and retry without typing.
- [x] Publish linked values, History and draft retirement atomically. Fail after History, reopen and edit again. Losing a success response must leave one change.
- [x] Cancel only that edit and its dependent reviews. Block a late write from reviving it. Failed discard leaves the draft recoverable.
- [x] Exercise [Undo](technical-planning.md#save-delivery-and-undo) with newer independent and conflicting edits, including a change away and back. Preserve later work and surface conflicts.

## B04 · Start locally

- [ ] Compare both [editor options](technical-planning.md#which-android-parts-to-reuse) on device with the same name, unnamed Bio, 150 picks, custom entry and unsent quote. Record focus, latency, lost state, effort and choice before extending.
- [x] Wire First visit through Character to Chat. Skip keys, start with just a name or resume an unnamed Bio. Activate once without a greeting. [Verified with no assumed bond](b05-integration-verify.json).
- [ ] Interrupt a nested edit and a Settings detour. Reopen the exact topic, field or unsent text, quoted message and photo. Verify Back, restart and one authoritative draft.

## B05 · Common editor and search

- [x] Walk the [inventory](technical-planning.md#character-field-inventory) by field type. Share typed choices, written suggestions, free entry, skip and custom fields across creation and editing. [Shared route evidence](build-log.md#b051--shared-field-routes-complete--30-dec-2026).
- [x] Search locally by text, tag and person. Keep identical labels distinct. Open the exact passage and return to the same position after a move or deletion.
- [x] Register installed guide destinations. Handle renamed or unknown links safely. Offer both Routines and Reply pace for ambiguous help without changing either.
- [x] Route Help from a field, Chat and Settings. Back restores the selection or draft. Key entry has local instructions only.

## B06 · Provider roles and spending

- [x] Connect and replace roles independently. Cancel during verification and fail a save. Preserve old assignments, search-only keys and the unsent draft after restart. [Offline reopen evidence](build-log.md#b061--role-replacement--30-dec-2026).
- [x] Capture each adapter at a fake endpoint. Check credential, host, purpose, privacy and final payload even for shared keys. No fallback across services or call on return. [Offline checks](build-log.md#b062-and-b063--offline-provider-checks--30-dec-2026).
- [x] Reserve per attempt. Race two requests for one allowance. Refused requests make zero calls. Settle late bills once, keep uncertain charges visible and prevent automatic reruns. [Offline evidence](build-log.md#b062-and-b063--offline-provider-checks--30-dec-2026).
- [x] Wire model choice and redacted call history. Check long labels, unavailable pins, pool refresh and privacy limits. Keep keys and private text out. [Offline evidence](build-log.md#b0645--model-choice-and-comparison--30-dec-2026).
- [x] Run a previewed sample comparison. Only the displayed sample leaves. Chat, learning, plans and current choice stay unchanged until a separate choice is made. [Offline evidence](build-log.md#b0645--model-choice-and-comparison--30-dec-2026).
- [ ] Device follow-up for B06.4–5. Verify long-label wrapping, Back during navigation and saved model after restart on the disposable build.

## B07 · People, events and places

- [ ] Share person, meeting and place IDs across Relationship, Life Story, Friends and Family. Replay a nested visit and Cancel. Keep private reactions scoped.
- [ ] Distinguish a changed bond from correcting a mistake. Verify historical wording, nickname and closeness separately.
- [ ] Join and separate two Leelas in both orders. Interrupt the split. Recover all old links, then retry and leave one unresolved note in Unfiled.
- [ ] Wire Residence and dated stays. Check Delhi on the 11th and 15th, Pune on the 13th and Mumbai on the 16th. Leave Lee’s new address unknown.

## B08 · Appearance, interests and commitments

- [ ] Keep appearance, a local sketch and a one-picture outfit distinct. Editing triggers zero automatic analysis or generation calls.
- [ ] Save an interest with or without a frequency. Preserve a search exclusion across edits. Local search works with web access off.
- [ ] Share dated jobs, courses and shifts across the bookshop editors. End one of two jobs without losing the other or the course. Test a correction separately.
- [ ] Leave an end-only shift open. Exercise overnight exceptions, conflicting plans and Cancel. Move one dinner, return to Asha and verify Friday resumes next week.

## B09 · Behaviour and voice

- [ ] Compare the same request across two relationships and settings. Keep exceptions scoped to the right person.
- [ ] Preview tag effects locally. Apply accepted changes only. Remove the tag after a manual override and verify both value and attribution.
- [ ] Replay hurt and a late apology twice. Count its effect once and never extend the earlier deadline.
- [ ] Separate pace, availability, current feedback and enduring limits. Recheck excluded words in a prepared reminder and an unsent bubble.

## B10 · Memory and permitted evidence

- [ ] Trace an assertion to independent sources. Correct one, check copies and keep unrelated facts and their sources.
- [ ] Forget a commute time while keeping the original readable locally and the piano lesson usable. Check quotes, paraphrases, summaries, indexes, background work and final payloads.
- [ ] Reject a late embedding and dependent drafts. Rebuild from permitted evidence and check retrieval again offline.
- [ ] Undo after editing the original. Resolve conflicts before restoring. Permission to learn again needs fresh evidence.

## B11 · Helper

- [ ] Map the inventory to field and screen actions. Use current edits for drafting, organising and fixing. Explain app tasks from installed guide entries.
- [ ] Compare preview and actual request. Keep memory checks local, opt-outs respected and unrelated fields out. Verify the shared-key case.
- [ ] Interrupt partial acceptance. Reopen with the accepted row once in the draft, unchecked ideas pending and dependent proposals held until supported.
- [ ] Remove a memory or change a field away and back during a request. Invalidate affected rows only. Dismissed ideas stay dismissed.

## B12 · Live Chat and Retry

- [ ] Follow a quote 500 messages back without a summary. Vary just its target. Compare the selected evidence, original wording, return position and unsent photo.
- [ ] Wire reading, writing, typing, receipts, reactions and notification routes. Interrupt between bubbles. Turning receipts off preserves timing and unread position.
- [ ] Preview the exact replacement range. Cancel or refuse on cost with zero requests. Pause for review on edits or arrivals. Keep the old answer and draft intact.
- [ ] Switch Chat A → B → A during writing. Reject the late result, count any actual charge once and send nothing else. Changing only help leaves Chat alone.
- [ ] Publish the reviewed change atomically. Retry a failed local save without a new call. Check quote repair, withdrawn commitments, learning, apology and affected summaries once.

## B13 · Today, Diary and changes

- [ ] Build a dated account from saved facts, exceptions and confirmed events. Check the instant before and after a clue becomes known. Browsing ahead advances nothing.
- [ ] Resume offline after the weekend. Test all six read orders of Today, Chat and Diary from identical snapshots. Compare writer evidence without a saved plan or paid reconstruction.
- [ ] Change a job, then correct only the puzzle. Invalidate dependent text while preserving independent history. Check a delayed response and Big changes awaiting approval.

## B14 · Follow-ups and delivery

- [ ] Separate a promise, condition, occurrence and session. Replace or cancel the reminder, replay the old alarm and verify the successor remains untouched.
- [ ] Distinguish mutes, quiet hours, background work, texting first and notification permission. Check a timely confirmation and its retraction.
- [ ] Replay [Wednesday at nine](technical-planning.md#wednesday-at-nine) offline with two wakes. Reopening at 9:05 can deliver one useful line. At 9:15 the active example has expired.
- [ ] Fail between publication and completion. Recover one message and one completion together. Check a denied alert, cancellation during typing, reboot and idle delivery.

## B15 · Pictures and discovery

- [ ] Separate local selection, analysis, generation and web discovery. Compare final bytes and allowed context with each preview. Recheck eligibility before sending.
- [ ] Try two takes with a late first cost and a spending stop. Track each attempt separately. Check one-shot choices, Retry and the usual outfit after saving.
- [ ] Interrupt picture save and reopen. Preserve the original and distinguish a local retry from a new paid attempt.
- [ ] Exclude a topic during lookup or withdraw a pending share. Verify no next page, late publication or attachment. Keep offline results available.

## B16 · Data and build operations

- [ ] Before coding, map the finished inventory to card import/export, chat export, backup/restore, deletion and switching. Resolve consequential open choices in the PRD. Leave inactive companions deferred.
- [ ] Round-trip each agreed format with fictional records and older fixtures. Compare included values, omissions, links and identity against that format’s rules.
- [ ] Reject damaged archives. Interrupt restore and switch. Reopen one complete version, hold pending work for review and reject old routes, grants and workers.
- [ ] Check Companion 2 grant and revoke from this repo only. Reopen after deletion and inspect recovery copies and outstanding work.
- [ ] Test signed behaviour updates, rejection and rollback with local fixtures. No publishing or profile downgrade.

## B17 · Guide and owner verification

- [ ] Complete the guide against installed labels and routes. Walk every inventory destination offline. Test unknown links and Back.
- [ ] Run [release checks](technical-planning.md#what-must-still-be-verified) and [both owner paths](prototype-review.md#owner-tasks--about-25-minutes). Record device, fixture, build and unresolved evidence.
- [ ] Repeat affected journeys after fixes. Account for every S00–S17 row and assemble the final review packet in the [build process](build-process.md).
