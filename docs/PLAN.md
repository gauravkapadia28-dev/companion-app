# Companion · Build plan

This is the working plan. It replaces the build order, model roles and stop rules in `docs/round-5/build-process.md`, `build-queue.md`, `implementation-briefs.md` and `claude-handoff.md`. What the owner wants is in [requirements.md](requirements.md). What each screen does comes from [the PRD](round-5/prd.md); how it must behave under failure comes from [the technical plan](round-5/technical-planning.md).

## Take a card

1. Take the first card whose status is `todo` and whose `Needs` are all `done`.
2. Read the card, then only the PRD headings it names. Don't read whole documents.
3. Search the code before adding anything. Most features have a partial version.
4. Write a failing test in `core/src/test`, make the smallest change that passes it, and run the focused test.
5. Run the checks below. Set the card's status and add one line under it saying what is still unverified.

One card is one commit. If a card turns out to need a decision that isn't here, set it to `ask` with the question and take another card.

## Checks

| When | Command |
| --- | --- |
| While working | `./gradlew :core:test --tests '*NameOfTest*' --console=plain` |
| After any change in `app/` | `tools/check-app.sh` (compiles the screens, no Android SDK needed) |
| Before merging | `./gradlew :core:test` and a green GitHub build |

## Rules

- **Logic goes in `core/`**, where it can be tested. A screen shows state and calls core.
- **Old data must load.** New stored fields have defaults. Never rename or drop a stored key.
- **One save, one transaction.** Card, links, History and draft retirement commit together or not at all. No network call inside a transaction.
- **IDs, not names or positions.** Never reuse a retired ID.
- **Check again on return.** Work that finishes late compares the version it started from before it writes anything.
- **Nothing sends by itself.** Typing, opening, connecting a key, going Back and reopening make no provider call.
- **Say nothing about unknowns.** An empty field is not an answer. Don't guess gender, dates, kinship or who knows what.
- **Keep the floors.** Zero-retention routing, the crisis reply, the honest answer about being an AI, `SafetyFloor`, the picture price stop and 18+ portraits stay as they are. `AcceptanceTest.kt` and `SimulationHarnessTest.kt` are not edited.
- **The owner decides releases.** Don't change `behaviour/VERSION`, `MIN_APP_BUILD` or signing, and don't publish.
- Work in this repository only. Companion 2 stays in its own.

## Decisions already made

| Question | Decision |
| --- | --- |
| Which editor approach (old B04.1) | Shared topic content used by two thin hosts. Creation and editing keep their own save paths. This removes the duplicated forms without forcing activation and publication into one. Speed is measured on the finished editor, against 800 ms cold and 200 ms warm; it no longer blocks the choice. |
| Where new profile records live | In `CharacterCard`, as new top-level lists with stable IDs and defaults. Drafts, History, Undo and backup already work per card field. |
| People | `CastMember` stays the record and keeps its ID. New facts are added to it. Name-only references stay text until someone links them. |
| Topics | `Entry.Topic` keeps its stored names. Titles and order follow the PRD. |
| Provider roles | Two roles, Chat and In-app help, plus the search-only and picture uses. An existing OpenRouter key fills both roles. An existing DeepSeek key stays search only. |
| Non-zero-retention services | Shown with what they may keep, never chosen by default and never a fallback. |
| Repair limits, paid consultants, fixed handoffs | Dropped. |

## Status

