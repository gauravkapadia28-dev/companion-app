# Round 2 plan: items 2 to 13

15 Dec 2026. Written by the orchestrator (Claude Opus) from the code on `main` at 4b632cb and the owner's brief.
The panel (GLM 5.3 Flash and Claude Haiku 5.5, judged by DeepSeek V4 Pro) reviewed it adversarially; what changed
because of that review is in "Review outcome" near the end. Item 1 is research only:
[research/decision-algorithms.md](research/decision-algorithms.md).

Ground rules for every item:
- **Storage.** New record types use the existing generic record store (`Store.putRecord(kind, key, json)`), so the
  SQLite schema doesn't change and backup, restore and wipe already cover them.
- **Deletion.** Every new record is deleted with the character (S9), never sent anywhere but OpenRouter, and every
  call carries `provider.zdr=true` (the router already sends it on every request, fallbacks included). Deleting a
  record also deletes what was derived from it (embeddings, prompt cache). Each new record type gets a deletion
  test and a log-scrubbing test (S10).
- **Spend.** New jobs go through the one router, so the daily cap and "background slows first" (S3) apply. One
  test covers the new background jobs. User-triggered assist jobs (Suggest, Draft) run only on a tap, never on
  every keystroke.
- **Numbers.** Numbers never reach the reply model as numbers (A9/A10). Code turns them into words.
- **Dials.** Each new dial has a default in `behaviour/settings/*.json`. When the user may edit it, a nullable
  override in `UserSettings` takes precedence, validated (finite, clamped) the way the existing caps are.
- **Versioning.** Any change to `behaviour/` bumps `behaviour/VERSION` and the version `FinishTest` expects, in
  the same PR.
- **One behaviour bump per PR** that touches `behaviour/`.
- **Testing.** Code that can be tested without Android lives in `core/` with unit tests. Compose UI changes stay
  thin.

## What the app already has (checked before planning)

| Item | Already there | Missing |
|---|---|---|
| 2 Shaping events | Studio "shaping chat" turns a request into card-field edits with knock-on effects (`Evolution.shape`, `shaping_system.txt`). Card has a free-text `biography`. | No record of *events* that shaped it, who was in them, how processed, how they show up now. |
| 3 Open loops | `ChatThread` (topic, about, openedOn, followUpOn, open) kept by the outreach planner for follow-ups on the user's news. Storylines in its own life (`LifeEngine`). | One record for both sides with a due time, follow-up schedule, states (pending/done/cancelled/lapsed), auto-close, and use in replies, not only outreach. |
| 4 Friction | `Friction(level 1/2, cause, since, raisedAt)`; mild fades after `mildHours` (3), real one raised after 20 h, heals 48 h after raised; repair clears it. | Asymmetry between hurt and good moods, slow repair after a brush-off, hard cap on total duration, user-editable dials. |
| 5 Closeness | `Bond` (familiarity, trust, warmth, playfulness) updated nightly; gains from `evolution.json`. | A daily cap on growth that the user can edit. |
| 6 Studio | Form with all card fields plus the shaping chat; edits go through `draftFromEdits` with knock-on confirmation (A11). | A focused "change one detail with AI help" flow next to the form. |
| 7 Personality | Free-text `personality`, `values` and `interests`. | Tag picker with suggestions. |
| 8 Images | User photos in chat, described by the `vision` job. | Companion's own images, main image, cycling, combined image prompt. |
| 9 Profile text | `biography` free text. | AI draft of profile paragraphs from filled-in fields. |
| 10 Get Reply | Pacing switch in Settings (all or nothing). | One-off "answer now". |
| 11 Messaging | `move: reaction` sends a standalone emoji bubble (`KIND_REACTION`). | Reply-to a specific message, and reactions attached to a message, from both sides. |
| 12 Bug | — | Fixed in PR #6 (see below). |

## Item 12: "StandaloneCoroutine was cancelled" (done, PR #6)

**Cause.** `ExchangeScheduler.schedule()` cancelled its in-app job every time it ran. It runs on every message you
send. If an exchange was mid-call, the cancellation reached the network call. `CancellationException` is an
`Exception`, so `runDueExchange` showed it as a failed reply, and the due time was lost.

