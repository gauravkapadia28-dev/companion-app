# Companion · development assignments

This is a planning catalogue for the integration tree at `3fd1289`. The [checkpoint](handoff.md) selects the next job. The [queue](build-queue.md) owns completion. Every open row at this baseline has one assignment below. The first sentence repeats the queue requirement. For evidence already available, attach the same numbered paragraph from the [section audit](personal-audit/Audit.md) for B06–17. The earlier B01–03 and B04.2 controls still apply.

## How to issue one assignment

Local lead, take the section context, one row, its [product rules](personal-plan.md), relevant [technical example and inventory rows](technical-planning.md#section-by-section-checks) and the applicable [shared contracts](team-plan.md#shared-contracts). Supply actual reviewed excerpts, callers, fixture builders and prerequisite outputs from one identified revision. Refresh when the revision changes. A filename is a starting point. The source locations below are unique Kotlin filenames at this baseline. Test names are existing controls, not claims that the requested regression exists. Use the [resource rules](off-peak-plan.md) for any external assistance.

**Worker instructions to include with each row**

> Work only on this observable outcome. Use synthetic records, fixed clocks, local fakes and no live services. First trace the installed caller to the result or durable write. Return an executable test proposal or a precise emulator walkthrough showing setup, action, expected state, failure case and successful control. Identify missing inputs by name. Distinguish unrun predictions from observations. If existing behaviour passes, preserve it. If a defect is demonstrated, return the smallest reproducer and proposed repair confined to assigned files. Call out any shared contract change before proposing a new store, API or dependency. Leave repository writes and verification to the local integrator.

For each assignment the lead records the before result, integrates an authorised fix only where needed, runs the listed controls plus the new case, and checks affected Android callers. Use the [offline commands](team-plan.md#moving-from-design-to-implementation). Split multi-route cases by adapter, field or crash point if necessary. Do not close a parent row on a single passing variant. Any missing coverage remains open.

## B04 · Start locally

S00–01, S15. Existing B01–03 controls. Keep Editor B as the integration choice.

### B04.1

Compare both [editor options](technical-planning.md#which-android-parts-to-reuse) on device with the same name, unnamed Bio, 150 picks, custom entry and unsent quote. Record focus, latency, lost state, effort and choice before extending.

Compare both editor approaches on identical disposable fixtures. Use name only, unnamed Bio, 0/150 picks, duplicate custom field and unsent quote. Record lost input, focus and code touched. Follow the benchmark below. If an alternative is unavailable report exactly that, without rebuilding it or claiming comparison.

Supply `FirstRunScreen.kt`, `WhoTheyAreScreen.kt`. Run `FirstRunTest`.

### B04.3

Interrupt a nested edit and a Settings detour. Reopen the exact topic, field or unsent text, quoted message and photo. Verify Back, restart and one authoritative draft.

Independently kill during nested unsaved text, Settings, quote plus unsent words and photo. Rotate, reopen and Back. Compare topic, field, cursor, quote revision, photo bytes and scroll position. One active draft per journey. Deny a save, retry locally and deliver an old callback after discard. No resurrection, send or duplicate.

Supply `Root.kt`, `Entry.kt`, `FirstRun.kt`, `ChatDraft.kt`, `ChatScreen.kt`. Run `EntryReviewTest`, `B04UnsentTest`, `ChatDraftTest`.

## B05 · Common editor and search

S01–14. Start with B05.2 as directed by the checkpoint. Repeat affected B04 routes after fixes.

### B05.1

Walk the [inventory](technical-planning.md#character-field-inventory) by field type. Share typed choices, written suggestions, free entry, skip and custom fields across creation and editing.

Make a field inventory with creation and editing routes. Exercise applicable options, written suggestion, free entry, skip and custom fields. Reopen, compare IDs and unknown values, cancel a second edit. Check create, rename, move and remove through actual controls including Unfiled. Identify unreachable actions by screen.

Supply `FirstRun.kt`, `FirstRunScreen.kt`, `WhoTheyAreScreen.kt`, `ProfileEditSession.kt`. Run `FirstRunTest`, `ProfileEditSessionTest`.

### B05.2

Search locally by text, tag and person. Keep identical labels distinct. Open the exact passage and return to the same position after a move or deletion.

Use two same-label fields and identical entries with distinct notes. Combine text, tag and person filters and scroll. Open each hit, Back and check position. Move only the second, save, kill and restart. Reopen by ID and compare parent, note, links and sibling. Repeat with Unfiled then deletion. A stale hit must never open the twin.

Supply `ProfileSearch.kt`, `ProfileSearchScreen.kt`, `WhoTheyAreScreen.kt`. Run `B05SearchTest`, `WeekSearchTest`.

### B05.3

Register installed guide destinations. Handle renamed or unknown links safely. Offer both Routines and Reply pace for ambiguous help without changing either.

Enumerate destinations and follow each. Rename a label while retaining its route. Unknown links open nothing. Ambiguous timing help offers both Routines and Reply pace without applying either.

Supply `Guide.kt`, `EditorGuide.kt`, `GuideScreen.kt`. Run `B05GuideTest`, `GuideTest`.

### B05.4

Route Help from a field, Chat and Settings. Back restores the selection or draft. Key entry has local instructions only.

Visit Help from selected editor text, unsent Chat and pending Settings. Exercise toolbar and system Back independently. Check origin, selection, draft and local-only key instructions. Zero network attempts.

Supply `GuideDialog.kt`, `ChatScreen.kt`, `SettingsScreen.kt`, `KeysScreen.kt`, `WhoTheyAreScreen.kt`. Run `B05GuideTest`.

## B06 · Provider roles and spending

S00, S13, S15 and Settings. B02/B04 startup and draft controls. Develop comparison and adapter captures together. Establish B06.3 before testing paid workflows with fake bills.

### B06.1

Connect and replace roles independently. Cancel during verification and fail a save. Preserve old assignments, search-only keys and the unsent draft after restart.

Use distinct fictional assignments, search-only key and photo draft. Cancel verification and separately fail persistence. Reopen. Old assignments, attachment and unsent text survive. Successful replacement changes only the chosen role. Check Settings responsiveness during delay.

Supply `CompanionApp.kt`, `KeyVault.kt`, `KeysScreen.kt`, `ProviderRoles.kt`. Run `ProviderRolesTest`, `AD3KeyPromotionTest`, `B04UnsentTest`.

### B06.2

Capture each adapter at a fake endpoint. Check credential, host, purpose, privacy and final payload even for shared keys. No fallback across services or call on return.

Enumerate installed adapters and job names including search, fetch and verification. Intercept each final request locally. Check host, role, credential reference, privacy flags and decoded body. Exercise shared key, unsupported route, revoked permission and Back. Inspect unlisted jobs for accidental Chat routing. Denied paths issue zero calls. Capture positive controls too.

Supply `ProviderRoles.kt`, `OpenRouter.kt`, `ImageGen.kt`. Run `ProviderRolesTest`, `OpenRouterAuditTest`, `ImageGenTest`.

### B06.3

Reserve per attempt. Race two requests for one allowance. Refused requests make zero calls. Settle late bills once, keep uncertain charges visible and prevent automatic reruns.

Synchronise two attempts at the last allowance. One reaches transport. Timeout after dispatch, reopen with an unresolved hold, deliver one late bill twice. One settlement, no automatic rerun. Refusal before dispatch costs nothing. Reuse in B12 and B15.

Supply `SpendLedger.kt`. Run `SpendLedgerTest`.

### B06.4

Wire model choice and redacted call history. Check long labels, unavailable pins, pool refresh and privacy limits. Keep keys and private text out.

Refresh while a long-labelled pinned model disappears. Show it unavailable without replacement. Keep privacy and price limits. Embed fake key and private markers in errors. Inspect visible and persisted history for leakage and verify purpose and charge remain understandable.

Supply `ModelPool.kt`, `ModelPages.kt`, `TestingScreen.kt`. Run `PoolTest`.

### B06.5

Run a previewed sample comparison. Only the displayed sample leaves. Chat, learning, plans and current choice stay unchanged until a separate choice is made.

Place different markers in edited sample, profile, memory and recent Chat. Preview two recipients and potential cost. Inspect both decoded requests including nested metadata. Only sample as user context. Cancel or refuse before dispatch for zero calls. Compare Chat, learning, plans and selection. Apply separately without rerunning.

Supply `GrowthScreens.kt`, `Engine.kt`, `OpenRouter.kt`. Run `PoolTest`, `OpenRouterAuditTest`.

## B07 · People, events and places

S02, S04–05, S07–08. B05 stable IDs. Share the person, meeting and place fixture with B08–10.

### B07.1

Share person, meeting and place IDs across Relationship, Life Story, Friends and Family. Replay a nested visit and Cancel. Keep private reactions scoped.

Use one meeting, person and place across four editors. Edit a private reaction, open nested visit, cancel then repeat with save. Check IDs, draft and origin. Propagate shared facts once only. Correct one outing participant without altering others. Rotate mid-edit. Inspect name-only fields for lost IDs.

Supply `People.kt`, `LifeScreen.kt`, `PeopleScreens.kt`, `BondScreen.kt`. Run `PeopleTest`.

### B07.2

Distinguish a changed bond from correcting a mistake. Verify historical wording, nickname and closeness separately.

Replay dating in June, change in July, then correct the initial claim on a clone. Compare historical wording, nickname eligibility and closeness separately after restart and Undo. Rotate pending Closeness input.

Supply `BondHistory.kt`, `BondScreen.kt`, `ClosenessScreen.kt`. Run `BondHistoryTest`.

### B07.3

Join and separate two Leelas in both orders. Interrupt the split. Recover all old links, then retry and leave one unresolved note in Unfiled.

Join cousin and colleague Leela in both orders. Rename and inspect mentions and life narration. Add ambiguous notes, fail split mid-write. Require intact join. Retry and restore old links. Assign one new fact and leave one unresolved in Unfiled exactly once. No reply may use it.

Supply `People.kt`, `PeopleScreens.kt`. Run `PeopleTest`.

### B07.4

Wire Residence and dated stays. Check Delhi on the 11th and 15th, Pune on the 13th and Mumbai on the 16th. Leave Lee’s new address unknown.

Enter a Delhi home, Pune stay and Mumbai move through Android. Check selected location and timeline on January 11, 13, 15 and 16 in order. Expect Delhi, Pune, Delhi, Mumbai. Lee’s address stays unknown. Edit one field without losing unrelated data.

Supply `Homes.kt`, `HomesScreen.kt`. Run `HomesTest`.

## B08 · Appearance, interests and commitments

S03, S09–10, S12. B05/B07. Use the same bookshop and course across B08.3–4 and B13.

### B08.1

Keep appearance, a local sketch and a one-picture outfit distinct. Editing triggers zero automatic analysis or generation calls.

Vary appearance, private sketch and one-picture outfit independently. No automatic analysis or generation. No temporary outfit in next preview. Report a missing control by route.

Supply `TopicContent.kt`, `PictureChoicesSection.kt`, `PicturePrompt.kt`. Run `AppearanceFieldTest`, `PicturePrivacyTest`.

### B08.2

Save an interest with or without a frequency. Preserve a search exclusion across edits. Local search works with web access off.

Save a bare interest and one with free-text frequency. Exclude one from web, edit twice, disable web and reopen. Both remain searchable locally with other fields intact. Enable fake web. Only permitted interest can trigger a lookup.

Supply `Interests.kt`, `InterestsScreen.kt`. Run `InterestsTest`.

### B08.3

Share dated jobs, courses and shifts across the bookshop editors. End one of two jobs without losing the other or the course. Test a correction separately.

Link two jobs, shifts and a course by ID across screens. End the bookshop job, retain past ownership. On a clone correct it as a mistake. Neither change touches other job or course.

Supply `WeekEdit.kt`, `WeekEditor.kt`, `Timetable.kt`. Run `WeekTest`, `TimetableTest`.

### B08.4

Leave an end-only shift open. Exercise overnight exceptions, conflicting plans and Cancel. Move one dinner, return to Asha and verify Friday resumes next week.

Enter end-only Thursday shift, overnight exception and clash. Never invent a start time. Cancel must restore exact schedule. Unresolved clash blocks availability claims. Move one dinner to Saturday, Back to Asha. Friday resumes next week.

Supply `WeekEdit.kt`, `WeekEditor.kt`, `Timetable.kt`. Run `WeekTest`, `TimetableTest`.

## B09 · Behaviour and voice

S02, S06, S11. B07–08. Attach the customisation table from personal-plan.md. Inspect effective inputs and simulated outputs separately.

### B09.1

Compare the same request across two relationships and settings. Keep exceptions scoped to the right person.

Compare one request across two relationships and two settings. One exception affects only its intended cases. Repeat with Mina and Noor holding relationship fixed. Distinct approaches must respect facts without invented deadlines, commitments or intimacy. Allow different valid wording.

Supply `Stance.kt`, `ClosenessScreen.kt`. Run `RelationshipDepthTest`.

### B09.2

Preview tag effects locally. Apply accepted changes only. Remove the tag after a manual override and verify both value and attribution.

Preview two effects offline, accept one, override manually, remove tag and reopen. Retain manual value and attribution. Declined effect never applies. Zero provider calls.

Supply `TagEffects.kt`, `TagOfferCards.kt`. Run `TagApplyTest`, `TagEffectSequenceTest`.

### B09.3

Replay hurt and a late apology twice. Count its effect once and never extend the earlier deadline.

Apologise one hour before hurt expires. Interrupt, restart and replay same message ID twice. Compare level and deadline against one successful apology. One effect, no extension.

Supply `Engine.kt`, `FeelingsScreen.kt`. Run `HurtAndTagTest`.

### B09.4

Separate pace, availability, current feedback and enduring limits. Recheck excluded words in a prepared reminder and an unsent bubble.

Independently save, reopen and reset style, warmth, pace, availability, temporary feedback and initiative. Change a preference end time. Exclude a word after preparing a reminder and unsent bubble. Check both final deliveries after restart. Repeat B12/B14 with quiet hours and daily limit. An agreed reminder differs from a spontaneous text.

Supply `Voice.kt`, `VoiceLimits.kt`, `HowTheyTextScreen.kt`, `Outreach.kt`. Run `VoiceChecksTest`, `ChatScreensTest`.

## B10 · Memory and permitted evidence

S04, S14–16. B06–09. Reuse B06.2 transport captures and B07 facts. Check local originals separately from material eligible to leave.

### B10.1

Trace an assertion to independent sources. Correct one, check copies and keep unrelated facts and their sources.

Support a claim with two messages. Read one twice, correct one source and reopen. Count independent sources only once each. Trace surviving support and copied summaries without rewriting unrelated facts.

Supply `MemoryClaims.kt`, `MemoryScreen.kt`. Run `MemoryClaimsTest`.

### B10.2

Forget a commute time while keeping the original readable locally and the piano lesson usable. Check quotes, paraphrases, summaries, indexes, background work and final payloads.

Forget 8:10 commute, retain 8:10 piano lesson and readable original. Exercise quotes, summaries, paraphrase search, background work, sharing, pictures and discovery. Repeat with a correction in unchanged Bio. For every destination require positive decoded capture or deliberate refusal with a working allowed control. An exception cannot pass.

Supply `ForgetDetail.kt`, `Exclusions.kt`. Run `ExclusionsTest`.

### B10.3

Reject a late embedding and dependent drafts. Rebuild from permitted evidence and check retrieval again offline.

Pause embedding, summary and Retry before Forget. Release after it. Reject stale results and dependent drafts. Successfully rebuild from permitted evidence, restart offline and query train and piano separately. Only allowed detail survives.

Supply `Exclusions.kt`, `ForgetDetail.kt`. Run `ExclusionsTest`.

### B10.4

Undo after editing the original. Resolve conflicts before restoring. Permission to learn again needs fresh evidence.

Edit 8:10 to 8:40 after Forget. Interrupt Undo and reopen review. Neither disputed value returns prematurely. Resolve explicitly. On a clone allow learning again. Old evidence remains blocked until fresh evidence arrives.

Supply `ForgetDetail.kt`, `MemorySheets.kt`. Run `ExclusionsTest`.

## B11 · Helper

S01–14, S16. B05/B06/B10. Map actual Android callers first. B11.3–4 share the private edit session. Integrate its owner once.

### B11.1

Map the inventory to field and screen actions. Use current edits for drafting, organising and fixing. Explain app tasks from installed guide entries.

For each eligible inventory row record field, action, handler, current draft input, review screen and installed guide entry. Draft, organise, fix and explain from unsaved input. Preserve unselected text. Do not restore a deleted detail.

Supply `Helper.kt`, `WhoTheyAreScreen.kt`, `TopicContent.kt`, `GuideScreen.kt`. Run `HelperTest`.

### B11.2

Compare preview and actual request. Keep memory checks local, opt-outs respected and unrelated fields out. Verify the shared-key case.

With Chat and Helper sharing a fake key, seed unrelated conversation, excluded topic and private markers. Compare preview, purpose and destination with final request. Local memory checks and Cancel make zero calls.

Supply `Helper.kt`, `HelperReview.kt`. Run `HelperTest`.

### B11.3

Interrupt partial acceptance. Reopen with the accepted row once in the draft, unchecked ideas pending and dependent proposals held until supported.

Check Android supplies a person-scoped review object to the editor. Inject failed acceptance. Neither draft nor decisions change. Succeed then kill and reopen. One accepted change in private draft, unchecked rows pending, class blocked until course exists. Profile unchanged until Save.

Supply `WhoTheyAreScreen.kt`, `ProfileEditSession.kt`, `HelperReview.kt`. Run `HelperTest`.

### B11.4

Remove a memory or change a field away and back during a request. Invalidate affected rows only. Dismissed ideas stay dismissed.

Delay response. Remove supporting memory and change a separate field away and back. Release, restart. Retire only dependent rows. Keep unrelated suggestions, suppress dismissed paraphrases unless requested. No automatic resend.

Supply `Helper.kt`, `HelperReview.kt`, `ProfileEditSession.kt`. Run `HelperTest`.

## B12 · Live Chat and Retry

S11, S15–17. B06/B09/B10. Prepare rows 1–4 independently. Integrate publication after 3–4. One writer changes Engine and the transaction boundary.

### B12.1

Follow a quote 500 messages back without a summary. Vary just its target. Compare the selected evidence, original wording, return position and unsent photo.

Put two distinct originals 500 messages back without summary. Attach unsent image. Vary only quoted ID on clones. Compare selected evidence and original wording. Follow quote, Back and reopen. Restore anchor, text and photo. Repeat with a forgotten fact per B10.2.

Supply `ChatDraft.kt`, `PhotoDraft.kt`, `ChatScreen.kt`. Run `ChatDraftTest`.

### B12.2

Wire reading, writing, typing, receipts, reactions and notification routes. Interrupt between bubbles. Turning receipts off preserves timing and unread position.

Replay two bubbles with receipts on and off. Observe reading, writing, typing and publication. Interrupt after first. No second publication after cancellation. Only receipt visibility changes. Compare timing, unread anchor, reaction target and notification route on reopen.

Supply `ChatScreen.kt`, `ExchangeScheduler.kt`. Run `ChatEngineTest`, `EngineTest`.

### B12.3

Preview the exact replacement range. Cancel or refuse on cost with zero requests. Pause for review on edits or arrivals. Keep the old answer and draft intact.

Record IDs for multi-bubble replacement. Cancel, reject on cap or invalidate by edit or arrival before dispatch. Zero calls, old answer, composer and note intact. Change during writing and require review. Include a reminder edit mid-reply. Preserve photo intent and accurate reason. Clean run replaces only shown range.

Supply `ChatSheets.kt`, `ExchangeScheduler.kt`, `StagedRetry.kt`. Run `StagedRetryTest`.

### B12.4

Switch Chat A → B → A during writing. Reject the late result, count any actual charge once and send nothing else. Changing only help leaves Chat alone.

Delay billed response, switch Chat A → B → A through real role assignment. Ignore stale content, preserve note, settle once, zero follow-ups. Helper-only switch permits normal Chat completion.

Supply `Engine.kt`, `ProviderRoles.kt`. Run `StagedRetryTest`, `ProviderRolesTest`.

### B12.5

Publish the reviewed change atomically. Retry a failed local save without a new call. Check quote repair, withdrawn commitments, learning, apology and affected summaries once.

Seed quote, promise, learned detail, apology and dependent summary. Fail local commit. Entire old state survives. Retry local save in-session without another call. Reopen and check quote repair, withdrawn commitment, learning, apology and affected summaries exactly once. Preserve unrelated history. Check process death separately.

Supply `Engine.kt`, `StagedRetry.kt`. Run `StagedRetryTest`, `RetryTest`, `HurtAndTagTest`.

## B13 · Today, Diary and changes

S10, S12, S15, S17. B08–10/B12. Share the same dated weekend fixture. Snapshot clock, plan, confirmed events and known information separately.

### B13.1

Build a dated account from saved facts, exceptions and confirmed events. Check the instant before and after a clue becomes known. Browsing ahead advances nothing.

Combine saved fact, exception and confirmed event. Inspect Today and Chat just before and at clue disclosure. No premature knowledge. Browse ahead without advancing persisted life. Rotate with unsaved text.

Supply `LifeEngine.kt`, `DayAccount.kt`, `TodayScreen.kt`, `LifeScreen.kt`. Run `DayAccountTest`.

### B13.2

Resume offline after the weekend. Test all six read orders of Today, Chat and Diary from identical snapshots. Compare writer evidence without a saved plan or paid reconstruction.

Clone Friday without weekend plan or Diary. Cold start Monday offline for each of six Today/Chat/Diary orders. Compare writer evidence, dated facts and open visits. No generated entry or call. Repeat with illness variation.

Supply `LifeEngine.kt`, `DayAccount.kt`, `TodayScreen.kt`, `LifeScreen.kt`. Run `DayAccountTest`.

### B13.3

Change a job, then correct only the puzzle. Invalidate dependent text while preserving independent history. Check a delayed response and Big changes awaiting approval.

Hold promotion for approval, change job, delay fake Diary write and correct only puzzle. Reject stale response, preserve meal and unrelated history. Promotion stays pending after restart. Toggle spontaneous texting off then on during planning. Old openings must stay invalid.

Supply `ProposalBasis.kt`, `DayAccount.kt`, `LifeEngine.kt`. Run `ProposalReviewTest`, `DayAccountTest`.

## B14 · Follow-ups and delivery

S12, S17. B12–13. Keep agreement, plan occurrence, session, Chat publication and system alert distinct.

### B14.1

Separate a promise, condition, occurrence and session. Replace or cancel the reminder, replay the old alarm and verify the successor remains untouched.

Replace a conditional reminder. Replay old shared wake before successor is due, cancel and replay again. Compare successor ID, due time, status and slot count. No stale completion. Cancelling only reminder keeps session. Delete a plan and Undo. Check reminder restoration without duplicate delivery.

Supply `Reminders.kt`, `ReminderDesk.kt`, `OutreachAlarm.kt`, `ReminderRows.kt`. Run `RemindersTest`.

### B14.2

Distinguish mutes, quiet hours, background work, texting first and notification permission. Check a timely confirmation and its retraction.

Vary mute, quiet hours, background work, texting first and alerts individually. Confirm in time then retract before delivery. Compare Chat with alert separately. Denied alert can coexist with eligible Chat. Toggling first texts cannot revive cancelled work.

Supply `ReminderDesk.kt`, `OutreachAlarm.kt`, `ReminderRows.kt`. Run `RemindersTest`, `OutreachTest`.

### B14.3

Replay [Wednesday at nine](technical-planning.md#wednesday-at-nine) offline with two wakes. Reopening at 9:05 can deliver one useful line. At 9:15 the active example has expired.

Wednesday practice from 21:00 to strictly before 21:15. Disable closed-app work. Reopen independent offline snapshots at 21:05, 21:14:59 and 21:15. Replay two wakes and reopen again. Exactly one useful line before expiry, none at expiry, no calls. Keep muted interview independent.

Supply `ReminderDesk.kt`, `Reminders.kt`. Run `RemindersTest`.

### B14.4

Fail between publication and completion. Recover one message and one completion together. Check a denied alert, cancellation during typing, reboot and idle delivery.

Fail each publication and completion write. Recover exactly one linked pair. Simulate denied alerts, boot and idle. Test cancellation during typing separately on composed outreach since prepared reminders publish immediately. Leave physical delivery evidence open.

Supply `ReminderDesk.kt`, `OutreachAlarm.kt`, `Outreach.kt`. Run `RemindersTest`, `OutreachTest`.

## B15 · Pictures and discovery

S03, S09, S15, S17. B08/B10/B12/B14. Reuse B06 attempt accounting. Declare any new file or staging state to B16 before adding it.

### B15.1

Separate local selection, analysis, generation and web discovery. Compare final bytes and allowed context with each preview. Recheck eligibility before sending.

Local image selection makes zero calls. Capture analysis, generation and discovery separately. Compare decoded bytes, eligible context and recipient to preview including Chat attachment. Withdraw permission before dispatch. No send.

Supply `PicturesScreen.kt`, `PictureMoments.kt`, `Scout.kt`. Run `PicturePrivacyTest`, `ScoutPrivacyTest`.

### B15.2

Try two takes with a late first cost and a spending stop. Track each attempt separately. Check one-shot choices, Retry and the usual outfit after saving.

Reserve five fictional cents against six, hold first bill through Retry then deliver four-cent bill twice. One settlement, second five-cent request blocked. Repeat with sufficient funds and over-limit bill. Keep success, retry only missing model on explicit action. Edits require preview. Usual outfit survives. One Chat slot per released picture, none for failed saves.

Supply `PicturePrompt.kt`, `PictureTakes.kt`. Run `PictureRequestTest`.

### B15.3

Interrupt picture save and reopen. Preserve the original and distinguish a local retry from a new paid attempt.

Kill after generation, file write and metadata write separately. Verify original, draft and successful alternatives. Recover readable staged bytes locally without charge. Distinguish unavailable output from local Save. No silent regeneration, dangling attachment or cross-person recovery. Interrupt Undo, then check file cleanup after expiry, deletion and replacement.

Supply `PictureMoments.kt`, `Images.kt`, `PicturesScreen.kt`. Run `PictureRequestTest`, `PictureTakesTest`.

### B15.4

Exclude a topic during lookup or withdraw a pending share. Verify no next page, late publication or attachment. Keep offline results available.

Pause lookup, exclude topic, release result. Separately withdraw queued share. No next page, late publish or attachment after restart. Preserve offline results. Exhaust lookup allowance before query generation and fail final festival lookup. No paid query or repeated attempt.

Supply `Scout.kt`, `Interests.kt`. Run `InterestsTest`, `ScoutTest`, `PictureRequestTest`.

## B16 · Data and build operations

S00, S14, S16 and Your data. Probe rows 1–3 early using the import decision table from personal-plan.md. Row 1 produces the inventory. Use its current version for early experiments and reconcile it after B11–15 before final data changes. Supply that updated inventory to rows 2–5.

### B16.1

Before coding, map the finished inventory to card import/export, chat export, backup/restore, deletion and switching. Resolve consequential open choices in the PRD. Leave inactive companions deferred.

List each stored field, table, file and pending action against card, visible Chat export, backup, restore, update, fresh start, deletion and stale callbacks. Record include, transform or omit with test. Protect credentials. No inactive profiles.

Supply `Backup.kt`, `CardImport.kt`, `Evolution.kt`, `LinkState.kt`. Run `DataInventoryTest`.

### B16.2

Round-trip each agreed format with fictional records and older fixtures. Compare included values, omissions, links and identity against that format’s rules.

Round-trip native, legacy and generic V2 cards, visible Chat export and backup. Two Minas with overlapping IDs × linked/unlinked × update/fresh/cancel. Repeat renamed update. Verify history, photos, associations, draft and jobs. Trace direct import callers and name-based branching. Disabling sharing alone cannot isolate a fresh start.

Supply `DataScreen.kt`, `Backup.kt`, `Evolution.kt`, `CardImport.kt`. Run `CardImportTest`, `SharingForgottenTest`, `DataInventoryTest`.

### B16.3

Reject damaged archives. Interrupt restore and switch. Reopen one complete version, hold pending work for review and reject old routes, grants and workers.

Tag database and photo bytes A/B. Reject truncated archive keeping A. Fault restore and switch separately before and after actual durable commit. Restart twice. Expect A/A before or B/B after, never mixed. Reject old routes, workers, grants and callbacks. Hold pending work for review. Corrupt recovery metadata separately.

Supply `Backup.kt`, `RestoreRecovery.kt`, `RecoveryScreen.kt`. Run `RestoreRecoveryTest`.

### B16.4

Check Companion 2 grant and revoke from this repo only. Reopen after deletion and inspect recovery copies and outstanding work.

Within Companion verify permitted export, labelled guesses, forgotten items and returned bond labels. Open stream, queue work, revoke, return late result, delete and restart. Check closed access, invalid grants, staging, recovery copies and jobs against inventory.

Supply `LinkState.kt`, `LinkV2Provider.kt`, `Backup.kt`. Run `LinkForwardTest`, `DataInventoryTest`.

### B16.5

Test signed behaviour updates, rejection and rollback with local fixtures. No publishing or profile downgrade.

Accept signed local fixture, reject tampering, exercise withdrawal and attributable failure rollback. Network, authentication, outage and cap failures cannot cause rollback. Compare profile version, IDs and content throughout. No publishing.

Supply `UpdateServer.kt`. Run `UpdateServerTest`, `SyncRepairTest`.

## B17 · Guide and owner verification

S00–17. Prepare guide inventory alongside feature work. Integrated verification follows B16. Use the two simulated journeys below.

### B17.1

Complete the guide against installed labels and routes. Walk every inventory destination offline. Test unknown links and Back.

Walk every technical section row offline from each applicable origin. Record actual label, accessible action, destination and Back result with an unsaved edit. Check renamed links, unknown link, ambiguous help and key-entry restrictions. Compare with installed guide wording.

Supply `EditorGuide.kt`, `GuideScreen.kt`, `Guide.kt`. Run `B05GuideTest`, `GuideTest`.

### B17.2

Run [release checks](technical-planning.md#what-must-still-be-verified) and [both owner paths](prototype-review.md#owner-tasks--about-25-minutes). Record device, fixture, build and unresolved evidence.

Run journeys A and B on clean and upgraded emulator states. Repeat with larger text, reduced motion, keyboard open and keyboard navigation. Exercise simulated boot, idle, denial and offline recovery. Record benchmark settings. Keep unobserved hardware measurements and deferred TalkBack separate.

Supply `Root.kt`, `FirstRunScreen.kt`, `WhoTheyAreScreen.kt`, `ChatScreen.kt`. Run `FirstRunTest`, `ChatDraftTest`.

### B17.3

Repeat affected journeys after fixes. Account for every S00–S17 row and assemble the final review packet in the [build process](build-process.md).

For every S00–S17 row attach revision, fixture, test or emulator result, defects and unresolved evidence. Repeat changed journeys on the same combined revision. Include build variants, lint, suite skips, known limitations and open checks. No sign-off for missing evidence.

Supply `Root.kt`, `GuideScreen.kt`. Run `GuideTest`, `B05GuideTest`.

## Simulation fixtures for B17

**A · Name first.** Start as Mina without keys, type a message, kill and reopen. Add how you know Mina, return to Chat, try sending once and back out of connection setup. Check the draft, contact status and history. No outgoing message or inferred bond. Change the relationship deliberately and inspect the saved version after restart.

**B · Story first.** Use a separate unnamed profile. Enter “Mina studies accounting. On Fridays she works at the bookshop until 9 pm.” Run simulated Helper, inspect evidence and correct Friday to Thursday before accepting. Interrupt midway and resume. Retain job and course, preserve the original words and distinguish them from accepted details. Name Mina, activate once, reopen and ask about Friday. Inspect the actual writer evidence. It must reflect the Thursday correction without inferring a start time or Friday availability.

**Combined regression.** Save a keepsake from a trip with Leela. Start a second edit, interrupt, find the first by ID and discard only the second. Trace the 8:10 bus claim back to its source, return to the same reply, forget the commute and repeat B10.2. Move the muted interview. Confirm Wednesday practice still follows B14.3. Switch identity during an in-flight fake response and verify B16 isolation and B06 settlement together.

**Benchmark.** On comparable emulator images use the same build configuration, animation settings and input. Record 10 cold opens, 30 warm opens and 50 taps with zero and 150 picks. Report median, P95 and missed frames. Compare with [technical targets](technical-planning.md#what-must-still-be-verified) for cold open 800 ms, warm P95 200 ms, check P95 100 ms and search P95 150 ms. Keep emulator findings distinct from phone performance, battery and real notification delivery.