| Card | Status |
| --- | --- |
| B01–B03 · Safe start, save and resume | done, with later repairs to drafts, Undo, IDs, import and start-up |
| 1.1 Creation flow | done in code, not checked on a phone |
| 1.2 Shared editor | done in code, not checked on a phone |
| 1.3 Profile details and search | done in code, not checked on a phone |
| 1.4 Details and search screens | todo |
| 1.5 Chat draft survives | done in code, not checked on a phone |
| 1.6 Guide | done in code, not checked on a phone |
| 2.1 Provider roles | done in code, not checked on a phone |
| 2.2 Spending ledger | done in code, not checked on a phone |
| 2.3 Role and spending screens | done in code, not checked on a phone |
| 3.1 People: same name, join, separate | done in code, not checked on a phone |
| 3.2 Homes, stays and moves | done in code, not checked on a phone |
| 3.3 Bond history and corrections | done in code, not checked on a phone |
| 3.4 Jobs that end, open hours, one-off changes | done in code, not checked on a phone |
| 3.5 Interests | done in code, not checked on a phone |
| 3.6 Screens for 3.1–3.5 | done in code, not checked on a phone |
| 4.1 Staged Retry | done in code, not checked on a phone |
| 4.2 Scoped feedback and word limits | done in code, not checked on a phone |
| 4.3 Hurt, apology and tag settings | done in code, not checked on a phone |
| 4.4 Forget one detail | done in code, not checked on a phone |
| 4.5 Memory corrections and guesses | done in code, not checked on a phone |
| 4.6 Chat and memory screens | done in code, not checked on a phone |
| 5.1 Helper requests and review | done in code, not checked on a phone |
| 5.2 Helper screens | todo |
| 6.1 One account of a day | done in code, not checked on a phone |
| 6.2 Reminders | done in code, not checked on a phone |
| 6.3 Proposals and corrections | done in code, not checked on a phone |
| 6.4 Pictures and discovery | done in code, not checked on a phone |
| 6.5 Screens for 6.1–6.4 | done in code, not checked on a phone |
| 7.1 Data round trips | done in code, not checked on a phone |
| 7.2 Android checks | todo |
| 7.3 Final audit | todo |
| 8.1 Sharing with Companion 2 | done in code, not checked on a phone |
| 8.2 Old module: findings for Companion 2 | written down, belongs to the other app |
| 8.3 Old releases | ask |

## 1 · Creating and editing

### 1.1 Creation flow
- **Read** PRD “First visit”, “Coming back”, “Staying in creation”, “Starting Chat from anywhere”, “Leaving Behaviour”.
- **Files** `core/FirstRun.kt`, `core/Entry.kt`, `ui/FirstRunScreen.kt`, `ui/Root.kt`.
- **Do** Let a Bio or any topic be written before a name. Save the topic by name (`topicId` in `FirstRun.State`, keeping `step`). Reopen on that topic. Add Back, Skip and Next with the guided order Basics, relationship, looks, life, home, personality, then a choice of the rest. A blank name on Start chatting returns to Name with “Add a name to start chatting.” and Back returns to the caller. No relationship starts selected. An untouched draft is not a draft. Start over asks first, and so does replacing an unreadable draft.
- **Test** Bio without a name survives reopening. Two topics that share an old step number reopen correctly. An old saved draft still loads. Opening a topic and leaving blank keeps “Create someone”. Start chatting twice makes one companion.
- **Done when** a name alone reaches Chat offline with no key and no greeting.

### 1.2 Shared editor
- **Needs** 1.1. **Read** PRD “A Bio and individual answers”, technical plan “Character field inventory”.
- **Files** new `ui/TopicContent.kt`, `ui/FirstRunScreen.kt`, `ui/WhoTheyAreScreen.kt`.
- **Do** One composable per topic taking the card, a change callback and precomputed conflicts. Both screens host it. Who they are shows a topic list and opens one topic at a time. Show the Bio word count to 2,000, the bond to 50 and the meeting to 100; over the limit, say how many words to cut and keep the text.
- **Test** Word counts, over-limit saves refused without trimming, a topic reopens after a restart.
- **Done when** neither host contains its own copy of a field.

### 1.3 Profile details and search
- **Read** PRD “S14 · Evolving storage”, technical plan “Two Leelas in one profile” and “Finding a detail offline”.
- **Files** new `core/ProfileDetails.kt`, `core/ProfileSearch.kt`, `core/Model.kt`.
- **Do** Add custom fields and entries to the card: field (ID, label, former labels, optional topic or parent), entry (ID, optional field, text, note, tags, links, optional Bio passage, version, and whether an older wording was *previously* true or *corrected*). No field means Unfiled. Operations: add, edit, move one, move or rename or remove a field, link, tag, unlink, delete. Search runs on the phone over entries, notes, tags, field names, former names, topic text and the Bio, groups an entry with its passage, says why it matched and filters by topic, tag or linked person.
- **Test** The tickets and receipt walkthrough at the end of S14. Two fields with one name stay apart. A paragraph inserted above the passage doesn't move the link. Two identical passages ask instead of guessing. Deleting an entry never lets the Bio recreate it.