**Fix.** `schedule()` now cancels only the wait, and the exchange runs in its own job. A cancelled exchange puts its
due time back, adds no notice and rethrows. Test: `EngineTest.cancelledExchangeIsRetriedNotReported`. The same PR
quotes the JSON literals in `IntimacyBridgeTest.kt`, which had stopped compiling on main.

## Item 10: Get Reply (small)

- **Button.** A "Get reply" text button in the chat input row. It is visible only while an exchange is due and not
  yet running, i.e. `dueAt() != null`, `dueAt() > now`, and no typing indicator.
- **What it does.** It calls `engine.replyNow()`, which sets `KEY_DUE = now` and a one-shot flag `KEY_FORCE = "1"`.
  Then `scheduler.schedule(now)` runs.
- **The forced exchange.** It ignores the noticing delay and sends bubbles with typing time only (no extra
  "phone away" wait). Seen is set at once.
  - If the companion is asleep or away, the reply is still written, but the prompt gets a line in words. Asleep:
    "your phone buzzing woke you". Away: "you glanced at your phone between things". This lets it be short or
    groggy. Nothing about the button reaches the model.
  - This is a deliberate exception to A1, which says never an instant reply at 3 am. The owner asked for an
    explicit "answer now". The button is the only path to it, and it says "wakes them up" during its night
    block.
  - The flag is cleared after one exchange. Outreach and the next message use normal timing.
- **Tests.**
  - Forced exchange runs before the computed due.
  - Flag is single-use, and a double tap doesn't stack.
  - Crisis path is unchanged: crisis already answers at once.

## Item 11: reply-to and reactions (medium)

**Data**
- Reply-to: record kind `msg_reply`, key = message id, value = `{"to": <id>}`. This is the same pattern as
  `KEY_IMAGE_PATH`, so there is no schema change. `Message` stays as is, and a helper `engine.replyTo(id)` reads it.
- Reactions: record kind `reaction`, key = `"<messageId>:<role>"`, value =
  `{"messageId","role","emoji","at"}`. At most one reaction per side per message, and a new one replaces the old
  one. Removing a reaction deletes the record.
- Existing `KIND_REACTION` bubbles stay valid. They are emoji *sent as a message*, which the owner wants kept separate.

**User side (UI)**
- Long-press on any bubble opens a menu: Reply, React (six quick emojis plus "more"), and, on its bubbles only,
  the existing "Not like them / Just right" marks.
- Reply shows a quoted strip above the input, and the sent message stores `msg_reply`.
- A bubble with a reply-to shows a one-line quote of the original. A reaction shows as a small chip under the
  bubble it belongs to.
- Reacting does not start an exchange by itself. A reaction to its message is stored and shown to it the next
  time it looks at the chat. Optional dial `reactionsWake` (default false) lets a reaction start a normal-paced
  exchange.

**Companion side**
- Compose JSON gains two optional fields:
  - `"reply_to": <message number or null>`, for the first bubble only.
  - `"react": {"to": <message number>, "emoji": "…"} | null`.
- History lines in the prompt get short numbers (`#12`), not database ids. Code maps them back and drops any
  number not in the shown window.
- Code decides **whether** reacting is allowed this exchange:
  - Never in a crisis, never on an AI-honesty answer.
  - At most one reaction per exchange.
  - A dial `reactRate` (default 0.25) is a *daily* propensity. It is jittered per day (±50%, seeded by date) and
    raised when the read step's situation is banter or affection, lowered when serious. Code checks it first and
    adds the line to the prompt only when allowed. Reactions come in runs on lively days, not as a uniform 1 in 4.
  - So the model chooses the emoji and the target, not the frequency.
- `move: "reaction"` with `react` set becomes a tapback on that message instead of a standalone emoji bubble.
  `move: "reaction"` without `react` keeps today's behaviour.
- Its reply-to is used only when quoting helps (several of your messages were answered out of order). The prompt
  says so, and code drops a reply-to that points at the immediately preceding message.

