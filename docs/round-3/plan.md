# Companion app · From profile choices to everyday conversation

High-level proposal for MiMo V2.6 Pro and DeepSeek Flash. Based on a source review of companion-app at 3a16204, behaviour 24, and the 19 December intent record, including the answers at the end. The build 192 comments are reports to investigate. I haven't reproduced them on an Android device. No provider availability, pricing or retention claims have been verified here.

## The experience to aim for

You describe a 34-year-old college student who works weekends, finds exams stressful but helps friends revise, and rarely texts during labs. A week later, a lab overruns. They might glance at a message, reply briefly, then pick up your unfinished conversation after class. When you ask how the exam went, they know which exam. When you send a joke, they can just laugh. If you change their course, you can see which future plans would change before accepting anything.

Use this as one continuous test story. The app succeeds when a small edit has a believable effect in the right situation and stays out of the way elsewhere. Don't score success by message volume or time spent chatting.

**Recommended order** — Fix reply control first. Then make profile choices expressive and durable, use them selectively in conversation, and test continuity over time. Treat background life for multiple companions as a separate migration. Decide how data will belong to a companion early so the preceding work won't create new global state.

## 1 · Make waiting understandable

**Evidence** — In `ChatScreen.kt` around line 390 the chip requires a future due time and no typing. In `Engine.kt`, `replyNow()` advances that time to now. The chip can disappear before a bubble arrives. The quiet acknowledgement branch around line 667 also doesn't exclude forced replies. These are plausible explanations for two different experiences.

**Change** — Show one clear status for the outstanding turn. While waiting, offer Get reply now or Wake them. After tapping, acknowledge immediately, bypass simulated delay and silence for that turn, then show progress until delivery or a recoverable error. Distinguish actual generation time from simulated waiting. Keep ordinary reaction-only and quiet outcomes possible on unforced turns. Don't leave a permanent button that starts a second exchange.

**Prove** — With a fake clock and slow router, cross the due time, double tap, background and reopen, send another text, retry an older reply and simulate a failed request. Verify no duplicate, lost or misdirected messages, no raw cancellation errors, and normal timing on the next turn. Check the reply model row on a narrow screen. Preserve swipe/quote, keyboard reactions, feedback opt-out, read receipts and scroll position.

## 2 · Make a detailed companion easy to describe

**Evidence** — The nine `behaviour/settings/options_*.json` files already contain 185–368 options each. Work has 257. “Still studying” is age-limited to 30. A college workplace describes employment. `OptionPicker.kt` shows a generic search box and enforces part limits through `OptionCatalog.kt`. `FieldFromPicks.kt` sorts and takes only 12 options for both drafting and its plain fallback. Increasing the visible limits alone will lose detail.

**Design the phone flow first**

1. Keep chat as home, tap the name to edit. Show the saved description first. Let users write directly, browse ideas or ask for help. Keep existing text visible while refining it. Save written changes explicitly and give immediate choices Undo.
2. Start Work with “What fills their week?” Offer college, employment, care, looking for work, time off and combinations. A student can also tutor weekends. Ask only for missing details relevant to those roles. Never require a second description or industry after a complete answer. Use “Search work ideas” inside the browser, with a clear way to keep custom text.
3. Show selected items together, searchable and removable. Allow as many compatible picks as wanted across all nine fields. Include mixed feelings, side roles, face and eye features, first impressions, contradictions, care, values, habits and every interest group. Explain genuine conflicts and offer a resolution. Never silently replace a choice.
4. Show positive stress responses beside difficult ones. Attach depth to each interest (“plays guitar weekly”, “occasionally watches cricket”). Give Life so far concrete experiences with present consequences. Let a chosen event lead into the existing shaping editor for people involved, processing, current effect and frequency. Review variety by what someone actually sees in the first few suggestions. Add distinct options where coverage is thin.
5. Use completed fields in any order for suggestions. Explain when tags change real settings. Keep selections, manual prose and generated summaries distinguishable. Preview AI revisions and let the user accept, edit or discard individual consequences. Mark stale drafts. Keep the user's words and selected facts through offline use, refresh, save and restore.

**Prove** — Build the student in either order, select 20+ details including one in the last section, edit the prose, reopen and export/import. The last detail stays available even if the short paragraph omits it. Verify older IDs survive catalogue updates and unknown IDs remain recoverable. Test with AI unavailable. Trace first run and later edits through the same rules.

## 3 · Let the right details shape each reply

**Evidence** — `Engine.kt` already combines a read step, stance, feelings, loops, shaping, memory, life and an 18-message history window. Composition still injects `cardText()` with work, home, people, personality, values, interests, biography and appearance. More detailed profiles will enlarge unrelated turns.

**Change** — Keep a small stable identity, voice, relationship and boundary set. Use the existing read result and local rules to shortlist specific facts by topic, person, recency and pending commitments. Resolve corrections before ranking. Use a decision model to refine ambiguous choices within a budget. Prefer reusing an existing eligible call. Have it return allowed IDs, validate locally and fall back to the local selection on timeout or invalid output. Never let selection rewrite facts. Keep full context available for intentional profile editing. Check preview, retry and outreach separately.