### 1.4 Details and search screens
- **Needs** 1.2, 1.3. **Do** Search profile and Add a detail in Edit details and in each topic, Unfiled when it has something, entry page with move, tags, links, note, delete preview. Back restores the query, filters and position.
- **Also** Welcome gets a Connect API keys row and Skip. Bond and meeting offer Suggest. The word limits also hold in Describe a change and the weekly review. Search matches a person's former names and related tags. If a card changed elsewhere, Who they are offers to leave and keep the draft.
- **Hooks from 4.6 and 3.6** In `TopicContent.HowTheyTextFields` put `NeverCallMeField` before “Words they never use”. In `FirstRunScreen` replace `textOnlyChange` with `CreationText.textOnly`, pass `added = emptyList()` in the tag change and show `TagOfferCards`, applying one with `FirstRun.planTags`. In `WhoTheyAreScreen` keep a saveable `accepted` set, use `TagOffers.accepted` in `save` and `tagPreview`, and show `TagOfferCards` in Personality. An already saved tag isn't offered again. When the bond text changes, ask “changed or wrong?” (`BondHistory.needsAnswer`).

### 1.5 Chat draft survives
- **Read** PRD “Finding the original and coming back”, technical plan “Returning to Chat”.
- **Files** `core/EditingDraft.kt` (`ComposerState`), `ui/ChatScreen.kt`, `ui/Root.kt`.
- **Do** Store text, photo path, quoted message ID and reading position together for this companion. A quote opens its original from the store even if it isn't loaded. If the original changed, mark it Edited; if it's gone, keep the draft and offer Choose another message or Send without quote. Send consumes the whole draft in the transaction that adds the message.
- **Test** Restart, Settings detour, edited, deleted, missing photo, failed insert keeps everything, newer typing isn't cleared.

### 1.6 Guide
- **Read** PRD “Help using the app”, technical plan “Guide contract now, content at the end”.
- **Files** new `core/Guide.kt`, `ui/GuideScreen.kt`, `ui/Root.kt`.
- **Do** A bundled list of topics (ID, question, steps, destination screen, other wordings) searched on the phone. Destinations are an enum mapped to routes in one place. An unknown destination opens nothing. “Reply later” offers both Routine and hours and Reply pace. Help is reachable from Chat, Settings and the editors, and Back returns to the same place.
- **Test** Every topic's destination exists. Every question finds itself. Ambiguous question gives both.

## 2 · Providers and spending

### 2.1 Provider roles
- **Read** PRD “Connect API keys” to “What can change later”.
- **Files** new `core/ProviderRoles.kt`, `core/KeyPromotion.kt`, `core/OpenRouter.kt`, `CompanionApp.kt`.
- **Do** A role points at a service and a key ID. Assigning one role leaves the other alone. Replace by check, then save, then switch; cancelling or failing any step keeps the old key. Profile suggestions use the help role; replies, memory and planning use the Chat role. No role means no call, never a fallback to another service.
- **Test** Record host, key and purpose of each request at a fake server, with separate keys and with one shared key. Cancel during a check. A late check result changes nothing.

### 2.2 Spending ledger
- **Read** PRD “Changing a setting without losing your place”, “What a picture costs”.
- **Files** `core/OpenRouter.kt` (`CallBudget`), `core/Store.kt` callers of `addCost`.
- **Do** Write a reservation before each attempt and settle it once. A timeout or cancel after sending stays as *still being checked* and counts against today until settled or the day ends. Web lookups go through it too. Restart keeps it.
- **Test** Two requests race for one allowance: one is refused with no network call. A late bill settles once. A failed log write still counts.

### 2.3 Role and spending screens
- **Needs** 2.1, 2.2. **Do** Role rows with service and last four characters, what each service receives and may keep, checks with Cancel, spend today with charges still being checked, calls by purpose. No key text after leaving.
- **Also** Screens that call a service say which role is missing instead of a general error. `ledger.beingChecked()` and `router.checkHeldCharges()` supply the pending charges.

## 3 · People, places and time

### 3.1 People: same name, join, separate
- **Read** PRD “Is this the same person?”, “If someone appears twice”, “What has changed?”, technical plan “Two Leelas in one profile”.
- **Files** `core/Life.kt` (`CastMember`), new `core/People.kt`, `core/LifeEngine.kt` (drops a new person whose name exists), `core/Shaping.kt`.
- **Do** Roles with optional dates, former names, what they call each other, and links by person ID from events, homes, commitments and details. Two people can share a name. Keep separate is remembered for the pair and survives a rename or a join through a third person. Join keeps each fact's origin. Separate returns each fact to its origin, sends unassigned ones to Unfiled once and previews this first.
- **Test** Both join orders, rename between, an interrupted split, a new person with an old name inherits nothing.
- **Also** Removing a person detaches their links from profile details.

