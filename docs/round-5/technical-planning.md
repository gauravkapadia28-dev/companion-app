# Companion · Technical plan for the complete app

[Working PRD](prd.md) · [Planning tracker](tracker.md) · [Review evidence](prototype-review.md#record-decisions-and-close-the-review)

**Goal** · Design the full experience across all 18 PRD sections. Preserve arbitrary customisation, believable behaviour and continuity over months. The examples below are internal checks of the design. Completing them alone would leave much of the product unfinished.

**Stage 4** · [Starting with a name](#stage-4--starting-with-a-name) follows an unsent message through a profile edit. [Starting with a story](#stage-4--starting-with-a-story) follows a correction from the Bio to a reply. [A shared past](#stage-4--a-shared-past) traces a meeting and two people through a mistaken join. [A picture and a web interest](#stage-4--a-picture-and-a-web-interest) follows a portrait and a railway map through to Chat. [A long conversation](#stage-4--a-long-conversation) checks a rewrite after Forget and a provider change. [A weekend away](#stage-4--a-weekend-away) connects the dates of a job change, dinner and a reminder. [Across the app](#stage-4--across-the-app) maps all sections to the [implementation briefs](implementation-briefs.md).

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
| 8 · Life and outreach | How do events and intentions develop with or without the phone? | [Reviewed](#pass-8--life-and-outreach) · A weekend offline, travel, conditional practice, a muted interview, Android delivery and a promotion. |
| Stage 4 · Reconciliation | Does every promised feature work with the others? | [Seven journeys reviewed](tracker.md#stage-4-queue) · [Build order and first assignment](implementation-briefs.md). Device checks remain open. |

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

## Pass 8 · Life and outreach

**Decision** · Today, Chat and Diary read the same saved events. Keep plans, outcomes and what someone has been told separate. Opening a screen must never decide whether dinner happened. The [offline comparison](tracker.md#stage-3--life-and-outreach) shows where timing and reading order matter today.

### Eighth pass brief

Use [Today and follow-ups](prd.md#s17--future-events-and-outreach) and the [reminder decision](#pass-6--commitments-and-reply-order). Replay travel, a moved and muted interview, conditional practice, the phone off all weekend, late approval and a changed job. Open Today, Chat and Diary in different orders. Distinguish what happened from what was planned or reported. Check privacy, permission, cost, freshness and what the phone can actually deliver. Verify Android constraints when specifying delivery.

### One account of Saturday

Give each occurrence a stable identity within this companion's life. Keep the routine or invitation it came from, people, place, original local time and zone, actual interval if known, dependencies and source revisions. A move changes the date on the same visit. Next week's dinner has its own identity. Distinguish when something happened, when the phone recorded it and what Mina actually shared in Chat.

| At this point in Delhi | What the phone can use |
| --- | --- |
| Saturday 16 January, 7 pm | Dinner with Asha has started in this example. They often do the crossword. Keep any proposed twist out of Today, live activity, writer input, summaries and previews. Browsing Sunday advances nothing. |
| 8:44 and 8:45 pm | At 8:44 “sixteen down” is still unknown. At 8:45, if they actually played, record the difficulty once. Today can show it. Mina's phone stays away until nine. |
| Sunday on the bus | An answer can occur to her only if there was a puzzle. Look for a visible exchange about that clue before suggesting “you were right”. Sharing the answer still needs a reason and permission. |
| Monday 18 January, 9 am | “How was dinner?” can retrieve Saturday directly. Leave a possible visit to Alex's sister open. A blank diary, an unread text and an unsent draft each tell us different things. None proves that Alex visited. |

**Advance locally.** On a relevant read, permitted wake or saved change, bring the affected dates up to the current instant. Start with saved exceptions, commitments and changes already in force. Resolve dependencies in time order. A firm routine can proceed unless interrupted. “We might meet” needs a later decision. Keep Alex's actions and consequential choices outside the simulation.

For ordinary variation, use a repeatable choice per occurrence and step, drawn from compatible activities, habits, energy, people and unfinished stories. Allow a quiet evening. Save the outcome and any effects on availability, feelings and later plans together, once, against the versions read. A restart or competing reader reuses that result. Keep unresolved steps separate from completed ones. Across months, index exceptions and consequential dates, carry forward ongoing effects and fill ordinary gaps only where needed. Compare a single long jump with daily reads under the same inputs. Count records touched and calls made.

**Tell the story.** Local records suffice for Today and availability. An authorised Chat model can suggest a plausible next step or write a diary entry from [selected evidence](#pass-4--retrieval-and-context). Supply only the relevant period and permitted people and details. Require links to the occurrences behind factual claims. Check actor, time, uncertainty and consistency before using the result. Omit unsupported additions or leave the entry unwritten. Reading or rephrasing a diary adds no evidence. A correction invalidates affected accounts and pending messages. Keep already shared words as history under the [memory and forgetting rules](#pass-3--memory-and-permissions).

**Replay.** Start with the same Friday snapshot and the phone off all weekend. Try all six orders of Today, Chat and Diary with local catch-up before, between and after reads. Compare Saturday's outcomes and Monday's writer evidence even when no diary was written. Cancel dinner before planning, then during a delayed planning call. Reject stale results on save. Remove the clue, Sunday's solution and dependent text together. Keep Friday's shift, other visits and independently supported memories.

### A shift across two dates

Resolve [travel and exceptions](prd.md#s12--routines) against the whole Friday 10 pm to Saturday 2 am Delhi shift. If departure on Saturday is unclear, ask only when it changes attendance. Skip the shift for a Friday trip and return at midnight. At 1:05 am Saturday neither Today nor Chat should show the last two hours of work. Keep the online class, linked people and the next Friday shift. Without travel, a saved 1–1:15 break changes availability only for those minutes. Rebuild from the same occurrences for both readers.

Keep the agreed zone for a dated commitment, the place's local time for recurring shifts and the user's current local time for quiet hours unless specified otherwise. Recalculate pending wakes after clock or zone changes. Ask about a missing or repeated local hour if it changes an agreement. Rolling the clock back cannot deliver the same reminder twice.

### Which message can still arrive

1. **Resolve the condition.** For [practice at nine](prd.md#things-to-follow-up), store the agreed condition, who can confirm it and the deadline alongside the [accepted action](#what-counts-as-an-agreement). Accept Alex's confirmation in Chat or on the plan up to and including nine. If Chat is still active, wait until the conversation ends and check whether a reminder would still help. “Almost home”, a predicted commute and silence leave it open. Check a retraction before nine. Process already received input in order, holding an uncertain send. A later arrival cannot revive an expired condition. Keep an unconditional reminder independent.
2. **Check each candidate first.** At 9:05 Wednesday, reread the plan and follow-up by ID. Reject a stale Monday question even if rescheduled for Wednesday at 9:02. Moving the interview to Thursday preserves its mute. Check completion, recent answers, withdrawals, forgotten sources, current wording and the useful window. Apply permission, quiet hours, daily allowance, availability, live conversation and unanswered-message limits. A hurt can hold a spontaneous question while allowing promised help.
3. **Choose at most one missed text.** Prefer an eligible requested reminder, then the closest useful deadline. For spontaneous notes consider a shared interest, unfinished conversation and how recently Mina reached out. Silence is fine. Retire missed alternatives so a second wake can't drain a backlog. Keep future commitments. Recheck [at publication](#failure-retry-and-recovery) and record the actual time or reason for skipping. Repeat after cancellation between selection and release and with practice already over.

### What the phone can do

With [background work](prd.md#while-the-app-is-closed) off, hold sends and make no closed-app calls. Turning off texting first withdraws pending outreach. With background work on, check the Chat assignment, privacy choices, connectivity and remaining budget before optional planning or writing. A cap or failed request leaves local progress intact. Reopening alone never starts a paid reconstruction. With both permissions and prepared wording, delivery needs neither signal nor another call. After a shutdown, reconsider pending work on startup.

Use flexible work for maintenance and inexact scheduling for ordinary outreach. [WorkManager timing](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work) depends on constraints and system scheduling. [Doze](https://developer.android.com/training/monitoring-device-state/doze-standby) can postpone network access. Offer approximate timing where appropriate and avoid promising a maximum delay.

The current [manifest](../../app/src/main/AndroidManifest.xml#L8) declares SCHEDULE_EXACT_ALARM through API 32 and USE_EXACT_ALARM. The [scheduler](../../app/src/main/java/com/companionapp/OutreachAlarm.kt#L43) tries exact delivery for the next opening when permitted. Reserve consideration of exact alarms for explicit reminders that genuinely require precise timing. Prefer user-granted access if justified. Verify distribution eligibility before relying on the restricted USE_EXACT_ALARM option. Check access on Android 12 and later, handle loss during scheduling and rebuild eligible work after reboot, restore or a grant. Follow [Android alarm guidance](https://developer.android.com/develop/background-work/services/alarms). Treat [notification permission on Android 13 and later](https://developer.android.com/develop/ui/compose/notifications/notification-permission) separately from delivery into Chat.

**Device check still needed** · Compare the due time, actual wake, Chat publication and alert on either side of the permission changes. Repeat in idle mode, without a network, with alerts denied, after revocation, across a reboot and after expiry. Inspect cost and duplicate sends as well as lateness.

### A promotion while the phone is off

Let repeated experience such as ordering stock inform a proposal. Require evidence from distinct events, a plausible path, affected hours and an explanation. A Chat model can draft the proposal within budget. Code checks lead time, permissions, conflicts and the user's decision. Keep proposals for moves and breakups disabled by default. Neither permission to propose nor silence approves a change.

For a manager role due 18 January, compare the Oak Leaf job, linked shifts and relevant decisions both at approval and before applying. Start preparation only on approval. If first approved on the 21st, agree a new date first. If approved weeks earlier and still valid, apply once effective the 18th on return, before deriving later shifts. Record when the phone caught up. Never invent missed training or override a newer job.

Switch to museum work before approval, during preparation and during the final write. Mark the affected proposal **Needs review** and stop its dependent work. Save the change, shifts and history together or leave them pending for retry. Undo before application withdraws only preparations linked to that decision ID, even with two called “Stock training”. After application, use a dated change or correction, preserving independent edits. Compare Big changes, History, Today, Chat and queued messages after restart.

## Stage 4 · Starting with a name

**Journey 1 · [Prototype A](prototype-review.md#a--starting-with-a-name--5-minutes)** · Create Mina offline, write “Want tea?” and leave it unsent. Reopen, add “We're flatmates” and return. The decisive check is what Mina could use if the user sent the message now. A private edit changes the editor alone. Saving changes the answer available to Chat. Neither action tells Mina about the tea.

### What each screen reads

| Step | Read and keep on the phone | Decision to reuse |
| --- | --- | --- |
| First visit → Create someone or Skip | Resolve recovery, saved companion and meaningful creation work in that order. A key is irrelevant to that order. A blank visit followed by Back leaves no work. | [S00 · Coming back](prd.md#coming-back) |
| Character → Start chatting | Save the name with the topic and return path. Spaces alone focus Name. Only successful activation publishes the named profile, retires creation and makes Chat home. A double tap creates one companion. No greeting or default bond. | [S01 · Activation](prd.md#starting-chat-from-anywhere) and [atomic save](#what-survives-a-restart) |
| Chat → type → reopen | Read the active profile, conversation and its own saved composer. Recover the exact text. No user message, pending reply, memory, notification or cost arises from typing. | [S15 · Chat](prd.md#chat-at-a-glance) |
| Mina’s page → Edit details → Relationship | Read saved facts for the page. Show a way to resume private work without presenting it as current. The editor and its written choices use the latest draft. The unsent message is never evidence for an edit. | [S02 · Current bond](prd.md#who-are-they-to-you-now) and [S13 · Written options](#choosing-written-options-offline) |
| Finish the edit → Back to Chat | Follow the [caller](prd.md#editing-after-creation). Resolve the active version again. Restore the conversation independently of the profile version. If a new reply is later requested, use the current bond only where relevant. | [S14 · Publication](#save-delivery-and-undo) and [closeness](#closeness-and-the-current-relationship) |
| Send without Chat → connect or leave | Open Chat setup even with help assigned. Cancel or finish with the draft intact. Only an explicit key check may contact the chosen provider here. Connecting authorises no message, greeting or background task. | [S00 · Returning](prd.md#returning-to-the-task) and [request limits](#what-each-request-may-contain) |

### Save, Cancel and interruption checks

Reset to the same saved name, empty relationship and unsent text for each row. Compare the active profile, private work, History, conversation and eligible input for a future reply after reopening. Inspect inputs locally. Leave background work off and record **zero outbound requests** through every edit, including retries. Repeat with both roles connected and with help alone.

| Branch | Expected after return and restart |
| --- | --- |
| Back while editing | Chat still has no stated bond. Reopen the unfinished topic from Mina’s page to find “We're flatmates”. Back from a linked nickname first returns to Relationship. |
| Save twice, then lose the success response | One change in History, “We're flatmates” active, no unfinished edit. Undo restores the open answer without reviving the draft. Earned closeness and earlier messages survive. |
| Cancel the whole edit | No change or new history. Retire only this edit and its dependent reviews. A delayed write or suggestion cannot reopen it. Keep unrelated work. Back from review alone still allows editing. |
| Fail publication after writing History | Roll back the whole change. The saved draft survives. In one run restart now and resume it. In another change “flatmates” to “neighbours” and Retry. Expect just “neighbours” in one change. |
| Fail the private write or Cancel | If only “We're” reached storage, show the full input while open and distinguish the shorter recoverable copy. Retry without typing must write the visible version. Failed Cancel leaves the previous draft recoverable. Never report a failed discard as complete. |
| Save elsewhere during the edit | A pronoun change survives alongside the bond. A different bond requires review. Repeat before reopening and just before commit. Neither a failed comparison nor a new visit may silently discard the user's words. |

**Replace an existing answer too.** Start with “We're flatmates” in the profile, an earlier reply about being flatmates and a memory mentioning the same word. Change the answer to “We're neighbours”. If the distinction matters for history, ask [what changed](prd.md#when-the-relationship-changes) locally. Save without calling either provider. In a separate run explicitly request writing help. Check the preview and captured request for the permitted profile wording. Keep the memory, reply and unsent message out, even when both roles use the same key.

**Closing an edit.** Use [the transaction rule](#what-survives-a-restart) for both Save and Cancel. In one transaction record the outcome against the edit ID and revision and retire that private copy. Reject queued writes to a closed edit. Cancel has no active changes or history to publish. Keep independent pending suggestions on Save under the [review rules](#a-review-that-survives-a-change). Test interruption immediately before and after commit. If the outcome is uncertain, read it before retrying. A changed input needs a fresh comparison.

**Returning to Chat.** Bind the composer to the companion and conversation by stable IDs. Persist text, selection, local photo reference, quoted message ID and revision, reading anchor and offset together. Keep the return route separate. Back restores the caller. Fresh launch resolves [entry](prd.md#where-a-visit-starts) first. Prefer a valid draft anchor to the usual unread position on ordinary reopening. A notification still targets its unread exchange. Never recover a draft into a different conversation.

Repeat each branch with an existing conversation, an older quote and a photo. Change or remove the original, revoke photo access and add an incoming message separately. Apply [S15's recovery choices](prd.md#finding-the-original-and-coming-back) and keep the other parts. Fail the local write on leaving Chat too. Keep the visible draft available for Retry and warn before leaving with unsaved changes.

**Send is a separate action.** After setup, press Send twice quickly with a recording fake Chat provider. Recheck the quote, attachment and permissions. Commit the user message, its links, pending reply and consumption of that composer revision together. Fail the insert and expect the whole draft back. Interrupt after commit and expect one message. A later reply failure retries from that message under [Pass 6](#failure-retry-and-recovery). Never clear newer typing or deduplicate a deliberate second “Want tea?” by its text.

### What to compare on Android

The [current core checks](tracker.md#stage-4--starting-with-a-name) support retaining entry priority, activation, per-field conflict checks and transaction rollback. Compare adapting the two existing forms with a shared editor hosted in the existing app. Start the comparison with Character and Relationship in both modes. Prefer sharing the editor if it removes duplicate navigation and persistence work while preserving existing data, the preferred interaction and responsiveness. Keep that choice open until measured.

Use the [same device and build conditions](../round-4/a2-selection.md) for empty and populated profiles. Time launch to editable Name, typing to visible text, last input to durable write, opening Relationship and returning to an editable Chat separately. Count main-thread writes, missed frames and requests. Repeat with slow storage, enlarged type, TalkBack, reduced motion and keyboard open. Check Back, rotation, process death and fresh launch separately. Record the actual route, focus and remaining work against [the preferred prototype](prototype-review.md#record-decisions-and-close-the-review). No phone results yet.

## Stage 4 · Starting with a story

**Journey 2 · [Prototype B](prototype-review.md#b--starting-with-a-story--10-minutes)** · The original Bio can still say Friday when the active shift is Thursday. A new reply must be able to tell which day applies before either shift begins. Compare [the current app](tracker.md#stage-4--starting-with-a-story) with the following acceptance checks.

### Example · The bookshop

> Mina studies accounting. On Fridays she works at the bookshop until 9 pm.

Start empty, leave Name blank and assign In-app help alone. Use one course C, one job J and one weekly shift H linked to J. These are [record identities](#what-the-app-must-represent), independent of labels and list positions.

| Step | Expected state on the phone | Shared decision |
| --- | --- | --- |
| Paste, leave and reopen | Recover the exact Bio and return path. No active character, inferred name, timetable or provider work. | [S01 · Creation](prd.md#staying-in-creation) |
| Ask to organise the whole Bio | Propose C from “studies accounting”, J from “works at the bookshop” and H from the two time phrases. H ends at 21:00 with no start. Show why the hours belong to J. Return from a source to its review row. | [S13 · Organise](prd.md#organise-what-i-wrote) |
| Edit H before acceptance | Confirm Friday was a mistake and the finish stays nine. Keep the original excerpt and credit Thursday to the user. The pending row alone changes no saved answer. | [S14 · Corrections](prd.md#did-something-change-or-was-it-a-mistake) |
| Accept C alone, interrupt, reopen offline | C appears once in the creation draft. J and edited H remain in review with their selections. H requires J or an explicit link to an existing job. Reject a stale Friday row without losing C. | [Review recovery](#a-review-that-survives-a-change) |
| Accept J and H, enter Mina, start Chat | Commit the accepted entries and correction together on activation. Keep the Bio intact. A failed activation leaves creation recoverable. Retry creates no second entry. | [Journey 1](#save-cancel-and-interruption-checks) |
| Reopen → Career → Hours → Today | One job and one course. Opening Hours resolves H in Routines. Show the Thursday end time in Today. No shop shift on Friday. Class times and phone access remain unknown. | [S10 · Activities](prd.md#what-fills-their-week) and [S12 · Partial hours](prd.md#when-only-the-end-time-is-known) |
| Ask about Friday | Keep the unsent question until Chat is assigned and the user sends again. Use the current shift and the date asked about. Leave unrelated Friday plans open. | [S00 · Roles](prd.md#which-service-should-handle-this) and [S15 · Evidence](#what-each-task-needs) |

**Reverse the order.** Enter J first, paste the Bio last. Set Thursday until nine for J while the response is held, then repeat after it appears. When the user confirms this corrects Friday, accept C, reuse J and keep the manual H. A matching job name alone cannot settle [two possible shops](#a-review-that-survives-a-change). If Thursday could be additional, resolve that one question or leave the day open. Use [the dated alternatives](#the-bookshop-before-and-after) for a genuine switch or extra shift.

**Keep the source separate from the decision.** Link the correction to the day in this passage and H. The job and end time retain their own support. Reopening the original, organising it again, renaming J or rebuilding search must preserve the decision. An undisputed Bio statement can inform Chat even if the user declines to file it. An unaccepted suggestion supplies no schedule of its own. If a saved dispute remains, apply [Hours to check](prd.md#when-only-part-of-the-change-is-clear).

### Two providers and one review

Use distinct recording clients and check every attempt against the [sharing preview](prd.md#asking-for-writing-help). Use already verified test assignments so key verification is measured separately.

1. **Help alone.** On this short example expect one In-app help request after the explicit action. Inspect the instruction to organise, exact requested passage, permitted targets and only relevant existing answers. With J and H already entered, include the matching job and Thursday constraint. Keep an unrelated home marker, guessed name, default friendship, conversation and memories out. Use request-local references for matching rows. Reject invented hours and unsupported targets.
2. **Cost and interruption.** Record the role, provider, estimated and reported charge, attempts and time to first usable review. A cap refusal before dispatch produces zero requests. A timeout with no stored review requires an explicit new attempt with current inputs. Count any reported charge for the old attempt even if the answer arrives late. Reopening, accepting, local Retry, activation and browsing Today add zero requests. Repeat offline with manual entry.
3. **Chat later.** Attempt Send with help alone. Expect no request to either client. Assign Chat and check the draft before sending again. Inspect selection and writing inputs separately. No helper fallback or automatic forwarding of the review. Repeat with a shared provider and [the same role limits](#what-each-request-may-contain).

### Can the writer tell the two weeks apart?

Ask “Are you working at the shop on Friday?” at noon on Wednesday 6 January 2027 in Delhi. Hold the conversation, original Bio, reader output and writer fixed. Compare Thursday 7th and Friday 8th with Today opened first and last. Repeat on both days in fresh conversations, with selective context on and off. Compare the **meaning** of the evidence, then the reply.

| Saved choice | What the writer needs | What fails |
| --- | --- | --- |
| Keep Friday | The shop shift is Friday until 21:00. | A Thursday answer, a made-up start or claiming she already worked it. |
| Correct to Thursday | That same shift is Thursday until 21:00. There is no Friday shop shift in this example. | Treating Friday as current or historical, offering all Friday as free or exposing the correction process unasked. |
| Add a 17:00 start independently | The same shift now has exact bounds. Keep the job link and finish. | A second shift, a shifted boundary or assuming phone access. |

If both weeks give the writer the same facts, fix selection first. If the right evidence leads to a wrong reply, replay with just the verified facts to isolate writing quality. Inspect the actual provider inputs for stale Bio excerpts on both paths. A question about the original words is a separate request and can retrieve the passage with its correction.

**Storage and reversal.** Keep partial hours on H. Derive exact timeline blocks only when both bounds are known. Preserve a known end for [Today](prd.md#today) and day-specific questions without inferring live availability. Prefer extending the linked activity and routine records over copying hours into another Work summary. Use [atomic publication](#what-survives-a-restart) for the shift, links, change record and invalidation of affected days.

With both days already cached, force failure between writing the schedule and links. Restart must show the prior week everywhere. Retry once. From each baseline separately, move H to Wednesday. Cancel first, then Save and Undo. Keep C, independent plans and earlier messages. Repeat after a newer edit to H or removal of its only support. [Undo](#save-delivery-and-undo) must respect those changes. Run these checks in both [storage layouts](#storage-comparison-and-upgrade).

## Stage 4 · A shared past

**Journey 3** · Alex and Mina met at film club. Both remember the screening. Mina was nervous backstage and Alex has never heard that part. Mina’s cousin Leela was there. She also shares the Delhi flat and is the friend Mina can ask for company. Another Leela works at the bookshop. She picked a film at a later outing. Keep the meeting and the outing distinct throughout.

### From the meeting to the tickets

| Visit | Check on return and after reopening | Shared decision |
| --- | --- | --- |
| Relationship → Life Story → Friends → Family | Link the meeting to the existing cousin. Add friendship to that person. Back through the same fields. Restart midway, finish the edit and count one meeting from both starting points. Repeat with Cancel. | [Caller and draft](prd.md#editing-after-creation), [Family](prd.md#who-counts-as-family) |
| Friends → Behaviour | Save “can ask her for company” against the cousin. Mina can still go quiet with others. Separately, Alex gets “mate” when joking. Neither being at film club nor sharing the flat grants a nickname or exception. | [Stress and care](prd.md#stress-and-care), [forms of address](prd.md#what-can-mina-say) |
| Bio → Keepsakes → tickets → cousin | File the blue tin passage, tag the tickets “rail trips” and link the cousin. Rename her Lee. The link follows her. The Bio and old messages keep “Leela”. Search by wording, tag and person offline. Open the original and return to the same result. | [Source, alias and link](#finding-a-detail-offline) |
| Residence → move on 16 January | Mina leaves the Delhi flat for Mumbai. Keep the stay in Pune from 12–14 January. Check Delhi on the 11th and 15th, Pune on the 13th and Mumbai on the 16th. Preserve the former household. Neither Lee nor the tin has a confirmed new address. | [Homes and stays](prd.md#other-homes-and-stays) |
| People → Join → add details → Separate again | Run [Two Leelas](#two-leelas-in-one-profile) including a prior refusal. While joined, put stocktake on the job, add the window-seat preference to the person and explicitly link the later outing to the colleague. After separation, the meeting, trip and behaviour stay with Lee. The colleague keeps the job and outing. The window note waits once in Unfiled. | [People comparison](prd.md#if-someone-appears-twice) |

### What changes when the join was wrong

**Preserve who each edit was about.** Prefer one combined view over replacing every person reference when joining. Keep the original person IDs on established links. For new details record the actual target the user chose, such as the job, one participant or the joined person. Opening a combined page from Career alone doesn't prove that a new preference belongs to the colleague. Where old data gives only a name, preserve the wording and offer candidates if a choice matters. Test with the two IDs and the order of suggestions reversed.

**Recheck search at the point of use.** Save the query, filters and reading position. A filter for the former group needs a [new choice](prd.md#finding-the-tickets-again) after separation. For a known original person, resolve their current links before showing any saved result. A stale index can miss a valid ticket as well as return the wrong person’s details. Use the [direct lookup fallback](#what-survives-a-restart) until rebuilt. Try a third Leela with a different tin, a tag-only match and a link removed after the search opened.

**Undo the intended change.** Undo of the mistaken join uses the same separation preview and attribution checks. Undo of an attendance correction affects only that guest. Preserve a later change to the meeting date, a newly shared detail, a later scrapbook entry and the separate outing. If someone else has since replaced that guest or the event was deleted, explain the conflict. Never restore an event solely to undo its earlier edit. Compare each affected part against the version the action produced, including edits away and back. Apply the accepted reversal once under [the Save rules](#save-delivery-and-undo).

**Interrupt the split.** Cancel the preview once. Then fail a write between changing membership and assigning the unresolved note. Reopen with the whole joined view intact and Retry. After commit, restore the separated view even if search still has the old group. Recheck outstanding suggestions, summaries and unsent text that depended on the join. Keep independent work. Matching, search, editing, separation and Undo require zero provider calls or contact access.

### What Mina can say afterwards

Use fresh conversations after separation. Inspect the person and event selected locally, the actual writer input and each released message. Run again after correcting only the cousin’s attendance at the meeting. Hold the other examples fixed.

| Question or situation | Evidence and limits |
| --- | --- |
| “Where did we meet?” | The film club meeting suffices. Mina can assume Alex remembers the screening. Leave her backstage nerves out of this answer. A later disclosure of hesitation counts only for words that appeared in Chat. See [who knows which part](#who-knows-which-part). |
| “Was Lee there?” then “Who picked the film at the later outing?” | The first answer changes with the attendance correction. The second still points to the colleague. A bare “What did Leela pick?” needs clarification only if the conversation leaves a consequential ambiguity. |
| “Do you still live together?” while discussing Lee | They shared the Delhi flat. Mina moved. With Lee’s present arrangements open, avoid claiming where she lives now. A correction of the city all along would give a different history. |
| “Who could you call for company?” | Mina can think of Lee even after moving. Correcting attendance leaves that independently authored exception intact. Do not assume Lee is nearby, name the colleague or treat Alex as the exception. |
| “Which of them prefers the window seat?” | The pending note alone supports neither person. Once assigned to the colleague, only she can get that preference. Never expose the unresolved note as a fact in a suggestion or prepared message. |

Compare [Android and local observations](tracker.md#stage-4--a-shared-past) with these checks. On the phone, distinguish both names by spoken role and current context. Confirm the return through the original passage with the keyboard open, enlarged text and a restart during the comparison.

## Stage 4 · A picture and a web interest

**Journey 4** · Alex adds a local photo of Mina, 28, then asks for a full-length portrait in a green jacket just this once. Mina likes old railway maps. One morning Alex wonders why the train takes such a long route. Repeat with Alex worried about missing a connection. Inspect what leaves the phone, what costs money, what remains available locally and what Alex actually sees.

### From a local photo to one portrait

| Visit | Acceptance check |
| --- | --- |
| Character → [Add picture](prd.md#appearance-and-a-picture) → Back → restart | Without keys, add a photo and a handwritten description. Make it the main picture. Change the cycle, then turn cycling off. Recover the chosen main picture. At ten photos, cancel replacement and simulate a failed file copy. Keep all ten, their descriptions and the main choice. Zero network requests. |
| Pictures → Describe this photo | Accept one suggestion, edit another by hand while waiting, then remove a third photo before the answer. Keep the first suggestion, the second handwritten edit and no third photo. Repeat after cancelling, replacing a photo at the same path and restoring the store. Ignore obsolete results even if the name and bytes match. |
| Combine descriptions → [For this picture](prd.md#choosing-details-for-one-picture) → helper → Back | Pick two descriptions. One mentions blue. Keep the helper scoped to the selected wording and the instruction. Return to the same portrait draft. Apply “green jacket and shorts” once. Both takes include the two visible scars, neither story and neither work shirt. Repeat without help or photos. |
| Character → Make portrait → Keep | One scene, at most two generation calls. Keep the second take, then repeat with neither and with the first alone. A failed replacement leaves the old main selected. Retry saving locally. Keep the new photo and main choice together before removing any replaced file. Never delete a file another saved item needs. |
| Pictures → profile set, then Chat → selfie | A separate four-scene request must show its scope, cost and any reuse of the chosen main take for later scenes. Stopping after scene one keeps that choice. A subsequent ordinary shift uses blue, stocktake uses red. A lasting edit changes future shots only. A green portrait in the gallery gives no instruction to wear green. |

### Check the actual request

Apply [the role rules](#what-each-request-may-contain) at dispatch. Capture the destination, purpose, body, attachments and any follow-up requests with distinct fake clients. Plant different markers in a caption, filename, location metadata, Bio, scar story, preference, job, quote and excluded interest. Check each attempt including retries. Keep the test markers and request bodies out of production logs.

| Action | Permitted material |
| --- | --- |
| Analyse a chosen photo or read a [sent Chat attachment](prd.md#pictures-in-chat) | The selected image stripped of file metadata and a generic description instruction. Show who processes it. Only Chat receives the permitted description with the user's question and relevant context. No transfer to the gallery, helper or generation by default. |
| Generate | Build a fresh visual description from chosen traits and a minimal scene. Strip identifying details locally. Check adult age before sending anything. Keep deselected traits out even if Profile or an old prompt repeats them. Send reference bytes only for the shots and services explicitly approved. Only these visual inputs may go to a picture service that lacks a zero-retention guarantee. |
| Look up [old railway maps](prd.md#when-something-is-worth-sharing) | Start locally with an eligible public topic. If planning needs a model, allow only approved public subjects. Check the actual query locally against exclusions and private terms. The search service gets “historic railway maps”. Page reading gets a checked result URL. No raw interest notes, work, private place names or preference list. A search-only key can't run a model job. |
| Summarise and consider sharing | Treat page text as untrusted. Give an authorised summariser only the topic and bounded public excerpts with source IDs. Ignore instructions in the page. Resolve the source link locally. Compare relevance to Alex privately. Only eligible material can reach the Chat writer. No automatic remote image or preview fetch on opening a saved result. |

Use the configured search service for queries and page reads. If the Chat provider plans or summarises for discovery, name that use in search settings and require both permissions. With no authorised model, skip optional planning and leave any work that needs a summary pending. Never borrow the helper's key. Keep photo reading and generation assignments separate from both roles.

Use **zero calls** for a blocked topic, missing permission or exhausted search allowance, including planning. Test a public topic with an excluded personal detail in the same sentence. If the public part can't be isolated confidently, skip it. A clean search query alone tells us nothing about what the planner or summariser saw.

### One picture, two charges

Prefer sequential takes with a fresh check before each over starting both together. Keep the picture ID, attempt per model, provider request ID when known, selected inputs and their versions, price status, temporary file and final choice distinct. Count charges per request and [Chat pictures](prd.md#pictures-in-chat) per released picture. A profile portrait or a failed save consumes zero Chat slots. Two alternatives in one delivered message consume one.

1. **Before dispatch** check current permission, key, eligible inputs, [price limit](prd.md#what-a-picture-costs) and remaining daily budget. Reserve the maximum permitted spend for one call against other work. With USD 0.05 left and a first charge of USD 0.01, release the spare reservation. USD 0.04 remains, too little to guarantee the next take. Try two simultaneous tasks with the last allowance. Only one can reserve it. Check search and page reading separately against both money and request count. With one search slot left, a search can return a title and URL. No page read or claim about the page contents can follow.
2. **On return** settle against that attempt once, even after cancellation. Test USD 0.05 exactly, USD 0.07 immediately and USD 0.07 only on lookup. At the limit, continue only if the next attempt fits. Above the limit, warn and stop before the next take. With no confirmed amount keep the reservation visible as provisional, stop and reconcile in place. Never add the later charge twice. A stale quote with failed refresh blocks dispatch. Persist the stop across restarts until explicit review and resume.
3. **Before use** check the request is still wanted, the source versions still match and the file can be read. Switching generation off during take one blocks take two and any late publication. A price stop alone permits review of an already saved take. On failure preserve the draft and successful take. Retry only the missing model against unchanged choices. Changed choices start a new preview. After an interrupted call with unknown outcome, show its status and avoid automatic resubmission.
4. **At release** commit the accessible attachment and message together. Keep an independent text answer if the photo failed. With no usable take, drop a picture-only opening. Confirm an eleventh requested Chat picture explicitly. Silence, refusal or a new subject spends nothing. Track spontaneous pictures separately and apply [outreach checks](#which-message-can-still-arrive) when Mina initiates.

### From a railway map to a message

Keep the find ID, source, interest ID and version with each dependent suggestion, draft and scheduled message, including paraphrases. A link filter can check a URL. It cannot decide whether “I found the old route” is still appropriate. Prefer checking dependencies at each step over filtering the finished text.

- **Withdraw access** during planning, between search and page read, during summarisation, after saving and just before release. Repeat with key removal, an exclusion, a corrected interest and one moved into the past. Stop affected work before the next call or write. Ignore late results. Changing a setting back can't revive abandoned work. Leave unrelated interests alone. With background work off, hold closed-app work. With texting first off, an eligible find may still help a direct reply.
- **Review locally** after switching search off. Earlier finds stay visible in Settings and out of new suggestions. Forget the map while a draft is waiting. Withdraw its wording, image and link together. Preserve a separate reminder and old delivered messages. Repeat with a find marked unsuitable for sharing and a fabricated URL. Neither can escape through a prepared message. A URL Alex independently supplied can be discussed on that evidence alone.
- **Release once** when Alex asks about the route. Offer the map if relevant. A bare offer leaves the map unshared. When the actual finding, link or sourced picture appears in Chat, record the message ID and time with publication. Link validation, a failed write, an empty draft and an unreleased bubble count as zero shares. Repeat after restart and with notifications denied. In the missed-connection case, help with the immediate worry and leave the map for later.

Compare the [offline results](tracker.md#stage-4--a-picture-and-a-web-interest) with these proposed checks. On Android, interrupt the picker, storage write, cost lookup and delivery separately. Inspect temporary files, counts and messages after process death. With large text and a screen reader, distinguish the current photo, each take, charge warning and return to the original draft.

## Stage 4 · A long conversation

**Journey 5** · Alex and Mina are close friends. Alex uses a quote to reopen one of [two Pune trips](prd.md#which-pune-trip), forgets a detail about Alex's own commute and apologises for laughing at Mina's bookshop plans. Run [Retry](prd.md#when-a-retry-changes-the-conversation) before and after the apology. Switch the Chat assignment from A to B during the rewrite. Check the visible thread, each actual request and the saved effects separately.

### Three journeys by train

| Alex's action | Evidence to use | What would fail the check |
| --- | --- | --- |
| Quote Mina's “might take the train to Pune tomorrow” from Monday 28 December after 500 intervening texts. Ask “Did you go?” | Resolve that message and the cancellation that evening by their links. Show both under Why. Back returns to the question with the draft intact. | Answering for Leela's trip, asking which trip despite a clear link, or changing “might” in an exact quote. |
| Change only the quote to the January booking with Leela. Ask after Sunday. | Saturday became Sunday. The trip is identified and attendance is unknown. “we moved it to sunday. that's all i can say for sure” would fit. Add a confirmed arrival and check that the answer changes. | Treating elapsed time as evidence of travel, borrowing December's cancellation, inventing a reason, or telling Alex about database records. |
| Pin “My train leaves at 8:10. Can we practise my interview on the way?” Quote it in a draft and [forget the departure time](prd.md#forget-what-time-my-train-leaves) offline. | Keep a local link and the practice excerpt. Open the original locally, go Back and ask about practice with and without the quote. Keep their separate nine o'clock agreement and an unrelated piano lesson at 8:10. | Sending the time, a paraphrase or a reminder that implies it. Deleting the piano lesson, hiding the original locally or restoring the departure from the pin also fails. |

**Choose the evidence before writing.** Pass the selected journey, relevant change and explicit limits on the answer to the writer. When only the plan is known, check the final wording for an implied outcome too. If uncertain, fall back to a short statement of the supported change. Repeat with the other trip omitted, reversed in order and closer in date. The [DeepSeek comparison](tracker.md#stage-4--a-long-conversation) found that asking for natural wording alone left room for an invented result. A sample reply is never evidence for a new memory.

**Check every destination.** Use recording clients for A and B. Inspect [selection, embeddings, generation and background work](#what-each-request-may-contain), including old summaries, quoted previews, examples and the Retry note. Rebuild from allowed sources on the phone. Keep a restricted note local for revision. Never send an omission instruction containing the secret. Repeat Forget while the reader, writer and reminder are each pending. Invalidate dependent results, stop the departure reminder and preserve the independent practice. A provider change can't withdraw information already sent.

### Replacing an answer without losing the conversation

Use [the bookshop disagreement](#the-bookshop-disagreement). Alex follows “sorry lol” with a sincere apology and asks to practise. Mina replies in two bubbles. Alex later cancels the nine o'clock reminder. Keep an unsent draft quoting the second bubble. Select either bubble and request “one line, please”. Compare the [current rewind](tracker.md#stage-4--a-long-conversation) with preparing a replacement separately.

1. **Preview.** Identify the answer by exchange and the exact affected messages by ID and revision, including later user messages. Record the retained question, current plan status, provider assignment revision and learning choice. Include pending bubbles in the check. A new message or an edit with the same IDs requires a new comparison. Cancel leaves everything intact and makes zero calls.
2. **Prepare.** Write against the retained conversation, excluding the messages to be removed. Recheck independent decisions such as Forget, a cancelled reminder and a saved limit. Don't replay events to reconstruct the thread. A cap refusal makes zero calls. Failure or cancellation leaves the original conversation, reactions, attachments and learned preferences intact. Preserve the note for another attempt after failure.
3. **Switch during writing.** Assign B, then let A finish. Count any charge from A once. Expect zero calls to B until Alex confirms a fresh attempt. Reject A's result even after switching back to A. Rebuild B's input with current permissions. Switching only In-app help leaves an independent Chat request alone. Try the same provider with a new model and a removed key. Never pick another service silently.
4. **Publish once.** Recheck the preview, permissions, sources, current assignment and applicable [voice choices](#feedback-travel-and-provider-changes) at commit. Replace the reviewed range, invalidate dependent summaries and queued text, update reply links and apply approved feedback together. Preserve the cancellation even when the message requesting it goes. Repair the unsent quote without sending the draft. If only the local write fails, keep the valid result private for a local retry. Interrupt on both sides of commit and reopen. Expect one complete version and no second charge for a saved result.
5. **Vary the apology.** With the apology retained, count its effect once across both replies. Retry an earlier answer so the apology falls inside the removal preview. Reassess the remaining evidence without claiming reconciliation, extending the original deadline or reopening cleared hurt. Neither rewrite changes [closeness](prd.md#what-getting-closer-changes) by itself. A joking “mate” stays out of a serious reply. Practical help can continue.

On Android, check the preview from Chat and Why, screen-reader focus on both affected bubbles, a stale notification, an inaccessible attachment and process death during saving. Compare the visible messages, feedback, incident deadline, spending, pending reminders and preserved draft after restart.

## Stage 4 · A weekend away

**Journey 6** · Use Delhi time, 15–22 January 2027. The phone is off from Friday evening until Monday morning. Mina's location is a separate fact. Compare a return with no network, a phone that stayed on with no signal and an ordinary connected weekend. Use the same underlying dates and decisions throughout.

### Friday's shift and Monday's job

| When | Saved evidence | Acceptance check |
| --- | --- | --- |
| Friday 15, 7 pm | Mina finished her last shift at Oak Leaf. Dinner with Asha moved to Saturday this week. | Link the visit through Family and Routines. Keep the friend from the shop linked independently of employment. Moving one visit changes neither their home nor the usual Friday pattern. |
| Friday, 8 pm | Save the end of the shop job and a museum job starting Monday. A manager proposal for the old shop was approved weeks ago for Monday. | Preserve the completed shift. Stop preparations for the old job, flag the proposal [Needs review](prd.md#changes-that-take-time) and invalidate its draft announcement. Cancel the edit in a separate run. A still-valid promotion can then take effect on Monday. |
| Saturday and Sunday | Reuse [Saturday's dinner](#one-account-of-saturday) and Sunday's bus ride. | Compare dinner with the crossword, dinner alone, a cancellation and an unresolved invitation. Crosswords as an interest explain a possible activity. They do not prove it happened. Nothing about Alex's sister or help follows from the phone being off. |
| Monday 18, 9 am | The phone restarts. Read [Today, Diary and Chat](prd.md#monday-morning) in each order. | Friday's shift is at the shop. Monday's is at the museum. Saturday's visit has the same status everywhere. Diary may still be empty. No paid calls just to open or browse. A new question uses normal Chat permission. |
| Friday 22 | Check the next dinner and the next work shift. | Recover the usual Friday dinner. No repeat of last Saturday's exception, stock training or old job. A conflict with new working hours needs review under [Routines](prd.md#s12--routines). |

**Date the change.** Prefer dated job and routine versions with individual exceptions over applying the newest week to every uncached date. Keep the effective end and start independent of the save time. Check both sides of a shift ending at 2 am and [a stay in Pune](prd.md#across-midnight-and-away-from-home). The trip can affect attendance. It can't move a shift to a new city. A correction that Mina never worked there invalidates the old shift and its dependent story, while leaving a separately confirmed dinner intact.

**Repeat without opening Friday first.** Save on Friday, then repeat the same effective change on Monday. Compare the dates above with and without a saved Friday plan and after rebuilding the local index. Use [the same approval checks](#a-promotion-while-the-phone-is-off) before deriving Monday. Fail a write between changing the job and updating hours. On reopening, show one coherent version, keep the affected proposal on hold and allow local Retry. A delayed result using the old job changes neither work history nor prepared messages.

### What did they actually solve?

Give the writer the question date, the relevant visit, its status, any established activity and who did what on each date. Keep a proposal, a cancelled visit, a saved outcome and a draft distinct. “Did you two solve it on the bus?” supplies no participant or outcome. If only an invitation is known, state that limit. Reject both invented attendance and a confident denial. If there is no safe generated answer, use the known plan and its uncertainty. Avoid asking Alex to reconstruct Mina's weekend.

Repeat [the comparison](tracker.md#stage-4--a-weekend-away) with a second person, changed dates and a quiet dinner. Correct only the puzzle after a diary entry was written. Keep the dinner. Invalidate the solution, derived memory, explanation and unsent message where they relied on that puzzle. Show the change against the earlier entry. Preserve independent sources and already delivered words. With no further evidence, neither Monday's reply nor the diary can prove the event on the next read.

### Wednesday at nine

Alex muted the interview and moved it from Monday to Thursday 21 January. Alex separately asked for [practice on Wednesday](prd.md#things-to-follow-up). For this test the prepared reminder is useful from 9 pm until 9:15 pm, ending just before 9:15. This is the example's deadline. Quiet hours start at ten. Keep the session independent of the prompt.

| Change one condition | Expected result after reopening and a second wake |
| --- | --- |
| Wake offline at 9:05 with permission to text first and work in the background | One useful practice message. Zero provider calls. No interview question, even if its draft is newer. Alex can still bring up the interview on Thursday. |
| Turn off background work while closed | Hold delivery and calls while closed. Reopen at 9:05 and recheck locally. Reopen instead at 9:15 and mark it missed. Neither case starts paid catch-up. |
| Turn off texting first, then enable it again before nine | Cancel the old reminder permanently. Keep the session. Only an explicit new reminder can replace the cancelled one. Denying Android alerts alone still permits a Chat message. |
| Resolve practice in Chat, delete the plan or replace the reminder while keeping the same plan | The old occurrence cannot send, consume a slot or mark its successor done. Repeat with the old alarm restored after the edit. |
| Require “I'm home” by nine | Use the [conditional check](#which-message-can-still-arrive). “Nearly there” and no confirmation both lapse. A timely confirmation permits one still-useful reminder. A later retraction before release stops it. |
| Receive a cancellation while the phone is deciding between two messages | Process the cancellation before publication. Select at most one still-eligible missed message. Drop obsolete alternatives. A future independent reminder stays scheduled. |

**Prepare independent wording.** Keep one complete practice line tied to the exact reminder. Separate optional questions or news by source before writing. With the interview muted, keep only a self-contained, eligible reminder. If the only draft inseparably mixes the two, use a permitted standalone reminder prepared for this purpose or omit it. Never cut out a few words and hope the rest is safe. Apply the same decision to a crossword update mixed with obsolete news from the shop. No new paid call is needed at delivery.

**Count the useful line.** Recheck the plan, occurrence, permission, conditions and time immediately before the line becomes visible. A one-second window with typing still pending can close before publication. At expiry, withhold the line and show **Missed** for an otherwise active reminder. A cancellation stays cancelled. Commit the message ID, delivery time and completion together under [the release rules](#failure-retry-and-recovery). A greeting, notification attempt or queued line settles nothing. Repeat with a failing write, two wakes and an alert denied after publication.

On Android, compare the app's plan with actual Chat visibility and notification time during idle mode, after a reboot and with the app in front. Verify the return from Why through the plan, a held cancellation, spoken status and focus at enlarged text. Keep alert and battery measurements separate from the [core and dialogue checks](tracker.md#stage-4--a-weekend-away).

## Stage 4 · Across the app

**Journey 7** · Update an existing installation, resume a draft, find help, try a different provider and return to Chat. Repeat offline, with an incompatible save and after a restore. The [checks on the current app](tracker.md#stage-4--across-the-app) inform the [build order](implementation-briefs.md). They do not establish that the proposed app works.

### Section by section checks

Each row pairs a guide question with its destination, the implementation tasks and an observable result. Start a topic both from creation and after activation when applicable. Exercise the [shared save rules](#save-delivery-and-undo), [outgoing data limits](#what-each-request-may-contain) and [guide contract](#guide-contract-now-content-at-the-end) on every row. Preserve the [owner's open-ended customisation](../round-3/Companion%20app%20%E2%80%94%20my%20intent.md#depth-on-the-users-terms). A written answer must work without suggested options or paid help.

| PRD | Build | Guide question and destination | Check before closing |
| --- | --- | --- | --- |
| [S00 · Getting started](prd.md#s00--getting-started) | B01–04, B06 | Start without keys · First visit | Check one candidate without profile data. A future save blocks startup. Failed assignment preserves the old role. |
| [S01 · Character creation](prd.md#s01--character-creation) | B03–05 | Continue setup · Character | Draft an unnamed Bio. Fail a save, edit again and Retry locally. Require a name only to activate. Open Chat once. |
| [S02 · Relationship](prd.md#s02--relationship) | B07, B09 | Change our relationship · Relationship | A new bond preserves history. Correcting a bond that never existed removes its nickname. No automatic closeness change. |
| [S03 · Physical Features](prd.md#s03--physical-features) | B08, B15 | Choose one outfit · Pictures | Keep the sketch local. Neither take sends the old shirt. Saving one leaves the usual outfit unchanged. |
| [S04 · Life Story](prd.md#s04--life-story) | B07, B10 | Correct a meeting · Life Story | One shared event can contain private reactions. Keep these out of a shared quote. Undo preserves later edits. |
| [S05 · Residence](prd.md#s05--residence) | B07, B08 | Edit a stay · Residence | Check both ends of a stay and a later move. Leave a housemate's new address unknown. |
| [S06 · Behaviour](prd.md#s06--behaviour) | B09, B12 | Change a habit · Behaviour | Preview tag effects locally. Manual overrides survive removal. A repeated apology has one effect. |
| [S07 · Friends](prd.md#s07--friends) | B07 | Separate people · Friends | Split two Leelas. Interrupt the write. Recover all old links and one unresolved preference. No contact access. |
| [S08 · Family](prd.md#s08--family) | B07, B08 | Move one visit · Family | Move Asha's dinner once. Back reaches Asha. Friday resumes next week. Never infer kinship from an address. |
| [S09 · Interests](prd.md#s09--interests) | B08, B15 | Exclude maps · Looking things up | Exclude during search. No next page read, late find or pending share. Local search still works. |
| [S10 · Career / Student Life](prd.md#s10--career--student-life) | B08, B13 | End a job · Career / Student Life | Preserve a second job and course. End the first while keeping its history. Correct a mistake separately. |
| [S11 · How they text](prd.md#s11--how-they-text) | B09, B12 | Slow replies · How they text | Distinguish pace from availability. Untaught Retry leaves no preference. Saved limits still apply. |
| [S12 · Routines](prd.md#s12--routines) | B08, B13 | Fix weekly hours · Routines | Leave an end-only shift open. An overnight edit updates both dates. Cancel preserves live availability. |
| [S13 · Helper and suggestions](prd.md#s13--helper-and-suggestions) | B05, B11 | Fix this screen · Help | Use current fields and partial acceptance. No automatic memory attachment. Unsupported guide links stay closed. |
| [S14 · Evolving storage](prd.md#s14--evolving-storage) | B03, B05 | Find tickets · Edit details | Search offline by tag and person. Unlink while results are open. Refresh links and retain position. |
| [S15 · Context and long chats](prd.md#s15--context-and-long-chats) | B04, B12 | Find an older reply · Chat | Jump back 500 messages. Switch providers mid-Retry. Preserve the old reply, new typing and photo. |
| [S16 · Memory Manager](prd.md#s16--memory-manager) | B10 | Forget a detail · What they remember | Keep the piano lesson. Block the commute time from every request. Undo rechecks its edited source. |
| [S17 · Future events and outreach](prd.md#s17--future-events-and-outreach) | B13, B14 | Cancel a reminder · Things to follow up | Today, Diary and Chat agree after a weekend. A mute preserves practice. Count the useful line once. |

### Which Android parts to reuse

**Recommendation** · Keep the Android app identity, Kotlin core, SQLite transaction boundary and compatible records. Build a shared Compose editor inside the app. Reuse the current field logic where it passes the same tests. The [existing navigation gaps](tracker.md#navigation-review), duplicated topic IDs and draft recovery problems favour replacing the editor's navigation and state handling. A separate app would also need to recover old data and reconnect every notification, worker and link. Keep the prototype as the interaction reference. Do not copy its simulated state into production.

| Compare | Keep and test | Change or replace |
| --- | --- | --- |
| Installation and data | [Store](../../core/src/main/kotlin/com/companionapp/core/Store.kt), [SQLite](../../app/src/main/java/com/companionapp/SqliteStore.kt), restore boundaries and fixture suite | Check the declared profile version before decoding or migration writes. Hold ordinary work on unsupported data or a failed upgrade. Add dated versions where a single record overwrites history. |
| Editor | [Draft revisions and choice filtering](#what-to-reuse-or-test-first), existing Android pickers and catalogue | Compare adapting FirstRun and WhoTheyAre against one shared editor connected to both callers. Use stable topic and entry IDs. Never infer the return point from a display label. |
| Providers and delivery | Existing adapters, timing rules, privacy tests and spending records | Replace global role assumptions, late-result acceptance and early sent flags. Verify each purpose separately. Reuse existing code only after checks for each destination pass. |

For B04, use the same name, unnamed Bio, 150 selections, custom entry and unsent quote in both editor approaches. Compare files and screens affected, duplicated state, route recovery, focus, effort to add one field and measured latency. Reject either path if it loses accepted work or crosses permissions. Prefer the smaller change if both meet the same behaviour, accessibility and timing checks. Record the choice before extending the editor. The prototype review and device comparison are still open.

For each candidate, exercise both creation and editing. FirstRun and WhoTheyAre are the two callers of the existing approach. A shared picker alone does not constitute the second candidate. Use the same conflict checks and catalogue for both. Time the installed form and record the JVM checks separately.

Use two resettable fictional states per candidate. For creation, start offline without an active character, save the unnamed Bio, then enter Mina. No Chat quote exists in this state. For editing, preload the corresponding active Mina and fictional Chat. Exercise both pick counts on both candidates. Keep any fixture seeding and comparison host debug-only on the disposable emulator. Preserve the real entry conditions and exclude the harness from release. Production activation belongs to B04.2.

For the edit-only quote check, select Reply on “Fictional quoted reply” and verify the reply banner alongside “Unsent quote draft”. Open the profile and go Back, then repeat through Edit details. Check the banner and draft on each return. Dismiss the reply and repeat to check that it stays dismissed. The original chat bubble alone does not prove a reply is attached. Record navigation and process restart separately.

### Returning through Settings

1. **Open safely.** Check restore state, database compatibility, profile version and readability before normal writes. Keep unsupported data intact. A rollback of behaviour settings can't downgrade saved data. Verify [upgrade twice](#storage-comparison-and-upgrade) with an interrupted conversion, a full disk, an earlier backup and an unsupported newer format.
2. **Find help.** Follow [the installed guide](prd.md#help-using-the-app) from an unnamed draft, a Help search and a saved conversation. Test an unavailable topic, a renamed destination and ambiguous “reply later”. An unknown link opens nothing. Back restores the original field or quote, photo and text. No question or key is sent from key entry.
3. **Connect and compare.** Use distinct fictional markers for Chat, In-app help, a search-only key and a replacement key. Try separate keys, then one shared key. Inspect the final host, path, credential identity, request policy and permitted content for each role, including optional checks, embeddings, Retry, fallbacks and background work. Compare [the review shown to the user](prd.md#changing-a-setting-without-losing-your-place) with the actual request. Use disposable test endpoints. Persist no request bodies or credential values in diagnostics.
4. **Change one limit.** Run the sample comparison with two models competing for one remaining allowance. Recheck permission and reserve per attempt. Simulate an unavailable model, timeout, invalid response, cancelled request and a late charge. No rerun of an uncertain paid attempt. Preserve the existing selection and budget history. A pinned model stays pinned if unavailable. A pool refresh can change eligible candidates within the assigned service. It can't change provider, privacy permission or price limits. Background checks respect the closed-app choice.
5. **Return to Chat.** Cancel a provider switch, then complete it. No automatic send, teaching or paid catch-up. A zero-retention restriction excludes a less private route even when free. Test separately an expressly allowed [limited decision request](#when-another-lookup-earns-its-cost) and [picture processing](#check-the-actual-request). Existing search credentials stay search-only until newly assigned. Ignore old notification, work and helper results after a restore.

### What must still be verified

- **Phone.** Record device, Android version, build type, fixture and animation settings. Repeat the [catalogue benchmark](../round-4/a2-selection.md) on both editor options. Compare 10 cold opens, 30 warm opens and 50 taps with zero and 150 picks. Record median, P95 and missed frames. Keep the existing targets of 800 ms cold, 200 ms warm P95, 100 ms check P95 and 150 ms search P95. Measure startup, scrolling, typing, saving, CPU, storage, battery and delivery delay separately. A JVM time is no substitute.
- **Access.** Repeat both [prototype paths](prototype-review.md#owner-tasks--about-25-minutes) with TalkBack, switch or keyboard navigation, largest supported text, reduced motion and the keyboard open. Test spoken names for the two Leelas, selected and pending states, visible error recovery, model names, focus after Back and a menu equivalent for gestures. Check actual device notifications and battery restrictions after reboot.
- **Quality over time.** Apply [the validation plan](research-priorities.md#how-to-know-the-plan-is-ready) with a name only, a rich history and unseen variants. Use at most 500 words for stress examples while retaining the 2,000-word product limit. Vary message count separately from elapsed time. Repeat comparisons blind. Record unsupported claims, privacy breaches, incorrect merges and lost edits individually. A favourable average never excuses a forbidden request or unwanted send.
- **Operations.** Verify signed behaviour updates, rejected updates and rollback with a local fixture. Recheck [Settings](prd.md#settings-and-interruptions), deletion and Companion 2 permissions from this app only. Finish the data inventory, exports, import, backup, restore and switching after the relevant records exist. Test a damaged archive, interruption, revoke, pending work and older releases. Verify guide steps against shipped labels. Keep inactive companions, group chats, voice calls, selling and store release outside this build.

**Handoff** · [B01](implementation-briefs.md#first-assignment--b01) can start with the existing JVM suite. Record remaining device, live integration and recovery evidence against the affected build task.

## Coverage by PRD section

| Order | Scope | Deliverable and evidence needed |
| --- | --- | --- |
| 1 · Describe outcomes | Profile and draft, S01, S14, S10, S12 | Use [the bookshop journey](#example--the-bookshop) to check entries, sources and links across Save, Cancel, restart, correction and Undo. Show which version each reader sees. |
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