**Memory and the transcript the model sees**
- "(you reacted 😂 to: …)" and "(they replied to your '…': …)" lines.
- Deleting a message deletes its reaction and reply-to records (cascade in the store's delete path).
- While friction is active, it never reacts to your warm messages with a cold or ironic emoji. Code limits its
  emoji to the character's emoji set plus a warm list, and a test covers this.
- Capture treats reactions as signals, never as facts.

**Tests**
- Mapping numbers to ids.
- Out-of-window numbers dropped.
- One reaction per side per message.
- Crisis turns produce no reaction.
- Old messages without records render as before.

## Item 4: friction limits (small to medium)

**Today.** One friction record. Mild fades after 3 h. Real friction waits up to 20 h to be raised and then heals
48 h after raising, or is cleared at once by any repair.

**New rules**, all in `FrictionConfig`, user-editable through `UserSettings` overrides on a Settings card
"When it's hurt":
- **Hurt outlasts good moods.** Mood events fade on `fadeHours.mood` (6 h). Friction gets its own slower fade:
  `mildHours` default rises from 3 to 8, and a new `hurtFadeFactor` (default 2.0) multiplies the mood dip that
  friction applies to the feelings, so it decays at half the speed of a good event's lift. Code applies it as a
  feelings effect with its own fade, and the reply model only sees words.
- **A quick brush-off repairs slowly.** The read step already returns `repair`. Add `repair_quality`: `full`
  (real apology or acknowledgement), `partial` (a quick "sorry lol" or a change of subject with warmth) or `none`.
  - `full` clears level 1 and drops level 2 to level 1.
  - `partial` only shortens what is left by `partialRepairShare` (default 0.3) and never clears it in one step.
    Each later partial shortens by less (0.3, then 0.15), so repeated "sorry lol" doesn't add up to a full
    apology, and the hard cap still ends it.
  - "Clears" means stop raising it. A short `afterglowHours` (default 2, 0 turns it off) adds one line in words
    ("you're over it, a little quieter than usual"). It never delays replies, never mutes outreach and never
    withholds warmth when you're upset. The A9 "no sulking" rule wins over it.
- **Hard cap.** `maxHours` (default 36): no friction of any level lasts longer than this from `since`, raised or
  not. When it ends this way, nothing is said about it, and it is not stored as a shared memory. The A9 rule
  stays: absence is never a cause, and no punishing silence.
- **Validation and the guilt-trip filter.** All values are clamped (mild 1 to 24 h, max 6 to 72 h, factors 1 to
  4). The "no sulking" guardrail stays in code. The existing guilt and pressure filter stays as is: it is already
  a user-facing switch where present, and nothing new is added (item 13).

**Tests**
- A partial repair doesn't clear.
- Repeated partials have diminishing effect.
- Friction never delays reply timing or blocks outreach.
- A 3-day gap with no messages produces no friction.
- The cap ends any friction at `maxHours`.
- Absence never starts friction.
- The fade is slower than an equal positive event's.

## Item 5: closeness daily cap (small)

- **New setting.** `evolution.json` gets `maxDailyGain` (default 0.012 on the 0..1 bond level). `UserSettings`
  gets a nullable `maxDailyCloseness` that overrides it, clamped to 0 to 0.05.
- **Where it applies.** In `Evolution.updateBond`, after computing `nb`, if `nb.level() - b.level()` exceeds the
  cap, each of the four numbers' gains is scaled down by the same factor.
- **Decay.** Decay is unaffected.
- **Settings UI.** A "How fast you can get close" slider with three labelled stops (slow 0.006, normal 0.012,
  fast 0.024) and an exact field.
- **Tests.** Gains are capped. Proportions are kept. Decay is untouched. The override wins over behaviour.

## Item 2: shaping events (backstory) (medium)

**Record.** Record kind `shaping_event`, one per event:

```
ShapingEvent(
  id, title,                       // "Dad's shop closed"
  whenText,                        // "when she was 14", free text; optional year
  whatHappened,                    // a few sentences
  people: List<String>,            // names; links to its people cards when the names match
  processed: String,               // "raw" | "working through it" | "mostly at peace" | "resolved", plus notes
  effectNow: String,               // how it shapes behaviour now: "hates last-minute cancellations"
  triggers: List<String>,          // topics or situations that bring it up
  showsUp: String,                 // "rarely" | "sometimes" | "often": how often it surfaces now
  sharedWithUser: Boolean,         // has it told you about this yet
  createdAt, updatedAt)
```

**How it reaches replies** (code decides, model writes)
- `effectNow` lines of all events are part of the card text the reply model always gets, as behaviour, not as
  story: "You get tense about last-minute cancellations."
- The full event (what happened, who) is added only when one of its `triggers` matches the read step's topics or
  the incoming text. Matching is by keyword, plus embeddings when the job is available.
- The full event is also gated by `showsUp`: rarely 0.15, sometimes 0.4, often 0.75 chance per matching exchange,
  seeded so it is reproducible.
- When it is added and `sharedWithUser` is false, the prompt says it may hint at it but hasn't told you the story
  yet. Telling it is the model's call. Capture marks `sharedWithUser` when the reply clearly told it.
- `processed` sets the register in words: raw means it avoids the topic or deflects; resolved means it can talk
  about it plainly.

**Studio UI** (Life → "What shaped them")
- A list with add, edit and delete.
- Each field is directly editable.
- Next to each field, a "Suggest" button calls the new job `shaping_event_assist`. It gets the card plus the
  other filled fields of this event and returns three short options for that one field. Tapping an option fills
  the field, and the user can still edit it.
- "Draft from a sentence" lets the user type one sentence ("her first band broke up badly") and get a filled
  draft of the whole event to edit.
- Saving goes through `Evolution.draftFromEdits`, so knock-on effects are listed for confirmation (A11). For
  example, a new event that contradicts the biography is flagged.
- *As built (PR 6):* saving is one undoable change (Growing → Changes), but it does not yet run the knock-on check.
  `draftFromEdits` only compares card fields, and a new event takes no words away, so the check would find nothing.
  A contradiction check against the biography is left for the "seed from the biography" suggestion below.
- *As built:* a trigger with several words fires when the whole phrase appears, or when all its words appear in any
  order. One word of a phrase is not enough. No backstory is added in a crisis or when they sincerely ask if it is an AI.

**Job.** `shaping_event_assist` runs on `z-ai/glm-5.3-flash` with `deepseek/deepseek-v4.1-flash-1214` as fallback,
with ZDR. Prompt: `shaping_event_assist_system.txt`.

**Tests**
- Round-trip of the record.
- Trigger matching.
- The `showsUp` gate rate over a seeded sample.
- `effectNow` always in the card text.
- Delete removes it from prompts.

## Item 3: open loops (medium to large)

One record for unfinished things on **both** sides, replacing `ChatThread` (migrated on first run).

```
OpenLoop(
  id,
  owner: "user" | "companion",
  what: String,                 // "job interview at Infosys", "her sister's wedding fittings"
  kind: "event" | "decision" | "promise" | "worry" | "plan_together" | "waiting_on",
  dueAt: Long?,                 // when it happens or is decided; null for open-ended
  dueText: String,              // "Thursday 3pm", "end of the month", as said
  certainty: "fixed" | "likely" | "vague",
  followUps: List<FollowUp>,    // scheduled check-ins
  state: "open" | "done" | "cancelled" | "lapsed" | "dropped",
  outcome: String,              // what happened, once known
  importance: 1..5,
  sourceIds: List<Long>,        // messages it came from
  createdAt, updatedAt, closedAt)

FollowUp(at: Long, kind: "before" | "after" | "check", done: Boolean, how: "in_reply" | "opening")
```

**Opening a loop.** The capture job, the read step's `capture_now` or the companion's own life opens one:
- User side: capture already extracts plans with dates. Each becomes an `OpenLoop(owner=user)` with `dueAt` parsed
  in code from `dueText` (absolute dates, weekdays, "tomorrow", "next week"). Unparseable means `certainty =
  vague` and no `dueAt`.
- Companion side: storyline steps and future plan blocks of its life with a decision or outcome pending (an
  interview, a friend's visit, waiting on test results) become `OpenLoop(owner=companion)`. Nightly life planning
  closes or advances them with an `outcome`.

**Follow-up schedule.** Code builds it from kind, importance and certainty (dials in a new
`behaviour/settings/loops.json`):
- event, fixed, importance ≥ 3: a "before" check-in the evening before or that morning (good luck), and an "after"
  check-in 1 to 6 h after `dueAt`, with jitter.
- decision or waiting_on: a "check" every `checkEveryDays` (default 4), at most `maxChecks` (default 2).
- vague: one "check" after 5 to 10 days.
- Promises the companion made ("I'll send you that recipe"): an "after" due within the promised window.

**Using follow-ups.**
- When a follow-up is due and a conversation is active, the reply gets one line in words ("Their interview was
  this afternoon; you haven't heard how it went"). Code allows at most one loop line per exchange.
  - It picks by fit first: the loop whose topic matches the read step's topics.
  - Then by importance, with ties broken at random.
  - So it doesn't read like a task queue.
  - The model may leave it for later, and an unused line is offered again next exchange, up to the follow-up's
    window.
- If no conversation happens, the outreach planner gets it as a `followup` idea (as `ChatThread` does now) and
  the existing gates (A8) apply.
- A follow-up is marked done when either happens.

**Closing.** Loops close on their own:
- done: the read or capture step sees the outcome ("got the job", "the wedding was lovely"), recording `outcome`.
- cancelled: the user says it's off ("interview got cancelled"). The read step gets a `loop_updates` field:
  `[{"loop": "#3", "state": "cancelled|done|moved", "new_due": "…", "outcome": "…"}]`, with loops shown to it by
  short number. Moved updates `dueAt` and rebuilds the follow-ups.
- lapsed: `dueAt` + `lapseAfterDays` (default 7) passes with all follow-ups done and no outcome. It closes
  quietly, and the companion doesn't nag.
- muted: the user asks it to stop asking. The read step flags it, and the loop is *muted*, not deleted, so a
  misread can be undone. It shows as muted in the Life screen with an "unmute" button, and is never followed up
  while muted.
- deleted: the user deletes it in the Life screen. The record and its follow-ups are deleted.
- A loop whose source messages are all deleted is deleted with them (S9). `dueAt` is the truth after a "moved"
  update, and `dueText` is rewritten to match.
- Companion-side loops are closed by its own life engine, and their outcome becomes diary and texture.

**Limits** (dials)
- `maxOpenPerOwner` 12. The oldest low-importance loop lapses first.
- At most one loop line per reply.
- A loop check-in never in quiet hours, and never two in a row on the same loop without a reply.

**Split.** Two PRs: user-side loops first (record, schedule, close, migration, read wiring), then companion-side
loops from its own life.

**Studio UI.** A Life → "Open loops" tab: two lists (yours, theirs), each editable (what, due, state), add, delete.

**Tests**
- Date parsing of common phrases.
- Follow-up schedule per kind.
- Lapse after the window.
- Cancel through `loop_updates`.
- Moved reschedules.
- Migration from `ChatThread`, after which no `ChatThread` records remain.
- `#n` numbers for loops are mapped against the list shown in that call, and anything outside it is dropped.
- Outreach still gated.
- One loop line per exchange.

## Item 6: studio editing with AI help (research and plan; build the first slice)

**Pattern** (from the competitor research and common editor practice): a form-first editor with an inline,
field-scoped AI assistant, rather than a chat that owns the character. The user can always edit any field
directly. The AI only proposes, and every proposal is a diff the user accepts or edits.

**Three entry points, one pipeline**
1. **Per-field "Suggest".** Three options for one field, given the rest of the card. Used by shaping events,
   tags and profile text too.
2. **"Change something".** The existing shaping chat, which turns free text into field edits with knock-on
   effects.
3. **Direct edit.** As now, through `draftFromEdits`.

All three end in the same draft and confirm screen (A11, one undo).

**Building it**
- The analysis, and the pattern's trade-offs (what to show in the diff, how to stop the AI rewriting untouched
  text, keeping proposals small) go in this plan and the research doc.
- The build in this round is the shared "Suggest" component, used by items 2, 7 and 9. A fuller redesign of the
  Studio screen waits for the owner to choose.

## Item 7: personality tag picker (medium)

**Tag vocabulary.** `behaviour/settings/tags.json`, about 300 tags in groups (temperament, social style, humour,
values, quirks, interests, communication, emotional habits). Each tag has:
- `id` and `label`
- `group`
- `near: [ids]` (often go together)
- `far: [ids]` (contradict, e.g. introverted and life-of-the-party)
- an optional `prompt` phrase (how it shows in texting)

It is shipped as behaviour, so it can grow without an app update.

**Picking**
- Suggestions are ranked in code: `score = Σ near(picked) − 2·Σ far(picked) + group diversity bonus`. Tags in
  `far` of a picked tag are hidden, with a "show all" option.
- Typing filters by prefix and synonym (each tag has `aka`), all locally, on every keystroke. When nothing local
  matches, a "Suggest tags for '…'" chip appears. Tapping it calls `tag_suggest` (GLM 5.3 Flash) once for up to
  5 new tags, with the picked tags and the card summary as context. New tags are marked "custom" and saved to the
  card only. There is no call per keystroke.

**After picking.** "Suggest more" ranks tags against the whole filled card: interests, shaping events, values.
- Embeddings are used when available, otherwise `tag_suggest`.
- Picked tags are stored on the card as `tags: List<String>`.
- `personality` free text stays and is shown above the tags.
- The prompt gets tag phrases in words.

**Tests**
- Ranking honours near and far.
- Far tags are hidden.
- Typing filter.
- Custom tag stored.
- `tags.json` loads and has no dangling ids.

## Item 8: the companion's images (medium)

**Storage**
- Up to 10 images, copied into app-private storage (`files/companion_images/`, the same path rules as
  `Images.kt`).
- Record kind `companion_image`, key = id, value = `{path, addedAt, description, isMain}`.
- Backup includes the files, wipe deletes them, export of the character card leaves them out unless asked.

**Main image.** One main image is the profile picture in the chat header and notifications. The user can change
it. Setting `avatarCycle`: off, daily or weekly. When on, the main image rotates in a seeded order. A manual pick
holds until the next scheduled turn, then cycling resumes from the picked image.

**Reading the images.** On add, the job `companion_image_read` describes the image: appearance, style, setting.
- It is sent to an image-capable model with no content filter on OpenRouter (`is_moderated=false`), as
  the owner asked.
- Default model: `deepseek/deepseek-v4.1-flash-1214`, fallback `z-ai/glm-5.3-flash`. Both take images, both are
  unmoderated.
- The request carries only the image and a fixed prompt, with no chat or profile text, and like every call it
  goes to zero-retention providers only. Both models have them, so no exception to S2 is needed. Nothing goes
  anywhere but OpenRouter.

**Combined prompt.** "Image prompt" builds one prompt for an image generator used elsewhere.
- A text job `image_prompt` merges all descriptions into one consistent prompt: stable traits first (face, hair,
  build, style), then variable ones as options.
- Copy button. The result is editable and stored as `imagePrompt` on the card. Nothing is generated in the app
  (no generated media).

**Tests**
- At most 10 images.
- Exactly one main.
- Cycling is seeded and respects the pick.
- The read request carries no card text.
- Wipe deletes the files.

## Item 9: profile text (small)

- **Draft.** "Draft profile" in the studio calls the job `profile_draft`. It gets the filled-in card, tags,
  shaping events' `effectNow` and image descriptions, and returns 1 to 3 paragraphs.
- **Options.** Options for length (short, one paragraph, three paragraphs) and voice (third person, first person
  as the companion).
- **Editing.** The result goes into an editable text area and is saved as `profileText` on the card. A redraft
  replaces it only after confirmation, with one undo.
- **Use.** `profileText` is display only (the studio header and a shareable card), unless a switch
  "use in replies" is on. Default off, because the card fields are the source of truth and duplicating them in
  the prompt can drift.

## Item 13: what is excluded

- No outbound guards for world facts, no web check on books or films, and no moon phases or lunar festivals in
  code.
- The existing festival lookup (`festivals`, `festival_check`) stays as it is. It is a model job, not code, and
  removing it is not in this brief.
- No new guilt-trip filter. The existing pressure and guilt guardrail stays, and its user switch stays.

## Item 14: models in the app (check, 15 Dec)

- **Flash-1214.** `deepseek/deepseek-v4.1-flash-1214` exists on OpenRouter ($0.10 in and $0.40 out per M list
  price) with 14 zero-retention endpoints, takes images, and is not moderated.
- **V4 Pro.** `deepseek/deepseek-v4-pro-0813` now has 9 zero-retention endpoints (DeepInfra, Parasail, Wafer,
  Nebius, CoreWeave, BaseTen, DigitalOcean, Pearl Research, Relace), and `deepseek/deepseek-v4-pro` has 3
  (DeepInfra, Azure, Relace). The earlier finding of "no ZDR endpoint for V4 Pro" no longer holds.
- **What the app uses now.** GLM 5.3 Flash and Hy4 Flash for most jobs, with DeepSeek V4.1 Flash as fallback.
  Users can make a job take turns between models (`cycleModels`, daily or per call).
- **Change in this round.**
  - Replace the `deepseek/deepseek-v4.1-flash` fallbacks with `deepseek/deepseek-v4.1-flash-1214`.
  - Add `deepseek/deepseek-v4-pro-0813` to `replyTrialModels`, so it can be picked as a reply model or put in
    the compose cycle.
  - Default the compose cycle to Flash-1214 and GLM 5.3 Flash, per day.
  - Pro stays opt-in, not a default for any job. It costs about 5 to 10 times Flash, and the daily cap protects
    spend.

## PR sequence

Each PR is small, with tests, CI green, then merged. Builders are DeepSeek V4.1 Flash-1214 alone for small items,
and V4 Pro plans, reviews and suggests fixes with Flash-1214 writing for medium ones.

1. Bug 12 and the main test fix (PR #6).
2. Item 14 model defaults, item 5 closeness cap, item 10 Get Reply. All small. Behaviour v9.
3. Item 4 friction limits. Read prompt gains `repair_quality`. Behaviour v10.
4. Item 11 reply-to and reactions: core, then UI.
5. Item 3 open loops: core (record, schedule, close, migration), then read and outreach wiring, then UI.
6. Item 2 shaping events, with the shared Suggest component (item 6 slice).
7. Item 7 tags. Item 9 profile text.
8. Item 8 images.

Items that don't fit in the budget or time are left planned, not half-built, and listed in the report. If they
have to be cut, items 8 and then 7 go first.

## Review outcome

GLM 5.3 Flash raised 19 points and Haiku 5.5 raised 20. The V4 Pro judge accepted 48 changes. The orchestrator
applied them, except where they overrode the owner's explicit asks.

Accepted, and now in the plan above:
- ZDR on every call stated outright.
- Deletion cascades and S10 log tests per new record.
- Spend-cap test for the new jobs.
- Reaction rate as a jittered daily propensity, not a flat 1 in 4.
- Diminishing partial repairs instead of "two partials = full".
- Friction never delays replies or blocks outreach.
- Loops picked by fit, muted not dropped on "stop asking", deleted with their sources, `#n` mapping checked, and
  the work split into two PRs.
- No per-keystroke model calls for tags.
- One version bump per PR.
- Cut order named.

Overruled (the owner asked for these):
- **Get Reply at night breaks A1.** Kept. He asked for an explicit "answer now". It is the only path, it is
  labelled, and the reply is written as woken up.
- **Seen must wait.** It notices now, so seen is now.
- **"Hurt lasting longer than good moods" is sulking.** Kept, because it is item 4. It is bounded by the hard cap
  and words-only, with no delays, silence or withheld comfort.
- **Get sign-off for unmoderated image reading.** He asked for it.
- **Default shaping events' effects off, and treat backstory like crisis content.** Rejected. The user writes
  the backstory, and how it shows up is the point of the feature. `showsUp` and the processed state control how
  much surfaces.
- **Tie `showsUp` to the forgetting curve.** Rejected. Formative events aren't forgotten the way small details
  are.

## Orchestrator's own suggestions

Added after the panel finished. These are not in the brief. Each is small, and none is built without a yes.

1. **One "decision record" per exchange, whatever algorithm wins item 1.** Items 3, 4, 10 and 11 each add a
   code-decided input to the reply: a loop line, a friction line, force, react allowed. Collecting them into one
   `ExchangeDecision` object (stored with the exchange, like the recalled memories are now) gives three things:
   - the decision algorithm the owner picks plugs into one place;
   - the long-press "why did it say that" sheet can show every input, not only memories;
   - tests can assert decisions without parsing prompts.
   I suggest building it in the open-loops PR.
2. **Extend the six-month simulation to the new state.** Add `SimulationHarnessTest` gates:
   - loops lapse rather than nag (no loop asked about more than `maxChecks` times);
   - friction never exceeds `maxHours`;
   - closeness growth per day never exceeds the cap;
   - reaction runs vary by day.
   Each costs nothing at runtime and catches regressions the unit tests miss.
3. **Seed shaping events from the existing biography once.** A one-time "find events in the biography" draft,
   which the user confirms, so existing characters don't start with an empty backstory list.
4. **Per-field history in the studio.** Every accepted edit is already a draft with an undo. Showing the last few
   values of a field ("was: …, 3 Dec") makes AI-assisted editing safer to try, and costs no model calls.
5. **Pro as the weekly reviewer, not the replier.** For the evolution and consistency reviews (weekly and
   monthly), V4 Pro's better judgement is worth about 10 times the price. It runs about 5 times a month, so a few
   cents. For replies, Flash-1214 and GLM in a daily cycle keep cost flat. This is a one-line `models.json` change
   if he agrees.
