# Companion · Which decisions need research?

[Intent](../round-3/Companion%20app%20%E2%80%94%20my%20intent.md) · [Working PRD](prd.md) · [Depth priorities](technical-planning.md#where-we-need-more-depth) · [Tracker](tracker.md)

**Planning assessment, 22 December 2026.** The PRD has enough detail to ask precise questions. The next refinement passes are for a later session. This is a targeted review of methods, earlier work and failure cases. No architecture, library or model has been selected.

## The main finding

Start before retrieval. If Mina hears “I never worked there” and stores it as reinforcement of “I work there”, a perfect search will return the wrong answer with great confidence. If the right answer is retrieved, she can still mention something private, remind someone about a cancelled plan or talk like a stranger. Evaluate each decision separately.

Follow a detail from **what was written → what it means → what changes → how it can be found → what this task may use → what Mina actually does → what happens when it is corrected**. Reuse one history across the whole chain. Keep a separate test for what the user should see in the editor.

The [earlier comparison](../research/complexity-comparison.md) surveyed companion apps, memory and simulated lives. The [decision review](../research/decision-algorithms.md) already compared rules, scoring, planning and model assistance. Reuse those options. Its questions about variety, emotional state and what the writer needs remain open. Another broad feature survey is unlikely to resolve them.

## What the existing app tells us

| Evidence | Design implication |
| --- | --- |
| [Recall](../../core/src/main/kotlin/com/companionapp/core/Recall.kt) already combines keyword and meaning matches with importance and recency. It also adds some unmatched pins. [Profile context](../../core/src/main/kotlin/com/companionapp/core/SelectiveContext.kt) includes pinned and never-forget memories among potential corrections. | Keep finding, preserving, verifying and volunteering a memory as separate decisions. An old pinned guess can matter deeply and still be wrong. |
| The [capture](../../core/src/main/kotlin/com/companionapp/core/MemoryKeeper.kt#L148) and [summary](../../core/src/main/kotlin/com/companionapp/core/MemoryKeeper.kt#L417) paths can include matching forgotten text in instructions to omit it. | This conflicts with [S16](prd.md#s16--memory-manager). Inspect inputs to every service and rebuild derived material from allowed sources. A clean final reply alone cannot pass this check. This is a source finding, with no claim about an actual transmission. |
| The [S13–S16 reviews](tracker.md#s13--helper-and-suggestions) found a missing final Bio correction, a job treated as empty, custom entries absent from combined facts, ambiguous memory lookup and Undo restoring outdated evidence. | Test write, read and correction together. A saved custom field has to reach its appropriate uses. A removed fact must stop reaching them. |
| The [earlier checks](tracker.md#reminders-for-later-passes) and [screen comparisons](tracker.md#screen-review) include a late apology extending hurt, a moved interview still showing a check-in and a promotion overwriting a newer job. | Time, eligibility and dependency checks recur outside memory. Re-evaluate at the moment a decision takes effect. |

### Small local check

Used the existing compiled core library and the [configured threshold](../../behaviour/settings/memory.json) of 0.75. For each pair, passed the first sentence as a synthetic fact and the second as another fact to [isDuplicate](../../core/src/main/kotlin/com/companionapp/core/MemoryKeeper.kt#L741). The [overlap measure](../../core/src/main/kotlin/com/companionapp/core/Recall.kt#L39) counts shared words relative to the smaller word set.

| Existing wording | Incoming wording | Overlap | Duplicate? |
| --- | --- | ---: | --- |
| Mina works at the bookshop | Mina works at the bookshop | 1.00 | Yes |
| Mina works at the bookshop | Mina never worked at the bookshop | 1.00 | Yes |
| Mina works at the bookshop on Friday | Mina works at the bookshop on Thursday | 0.75 | Yes |
| Mina works at the bookshop | Mina studies accounting | 0.33 | No |
| Leela likes surprises | Leela does not like surprises | 1.00 | Yes |
| Leela is my sister | Asha is my sister | 0.50 | No |
| I commute by train | I take the railway to work | 0.00 | No |

This isolates one function. A model could classify a correction separately before it reaches this branch. If a statement reaches the [add path](../../core/src/main/kotlin/com/companionapp/core/MemoryKeeper.kt#L210) and matches, the existing memory can be strengthened. Increasing the threshold cannot distinguish the exact repeat from the two reversals above. A new weekday could also mean a second shift. Treat similarity as a reason to compare the claims.

## Recommended order for later passes

Start each pass with the relevant PRD cases, code and earlier findings. Research alternatives when the answer changes a design decision. State what would disprove the preferred option. End with a short decision, evidence, remaining uncertainty, affected sections and tests. Keep product behaviour in the PRD and implementation choices in the technical plan.

### 1. Meaning, sources and change over time

**Research before deciding how to store anything.** Investigate how systems preserve sources, handle contradictory statements and distinguish when something was true from when it became known. [W3C PROV](https://www.w3.org/TR/prov-dm/) gives useful distinctions between quotation, revision and derivation. [Zep](https://arxiv.org/abs/2501.13956) is an example of a time-aware graph. Its authors' enterprise evaluation cannot choose the storage engine for a single Android phone.

**Refine the product rules.** Distinguish an authored fact, a user's report, a guess, a possibility, a commitment, a simulated event and a piece of generated writing. Track who knows what. The author may specify why Mina dislikes surprises. Mina can act on it without assuming the user has heard that story. A diary generated from a reply cannot become independent proof of that reply.

**First handoff.** Work through the bookshop and Keepsakes cases across S01, S04, S10, S12–S17. Compare repeating the fact, adding a second job, changing jobs, correcting a mistake, making a one-week exception and leaving the ambiguity unresolved. Include a changed source and an independently supported detail. Show what the editor, Chat, Today, helper and a pending message know before and after each change. Produce a decision table before proposing a database schema.

### 2. Memory formation, consolidation and forgetting

**Research first.** Compare retaining original exchanges, recording small supported claims, grouping related events and periodically summarising them. Study how inference grows more certain in repeated summaries and how to remove dependent information. [LongMemEval](https://arxiv.org/abs/2410.10813) separates recall, reasoning over sessions and dates, updates and knowing when to abstain. A [study of residual information after deletion](https://arxiv.org/abs/2606.10062) motivates looking for copies across derived records. Its results are specific to its test systems.

**Decide separately** how credible an assertion is, how easily Mina remembers it, whether she can use it and whether she should mention it. Natural fading can make her unsure. An explicit Forget request excludes use. A correction changes the account. A mute affects contact. A pin affects priority. None of these by itself turns an inference into a confirmed fact.

**Compare on the same history.** Repeatedly paraphrase a tentative preference, then correct its source. Forget only the 8:10 departure while retaining interview practice. Check original messages retained for local viewing, search, embeddings, summaries, plans, diary, prompts, queued work, exports and later restore. Define what each may retain or reveal. Try Undo after the source changes, then permission to learn again with and without fresh evidence. Test the case where an independent source still supports part of a mixed memory.

### 3. Custom fields, tagging and physical storage

**Research narrowly.** Borrow the distinction between alternate names, broader concepts and related topics from [SKOS](https://www.w3.org/TR/skos-reference/). Compare user tags, suggested tags and exact links to people, events or entries. Keep an editable setting separate from a descriptive label. A formal taxonomy for every imaginable answer would work against free entry.

**Refine with examples.** Two people can share a name. One person can be both family and a colleague. A user can decline to connect two records, merge them later and split them again. A travel tag helps find a ticket. It never proves a trip happened. A tag like “quiet texter” can suggest changing a setting, with S06's explicit approval and manual override.

**Measure before choosing storage.** Compare the owner's linked Markdown and indexes, structured local records with searchable text and links, and a combination if it solves a demonstrated problem. Use identical data, queries and edits. Test aliases, unfiled prose, old names, offline search, failed writes, rebuilding indexes, upgrade and recovery, storage size and phone latency as history grows. A graph of relationships can be represented in several formats. Require a concrete benefit before adopting an additional database or keeping two editable copies.

### 4. Retrieval and dynamic context

**Research and compare.** [LongMemEval](https://arxiv.org/abs/2410.10813) varies the units indexed and uses time in queries. [LoCoMo](https://aclanthology.org/2024.acl-long.747/) tests long conversations with events and images. [Lost in the Middle](https://aclanthology.org/2024.tacl-1.9/) motivates varying evidence position on the actual models. [OP-Bench](https://arxiv.org/abs/2601.13722) gives a way to examine irrelevant personalisation, repetition and excessive agreement. These are starting points for tests. They do not establish the best prompt length or model for Companion.

**Use the same histories and budget.** Start with the existing hybrid search. Compare exact links and dates first, then keyword search, meaning-based search, following related facts and optional model ranking. Add one method at a time. Record which steps recover missed evidence and which add noise, cost or delay. Try no network, a full profile and a long quiet spell as well as a long chat.

**Choose evidence by task.** A quote needs the source. “Did we agree?” needs both sides and later changes. A weekend plan needs current commitments. A character suggestion needs unpublished edits. A reply must use the active profile. A guide answer needs no personal history. Test when to use evidence quietly, mention it, ask a question or leave it out. Never let a smaller context budget remove a correction while preserving the claim it overturns.

### 5. Personality, relationship and emotional continuity

**Research selectively.** The [situational theory of personality](https://pubmed.ncbi.nlm.nih.gov/7740090/) offers a useful question about predictable differences across circumstances. [REMP](https://aclanthology.org/2026.findings-emnlp.602/) uses events over long dialogues to probe personality, memory, emotion and relationships. Both suggest useful tests. Neither establishes an ideal personality scale, recovery time or relationship progression for this app.

**Refine the rules and compare actual behaviour.** Keep the same event and change one circumstance. Mina usually solves problems, listens first with this user, asks Leela for help and withdraws when the problem is her own. Compare a one-time request with a standing preference, a partner with a confidant at equal closeness, genuine repair with elapsed time, and a tired day with lasting change. Check initiative, questions, timing, disagreement, what she volunteers and what she leaves unsaid. A recognisable writing style alone is insufficient.

**Check customisation in both directions.** Change a single habit and identify the situations that should change and those that should stay stable. Test two very different characters on the same events, then the same character weeks later. Vary the language model without rewriting the character. Judge recognisability, plausible variation and unwanted drift separately. Engagement time and reply counts are poor measures of the owner's goal.

### 6. Life, commitments and outreach

**Research selectively.** [Generative Agents](https://arxiv.org/abs/2304.03442) separates observation, planning and reflection. [PM-Bench](https://arxiv.org/abs/2607.12385) tests carrying an intention forward until a future cue. Explore when to simulate events in advance and when to work out ordinary events later. Aim for continuity of behaviour without requiring a detailed world simulation.

**Specify and replay.** Distinguish a possible outing, a booked plan, a promise, a completed event and a message about it. Use a controllable clock across midnight, travel, no signal, a powered-off weekend, a cancelled event and an overdue approval. Compare the diary, Chat, Today and a pending message in different reading orders. A generated draft cannot prove something happened. Mina's ordinary life can progress. The app cannot invent the outcome of the user's interview.

### 7. Whole-app reconciliation

**Refinement can lead** on screen flow, optional depth, save and undo, explicit permissions, tag approvals, field and screen review, missing keys, guide navigation and what the user can change. Compare the preferred prototype on a phone. Research cannot choose those preferences for the owner.

**Focused checks still matter.** Verify current provider policies, pricing, image support and Android scheduling constraints against primary documentation when specifying the integrations. Compare real behaviour on the device and with approved fictional model requests. Cover text, photos, search, alert timing, voice limits, retry feedback, generated pictures, app help, data migration and recovery. An interest may justify offering news without giving permission to search. A one-picture outfit must not alter subsequent portraits.

## How to know the plan is ready

1. **Cover the whole PRD.** Map S00–S17 and the intent commitments to a process, affected screens, information allowed, failure behaviour and a check. Respect previously deferred items. Track guide, import, backup and restore through final verification. Keep inactive-companion behaviour out until reopened by the owner.
2. **Create shared fictional histories before comparing methods.** Include a name-only character, a rich profile with unusual custom details and several distinct relationships. Vary elapsed time separately from message count. Use the agreed Bio ceiling of 2,000 words and at most 500 words in stress examples. Reserve unseen variants to catch rules written around Mina.
3. **Check each stage.** Record what was learned, what was found, what was sent, what was said or done and what changed afterwards. If a reply is wrong, repeat with the correct evidence supplied directly. This helps distinguish a retrieval failure from a writing or decision failure.
4. **Separate exact requirements from quality judgements.** Any known forbidden disclosure, unwanted send, loss of accepted data or resurrection of an excluded fact fails that case. Count missed corrections, false merges, unsupported claims, missing evidence and unnecessary mentions separately. Compare plausible behaviour and style through blind side-by-side examples and longitudinal review. Record disagreements and alternatives.
5. **Compare fairly.** Keep history, task and writer fixed when testing retrieval. Keep evidence fixed when testing writers. Repeat variable outputs, include an ordinary baseline and compare time, cost, storage, battery and offline behaviour. A simulated month tests consistency. Only use over time can reveal how repetition or pacing feels.
6. **Finish the plan before treating an implementation as complete.** Resolve conflicts across passes, document uncertainty and choose the least complicated approach that meets the full requirements. Internal trials can answer design questions. The bookshop example alone cannot establish readiness for release.
