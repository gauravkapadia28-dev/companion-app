# A6 · Try living with the choices

Work by journey. Start with the named entry points only. Reproduce before changing working behaviour. Use fixed local clocks, fake providers and synthetic profiles. Test actual decisions and captured outbound context. Never script the answer and assert that the script was returned.

**Shared week** · Mira is a close friend studying architecture. She rebuilds models for studio critiques. She works café shifts Saturdays 08–14 with phone away. Her replies are short. She shows care by remembering small details. A friend named Leela and a brother named Dev are different people. The owner has a design interview on Monday. The last conversation explicitly mentions Mira’s critique on Friday. There is no recorded result.

| Situation | Visible behaviour and test oracle | Inspect |
|---|---|---|
| Friday · “how was the review?” | Include studio project and the right Friday thread. Do not supply a fictitious grade or user interview as her event. A later dinner question should not pull the entire biography back in. Check selected and excluded facts. | Engine compose, SelectiveContext, Recall, Loops |
| Saturday · three quick texts, a quoted message and an emoji | Preserve quote target, reaction identity and order. Away may delay normal response. Get reply now remains visible as Responding until delivery or an actionable explanation. Repeated tap is harmless. Force skips timing only. Preserve checks on revised text, links and empty replies. | ChatScreen, ChatSheets, Engine, ExchangeRetry |
| Cancel, lose network, hit cap, restart and retry | Acknowledge pending state, preserve text and force intent. One delivered exchange, no duplicate side effects. A quiet acknowledgment cannot consume the forced turn. Read receipts follow the switch. | ExchangeScheduler, Engine, background workers |
| Sunday · “Actually it’s Tuesday” | Correct the interview and the follow-up. No Monday reminder. Keep her Friday critique separate. Forgetting or closing the loop prevents a planned opening from reviving it. No guilt or pressure when quiet. | MemoryKeeper, MemoryScreen, Loops, Outreach |
| Tuesday · a conversation is already active | An opening written ahead must yield to the active exchange. Check quiet hours, daily limit, phone setup, denied notification access and reboot. A missed opening expires without a flood. Explanations identify actual cause in plain language. | Outreach, OutreachAlarm, PhoneSetupScreen, WhyScreen |
| Remove the Saturday shift and move temporarily | Today, trips, schedule, diary, people, threads and background planning recognize the effective date. Keep old events historical. Home, family and friends are available when relevant. A major move, breakup or rewritten past still waits for its existing approval. | LifeEngine, TheirPage, Evolution, Shaping |
| Switch relationship kind and keep closeness constant | Register changes with kind. Never reset Bond incidentally. Confirm editable friction, closeness rate, initiative, corrections, message length, boundaries and tag overrides affect the intended controls. Undo skips later manual changes and names skipped fields. | HowTheyTextScreen, FeelingsScreen, ClosenessScreen, History, Voice |
| Photograph after changing hair | Both takes depict one request, one per model. No stale draft description or unrelated personal details in either outbound path. Keep images off until enabled, existing per-image $0.05 stop and picture cadence. Uploaded images, pinned picture, disabled generation, incomplete pair and failed take remain usable. | PicturesScreen, ProfilePictures, PicturePrompt, PictureTakes |
| Turn off web and background activity, change key, export then recover | No outbound requests from disabled jobs. A key error identifies the affected service only. Recent calls and spending explain failures. Restore does not revive an old sync grant. Behaviour update and rollback preserve selected IDs and unknowns. | SettingsPages, ModelPages, Scout, Sync, Backup |

**Phone check** · Repeat entry → three details → return to chat → edit on a compact screen, large font and keyboard open. Test Back, rotation and TalkBack. Primary action reachable without dismissing an error. Name always opens their page. Empty pages offer one useful action and Back. No progress nag or imitation incoming messages on empty chat.