### 3.2 Homes, stays and moves
- **Read** PRD “S05 · Residence”, technical plan “From the meeting to the tickets”.
- **Files** new `core/Homes.kt`, `core/LifeEngine.kt` (`awayOn`, `placeOn`), `core/Model.kt`.
- **Do** Homes with label, city, people, details and optional dates; stays keep `LocationPeriod`. Move ends one home and starts another. Correct edits the same home. Ask what came along; housemates' plans stay unknown. Reversed dates are refused with both kept editable.
- **Test** Delhi on the 11th and 15th, Pune on the 13th, Mumbai on the 16th.

### 3.3 Bond history and corrections
- **Read** PRD “When the relationship changes”, “S04 · When a story changes”.
- **Do** Periods with wording and rough dates; a nickname can belong to one period. *Changed* adds a period, *was wrong* fixes or removes one and its nickname. Closeness never moves. What the user already knows about a story is stored apart from what was said in Chat.
- **Test** Dating since June, corrected to July, then “we never dated”.

### 3.4 Jobs that end, open hours, one-off changes
- **Read** PRD “When a job ends or was entered by mistake”, “When only part of the change is clear”, “S12 · Routines”.
- **Files** `core/Week.kt`, `core/WeekEdit.kt`, `core/Life.kt` (`RoutineBlock`), `core/LifeEngine.kt`, new `core/Occurrences.kt`.
- **Do** An activity can have a last day and *hours to check*. Blocks can have an unknown start. One occurrence can be moved, skipped or changed without touching the pattern, and overnight blocks stay one occurrence. Overlaps can be left Undecided. Ended keeps the past; a mistake removes it everywhere.
- **Test** The S10 walkthrough, last shift past midnight, end-only Thursday, dinner moved to Saturday and back to Friday next week, a later unrelated edit keeps the one-off.
- **Also** “Add separate activity” in `WeekEditor.kt` for a searched option finds the same match and adds nothing; it must add a second one.

### 3.5 Interests
- **Read** PRD “S09 · Interests”.
- **Do** One entry per interest with what they enjoy, how often in their own words, past or current, and excluded from searches. Excluding, correcting or moving to the past stops new lookups, discards late results and withdraws unsent mentions.
- **Test** Exclude while a lookup is running. “Whenever the sky clears” is kept.

### 3.6 Screens for 3.1–3.5
- **Needs** 1.2. **Do** Compare, join and separate; homes and stays; changed or wrong; this visit or all future visits; interests.
- **Use** `Evolution.editPeople` and `separationForUndo` (not `deleteCast`), `BondHistory`, `TimetableEdit` with `Evolution.saveTimetable`, `Occurrences.overlaps` to offer Undecided, `TimetableEdit.isPastAt` instead of `WeekActivity.past`, `Homes` with `saveHomes` and `saveStay`. Undo of a deleted shaping event also restores its guests.
- **Interests** use `Evolution.saveInterests`. Show the older free-text interests beside the entries. Wording for a past or excluded interest that is still in that text must not reach replies or Companion 2.

## 4 · Conversation and memory

### 4.1 Staged Retry
- **Read** PRD “When a retry changes the conversation”, technical plan “Replacing an answer without losing the conversation”.
- **Files** `core/Engine.kt` (`retry`, `retryPlan`).
- **Do** Generate first, replace after. Until the new answer is saved the old messages, feedback, memories and reminders stay. Before replacing, check that the messages reviewed are still the messages there and that the Chat service hasn't changed. If only the save failed, keep the answer for a local retry. Teaching counts once and only on success.
- **Test** Provider failure, cap refusal, a message arriving meanwhile, a switch away and back, a failed save.

### 4.2 Scoped feedback and word limits
- **Read** PRD “What can Mina say?”, “What should a retry teach?”.
- **Files** `core/EditStyleFeedback.kt`, `core/Voice.kt`, `core/Engine.kt`, `core/Outreach.kt`, `Notifier.kt`.
- **Do** A preference applies to this reply, until local midnight fixed at the time given, or from now on. *Never call me* and *never use the word* are separate. Check limits again on every bubble, prepared message and notification that hasn't appeared yet.
- **Test** The S11 walkthrough. 11:58 pm in Delhi, then a phone in Dubai.