**Routing** — Rotate eligible decision models per query, preferring zero data retention (ZDR). A free non-ZDR fallback may see limited profile items. Derive topic hints locally and exclude raw chat, memories, images, keys and identifying user details from that fallback. Keep ordinary conversation on ZDR routes. Preserve the user's near-Flash cost and quality preference, open-weight pool without added filters, availability checks and automatic refresh. Verify actual eligibility before enabling routes. Keep the DeepSeek key search-only.

**Prove** — Compare old and new requests for a greeting, exam follow-up, question about a sibling, correction, photo request and sensitive conversation. Check required facts present, unrelated ones absent, same voice and appropriate friend/partner differences. Record prompt size, calls, latency and estimated cost on identical fixtures. Show short reasons in the existing Why view without storing raw prompts. Test rejected IDs, offline fallback and exact outbound payloads.

## 4 · Make the passage of time matter

**Build on** `LifeEngine.kt`, `Loops.kt`, `Recall.kt`, `Outreach.kt`, `Evolution.kt` and the existing simulation tests. Trace one week before adding machinery. Fix breaks in the following sequence.

- A routine changes availability and reply style. A lab can delay an answer without forcing hours of silence. The companion's own exam and the user's interview stay distinct across topic switches. A follow-up closes when answered. Edited or retried history cannot revive a superseded fact.
- Let mood, closeness, relationship type and past experiences change how they respond. Compare a sincere repair with a brush-off. Preserve editable friction duration, recovery and closeness limits. Trace `SafetyFloor.kt`, voice polishing and outreach prompts together for an editable guilt-trip scan with current defaults. Keep crisis handling and AI honesty independent.
- Let small details be forgotten or asked about again more often than important ones. Keep confirmed corrections authoritative. Prefer relevant initiative from an interest, a real link, a cast member or a due loop. Drop stale outreach if the conversation moves on. Only proactive messages may be written ahead.
- Let routine life evolve, including temporary travel. Show major changes ahead of time for review. Keep autonomous moves and breakups off by default. No event quotas, fake news, engagement targets or new world simulation.

**Prove** — Run the same seeded week with a different relationship, a corrected memory and a missed background run. Compare timing, chosen facts and actions, allowing varied wording. Show at least one moment where saying nothing is appropriate.

## 5 · Keep pictures coherent and spending predictable

Treat this as a focused regression pass. `PictureMoments.kt`, `PictureTakes.kt`, `ImageGen.kt` and `ProfilePictures.kt` already cover much of the flow. Verify a saved appearance and a minimal scene produce two takes of the same picture, one each from Muse Image 2 and Flux 3.1 Image when available. Keep up to ten stored references and a changeable main picture. Verify incoming image reading and relevant web links separately.

Check limited non-ZDR picture payloads, no chat dump, listed price before each call, actual cost afterwards, visible stop above $0.05 per image and safe handling of unknown cost or a failed second take. Count a pair as one sharing occasion and two billable images in the proposed design. Treat 2–4 spontaneous occasions as a range when appropriate, never a minimum. Allow explicit requests beyond it subject to cost controls. Confirm this counting assumption before changing existing behaviour.

## 6 · Let other companions keep living

`CompanionApp.kt` constructs one store and engine. `Backup.kt` restores a database and photos. A restored snapshot cannot advance while unloaded. Keep backup as recovery and add a separate local switcher.

First define stable IDs, ownership of settings, keys, files, notifications, work and spending. Then migrate the existing single companion intact, with rollback and restore tests. Isolate storage and scheduled work by ID. Switch the visible chat without rerouting in-flight replies. Advance inactive lives with bounded scheduled updates and catch-up after Android defers work. Keep past events distinct from unsent messages.

**Proposed defaults** — Inactive companions advance routines, cast events, mood and loops locally. Suppress unsolicited notifications and paid generation for them unless enabled. Show what changed on return without flooding chat. This is a spending and interruption choice, separate from the requirement that life continues.

**Prove** — Switch between two same-named companions during an exchange, restart, skip three days, switch back, then restore an old backup. Check chats, images, alarms, memory, pending actions and cost attribution for leaks or duplication. Never overwrite an unrelated companion.

## Delivery and review

- Before implementation, map each intent to working, partial, missing or unverified. Reuse existing tests and capture failures first. Keep the first three improvements independently testable. Plan data ownership early and isolate the migration from ordinary fixes.
- Run automated checks throughout. At the end, audit the whole journey and regressions together, collect findings before the repair pass, then rerun checks. Give the owner one short phone walkthrough after review. Document anything that still needs a device or a live provider.
- Keep the app Android, local-first and BYOK. Preserve export, recovery and behaviour update compatibility. Exclude Companion 2, voice, calls, group chat, billing, publishing and new weather or world-event services. No merge, release or behaviour version change is part of this plan.
