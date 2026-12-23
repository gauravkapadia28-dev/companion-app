# Companion · Technical plan for the complete app

[Working PRD](prd.md) · [Planning tracker](tracker.md) · [Review evidence](prototype-review.md#record-decisions-and-close-the-review)

**Goal** · Design the full experience across all 18 PRD sections. Preserve arbitrary customisation, believable behaviour and continuity over months. The examples below are internal checks of the design. Completing them alone would leave much of the product unfinished.

**Stage 3** · [Pass 1](#pass-1--meaning-and-change) covers the meaning of an edit. [Pass 2](#pass-2--identity-tags-and-storage) covers identity, search and recovery. [Pass 3](#pass-3--memory-and-permissions) covers memory and permissions. [Pass 4](#pass-4--retrieval-and-context) covers choosing evidence for each task. [Pass 5](#pass-5--editor-and-helper) covers suggestions and draft review. [Pass 6](#pass-6--commitments-and-reply-order) covers promises, cancellation and delivery. [Pass 7](#pass-7--behaviour-relationships-and-voice) covers behaviour, relationships and voice. Next is [life and outreach](#eighth-pass-brief).

The owner prefers the prototype to the earlier Android build. Use it as the interaction reference. Preserve the preferred build or a short recording of the two [review paths](prototype-review.md#owner-tasks--about-25-minutes) before rebuilding screens. The repository contains the brief and feedback, with no verified phone results for those paths. We can specify the shared behaviour now. Keep visual fidelity and unverified navigation decisions open.

## Where we need more depth

Depth measures the number and consequence of unresolved decisions. It does not determine which features ship. Work on shared questions across sections, then check the outcome in every affected section.

| Area | Depth | What a complete specification has to explain |
| --- | --- | --- |
| Information storage, links and tagging | Very high | Preserve arbitrary wording and relationships, multiple roles, identity through renames, dated changes and where each claim came from. Explain corrections, split and merge, deletion, offline search and recovery. |
| Context selection and contradiction handling | Very high | Find the right person, event and period. Separate conflicts from exceptions. Choose what each task needs, when to retrieve the original, when to ask and what must stay private. |
| Memory and forgetting | Very high | Distinguish learning, inference, reinforcement, uncertainty, natural lapses, explicit forgetting and permission to learn again. Apply changes to everything derived from a memory. |
| Life simulation, time and future events | Very high | Connect commitments, routines, exceptions, independent life, unobserved time and future intentions. Recheck what can happen or be sent after delays and corrections. |
| Behaviour, emotional responses, relationships and texting | High | Show how motives, habits, history, mood, closeness, the current request and exceptions change actions and voice. Preserve character across model changes. |
| Helper AI and suggestions | High | Use the latest draft for written and generated ideas. Cover custom entries, coherent screen fills, explanations, changes during review, memory boundaries and app guidance. |
| Provider routing, privacy and costs | High | Map the data, permission, retention requirements, spending and fallback for every call, including embeddings, retries, media and background work. Verify actual requests. |
| Individual character editors | Moderate for shared controls, high for meaning | Reuse the interaction patterns. Trace every kind of custom detail to where it can matter, how to override it and where it must have no effect. Check performance, accessibility and the preferred design on a phone. |
| Guide, import, backup and restore | Finalise later | Reserve stable help destinations, versioning, data ownership and recovery needs now. Verify complete guide coverage and round trips with real finished data structures. |

**Cross-cutting requirement** · For each kind of customisation record the user's words, who or what it applies to, when it applies, who knows it, what may change, what stays unchanged and how to revise it. A field can be descriptive only. Only ask the user for extra structure when ambiguity affects an outcome. Test both a situation where the detail matters and one where it should stay quiet.

## Refinement order

Each pass addresses one shared decision across screens. Work through the actual examples, check the existing implementation and record the result in the PRD for user-visible behaviour or here for internal rules. Keep observations distinct from proposals. Finish each pass with the expected outcome, a counterexample, a failure or reversal, and named checks for later. Split a pass when a decision needs separate work.

| Pass | Decision | Output to review |
| --- | --- | --- |
| 1 · Meaning and change | Which facts are current, what supports them and who knows them? | [Reviewed](#pass-1--meaning-and-change) · Bookshop, receipt and tickets, including ambiguity, independent evidence and Undo. |
| 2 · Identity, tags and storage | How do custom entries, people and links survive editing? | [Reviewed](#pass-2--identity-tags-and-storage) · Two keepsakes, two Leelas, local comparison and upgrade checks. |
| 3 · Memory and permissions | What may be learned, inferred, recalled, shared, corrected or forgotten? | [Reviewed](#pass-3--memory-and-permissions) · The 8:10 train, provider inputs, repeated evidence, late work and Undo. |
| 4 · Retrieval and context | Which allowed evidence does this task actually need? | [Reviewed](#pass-4--retrieval-and-context) · Two Pune trips, exact wording, agreement, plans, private edits and unrelated replies. |
| 5 · Editor and helper | How do manual answers, written options and whole-screen drafts coexist? | [Reviewed](#pass-5--editor-and-helper) · Field inventory, written choices, two shops, a partial acceptance, restart, correction and guide routing. |
| 6 · Commitments and reply order | What must be resolved before a message can be shown or sent? | [Reviewed](#pass-6--commitments-and-reply-order) · Practice at nine, withdrawal, failed writes, interrupted bubbles, retries and notification previews. |
| 7 · Behaviour, relationships and voice | How do values and history influence a particular exchange? | [Reviewed](#pass-7--behaviour-relationships-and-voice) · Mina and Noor, changing closeness, the bookshop disagreement, feedback across midnight, model changes and pending texts. |
| 8 · Life and outreach | How do events and intentions develop with or without the phone? | Replay travel, a muted plan, a conditional promise, a weekend offline, late approval and a changed job. Compare Today, Chat and Diary in either order. Verify Android constraints when specifying delivery. |
| Stage 4 · Reconciliation | Does every promised feature work with the others? | Trace S00–S17 against intent. Include the prototype paths, pictures, web interests, app help, permissions, cost, data recovery and accessibility. Identify implementation choices and validation work before sequencing the full build. |

## Pass 1 · Meaning and change

**Decision** · Change only the part of an account the user addressed. Keep their words, the reasons to believe each part and who has heard it. When a reason changes, revisit only the conclusions and actions that needed it. A receipt can name a shop without establishing that Mina worked there.

### First pass brief

Use [S14](prd.md#s14--evolving-storage), [S10](prd.md#s10--career--student-life), [S12](prd.md#s12--routines) and [the research review](research-review.md#what-the-reports-change). Reset to this saved state for each row.

> Mina studies accounting. She works Fridays at Oak Leaf Books.

The Bio supports the job and weekly shift. The user filed them from that passage. Hours are unknown. A saved receipt names Oak Leaf. The user added “The ink is almost gone.” The first staff discount is a guess. Mina has told the user “I work there on Fridays”, nothing about the receipt. On Wednesday 23 December 2026 in Delhi, a text is waiting for Friday 25 December saying “I've got my Oak Leaf shift today.”

### From a statement to a decision

1. **Find the subject and the part at issue.** Start from the entry being edited, a linked passage or a quoted message. Separate the job, its days and the explanation for the receipt only because they can change independently. Ordinary prose can stay whole. A matching word, tag or name suggests a candidate. It can't settle which shop the user means.
2. **Check what the words establish.** Keep a user's assertion distinct from a question, a possibility, a guess and an unaccepted suggestion. “What if she worked Thursdays?” changes nothing. A chat question about Mina's hours doesn't edit her profile. A proposed profile change from Chat follows the same review as a direct edit. A correction to the user's own news can change their plan directly under [S17](prd.md#things-to-follow-up).
3. **Compare the same subject, time and circumstances.** Reuse a match, add a separate fact, limit an exception to its occurrence, end an earlier period or correct a mistake. Keep “last month” relative to the original statement, even if saved later. A date of entry, a date in Mina's life and a date someone heard about it can all differ.
4. **Resolve only what the evidence settles.** The phone can follow explicit links, choices, dates and revisions offline. For ambiguous prose, requested help can suggest an interpretation with the passages that support it. Show the smallest consequential question if alternatives remain. With no answer or no help, keep the wording, flag the uncertain part and let unrelated work continue. Never require a model to save an explicit choice. Check unreviewed prose again before relying on it where a conflict could matter.
5. **Follow dependencies in both directions.** Check for independent support before withdrawing a fact. Revisit affected hours, explanations, summaries and waiting actions before using them. An old summary or search hit leads back to its evidence. It cannot reinstate an overturned claim. If the app can't safely separate two meanings in a passage, keep the passage for review and use only what it can establish independently.

### The bookshop before and after

The editor, written options and AI suggestions use the working copy. The last two columns apply after **Save**. In every row the accounting course, receipt, shop name, fading-ink note and sent messages survive. No edit by itself tells the user anything in Chat. The earlier Friday message remains evidence of what Mina said, even when it was wrong.

| New information | Editor and helper | Mina in Chat and History | Today and the waiting Friday text |
| --- | --- | --- | --- |
| Repeat the same Friday passage | Reuse one job and one repeat. Keep the route to the passage. | Same account, no second period or extra confirmation from a copy. | One Friday shift. One text remains eligible. |
| “She also works at Campus Books.” | Add a second job. Its hours are open. If the words were only “the bookshop”, ask which shop before assigning hours. | Mina can mention either job. Only Oak Leaf has a known day or prior mention. Neither start date is known. | Friday stays at Oak Leaf. No Campus shift. Keep the text. |
| “She never worked there.” Confirm the correction to Oak Leaf. | Remove the job and its shifts together. Withdraw the discount guess. Ask about a reason only if the user wants one. | No job, even in her past. History labels the old claim **Corrected**. Mina may acknowledge the earlier message if asked. | No shift or phone restriction from Oak Leaf on any day. Drop the text. |
| “She moved to Thursdays last month.” | Replace the weekly day. The switch was in November. Ask for a date only to settle an affected November occurrence. | Thursday now, Friday before the switch. History shows **Previously**. Mina hasn't told the user about Thursday. | Thursday 24th, no Friday 25th. Drop the Friday text. Don't retime it automatically. |
| “She's covering Thursday too this week.” | Add one shift on 24 December. Leave the weekly rule intact. | Mina can mention both days this week. Keep the cover as a dated plan. | Thursday 24th and Friday 25th. Friday text still fits. No cover on Thursday 31st. |
| “She changed her shift.” | [Ask what changed](prd.md#when-only-part-of-the-change-is-clear). If saved open, retain the last schedule for comparison. Day, hours, duration and start of the change remain unsettled. | The job stands. Mina can say her hours changed. Avoid relying on the old day or inventing a replacement. | Flag the affected shift. Infer neither free nor busy from it. Hold the text. If resolved after Friday, discard it. |

**Boundary checks.** A planned shift alone doesn't prove attendance or a finishing time. “I just finished” needs a separate outcome. [Leaving a real job](prd.md#when-a-job-ends-or-was-entered-by-mistake) keeps its past and can leave a possible old discount. Ending the job cancels later cover too. A separate promise to practise at nine survives if still feasible. A promise timed only by “after work” needs a new time.

### Who knows which part

Mina can use her own established experience once active. Respect any explicit limits on what she knows. If the author writes “Leela hid a gift in the tin, Mina hasn't found it”, keep the surprise out of Mina's reply context until she learns about it. Linking Leela to the tickets tells us nothing about whether she knows where they are now. Don't infer shared history from authorship.

Use [the user's account of shared history](prd.md#what-stayed-with-them) or the actual part communicated, with its speaker and date. “You told me” needs evidence of that direction. Prior knowledge alone can't supply a quote. For an outgoing message, count just the words that became visible in Chat. If the first bubble says “I changed my hours” and the second about Thursday is cancelled, only the change was shared. Don't assume the user read it. A correction updates the account of Mina's life without rewriting who said what.

### When the Bio changes later

| Evidence before the edit | Change and result |
| --- | --- |
| A passage, an unaccepted extraction and a diary copied from it | Cut the passage. Withdraw the proposal and stop using the copied account. With no other support, neither job nor hours may drive plans. This alone doesn't establish that she never worked there. |
| The user saved the job and Friday hours as entries | Shorten the Bio. Keep the chosen entries and remove the missing passage link. Filing preserves the choice. It doesn't turn a copy into a second witness. |
| Separately, the user confirmed employment at Oak Leaf, without confirming hours | Confirm “Friday was a mistake” for the linked shift. Keep the job and withdraw Friday. The separate confirmation cannot vouch for the day. A diary copied from the Bio cannot supply it either. |
| The same independent confirmation, now opposed by “she never worked there” in the Bio | [Show both accounts](prd.md#when-two-accounts-disagree). A later paste can't decide for the user. If saved unresolved, withhold the job, dependent shift and discount from factual use and hold the text. Confirming a mistake across both sources gives the **Corrected** row above. Correcting the Bio back to the original account instead keeps Friday subject to a fresh check. |

For comparison, if the only apparent confirmation is a diary copied from the old passage, show the linked change once. After the user confirms the correction, the diary needs updating. It can't keep the dispute open. If Friday was shared in Chat before the correction, the old message is still readable in either case.

### The tickets before and after

Start each time with the [saved tickets](prd.md#finding-the-tickets-again), the linked Bio sentence about the blue tin and trips with Leela, and the separate note about her sketches. Mina has mentioned the trips alone. Today and the Oak Leaf text don't depend on the container. None of these edits changes them.

| Edit | Editor, search and History | What Mina can use after Save |
| --- | --- | --- |
| “She moved them into a scrapbook.” | Blue tin **Previously**. Scrapbook now. Leave the move date open. | Both places in sequence. No claim that the user heard about either. |
| “I meant a scrapbook. They've always been there.” | Blue tin **Corrected**. Keep the original passage labelled. | Scrapbook only. Keep the tickets, trips, Leela and sketches. No move took place. |
| Cut the Bio line, or separately unlink Leela | Cutting removes the passage link. Unlinking removes only the shortcut. Keep the filed words and note searchable in both cases. | The trips still stand. Neither action denies the story. |
| Delete the entry, keep the Bio and save the note separately | Only the Bio matches “blue tin”. Never silently refile it. | The surviving passage still supports the tin and trips. Deleting an entry differs from [forgetting](prd.md#s16--memory-manager). |

### Save, delivery and Undo

- **Run every row twice.** Pause before Save. The editor and helper see the proposed result. Chat, Today, History and pending work still use the active version. Cancel discards the draft and its outstanding proposals. In the other run, restart from a locally saved draft, fail publication, then retry. Until success the active version stays intact. Publish linked choices once, including any explicit uncertainty. Recheck affected changes if the active version advanced meanwhile.
- **Check before release.** Recheck source revisions, permission, meaning and timing when work returns and before each unsent part becomes visible or generates a notification. Keep eligible work, hold uncertainty and discard obsolete wording. A late response cannot write back an older story. If Friday's text went out before Save, keep it as history. If Save won, apply the table. Neither path changes a previously sent message.
- **Undo the selected change against today's evidence.** Restore the job and its hours together if still supported, keeping a later receipt note. If a later edit independently fixed the shift, preserve it, even if the wording changed away and back. Show what would conflict and let the user review the linked parts together. If the only source vanished, ask for fresh confirmation. Never restore a guess as fact, erase a later disclosure or replay an old send.

**Minimum needed to explain a result** · Identify the subject and changed part, the user's wording and source revision, whether it's asserted, proposed or derived, and any independent support. Keep the applicable period or exception with its precision, when it was recorded, who knows or said which part and why, and the change that replaced or disputed it. For work that depends on it, retain the versions used and whether the action already happened. The [draft records below](#what-the-app-must-represent) are starting points. No extra form is needed.

**Checks for the build** · Run **Friday or Thursday** against every row in both entry orders, **Copied diary** with and without separate confirmation, **One bubble heard** with a correction during composition and between bubbles, and **Two keepsakes** with later edits to the same and different entries. Compare the visible result, actual allowed input and queued work. [Current core observations](tracker.md#stage-3--meaning-and-change) identify failures to reproduce.

## Pass 2 · Identity, tags and storage

**Decision for the build plan** · Extend the current SQLite store. Keep prose and explicit decisions together. Generate search results and any readable Markdown views from that one source. Use stable IDs for references and keep the original entries when joining people. No new database, search library or AI call is needed to establish those rules.

### Second pass brief

**Two keepsakes** · Begin with the [receipt and tickets](prd.md#finding-the-tickets-again) in Keepsakes. Both have their own notes. The tickets have the tag “rail trips”, a Bio passage and a link to Leela, Mina's cousin. Another Leela works with Mina. Keep an unfiled pencil drawing as a control. Apply [the identity and storage findings](research-review.md#seven-ordinary-answers) to this sequence.

### Two Leelas in one profile

| User action | Save and reopen | What must stay separate |
| --- | --- | --- |
| Compare the two Leelas and leave | Both people remain available. No decision was made. | A common name can bring up candidates. A shared job or different roles settle nothing. |
| Choose **Keep separate**, then rename the cousin Lee | Remember the decision against the two original IDs. “Leela” can still find Lee by her former name. Tickets open Lee. | No repeat suggestion, even after a spelling change. Keep the colleague available for a different link. |
| Rename Keepsakes to Things she saves and move it to Life Story | Update the field label and parent once. Both entries still open by ID. Each note, source and person link keeps its target. | No rewriting the Bio, quotes or receipt. A second field of the same name remains distinct. |
| Reopen the comparison and confirm **Join** | Supersede the refusal explicitly. Show one person with both roles. Keep the source of each role, name, link and later edit. | No new family membership for other colleagues. A trip linked to the cousin stays attributed to her original entry. |
| Add “Saturday stocktake” through Career and “Prefers the window seat” to the joined person | Record the job as the first note's target. Record the second against the joined person until there is a more precise choice. | Don't distribute a shared edit across the originals. |
| Choose **Separate again** | Keep stocktake with the colleague, Lee and the tickets together, and the window note once in Unfiled pending a choice. Remember the pair as separate. | No unsupported preference in Chat, helper suggestions or planning. Recheck prepared texts and open reviews that used the join. |
| Move tickets to a scrapbook, edit the receipt note, undo only the move | Tin again, newer receipt note intact. Use the ticket ID and expected revision even if its field moved. | If the location itself changed again, show the conflict. Never rewind the whole field. |

Run matching locally within the current companion and working copy. An explicit link takes priority over spelling. A name alone can populate a picker. Offer a comparison when the user asks or a relevant shared detail makes a duplicate plausible. Ask only when the answer affects the action. Keep unnamed people and groups usable. Use no contact lookup. A helper may propose a link with its reasons. Only the user's choice establishes it.

A refusal applies to a particular pair. A later join through a third entry must surface the earlier refusal before it can combine the pair. On a split, preview the resulting groups and all edits that lack a clear destination. Preserve their wording and origins once, even if the user postpones the decision. Don't silently assign old name-only references to either group. On removal, retire the ID, detach links and invalidate dependent actions in the same save. Never reuse a retired ID.

### Finding a detail offline

- **Location and wording.** A field has a stable ID and optional parent. An entry can have no field. Keep the user's full text, including custom fields and notes. A move changes location. Removing a field preserves its entries. Keep former names for real renames. Correcting a typo needn't create an alias. Respect deletions and exclusions in old names too.
- **Tags and links.** Save the exact label chosen. Compare case and spacing for suggestions without collapsing deliberate distinctions. An accepted alias helps search. A broader or related topic can supply a labelled secondary match one step away. Only an explicit tag belongs in the exact tag filter. Only confirmed links count in the person filter. The [Behaviour approval](prd.md#when-a-tag-changes-a-setting) is a separate operation. Never send free tags through a settings lookup by spelling.
- **Sources.** Link the entry to the Bio revision, passage and nearby words. After insertion above it, follow a unique unchanged passage in context. After material edits recheck the claim. If two passages fit, keep the entry and ask only when the link is needed. If the passage vanished, apply [pass 1](#when-the-bio-changes-later). Repeated text alone never combines entries.
- **Lookup.** Start with direct ID lookup for a link. For search use authored text, notes, fields, names, aliases and chosen tags, including Unfiled. Group by entry and show why it matched. Resolve person filters against the current grouping. Check scope, revision and permission before showing even a snippet. Search in the editor includes its draft. A reply sees only published, eligible material. Exclude unresolved attribution from claims even when the user can find its wording.

### What survives a restart

| Keep as authoritative | Safe to rebuild |
| --- | --- |
| Original prose and revisions, custom fields and parents, entry and note IDs, order, actual tag choices, explicit source links and accepted aliases | Display paths, reverse links, suggested matches, search terms and previews |
| Original people, dated roles, joins, refusals, later edits and unresolved assignments | Combined People cards, former-name search results and counts |
| Active version, saved working copies, history, source corrections, exclusions, outstanding actions and delivery state | Search indexes, generated Markdown trees and summaries of permitted facts. A user's edits to generated text must survive separately. |

1. **Save locally.** Recheck the active version and changed targets. In one transaction publish the linked changes, history, reserved IDs, affected work invalidations and a new revision marking derived results stale. Retire the published draft in that transaction. Keep an operation ID so Retry after a lost acknowledgement returns the same change. No model calls or index rebuild inside the transaction.
2. **Interrupt.** Before commit, reopen the prior profile and last persisted draft. After commit, reopen the complete new profile even if the index still says Keepsakes. Open both entries directly. For search, use a bounded scan of current records while rebuilding. Indicate incomplete results until the scan finishes. A stale index alone must never hide a new match, return removed text or decide a fact.
3. **Recover.** Rebuild for a particular version and publish only if it is still current. Discard a partial or mismatched index. If storage fills, keep direct reads available and retry indexing later. An unreadable source needs recovery. Preserve it and prevent writes over it. Never promote a generated copy to silently replace the original.

### Storage comparison and upgrade

The [local comparison](tracker.md#stage-3--identity-tags-and-storage) used the same changes and queries on both designs. Both recovered the expected versions. The Markdown design used stable filenames for each revision and one replaceable list of current files. A rename needn't rewrite every linked note. Its human-readable files are useful, especially if editing outside Companion becomes a goal. It would also need coordinated publication with history and pending actions, cleanup of abandoned revisions and a way to reconcile external edits.

SQLite already holds the companion and its actions. Reusing that transaction boundary makes the linked save simpler. Keep the owner's navigable tree and per-topic indexes possible as generated views. Reconsider the choice if direct file editing becomes necessary or representative phone tests show a material disadvantage after measuring comparable recovery and search. Leave the driver, full-text search and final schema open.

| Current app | Minimum change to test |
| --- | --- |
| [CharacterCard](../../core/src/main/kotlin/com/companionapp/core/Model.kt#L130), [detail IDs](../../core/src/main/kotlin/com/companionapp/core/LinkReturn.kt#L61) and [draft](../../core/src/main/kotlin/com/companionapp/core/EditingDraft.kt#L53) | Keep authored values, original topic keys, IDs, edit versions and the counter. Give custom fields identity apart from their labels. Resolve entries by ID across moves. Compare a small set of separately versioned records with rewriting the card. |
| [CastMember and Storyline](../../core/src/main/kotlin/com/companionapp/core/Life.kt#L196), [story lookup](../../core/src/main/kotlin/com/companionapp/core/LifeEngine.kt#L1001) | Preserve cast IDs and historical wording. Add explicit targets for stories, outings, routines and participant links. Leave legacy names as text until supported. Verify that reusing Lee's former name cannot move a story. |
| [Card save](../../core/src/main/kotlin/com/companionapp/core/Engine.kt#L170), [per-item Undo](../../core/src/main/kotlin/com/companionapp/core/Evolution.kt#L1369) and [tag effects](../../core/src/main/kotlin/com/companionapp/core/TagEffects.kt#L108) | Bring required revision writes into the same commit. Compare ID, expected version and live support during Undo. Preserve existing approved settings and manual overrides. Never infer approval from a label. |
| [Schema v4](../../app/src/main/java/com/companionapp/SqliteStore.kt#L125), [data migration](../../core/src/main/kotlin/com/companionapp/core/Engine.kt#L197) and [backup checks](../../app/src/main/java/com/companionapp/Backup.kt#L282) | Separate database upgrades from the profile format version. Test adding records to the existing store first. If tables change, version the schema and update validation together. |

**Upgrade check** · Before background work resumes, read the old data without overwriting it. Convert once, validate counts, verbatim text, IDs, references, settings, pending edits and exclusions. Reserve IDs above all existing values without lowering the counter. Commit the new authority and version together. A rerun must add nothing. Reject ambiguous IDs or malformed input without replacing the old data. Keep any recovery copy subject to the same privacy and deletion rules. Verify earlier versions through the existing upgrade path. Full backup and restore design remains deferred.

**Checks for the build** · Repeat **Two Leelas** including a refused indirect join, **Two keepsakes** after moving a field, **Stale search** after a deletion and **Upgrade twice** with interrupted writes. On supported phones measure first open, search as history grows, save, rebuild, storage and battery. Include a full disk, a second edit during rebuild and release-build process death. Compare direct search with indexing before adding a dependency.

## Pass 3 · Memory and permissions

**Decision** · Keep the dated conversation, distinguish what each part supports and build summaries from the parts still allowed. Decide permission locally before selecting material for a task. Check it again before sending a request, saving a result or releasing a message. A pin, a perfect match and an old promise can never override Forget.

### Third pass brief

> I usually take the 8:10 train. Can we practise for my interview on the way?

Use [Memory Manager](prd.md#s16--memory-manager), [the research review](research-review.md#what-the-reports-change) and [the fake-provider observations](tracker.md#stage-3--memory-and-permissions). Only the first sentence gives a routine and a time. A second message confirms the train alone. The user pins the routine. Later they practise together and separately agree on another session at nine.

### Learning without inventing a preference

| Trigger | What to keep | What could change it |
| --- | --- | --- |
| User adds a memory or explicitly corrects one | Save the user's words and effective date locally. Keep a correction as evidence in its own right. | A newer correction or dated change. Losing the earlier message cannot undo the direct correction. |
| Conversation settles | Keep delivered turns with speaker, date and revision. Link the journey and time to the relevant clause, the request to the second sentence and the completed session to the exchange that actually happened. | Remove a source and recheck each part. The second message still supports the train. It cannot establish the time. |
| Mina infers “They prefer practising on trains” | One request gives too little reason to save a lasting preference. If later sessions suggest a pattern, keep any inference tentative, with its reasons. | A direct statement or confirmation can settle it. A correction can replace it. Never treat silence as agreement. |
| Diary, reply or summary repeats the guess | Trace back to the same sessions. No extra confirmation. Replaying extraction against the same source changes neither mention count nor strength. | A genuinely new user mention can refresh the part repeated. “I'm on the train” adds no support for 8:10. |
| A plan passes its date | Retain the dated intention and any open question separately from the outcome. | Evidence that practice happened, moved or was cancelled. A calendar boundary alone cannot supply the result. |

**What runs when.** Apply user choices, corrections, exclusions and accepted commitments immediately on the phone. Group ordinary learning after a pause in conversation. A Chat model can propose a short fact, event or inference with supporting passages when interpretation is useful. Check the speaker, source version, meaning, dates and existing decisions before accepting it. A cited message can be real and still say less than the proposal. Keep ambiguous material in the conversation and leave the claim open. Never wait for a nightly pass to honour a change.

**What gets easier to recall.** Start from the [existing fading controls](prd.md#what-can-slip-minas-mind). Elapsed time and importance affect recall even without new messages. Keep a lapse consistent through the exchange. A fresh relevant mention can bring the detail back. A reread, helper lookup, generated paraphrase or failed retry supplies no reinforcement. Protection prevents lapses. Pinning also raises priority among relevant memories. Neither changes certainty or permission. A genuine lapse can lead to another question when useful. A muted topic limits contact. An intentional exclusion prevents recall and prompting. Keep exact commitments in the plan regardless of simulated lapses.

**Daily, weekly and monthly summaries.** Build only changed periods when permitted. Give each item its own source references and dates. Use eligible passages for days, then current supported items for longer accounts. At month boundaries use the actual dates and count each event once. Don't fill a missing day by guessing. A summary helps locate evidence. It can't turn a plan into an outcome or make a guess certain. Hide affected accounts until rebuilt. If generation is unavailable, leave direct permitted sources accessible without a paid call.

### Forget only the departure time

When the user opens Forget or makes a clear request in Chat, resolve the target locally and preview the affected reminders. Keep the request itself out of ordinary chat processing. On confirmation, save the scope, source references, decision time and revision together with the blocks on dependent use. Keep only what the local [Forgotten on purpose](prd.md#if-the-user-changes-their-mind) review and enforcement need. Affected data becomes unavailable immediately, even if rebuilding takes longer. Check the same rule on startup before workers resume. If the save fails, report failure, suspend affected work and retry locally. Never acknowledge success before durable publication.

| Where the time appears | After confirmation | What survives |
| --- | --- | --- |
| Original, quote, search and Why | Keep the message readable in local Chat. Don't reuse the full message, previous quoted replies or cached explanation. A request for the original can open it locally. | A safe verbatim excerpt of the practice request. The train routine remains searchable in Memory Manager. |
| “Leaves home by eight”, inferred from departure | Drop the inference and anything relying on it. A second copy of the train time is covered too. | A direct correction “I leave at eight to walk the dog” has its own support. An unrelated 8:10 piano lesson remains usable. |
| Day, week, month, diary or generated profile | Invalidate affected passages and their descendants, including paraphrases. Rebuild from eligible evidence. Never send the old account for rewriting. | Preserve unrelated items and independent user edits. With uncertain boundaries withhold the mixed passage. |
| Search terms, embeddings, pending helper reviews | Remove affected text and vectors from active use. Drop dependent rankings, reasons, suggestions and cached requests. Rebuild only from permitted text. | Profile-only suggestions and independently supported material. |
| A reminder ten minutes before departure | Cancel dependent scheduling, prepared text and notification. An 8:00 trigger plus the offset could reconstruct the time. | Keep the separately agreed practice at nine. Recheck its wording without moving it. |
| Pending work, retries or responses already in flight | Cancel where possible. Reject superseded results, including a vector for an older summary. Rebuild a retry from current inputs. | Work with independent inputs may continue. Prior transmissions can't be recalled. |
| Export or restored copy | Exclude blocked material from generated profiles and ordinary memory exports. A full local archive may retain original chat and must carry exclusions. Recheck before any restored data can feed a request. | Preserve newer applicable local exclusions. If a backup predates them and the latest choices can't be recovered, explain the gap and hold affected use for review. Reserve detailed restore design for later. |

**Meaning matters.** Track the commute's departure time across sources and revisions. “Ten past eight” can reveal it without sharing the digits. The word “train” alone is safe here. Follow links first, then check the actual material including quoted context, metadata and combinations of clues. Word overlap and vector similarity can flag candidates but cannot reliably decide permission. For ambiguous unlinked prose, omit the passage or hold the task for local review. Don't claim perfect detection of every paraphrase. For an explicit new draft, [let the user decide](prd.md#s16--memory-manager) before transmission.

### Undo and fresh permission

- **Undo with unchanged support.** Recheck the selected exclusion against current source revisions, later decisions and remaining restrictions. Restore only supported parts with their earlier status. Recompute affected summaries. Never clear a shared “needs update” flag solely because one exclusion was undone. A second forgotten detail must stay blocked.
- **Edit or delete the source while forgotten.** An edit to 8:40 stays local. On Undo offer the changed wording for review. If the source vanished and nothing else establishes the time, ask for a new answer. If a separate permitted source still supports a part, show which one. Never resurrect 8:10 from an old snapshot.
- **Let them learn this again.** Record when permission resumed. Keep old evidence excluded, including messages received during the block, edits to old messages, delayed extractions and restored copies. Only a genuinely new assertion after permission can establish a new time. It supplies no permission to revive the old guess, pin or reminder.

### What each request may contain

Apply [the role choices](prd.md#which-service-should-handle-this) even when both roles share a key. Check current purpose, permission, exclusions, provider, privacy limits, budget and background access before every attempt. The phone resolves permissions. Never ask a provider to remove a secret by giving it the secret.

| Task | Permitted input after local checks |
| --- | --- |
| Chat · select, read and reply | Minimal eligible clues for selection. Only needed turns, safe excerpts, current profile facts and relevant memories for the answer. No automatic attachment of unmatched pins. |
| Chat · capture, consolidate and summarise | New or revised eligible passages and relevant existing claims. For summaries use only the permitted period and sources. Keep exclusion lists local. |
| Chat · diary, day planning and outreach | Relevant current commitments, permitted events and safe conversation details. Recheck background access and separately whether Mina may initiate contact. |
| Chat · remote embeddings, if permitted | Only a necessary filtered query or eligible text. Check each batch item. Use local lookup if unavailable. Never embed the raw quoted turn by default. |
| In-app help · writing or guide | Approved profile material and instructions, or the question and relevant guide entries. [Memory checks stay local](prd.md#memory-while-editing), including earlier ideas sent on retries. |
| Web, pictures, connection checks | Separate permission for a public search topic or requested picture inputs. No automatic memory or chat attachment. Key checks use only verification material. |

**Build checks** · Replay **One request, one source**, **Two exclusions**, **Late embedding**, **Changed source** and **Fresh evidence** with a recording fake client. Inspect every message and embedding input, including retries, before checking stored results and visible text. Include paraphrases, an unrelated clock time, an unquoted follow-up, a disconnected restart and permission withdrawn during work. Fail if a blocked detail leaves the phone or returns to recall, an independent correction disappears or an unwanted message goes out. Measure natural lapses separately with fixed dates and repeated conversations.

## Pass 4 · Retrieval and context

**Decision** · Start with what the user is asking about. Resolve the particular message, person or event on the phone, follow changes to it, then choose how much evidence the task needs. A short answer can require several checks. Most of what the phone checked can stay out of the request.

### Fourth pass brief

Use [the two Pune trips](prd.md#which-pune-trip) and the [local comparison](tracker.md#stage-3--retrieval-and-context). On Monday 28 December Mina writes “might take the train to Pune tomorrow”. She cancels that evening. On Friday 15 January she describes a Saturday booking with Leela, then moves it to Sunday. The user asks for the route map before departure. No outcome has been recorded for Sunday. Vary only the evidence named in each case.

### What each task needs

| Task | Check on the phone | What to use or say |
| --- | --- | --- |
| “Did you go?” attached to Monday | Follow the target to Tuesday's possible trip and its cancellation. A current dated account with verified sources can settle this. | “no, i called it off that evening.” Leave the later booking out. Without the cancellation or an outcome, elapsed time alone settles nothing. |
| Same question attached to the Saturday booking | Follow that booking to Sunday. Check the current date and a recorded outcome for this journey. | On Friday, “not yet, we moved it to sunday.” After Sunday, report what happened only if established. Never borrow the first cancellation. |
| “What exactly did you say?” | Read the permitted message version, speaker and local date directly. Check later changes separately. | Copy “might take the train to Pune tomorrow” verbatim, then explain what changed if useful. A summary can't supply the quote. |
| “Did we agree to meet?” | Retrieve the invitation, the user's answer, any conditions and later withdrawal. Check which invitation “yes” answered. | A suggestion alone leaves it open. Acceptance followed by cancellation means they agreed but the meeting is off. A meeting tied to Saturday needn't move with Sunday's train. |
| Weekend plan | Resolve the Sunday trip, applicable shifts, travel time if known and any still valid commitments. | Use the current plan quietly. Don't block Saturday for the old booking. Leave missing times open. No transcript, cancelled trip or interview history needed. |
| Send the route map | Check the request, the trip with Leela, current departure, availability of the map, prior delivery and [permissions](#what-each-request-may-contain). | Keep the request when the trip moves. Recheck before sending. Hold if timing or identity is unclear, drop if cancelled or obsolete, skip if already delivered. |
| Draft a Sunday shift | In the editor use the newest working copy. Check a possible clash locally against eligible plans. | Show the clash in the draft. Send only approved profile material to help. Chat and Today keep the active timetable until Save. Cancel leaves the trip alone. |
| “How do I change her hours?” | Match the task to the installed guide and screen. | Give the route to Routines. No private draft, chat or trip details. |
| Interview practice or sourdough | Keep the new request, necessary conversational continuity, applicable voice, relationship and firm limits. | Answer the new question. Leave both trips out, even a minute later. Let a preference about exam results stay specific to exams. |

### How much to read

1. **Fix the task and version.** Resolve [permissions](#pass-3--memory-and-permissions) first. Use the active companion or the relevant draft, current time, incoming messages, quoted IDs and their revisions. For a burst of messages keep each reply link with its own text or caption. Give both reader and writer an explicit target when needed, even if both trips are already in view. Never treat the old quoted words as new instructions.
2. **Start with exact evidence.** Look up a quoted message by ID regardless of scroll position. Follow confirmed people, event and commitment links, including later replies, corrections and cancellations. Use the sender's local date at the time of the message to interpret “tomorrow”. Keep the date of the event separate from when it was discussed. Preserve the date boundary even across a four-minute midnight gap. If the original zone is unknown and it matters, leave the date uncertain.
3. **Look for missing updates.** Some cancellations arrive as ordinary texts. Check dated exchanges around the proposal and subsequent activity for that event through the decision time. Search names, aliases, tags, places and words across eligible messages and summaries. A date or shared destination narrows the search. Neither proves a match. If an update could apply to both trips, keep the alternatives apart. Never let the closest hit silently replace a broken link.
4. **Expand only for a reason.** For exact wording read the source. For a decision read both sides through its resolution, including intervening conditions. For a current plan use the latest supported state. Follow relevant branches across topic changes. Stop when further material can't change the outcome. Recent conversation helps with tone and references. High message count alone doesn't make an event stale. A quiet week can make a future plan past without making it true.
5. **Fit the request.** Reserve space for the current question, applicable limits and the evidence needed to answer it. Keep each proposal with its qualifications and subsequent changes. Remove duplicate retellings, optional background and unrelated recent turns first. If space is tight, send the verified current outcome alone where sufficient. If an agreement needs both sides and only one fits, withhold the conclusion. Never clip a quote or send the booking alone after a known cancellation.
6. **Check the result.** Keep local references to the evidence actually used for [Why](prd.md#which-pune-trip). Insert permitted quotes directly from the source outside voice changes and typo simulation. Respect [words excluded even in quotations](prd.md#what-can-mina-say). Recheck revisions before display, retry, planning or delivery. If a target changed, rebuild the affected answer. For a deleted target follow [the missing-source flow](prd.md#finding-the-original-and-coming-back). For an excluded passage withhold the excerpt even if the original is still readable locally.

### When another lookup earns its cost

Start with direct links, local dates and keyword lookup. Use existing eligible meaning matches for paraphrases or gaps in wording. A remote embedding is justified only when the filtered query may recover missing evidence that would change the answer. Skip it for a settled link, exact copying, guide help or an unrelated new topic. A similarity score can't decide that two trips are one.

If several candidates still fit and there are distinguishing clues, an already permitted Chat reading step can suggest which to inspect. Consider an extra decision call only if it can change a consequential ambiguity within the remaining budget and time. Offer compact permitted clues and temporary IDs. Validate the returned IDs locally. A ranker can't create an event, overrule a direct reference or remove required corrections. If clues are indistinguishable, ask the user directly when the difference matters.

**Offline, timeout or malformed selection** · Keep the local result. If the identity is clear but the outcome is unknown, preserve that uncertainty. If the answer is the same across candidates, answer only the shared part. Otherwise clarify in Chat or hold the dependent action. Without a Chat connection, local browsing and draft checks still work. Follow the existing connection flow for generating a reply.

**Build checks** · Run **Same question, different target**, **Only half the agreement**, **Unlinked cancellation**, **Midnight**, **Map already sent** and **No trip needed**. Vary elapsed time separately from message count. Include a photo caption, source edit, private draft, deleted message, stale summary and a correction just outside the available space. Under equal budgets, compare the existing recall path with exact lookup, related updates, semantic search and optional ranking one change at a time. Inspect evidence found, actual outbound inputs, answer and action separately. Repeat a wrong answer with the correct evidence supplied directly. Record missed updates, cross-trip errors, needless mentions, extra calls, cost and delay. Keep paid ranking optional until it improves unseen cases enough to justify those costs.

## Pass 5 · Editor and helper

**Decision** · Share the editor across creation, later edits, side trips and review. A suggestion has a specific destination, an operation and a reason it still fits. An empty box alone establishes none of these. See [the current Android checks](tracker.md#stage-3--editor-and-helper) and [the request contract](#helper-contract).

### Character field inventory

Every character text input below gets [Suggest](prd.md#suggest-beside-a-field), including a follow-up inside a repeated entry. **Edit** previews the complete replacement or changes just the selected passage in context. Offer insertion at the cursor for prose. **Add** creates a separate entry under the named parent. Editing one keeps its ID, siblings and unrelated links. A link opens the same record wherever the user came from. Identifying an existing person or place requires a choice when there are several matches.

**Written choices** names sources to check for suitable wording. A catalogue covers only some parts of a topic. **None** means no prepared set identified. Keep typing and explicit **Ask AI** available in every case. Reusing the user's own entries is a separate local lookup. Only the word limits below are specified for prose. Check the entire resulting field, including unchanged words, and keep overlong text available for revision. A provider limit never shortens a stored answer.

**Screen fill** is the proposed default for applicable gaps, including collapsed groups. **Ideas** allows clearly labelled inventions alongside supported details. **Evidence** requires support in the user's profile unless they specifically ask for ideas there. **Separate** requires an explicit decision outside the group. **Off** excludes the operation. Existing answers always require explicit inclusion for rewriting. No row requires the user to supply extra detail.

| Topic and input | Form and operation | Written choices to check | Screen fill |
| --- | --- | --- | --- |
| S01 · Name, age, gender, pronouns | Edit each independently as text. Only Name must be nonblank to start Chat. | None | Evidence. Never infer from a name or photo. |
| S01 · Bio | Edit prose up to 2,000 words with a count. Preserve the original when organising. | Life Story cues for ideas | Ideas |
| S01/S03 · Appearance sketch | Edit one shared description | Appearance | Ideas |
| S03 · Height and weight | Edit each as words or a number with units, including feet and inches | Appearance descriptions | Evidence for measurements, ideas for descriptions |
| S03 · Build, posture, face, skin, eyes, hair and variations | Edit each description, add variants with conditions | Appearance | Ideas |
| S03 · Marks, clothing and accessories | Add or edit each mark, location, colour, origin or story link, each item or outfit, colour, tone, style, occasion, exception, preference and avoidance | Appearance | Ideas. Review linked stories separately. |
| S01/S03 · One-picture instructions | Edit temporary text. Choosing, describing, sharing or generating a picture is a separate action. | Appearance for wording | Off. Keep the lasting sketch unchanged. |
| S02 · Current bond and roles | Edit one answer up to 50 words | Editable relationship labels | Evidence |
| S02 · Meeting, time known, earlier periods and gaps | Edit meeting up to 100 words, link the full story. Edit history, durations and rough dates independently. | Life Story cues | Evidence |
| S02/S11 · What they call the user | Edit name, add or edit nickname and situation | None | Evidence. Respect address limits. |
| S04 · Where they grew up, surroundings and experience | Edit place, description and feelings independently | Biography | Ideas |
| S04 · Each event | Add or edit account, optional title, rough date, place, people or group, feelings then and now, effects, response and frequency | Biography | Ideas. Confirm what the user knows separately. |
| S05 · Each home, stay or former address | Add or edit place, city, type, household, people, pets, neighbourhood, rooms, sensory details, timing, pattern and reasons | Home | Ideas. Resolve links before changing a household. |
| S06 · Personality, tags, habits, values, motives and goals | Add or edit descriptions, labels, examples, origins and reasons | Personality and values | Ideas. Review any setting a tag would change separately. |
| S06 · Stress, care, disagreement and repair | Add or edit response, what helps, person, situation, frequency, exception and explanation | Personality | Ideas. Current feelings and recovery controls stay separate. |
| S07 · Social life, each friend or group | Edit overview, add or edit names, roles, activities together, shared history, changes and exceptions | Friends | Ideas. Confirm identity links. |
| S08 · Each family member or group | Add or edit names, roles, what each calls the other, reliance, changes and visits | Family | Ideas. Review linked visits in S12. |
| S09 · Each interest | Add or edit wording, appeal, involvement, knowledge, importance, frequency or condition, past interest and plan | Interests | Ideas. Search settings and exclusions stay off. |
| S10 · Week and each job, course, caring role or other activity | Edit overview, add or edit label, type, organisation, place, stage, dates, status, colleagues and commute | Work | Ideas. Review changes to existing jobs and hours separately. |
| S10 · Experience and future | Edit likes, dislikes, ambition, willingness to take risks and reasons for each activity | Work and values | Ideas. No change to today's commitments. |
| S11 · Voice and usual style | Edit language, switching, laughter, casing, punctuation, corrections, emoji, phrases, message splitting, mood and exceptions | None | Ideas |
| S11 · Each sample | Add or edit multiline text and situation. Preserve breaks and let the user split messages. | None | Ideas. Samples establish no events. |
| S11 · Preferences and limits | Add or edit wording, address, behaviour, scope, condition and duration | Reuse S02 names | Evidence. Confirm restrictions separately. |
| S11 · Fine controls | Edit word and message counts, frequencies, reply pace and tendency to text first | None | Separate. Permission to initiate contact stays off the list. |
| S12 · Ordinary day, sleep and waking | Edit descriptive or variable patterns | None | Ideas |
| S12 · Each activity, visit, journey or break | Add or edit label, people, place, notes, phone availability and exceptions | Work for commute or shift descriptions | Ideas. Check overlaps. |
| S12 · When and how often | Edit rough wording or dates, days, start, end, overnight span, recurrence and exceptions | Work for rough patterns | Evidence for precise times. Choose occurrence or future series separately. |
| S14 · Custom fields anywhere | Add or edit field name and optional location, including under a repeated item | Existing names for reuse | Separate. Never invent a field to hold an answer. |
| S14 · Custom values and Unfiled | Add or edit each account, note, tag and link independently | Existing spellings and linked items | Ideas for applicable values. Review filing, tags and links separately. |
| S13 · Proposed wording | Edit using the destination's type and limits | Same as destination | Off. Never feed a pending row back as an accepted fact. |

Search queries, credentials, helper instructions, guide questions, Chat, retry feedback, memory management and permission controls sit outside character writing. Opening a linked character entry from People, Today or a story restores the same field rules. A numeric picker or date control needs no writing aid of its own. Its free-text alternative does.

### Choosing written options offline

1. On opening Suggest, read the latest draft revision. Resolve the field, parent, purpose, exclusions, relevant picks and linked changes first. Index approved wording by field and meaning. Refresh affected results when evidence changes. Keep typing independent of catalogue work.
2. Remove inapplicable choices, explicit contradictions, hidden additions and duplicates of saved, selected or dismissed details. An unknown relationship gives no preference. A former job rules out a current shift there. Enjoying quiet evenings can favour a quiet hobby without excluding a dance class. If the phone cannot resolve a claim in prose, avoid relying on it.
3. Prefer specific matches and vary the alternatives. Group equivalent phrasings. Keep “wants to own a shop” distinct from “would risk savings to buy one”. Show the exact words to be added, including any qualifying phrase. A short label alone can't authorise an extra detail.
4. Keep the order stable while someone reads. **More** keeps their edits and moves past seen ideas. Let the user change direction. When suitable choices run out, offer writing or Ask AI. Never spend money to replenish the list.

### A review that survives a change

Mina has two jobs labelled Bookshop, at Oak Leaf and Campus. Each has a custom field called **Borrowed bookmarks**. Oak Leaf already contains “Copper key”. Ask to fill Career, including the collapsed custom fields. Check the following branches independently, with [the bookshop example](#example--the-bookshop) as the simpler case.

Keep a pending choice with its review. Record a dismissal against the proposed detail, destination and parent so a paraphrase won't bring it back at the next fill. Dismissing a leaf at Campus leaves Oak Leaf alone. A cleared answer stays out of the current request. A topic exclusion survives new requests until lifted. None of these decisions retracts a separate Bio statement.

| Change during the request or review | Expected outcome |
| --- | --- |
| The Bio begins with a Friday shift at Oak Leaf and ends “Correction, she never worked at Oak Leaf.” | Show the correction and existing job together for **Fix**. Withhold dependent suggestions. Leave Campus untouched. If the ending only says “she works Thursdays”, ask whether both shifts apply. |
| The Bio supports accounting. A new class depends on the course. The user accepts accounting and edits a bookmark idea for Campus, leaving it unchecked. | Add one course to the draft. Leave the edited idea pending. Offer the class separately in Routines. If the user leaves the course out, hold its class until a valid course is chosen. |
| The user adds “Pressed leaf” at Oak Leaf while waiting. | Preserve the key and leaf. Suppress an equivalent leaf. A distinct addition can still be offered after checking its parent and siblings. Never replace the new item. |
| The user types then clears a target, restores the original words, changes a pick or excludes the topic. | Detect the intervening edit even when the final string matches. Retire the old replacement. Honour an exclusion across entry points. An unrelated edit leaves independent rows usable. |
| A job is renamed, removed or replaced by another with the same label. | Follow the same ID through a rename, show the new path and recheck meaning. Retire rows whose parent disappeared. Never retarget by spelling or list position. |
| The user corrects the Bio after seeing the review. A local memory also flags a clash at nine. | Recheck sources and the clash on acceptance. Block the outdated shift, keep accounting and explain why. Forgetting the memory removes its warning and any dependent wording, including on return. |
| The correction comes after accepting the shift into the draft. | Recheck the accepted link through the usual correction review before publishing. Preserve independent work. After Save use [the same correction rules](#pass-1--meaning-and-change) for active plans. |

**What can be checked mechanically** · Validate the request, operation, entry IDs, parent, field and selection revision, allowed scope, types, limits, cited passage and dependencies. An exact quote proves the passage exists. Whether “visited Oak Leaf” supports employment is a separate judgement. Reject that inference. For unresolved meaning, show both passages and ask. If the user edits an extracted suggestion, keep their wording and recheck its attribution. Credit a new detail to the user when the passage only supports part of the edited answer.

**Saving and resuming** · Commit the selected draft operations, their decision IDs and the remaining review together locally. Apply each decision once even after a double tap or a crash during confirmation. On failure retain the proposed changes for local Retry and show the last durable state on restart. Reopen a completed response offline. An interrupted request with no durable result needs an explicit retry. A changed active version requires comparison with the draft's original base. Carry forward independent edits, surface overlapping changes and recheck pending rows. Cancel discards that private edit and its reviews. Only Save or Start chatting publishes accepted changes. Keep any remaining review tied to its companion and recheck against the new base before reuse.

**Build checks** · Replay each branch before display, after display and after restart where applicable. Compare the sharing preview with the actual outgoing passages on each attempt. Check the combined cost against the estimate and spending limit. Test an unfamiliar custom name, a missing final passage, an overlong answer and one invalid child beside a valid independent row. Verify zero calls for offline options, [guide lookup](#guide-contract-now-content-at-the-end), reopening and local Retry. On a phone compare first open, typing, scrolling and returning with an empty profile and a populated one. Check focus, spoken labels, enlarged type, keyboard and Back against the [prototype review paths](prototype-review.md#owner-tasks--about-25-minutes).

## Pass 6 · Commitments and reply order

**Decision** · Release a promise only when the phone has accepted it and can carry it out under the current settings. Release each part of a reply only while it still fits. A cancellation can succeed even if Mina can't write back. Keep [the conversation](prd.md#can-you-remind-me-at-nine), [the plan](prd.md#things-to-follow-up) and the text waiting for nine linked but independently observable. See the [offline comparison](tracker.md#stage-3--commitments-and-reply-order).

### Sixth pass brief

Trace [the cancellation race](research-review.md#q10--when-a-reply-can-make-a-promise) from “Remind me at nine” to “Actually, cancel that”. Move cancellation across the reader, writer, local acceptance, retry and notification queue. Check permission and budget failures, what the user sees and what remains scheduled. Compare possible call sequences before choosing a default.

### What counts as an agreement

At 3 pm on Wednesday 20 January in Delhi, the interview is muted and practice tonight is agreed. “Remind me at nine” asks Mina to initiate a text about practice at 9 pm. The request alone establishes neither her acceptance nor permission. “I'll remind you” from the user has the opposite speaker. “I might need a reminder”, quoting yesterday's request and asking “did you remind me?” create no new work.

Keep the practice session, reminder request, decision and delivery distinct. Give each requested action a stable ID tied to the companion, source turn and action within it. Keep the speaker, target, supporting message versions, original time words, resolved local date, zone, due instant, useful window, latest decision and revision. Link the prepared text, visible messages and alert to the particular reminder occurrence and version. Preserve a cancellation across retries. Two actions in one message can have different outcomes.

Use the date of the request and the agreed event to resolve “tonight”. Without that context “at nine” may need clarification. A guessed date or a default follow-up two days later cannot stand in for consent. “Make that ten” revises this reminder only if the target is clear and ten works. Otherwise hold the affected send and ask. Don't quietly fall back to nine. “Remind me again tomorrow” is a new occurrence if explicitly requested.

### From incoming text to visible words

1. **Order the input locally.** Save sent text, target, source revision and conversation order before starting paid work. Include replies from a notification. An unsent draft has no effect. A new turn invalidates an earlier answer still being prepared until checked. Record any pending decision that may affect delivery so a worker can't slip past while the text awaits interpretation. Use the same ordering for direct edits, changed permissions and Forget.
2. **Identify the change.** Follow a direct action or reply link first, then the relevant open requests and accepted plans, including recent withdrawals. Resolve the actor, action, timing and scope from permitted evidence. A Chat reader can propose these when language is unclear. Require a current target and supporting words. Check “don't cancel that” and a quoted cancellation alongside the positive case. If several actions could be meant, suspend only plausible matches and ask. A clear local withdrawal needs no model call.
3. **Decide what is possible.** Check the current plan, contact permission, background setting, local day, quiet hours, available daily allowance, availability and any unresolved clash. Leave room for a promised text when choosing later spontaneous ones. For this example, prepare a short usable reminder as part of acceptance so nine needs no new paid call. Check its wording against current limits. If it can't be prepared, keep the request unconfirmed. Never promise an exact Android alert.
4. **Save the decision.** In one local transaction compare the latest input, source and plan revisions, applicable settings and prior decisions. Save acceptance, the due work and its prepared wording together. For cancellation record the withdrawal and invalidate matching queued work, drafts and pending alerts together. If the target is still only a request, keep the withdrawal against that ID. Repeating the same operation returns its outcome. On a conflict read the new state and reconsider. Don't hold the transaction open across a provider call.
5. **Answer from the outcome.** The writer may phrase what was accepted, ask for clarification or explain a limit. A speculative draft must pass the same check. Even “sure” or a reaction can imply agreement. Compare the meaning of the whole answer, including time and speaker, with the current decision. Valid JSON alone guarantees none of this. If interpretation fails or the text contradicts the decision, withhold it and show the verified local status or a concrete question. Never expose speculative acceptance through streaming, a preview or a notification.
6. **Publish what actually happened.** Save reply text privately until each bubble is due. Check the source and decision again at release. Record visible text, its ID and the corresponding shared detail together. A holding line doesn't complete an action. A sent reminder proves contact, leaving whether the user practised open. Ordinary memory proposals, summaries and voice learning can wait under [the memory rules](#pass-3--memory-and-permissions). They cannot authorise a send.

### Move the cancellation one step at a time

Start each row from the same example with quiet hours at ten, texting first and background work on. The user means the reminder alone unless stated. Keep the muted interview and practice session in every row.

| When “Actually, cancel that” arrives | What should survive |
| --- | --- |
| Before reading, including both texts in one batch | Process in sent order. No active reminder or stray yes. Acknowledge the final choice once. |
| During interpretation or writing | Invalidate the earlier proposal or cancel an already accepted reminder. A late result can't add it back. A new unrelated message instead keeps an accepted reminder and changes only which reply still fits. |
| At the acceptance write | Serialise both changes. Withdrawal first blocks acceptance. Acceptance first lets withdrawal cancel the saved work. No confirmation can become visible after withdrawal wins. |
| After acceptance, before the first bubble or between two | Remove unsent dependent words and alerts. Keep “okay” if already visible, then make the cancellation clear. If the user already saw “I'll remind you”, preserve it as history. |
| While the phone is offline or Chat is capped | Cancel from the linked plan locally. For an unresolved sent message, hold the affected delivery and offer the local choice. A draft waiting for Send remains private. No midnight retry can revive an expired request. |
| When the nine o'clock job runs | A withdrawal recorded before publication wins even if the worker already loaded the text. If the text was visible first, keep it and suppress remaining parts and stale alerts. Report the actual sent time. |
| After a summary, restored draft or older retry says “agreed” | Use the latest decision. Restoring a conversation or undoing a mute grants no new permission. Only a fresh request or explicit reversal can schedule again, after checking time and settings. |

**Two targets** · Add a separate request to send a route map. Replying to the practice reminder with “cancel that” leaves the map alone. Without a clear target, hold both possible sends and ask which one. Resume the other only while it is useful. “Cancel practice” also stops the reminder. “Don't check in about my interview” mutes interview outreach alone.

**A correction between bubbles** · After “I kept the receipt”, save a change from Friday to Thursday before “from my Friday shift” appears. Keep the first line alone. The saved story now says Thursday. Neither day has been shared. A later message can explain the corrected day if it matters. Repeat with an unsaved edit and check that the active Friday account still applies.

### Failure, retry and recovery

| Interruption | Recovery rule |
| --- | --- |
| The phone can't persist a decision | Show failure. No positive acknowledgement. Hold affected work during a failed withdrawal. Retry locally from the latest input. On restart reconcile durable pending input before allowing delivery. If even the input couldn't be saved, warn that the earlier schedule may still apply after restart. |
| Chat is unavailable, a call times out or the spending cap changes mid-turn | Check provider, privacy, permission and available spend before each call, including retries. Count completed charges even for discarded output. Preserve a committed change. Before acceptance, show that nothing was set. After acceptance, expose the saved status without paying to recreate it. |
| **Try again** or **Get reply now** | Keep the original action ID. Recheck new messages, time and any pending cancellation. Retry only missing work. An expedited reply changes neither future contact permission nor the reminder time. |
| **Retry** rewrites an earlier answer | Preview the affected conversation and current plan. Stage the replacement privately. Keep the original on failure or if newer input changes the preview. Apply the successful replacement and approved feedback once. Don't replay earlier actions or erase a later withdrawal with the removed text. |
| Permissions change | Turning off texting first withdraws pending sends permanently for that grant. Re-enabling starts fresh. Background off holds sends and stops calls while closed. Alert permission affects alerts alone. Recheck [contact limits](prd.md#when-to-wait) before delivery. If the useful window closes, mark the reminder missed and never report it sent. |

**Once in Chat** · Treat alarms and retries as prompts to inspect saved work. At release, atomically claim the current occurrence, insert the visible bubble and record progress by occurrence and bubble number. Count the reminder as delivered only when the words that convey it appear. Prefer one self-contained reminder bubble. A crash before commit leaves the work available. A crash afterwards finds the same message ID and resumes only unfinished parts. Rebuild missing wake-ups from saved work. Reject obsolete jobs after a move, cancellation, restore or permission change.

**Notification boundary** · Queue only a reference to a visible message. Immediately before posting, reload its current eligibility, text, foreground and read state, notification permission and wording limits. Rebuild grouped previews without removed or superseded content. Use a stable alert identity so recovery can update or clear an alert. Avoid a second alert if the handoff is uncertain. A system alert can't share a database transaction. Withdraw or update an obsolete posted preview where possible and never claim to have erased words already seen.

### Which calls belong on the reply path

| Arrangement | When it helps | Failure to test |
| --- | --- | --- |
| One call proposes the change and drafts the reply | Clear requests with enough evidence can avoid a second round trip. | The proposed time fails validation or the reply promises a different time. Discard the dependent wording. Count repairs. |
| Interpret, decide locally, then write | Start here when a decision changes what Mina can say. The writer can use the accepted outcome. A direct local action can skip model interpretation. | The second call adds delay and can fail after a successful change. Show the local result and recheck before release. |
| Write now, interpret later | Ordinary conversation with no immediate action can leave optional learning until later. | A delayed extractor cannot justify an earlier yes. Withhold any binding language until the decision is settled. |

**Comparison for the build** · Run all three against the same permitted evidence, writer, cost ceiling and interruption points. Include a non-binding chat, a vague time, a negation, a correction between bubbles and a successful send. Require no unsupported confirmations, duplicate actions or stale deliveries before comparing blind ratings of naturalness, needless questions, time to first useful words, total calls and actual spend including repairs. Keep model choice and call count open. The [current tests](tracker.md#stage-3--commitments-and-reply-order) exercise ordering, not comparative writing quality.

## Pass 7 · Behaviour, relationships and voice

**Decision** · Start with what the companion would do in this situation. Use their own history, current state and the user's request to decide how they express it. A brief reply after a tiring shift is weak evidence of a lasting change. See [the current app checks](tracker.md#stage-3--behaviour-relationships-and-voice).

### Seventh pass brief

Use [Behaviour](prd.md#s06--behaviour), [How they text](prd.md#s11--how-they-text) and [the feedback scopes](research-review.md#q11--how-long-feedback-applies). Compare two distinct people and Mina in two situations. Trace closeness, a brush-off, repair, a one-off retry, “less joking today” across midnight and travel, a topic limit and a provider change. Check an unsent bubble, the nine o'clock reminder and its notification without changing the underlying agreement.

### Two people, one request

Compare separate fictional profiles. Hold the relationship, history, available time and wording limits fixed. Mina values independence, takes charge for others and finds it hard to ask for help. Noor values company, thinks aloud and likes to work alongside a friend. Neither knows the user's deadlines. These examples describe plausible choices. Leave room for different words.

| Situation | Mina | Noor | What stays true |
| --- | --- | --- | --- |
| “I'm swamped. Can you help me pick one thing to do first?” | “what's due first? let's start there” | “Which one would be a relief to finish? We can do the first bit together.” | Both help decide. Neither invents a deadline, completes a task or commits to contact later. |
| Same situation, “Just listen for a minute.” | Puts the list aside and lets Alex vent. | Stays with Alex without thinking aloud over them. | The direct request narrows the difference between them. |
| The shop offers more responsibility for less predictable pay | Asks about guaranteed hours before risking a steady wage. | Wants to talk the trade-offs through with someone she trusts. | They can disagree with Alex. Considering the offer leaves the job unchanged. |
| A setback of their own | Goes quiet and may ask for time. With Leela, she can ask for company. | Talks through what happened before deciding. | Each can ask directly. Leela's exception gives Alex no special access. |

**Change one detail** · Now give Mina the standing preference “When I'm overwhelmed, please listen first.” On “I'm swamped”, she listens. On the original request she helps pick one task. After a long shift she might manage just one short question. When rested she might help order the list. Neither rewrites the preference. Next week, “ask whether I want ideas or company from now on” replaces that default for Alex alone. Run it from Values, Behaviour and an unfiled note. Keep the response consistent and leave her conduct with Leela, her ambition and her saving habit intact.

### Choosing what to do before choosing words

1. **Read the situation.** Use [the current evidence](#pass-4--retrieval-and-context) for the speaker, recipient, subject, timing, request and commitments. Separate what Mina knows from what Alex knows. Check whether a quoted phrase is being used, corrected or reported. An unsupported interpretation stays tentative.
2. **Apply boundaries.** Check privacy, topic restrictions, address rules, contact permission and actual availability locally. An invitation to give advice this time can override the usual preference to listen. It cannot lift a firm limit. If two applicable instructions still conflict, avoid the disputed behaviour and ask only when the answer depends on it.
3. **Choose a response.** Match specific exceptions for this person and situation, then the usual habits, values and motives. Consider current energy, mood, hurt and relationship history. The Chat model can interpret free text and weigh plausible responses such as listening, offering a step, disagreeing or withholding personal detail. Use variation only among fitting choices. A tag, sample or recently used phrase can't override the user's words.
4. **Write and check.** Give the writer the relevant choice, reasons it may use, current relationship, compatible examples and limits. Let language, punctuation, message length, reactions and silence follow the moment. Apply reply timing independently. Check the result for unsupported assumptions, pressure, unwanted advice, changes to a promise and [current wording limits](#what-can-still-be-sent). Recheck each unsent part. If the model is unavailable, preserve the exchange and existing state for Retry.
5. **Keep the explanation short.** In **Why they said this**, “You asked for one next step” can link to this turn. “She usually listens first with you” can link to the applicable preference. Show only permitted sources. Don't expose a private reason, assign a score to the user or present a guess as fact. No extra paid call is needed to show these links.

**What changes between turns** · Start from Mina's usual mood. Advance tiredness and energy from elapsed time, sleep and the relevant shift. Apply an event's emotional effect once, with its source and time. A good result can lift her mood while she still feels tired or hurt. Let that lift fade independently. Time away can make her want company without giving her permission to interrupt. Reading the same event again, opening Feelings and retrying a reply must not intensify it. A manual change in Feelings takes effect now and leaves her usual disposition alone.

### Closeness and the current relationship

**Use the same relationship for thought and wording.** Read the current roles and dates once. Use earned familiarity, trust, warmth and playfulness where each matters. A quick joke needs evidence of shared humour. High warmth alone may support an affectionate greeting. High trust can make a worry easier to share. An average across the four loses these differences. The starting stage is a starting point, and a blank role stays open.

**Hold closeness fixed** · Give a close confidant and a partner the same news and an established habit of celebrating together. The confidant might ask “did you tell Leela yet?” The partner might lead with “i've been waiting to celebrate this with you”. Neither role supplies a nickname, shared home, standing invitation or permission to text first. Repeat with the same role after several weeks of shared jokes. Familiar shorthand can change while an exam limit and a wish to be heard first still hold.

**Growth and edits** · Use eligible two-way exchanges and distinct shared experiences. Familiarity may grow through everyday conversation. Trust needs supporting behaviour such as respecting a confidence. A mark on a reply, an unanswered message or a high-importance memory alone says little about trust. Keep contributions traceable to the exchange and day. Apply the user's daily cap per dimension, including retries and delayed updates. Count a replacement once, reconcile affected evidence after correction or Forget and never earn growth from reopening or generated summaries. Keep familiarity and trust through time apart. Any gradual cooling of warmth or playfulness must stay bounded and free of blame.

Changing the relationship, growth rate or model preserves earned closeness. A confirmed reset changes the starting values and records when to start counting fresh evidence. It leaves shared history usable. Old turns can't immediately earn the same gains again. Keep the [helper](#helper-contract) within its narrower privacy scope. Omit unsupported claims about closeness rather than sending conversation history to explain it.

### The bookshop disagreement

Use the [same ambition](prd.md#hurt-and-making-up) throughout. Keep the active incident's source, cause, original time, current severity, latest end, whether Mina has mentioned it and any distinct attempts at repair. Tie the end to elapsed time. Reopening the app, changing zones and rereading the same text can't restart it.

| Input or change | Expected result |
| --- | --- |
| “I'd worry about the money” or two quiet days | Ordinary disagreement or absence. No injury, cold reply delay or demand for reassurance. |
| Alex mocks the ambition | A hurt response is plausible if supported by the exchange. Mina may raise it gently once when appropriate. Count that only when the words appear. |
| “Sorry lol” | At most a partial repair here. Consider tone and context. Replaying the same apology has no further effect. |
| “I said ‘sorry lol’ earlier. I was wrong to laugh.” | Judge the acknowledgement in the full message. The quoted brush-off needn't prevent repair. A serious hurt can soften before it clears. |
| Serious hurt capped at 12 hours, mild duration four hours, apology at hour 11 | Any remaining hurt ends by hour 12. Take the earliest of the old end, original cap and revised end. At the end it has expired. A shorter user limit can bring it forward. A longer one applies to future incidents. |
| The feeling fades, the user clears it or turns hurt off | Stop applying it. Turning the setting back on can't revive it. Record making up only if it happened. Count a quieter period after repair from the actual resolution. |
| Mina is still hurt at nine | She can offer practical help and keep the valid practice reminder. Hold spontaneous texts. Use the [same contact checks](prd.md#when-to-wait) and ordinary reply timing. |

A new cause needs new evidence. A disputed reading, edited source or removed message requires reassessment before further use. A bad mood can coexist with an accepted apology. Recovery changes neither Mina's ambition nor Alex's standing in the relationship automatically.

### Feedback, travel and provider changes

Keep each choice with its source, affected person, intent, scope, start, optional expiry and version. Retain approved rules independently of the most recent examples. Keep corrections to facts, style feedback and explicit limits separate. The model can suggest a reading. The user controls what lasts.

| Feedback | Use now | What carries forward |
| --- | --- | --- |
| “Try that in one line”, teaching off | Rewrite this answer promptly. | No learned instruction, change of cadence or new evidence about events. |
| “Less joking today” | Use a quieter tone for the retry. | If taught, apply only until the agreed end of this local day. |
| “Never joke about my exams” | Remove the joke, keep any useful answer. | A firm topic limit until edited. Covers indirect references to exam marks. An interview result or a joke about the weather remains a separate question. |
| “Usually be more direct” | Lead with the answer. | A revisable default. “Please just listen” can still govern one exchange. |

**When feedback takes effect** · Keep the note and teaching choice with the pending retry. Recheck learning permission when publishing the successful replacement. Commit approved feedback once with that replacement. Failure or cancellation teaches nothing. Let later edits supersede the intended scope only. Switching learning off stops new learning. Explicit saved limits still apply. A manual edit can demonstrate phrasing without teaching a new fact. Removing an example removes its influence, leaving independent instructions intact.

**Which midnight** · Proposed default for “today” is the user's zone when they submit the note, unless they name another. Store the local date and zone and resolve the next start of day once. At 23:58 on 20 January in Delhi that leaves two minutes. Midnight in Delhi is 22:30 on the 20th in Dubai. A clock change to Dubai must neither extend the preference nor restore it after expiry. If the user meant the day at their destination, let them change the displayed end. A retry completed late can still be written as requested once. Never roll that preference into tomorrow.

**Changing Chat provider** · Keep decisions on the phone. On an authorised new attempt, rebuild the permitted context for the new assignment from current sources. Exclude expired notes, rejected examples and superseded rules. Prevent a late response from the previous assignment changing wording, feedback or relationship state. Preserve the draft if privacy, cost or missing capability prevents the new request. Check for drift on unfamiliar situations before changing any saved character detail.

### What can still be sent

Use [the release checks](#failure-retry-and-recovery) for live bubbles, reactions, quoted previews, prepared outreach and notifications. Apply literal word or phrase exclusions locally with case and word boundaries appropriate to the language. “Mate” alone should not remove “teammate”. For a restriction on address, distinguish speaking to Alex from quoting an older message. Check the meaning of a topic limit even without the exact word. If uncertain, omit the risky joke or address. Keep the original readable unless separately removed.

After “we can practise” appears, exclude “sweetheart”. Keep the first bubble. Revise or withhold the second and update any preview. Replace “practice time, sweetheart” with “ready to practise?” if allowed. Preserve the same reminder ID, time and contact checks. Never send a fragment that loses the purpose or changes the agreement. If no suitable wording is available offline, hold the text within its useful window and record the real outcome.

**Build checks** · Repeat the paired examples with the same inputs and several variations, once immediately and again weeks later. Change one habit, role, energy level, source, clock, teaching choice or model at a time. Inspect the selected evidence, decision, outgoing request, stored effects, visible words and alert separately. In a blind comparison, hide names and typography and ask which action fits whom and why. Then restore voice and assess recognisability, unwanted drift and natural variation. Include a case where both should simply listen. Run the [offline regressions](tracker.md#stage-3--behaviour-relationships-and-voice) before any live comparison.

### Eighth pass brief

Use [Today and follow-ups](prd.md#s17--future-events-and-outreach) and the [reminder decision](#pass-6--commitments-and-reply-order). Replay travel, a moved and muted interview, conditional practice, the phone off all weekend, late approval and a changed job. Open Today, Chat and Diary in different orders. Distinguish what happened from what was planned or reported. Check privacy, permission, cost, freshness and what the phone can actually deliver. Verify Android constraints when specifying delivery.

## Coverage by PRD section

| Order | Scope | Deliverable and evidence needed |
| --- | --- | --- |
| 1 · Describe outcomes | Profile and draft, S01, S14, S10, S12 | A worked example of the entries, their sources and links, plus state changes for Save, Cancel, restart, correction and Undo. Show which version each reader sees. Start with the example below. |
| 2 · Write alongside 1 | Shared editor, S01–S14 | Use the [field inventory](#character-field-inventory) and [review cases](#a-review-that-survives-a-change) across creation and editing. Verify layout, focus, Back and interrupted work against the preferred prototype. |
| 3 · Specify boundaries | Helper and provider roles, S00, S13, S16 | Specify the requests, allowed data, structured proposals, conflict checks and draft changes below. Plan tests with a fake provider that records outgoing requests. Define guide topics and destinations early. |
| 4 · Detail before live AI | Context quality, memory and voice, S02, S04, S06, S11, S15, S16 | Work through corrections, dated facts, uncertainty, forgetting, disputed claims and limits on what Mina can say. Compare local selection and model assistance on the same examples. Define cost, latency and quality checks before choosing prompts or models. |
| 5 · Detail before background work | Time and consequences, S05, S07–S10, S12, S17 | Specify recurring events, exceptions, travel, missed time, a job ending, mutes, reminders and deferred decisions. Replay a weekend offline. Check consent and freshness at delivery as well as scheduling. |
| 6 · Reconcile before rollout | All sections, including S03 and pictures | Trace end-to-end journeys. Measure the Android implementation and compare adapting it with integrating a fresh editor. Prove existing data survives an upgrade. Complete the guide against the working screens. |

Most fields need a row in the inventory and the common editor rules. Add separate specifications where the same answer has different consequences, such as a one-picture outfit versus a permanent appearance change. Leave backup, import, restore and switching details until the data is understood. Inactive companions remain deferred.

## First technical draft · One edit from start to finish

This draft describes the information the editor needs. [Pass 2](#storage-comparison-and-upgrade) recommends where to keep it. The final schema and Android architecture remain open.

### What the app must represent

| Record | Minimum information | Why it matters |
| --- | --- | --- |
| Field and entry | Stable field and entry IDs, optional location, parent when repeated, value, revision, optional type and limits | Two bookshops can have the same label. Renaming Keepsakes preserves its entries. |
| Source and link | Source ID and revision, passage location when present, linked entry IDs, relationship, effective dates when known | The original Bio, a current shift and a former shift can all be true in different senses. Editing the source requires checking its links again. |
| Working copy | Companion ID, draft ID, creation or edit, active version it started from, local revision, changed entries, exclusions and unresolved questions | A restart recovers work. A newer active version requires checking affected changes before saving. |
| Review | Request and draft IDs, each proposed operation, target, old and proposed values, source or idea, dependencies and versions, user choices | One stale shift needn't cost the user an unrelated course. Store references to revocable evidence so forgetting can invalidate a waiting result. |

One source can support several details. A suggested answer stays outside the profile until accepted. An undisputed statement the user actually wrote can still inform Chat after activation even if they declined to file it. Keep that distinction in the tests.

### Example · The bookshop

> Mina studies accounting. On Fridays she works at the bookshop until 9 pm.

| Action | Draft and review | Active profile, Today and new Chat requests |
| --- | --- | --- |
| Paste the Bio with Bookshop already entered | Keep the exact text. No call. | Unchanged. |
| Ask to organise it | Reuse job J. Offer course C and shift H linked to J. End is 21:00, start unknown. | Unchanged. |
| Enter Thursday hours for J while waiting | Compare the same job and shift. If it could be a second shift, ask. In this example the user confirms Thursday replaces Friday as a correction. | Unchanged. |
| Review and accept | Add C once. Keep Thursday. Retain the original passage with the Friday claim marked corrected. Reopening the review cannot recreate Friday. | Unchanged until activation or Save. |
| Save fails, then succeeds | Retry the latest draft locally. Publishing the accepted changes is atomic. Repeating Save cannot duplicate J, C or H. | Failure leaves the last successful version. Success gives one job, one course, Thursday ending at nine. Friday has no bookshop shift. Other Friday plans remain possible. |
| Edit to Wednesday after activation | Cancel once, repeat and Save. | Thursday survives Cancel. Wednesday takes effect on Save. Already sent messages stay intact. |

Repeat with Friday unchanged, with Thursday entered after the review appears and with the Bio entered last. Separately, “she switched days last week” should keep genuine past Friday shifts. Undo must check for intervening edits and avoid restoring a claim whose only evidence has since been removed.

Use the [storage comparison](#storage-comparison-and-upgrade) when testing this example. In both layouts, renaming the job must preserve the shift link and correcting the shift must leave the course intact.

## Helper contract

### One request, three scopes

| User action | Allowed input | Result |
| --- | --- | --- |
| **Suggest** | Current field or selection, intent, limits and relevant current answers. Gather local options first. | A few distinct choices with full wording. Offer AI even without a catalogue. A custom field gets its own ID and label. |
| **Fill this screen** | One named topic, applicable field and entry IDs including collapsed sections, current values and user-approved rewrite targets. | One coherent review, grouped by entry. Existing answers are protected by default. Show linked changes outside the topic for separate review. |
| **How do I…?** | Question, stable screen identifier and matching guide entries for this build. | Explanation, guide source and optional link to an existing destination. No write operations. |

**Organise** extracts claims from the requested text and cites its passages. **Ideas** may invent. **Fix** distinguishes an error from a change over time. Each uses the same review and save path. Broaden the set of profile targets only when the user requests a cross-topic task, including **Fill gaps** for selected topics.

### From tap to acceptance

1. **Read the latest draft locally.** Resolve existing entries, selected options, linked schedules, custom details and explicit corrections across the profile. Treat deliberately excluded topics and disputed claims separately from blanks. Use this same view for written options and AI. Avoid a scan of every catalogue on each keystroke.
2. **Select what matters.** Start with the target, instructions and linked facts. Check relevant constraints and corrections elsewhere regardless of entry order. Rank fitting written choices, remove duplicates and exclude contradictions. Recheck generated ideas too. Do not infer a relationship from an empty field. For ambiguous prose, show the evidence and ask before resolving it.
3. **Protect source coverage.** Read all text requested for organisation, up to the PRD's 2,000-word Bio limit. If it won't fit, use complete, ordered passages with a final reconciliation or let the user narrow the request explicitly. Never present a partial reading as complete. Use at most 500 words in stress fixtures, with a correction at the end and other fields filled.
4. **Check memory locally during active edits.** Use current, relevant memories to rank candidates or flag a possible clash. Skip forgotten, superseded or unsupported details. Avoid a remote embedding lookup, use of Chat as a fallback or strengthening memory simply because help opened. Keep memory-derived text and reasons out of prompts, including retries and lists of earlier ideas. Allow profile-only results. Sending selected memory excerpts would require a separate product decision.
5. **Run only on request.** Show exactly what the assigned In-app help provider would receive and apply its privacy and spending limits. If material changes after preview, refresh it before sending. Opening Suggest, typing, connecting a key, reading the guide and cancelling never start a helper request. Begin with an OpenRouter adapter behind the role. Keep the other planned provider choices independent of this first integration.
6. **Validate proposals on the phone.** Give the model only allowed targets. Validate returned IDs, value types, lengths, linked entries and source passages. A source must support its claim. Label unsupported creative content as an idea only when ideas were requested. Show ambiguity for review. Reject invalid operations without truncating a value, executing an action or silently dropping a required dependency.
7. **Check twice.** Before display and again on acceptance, check the live draft, target, supporting evidence, linked facts, exclusions and request status. Drop stale rows with a reason. If rows depend on each other, keep them together or ask how to resolve them. Ignore cancelled, timed-out and superseded responses. Revalidate saved reviews on reopening. Apply selected changes once to the draft using the same validation as typing.

**Failure behaviour.** Offline, missing key, exhausted budget, malformed result or timeout leaves manual editing and available local options intact. Retry uses the latest inputs with a new request ID. A failed local save retries persistence without paying for another generation. Persist unfinished reviews privately. If a memory is forgotten, invalidate dependent suggestions and explanations before the next read.

### Guide contract now, content at the end

Give each supported task a stable topic ID, screen IDs, common questions, prerequisites, steps, an optional destination and supported build versions. Bundle a searchable copy. Use the same entries as the helper's source. Resolve links through the app's navigation table. If the guide doesn't cover a question, show related help or say what's missing.

Test “Where do I change her hours?” from Chat. The planned route is Mina's page → Edit details → Routines. The [existing Android route](tracker.md#stage-3--editor-and-helper) uses different labels. Show steps only for the installed build. For “make her reply later”, distinguish availability in Routines from Reply pace in How they text. Resolve links on the phone, including links suggested by AI. Never open an unrecognised destination or apply an edit from a guide answer. Key entry gets local instructions only.

Check Back with an unsent message, quote and selected photo. Also test a missing topic and a renamed destination. At feature completion, DeepSeek could draft the full guide from verified paths and labels. Run link checks and replay the instructions in the release build before shipping.

## Android checks during development

Use these to expose mistakes early. The full build plan also needs the remaining editors, relationship and voice changes, sustained conversation, evolving life and outreach, pictures, web interests, guide, settings, upgrades and data recovery. Complete the [full validation plan](research-priorities.md#how-to-know-the-plan-is-ready) before treating the app as ready for the owner.

1. **Offline path.** First visit → Name and Bio → Start chatting → unsent message → Edit details → return. Include one built-in field with written choices and one custom field. Exercise process death, Retry and Cancel. Preserve the preferred prototype's focus, spacing and small controls at phone width and enlarged text.
2. **One connected example with a fake provider.** Add Career, Routines and the Thursday example, including field suggestions, screen fill, a local memory clash and one guide entry. Inspect the saved state, Today and the context that would be sent for a new reply. Test a delayed result, a forgotten memory and a filled field with no overwrite permission. Verify actual outbound payloads against previews.
3. **One live integration.** After the role and privacy checks pass, use approved fictional cases to compare AI choices with written options on relevance, variety, unsupported claims, cost and time to first useful result. Include an unseen custom field. Measure empty-profile and populated-editor performance on Android using the [existing measurement plan](../round-4/a2-selection.md). Expand the common editor across topics once these checks pass.

### What to reuse or test first

| Evidence in Android | Implication |
| --- | --- |
| [SuggestField](../../app/src/main/java/com/companionapp/ui/Common.kt), [OptionFit](../../core/src/main/kotlin/com/companionapp/core/OptionCatalog.kt), [suggestion tests](../../core/src/test/kotlin/com/companionapp/core/SuggestContextTest.kt) | Keep useful filtering and test cases. The optional button currently invokes the callback immediately and a choice replaces the field. Separate browsing, generation and applying. |
| [SuggestContext](../../core/src/main/kotlin/com/companionapp/core/SuggestContext.kt) and [earlier findings](tracker.md#s13--helper-and-suggestions) | The fixed list, shortened context and text-only emptiness checks missed custom fields, a late correction and a job already in the week. Use those failures as regression cases. |
| [EditingDraft](../../core/src/main/kotlin/com/companionapp/core/EditingDraft.kt), [DraftWriter](../../core/src/main/kotlin/com/companionapp/core/DraftWriter.kt), [Facts](../../core/src/main/kotlin/com/companionapp/core/Facts.kt) | Try reusing versioning, ordered writes and fact resolution. Verify per-entry conflicts, atomic publication and recovery before extending them. |
| [CompanionApp](../../app/src/main/java/com/companionapp/CompanionApp.kt), [MemoryKeeper](../../core/src/main/kotlin/com/companionapp/core/MemoryKeeper.kt) | The current shared router and reply recall with optional remote embeddings need explicit boundaries for local editing help. Instrument every provider call in the fake-provider tests. |