### 4.3 Hurt, apology and tag settings
- **Read** PRD “Hurt and making up”, “When a tag changes a setting”.
- **Do** One apology counts once, including after Retry, and never extends the end. A tag offers a setting change and applies it only when accepted. A later manual choice stays when the tag goes.

### 4.4 Forget one detail
- **Read** PRD “Forget what time my train leaves”, “If the user changes their mind”, technical plan “Forget only the departure time”, “What each request may contain”.
- **Files** new `core/Exclusions.kt`, `core/MemoryKeeper.kt`, `core/Recall.kt`, `core/HistoryText.kt`, `core/Engine.kt`.
- **Do** An exclusion names a subject and a detail (a time, a place, a name or the whole memory). It is decided on the phone. Every outgoing request drops or shortens passages that state it, including history, quotes, summaries, plans and late results. If a sentence can't be split safely, leave it out. Originals stay readable in Chat. Undo checks the sources again; learning again needs a new message.
- **Test** Capture every request body at a fake server and assert the time is absent while the piano lesson at the same time remains. A late embedding or summary can't bring it back.
- **Also** A staged Retry checks again for anything forgotten while it was being written.

### 4.5 Memory corrections and guesses
- **Read** PRD “Where did that come from?”, “What changed?”.
- **Do** Mark guesses. *Was wrong* removes the old claim from the past; *changed* keeps it with a date. A diary or summary copied from a source is not a second source.

### 4.6 Chat and memory screens
- **Needs** 1.5, 4.1–4.5. **Do** Retry preview with the exact range and reminder status, feedback scope, forget preview, confirm or correct, unread position and New messages.
- **Use** `memory.details` (preview, forget, undo, let it learn again), `memory.claims` (wrong or changed, confirm, sources), `router.exclusions().states(draft)`. A request to forget typed in Chat opens the same preview. Clear memory says that forgotten details can be learned again.
- **Also** A tag offers “Keep tag only” or “Also change”; only accepted tags go to `planTagPick`. Fields for *never call me* and *never use the word*, kept when creation merges its fields. The preference list with its scope and end, the apology warning in the Retry preview (`retryRemovesApology`), `retryReminders`, when a hurt ends, and View original.

## 5 · Helper

### 5.1 Helper requests and review
- **Needs** 1.3, 2.1. **Read** PRD S13, technical plan “Helper contract”, “A review that survives a change”.
- **Files** `core/SuggestContext.kt`, new `core/Helper.kt`, `core/HelperReview.kt`.
- **Do** Build the outgoing request as data first, so the preview and the request are the same object. No chat, memories or summaries in it. Actions: ideas, fill this screen, organise, fix. Results are rows with a target ID, old value, new value, source passage or *Idea*, and what they depend on. Rows are saved, accepted once, held when a dependency is missing and dropped when their target or source changed, even if it changed back. Dismissed rows don't return unless asked for.
- **Test** The table in “A review that survives a change”.
- **Also** Deleted details leave a marker so organising the Bio never recreates them.

### 5.2 Helper screens
- **Needs** 1.2, 5.1. **Do** Ready-made ideas offline first, Ask AI as its own action, What will be shared, review sheet, Close and Cancel request, one floating helper.
- **Use** `HelperReviews` and pass `helper` to `ProfileEditSession`. Creation must call `edited`, `moveTo` and `discard`. Missing service roles say which one is missing here too.

## 6 · Their life

### 6.1 One account of a day
- **Read** PRD “Today” to “Monday morning”, technical plan “One account of Saturday”.
- **Files** `core/LifeEngine.kt`, `core/Life.kt`.
- **Do** Today, Diary and Chat read the same stored or deterministic account. An event is hidden until its time. Opening after a gap makes no paid call when background work is off. Correcting one part updates what depended on it and keeps the older entry marked.
- **Test** All six orders of Today, Chat and Diary give the same facts. 8:44 hides what 8:45 shows.