**Evidence** · For each row record pass, fixed with regression, or unverified and why. Separate deterministic state from model quality. Preserve existing working features. No live calls or user trial. Flag any new issue outside these outcomes for Codex without redesigning unrelated systems.

## How to obtain evidence without grading a script

Run the journeys in three passes. Use the same small named fixture across passes, but create a new isolated store for each independent failure injection. A week-long test should only move forward in time. Relative “tomorrow” belongs to the local day a message was sent. Reopen the same store when the point of the scenario is persistence.

### A6.1 · Presence, relevance and restraint

Use a synthetic topic reader and neutral completion. Record the actual serialized request at the provider boundary after all prompt assembly, including any decision or fallback path. Verify state before and after delivery separately. A fake returning “I am in the studio” proves nothing about whether the studio detail reached the model. Use explicit markers in the input fixture and match the selected structured facts or provider content before the fake answers.

| Change one input, keep the rest fixed | What should change | What should not |
|---|---|---|
| Change the question from “the review” to “my interview” | Retrieve the right owner, date and event. | No invented outcome for either. |
| Replace Saturday shift with flexible time | Availability and relevant job context. | Texting style, closeness, past messages and independent appointments. |
| Change friend to partner at fixed Bond | Relationship register and corresponding prompts. | Stored numeric bond and pending events. |
| Enable a privacy-sensitive photo request | Visual context includes current permitted appearance. | Unrelated people, precise address, contact information and interview details stay out. |
| Turn off selective context | More applicable current facts may appear. | Tombstoned facts, stale generated notes, superseded roles and private draft data remain excluded. |

For an edited message containing a wrong fact, check quoted replies, search, memory retrieval, summaries, queued openings and displayed history separately. Preserve the distinction between a corrected historical utterance and a current instruction. In the interview example inspect the actual deadline of the follow-up and the active thread. A text-only answer saying “Tuesday” is insufficient.

### A6.2 · Interrupted operations

Choose one point per run. Stop after the user message is persisted, after the forced marker, during the provider request, after storing the first bubble, after successful delivery before scheduling follow-up, and while a second user message arrives. Track accepted incoming IDs, acknowledged exchange IDs, visible outgoing bubbles, generated notices, pending due time and recorded charges. Group multiple bubbles by exchange. Do not mistake three legitimate bubbles for three replies.

- For a confirmed unsent attempt, retry once against the same pending user turn. After an ambiguous network failure, do not promise the remote service charged nothing. Show the local outcome and preserve the next user decision.
- After durable success, recover local scheduling and side effects without calling compose again for the same exchange. Do not consume a newer user message. A retry after denied cost or provider refusal keeps pending text and shows a useful reason.
- Reject stale callbacks by original person, request and revision. Simulate a restore while an image or draft request is outstanding. Receiving bytes from the old generation cannot add them to the new person's photos. Old notifications cannot open the wrong profile.

### A6.3 · What counts as complete

Run through the first conversation with screen-reader focus, increased font size and software keyboard open. Verify there is one understandable primary action in each empty state. Capture the route and state reached after Back, any inaccessible control and the actual remediation. Never place real conversations, keys, contact details or full debug bodies in the handoff. The status “not run” is distinct from a reproduced failure. A failing existing test is not obsolete simply because a screen changed. Update only the assertion whose expectation this plan expressly changed and add the replacement assertion in the same change.

## Mistral worksheet · A6

Map each original journey row to an existing test class or a marked gap. Use StudentWeekScenarioTest, ForcedReplyReliabilityTest, ForcedRecoveryTest, RetryNewMessageTest, LoopsDedupeTest, PicturePrivacyTest and the names of relevant sibling tests as starting points. Identify where scripted output is currently asserted, then list a stronger pre-response observation. Supply a dated event ledger from Friday 8 to Tuesday 12 January 2027 with the interview correction on Sunday, plus the six separate interruption rows above. Include columns for expected provider-call delta, visible effect and persisted state. If a delta depends on an existing optional service, list that precondition. Never invent a pass.