### 6.2 Reminders
- **Read** PRD “Can you remind me at nine?”, “Things to follow up”, “When to wait”, “When the phone comes back online”, technical plan “Wednesday at nine”.
- **Files** new `core/Reminders.kt`, `core/Loops.kt`, `core/Outreach.kt`, `OutreachAlarm.kt`.
- **Do** A reminder is its own record tied to a plan: time, words, condition, useful until, state. Saved before she says yes. Cancel reminder keeps the plan; Called off stops both. Mute stops check-ins, not reminders. Permission, quiet hours and approximate alarms are explained up front. The message and its completion commit together.
- **Test** Two wakes at nine send one. 9:05 sends one. After it stops being useful, Missed. Turning texting first off cancels; turning it on doesn't revive.

### 6.3 Proposals and corrections
- **Read** PRD “Changes that take time”. **Do** A proposal whose job changed becomes Needs review and its preparations stop. A passed date without approval offers a new one.

### 6.4 Pictures and discovery
- **Read** PRD “Choosing details for one picture”, “Pictures in Chat”, “When something is worth sharing”.
- **Do** One-picture choices never touch the saved look. Preview and request are the same object. A failed save retries the save, not the generation. Each take has its own reservation.
- **Also** Picture prompts must block every name from `life.records.personNames()`, including former names and nicknames (`PicturesScreen.kt` uses current names only).

### 6.5 Screens for 6.1–6.4
- **Do** Browse another day, reminder rows and actions, Needs review, picture choices, What they found.
- **Use** `LifeEngine.account()` in Today (it still lists events that haven't happened), `Evolution.correctEvent` and the marks on diary entries, `ReminderText` and the reminder actions, `offeredStart` and Needs review, `PictureChoices`, `retrySave`, and `engine.forgetFind` instead of `scout.deleteFind`.

## 7 · Finish

### 7.1 Data round trips
- **Do** List every stored record and whether backup, card export, chat export, deletion and Companion 2 sharing include it, then test each. Damaged and interrupted restores keep one complete version.
- **Also** Test opening a schema 4 database after the upgrade to 5.
- **Also** Restoring an older backup must not bring back details forgotten since.

### 7.2 Android checks
- **Do** GitHub builds the app and runs it on an emulator: clean install, name to Chat offline, restart in the middle of an edit, large text, spoken labels, timings with 0 and 150 picks. Pictures of each main screen are kept with the run.
- A real phone, battery limits and TalkBack by ear still need the owner.

### 7.3 Final audit
- **Do** Fresh reviewers try to break data safety, privacy, spending and unwanted sends. Every S00–S17 row of the technical plan gets a test name, a picture or *unverified*.
- **Also** Pictures, the scout and shared text still read the unchanged Bio, so a sentence marked *corrected* must not reach them. Check retention wording against each service's current policy.
- **Known gaps to weigh** One preference's end time can't be changed. A quote of a message with a forgotten detail shows the original. Undoing a deleted plan doesn't restore its reminder. A picture that couldn't be saved is lost if the app closes. No screen corrects who was on one outing (`People.relink`). Chat pictures have no preview step.
- **Left by the 27 December reviews** Turning texting first off and on during planning can still save that plan's openings. `noteMentions` and `talksAboutItsLife` don't know a joined person's new name. When a reminder changes mid-reply, the redo can wrongly say it was asked to answer again and lose a picture request. Guesses reach Companion 2 unlabelled. The scout pays to write search queries with no lookups left, and repeats festival lookups after a failed last call. Older sheets in `LifeScreen`, `TodayScreen` and `ClosenessScreen` lose typed text on rotation. `HomesScreen` and `InterestsScreen` replace the whole item on save. An app closed during a picture's Undo leaves its file. Not reviewed closely: `DataScreen`, `KeysScreen`, `RecoveryScreen`, `Backup` restore, and work on the main thread.

## 8 · Old code and releases

The review behind these is in [review/private-chat-and-releases.md](review/private-chat-and-releases.md).

### 8.1 Sharing with Companion 2
- **Files** `core/LinkSnapshot.kt`, `core/LinkCapabilities.kt`, `core/LinkReturn.kt`, `core/Evolution.kt` (import).
- **Do** Filter the shared name and profile fields through the same exclusions as memories. Rows left out because the user forgot them don't count as skipped. Importing a different character with the same name asks before it reuses the link. A returned relationship kind updates or clears the old label. Remove the unused v1 sharing classes if nothing calls them.
- **Test** Forget a train time that is also in the Bio, then share. A full share after forgetting still counts as complete.

### 8.3 Old releases
- **Do** With the owner's yes: mark builds before the newest as superseded in their notes, and the six builds with the old private module as not for use. Nothing is deleted without asking.
