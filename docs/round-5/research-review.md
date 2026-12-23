# Companion · Research synthesis

[Ordinary answers](#seven-ordinary-answers) · [Refinement plan](technical-planning.md#refinement-order) · [Working PRD](prd.md) · [Tracker](tracker.md)

**Conclusion** · The five reports and seven ordinary answers give us enough to start refinement. Close this research round. Start with how a new statement changes existing information and who can use it. Carry the open questions about performance and model quality into targeted checks later. No additional report or distillation is needed now.

## Evidence and scope

I checked the summaries, relevant sections, examples and overlapping citations in the five PDFs below. Page numbers identify PDF pages. These are local links to the owner's originals. This review assesses coverage and design implications. It does not independently verify the cited literature, provider claims, prices or benchmark results.

| Original report | Useful pages | Implication to carry into refinement |
| --- | --- | --- |
| [D1 · Character knowledge](file:///E:/Downloads/D1%20Character%20Knowledge%20Semantics%20and%20Updates.pdf) | 4–6, 9, 13 | Keep the user's words. Link a claim to the records supporting it. Distinguish when it was true from when it became known. “Never worked there”, a permanent shift change and one extra Thursday require different updates. |
| [D2 · Memory](file:///E:/Downloads/D2%20Companion%20AI%20Memory%20Lifecycle%20Design.pdf) | 7–10, 12–16 | Track certainty, ease of recall, pinning and permission independently. A diary or summary repeating a guess supplies no new evidence. Rebuild affected summaries from permitted material. |
| [D3 · Context](file:///E:/Downloads/D3%20Android%20Companion%20Context%20Retrieval%20Architecture.pdf) | 5–10, 13–14 | Use exact reply links and dates first. When an old plan matches, follow its corrections before trimming the context. Separate finding something, relying on it and saying it aloud. |
| [D4 · Behaviour](file:///E:/Downloads/D4%20Companion%20Behavior%20and%20Relationship%20Architecture.pdf) | 3–7, 12–16 | Keep lasting tendencies separate from a passing feeling and the history of a particular relationship. Check that a custom habit changes behaviour when applicable and stays quiet elsewhere. |
| [D5 · Independent life](file:///E:/Downloads/D5%20Companion%20Life%20Simulation%20Architecture.pdf) | 4–9, 11 | Separate plans, completed events and reports of those events. After time away, opening Diary before Chat should produce the same facts as opening Chat first. Recheck commitments before delivery. |

**How independent is the evidence?** D1, D2 and D3 all cite [LongMemEval](https://arxiv.org/abs/2410.10813), [Zep](https://arxiv.org/abs/2501.13956) and [Mem0](https://arxiv.org/abs/2504.19413). D2, D3 and D5 share [Generative Agents](https://arxiv.org/abs/2304.03442). Count each underlying study once. D1's source model, D2's memory layers and D3's search process address different parts of the same problem. Their agreement supports investigating this combination. It does not establish which database, model or numerical limits to choose.

## What the reports change

Use the bookshop as a single check across the whole design. The original Bio says Friday. The user corrects it to Thursday. Searching for Friday can still find the original wording, but the new reply and Today must use Thursday. The receipt remains a keepsake. If the job never existed, its supposed origin needs review. An unpublished edit belongs to the helper. A scheduled text must check the saved version again before sending.

This gives us a common requirement before we choose storage. Each feature needs to know **which version is valid for this task, what supports it and what the user allows**. Merely retrieving similar text cannot answer those questions. An ordinary descriptive field can remain prose until a relationship, correction or action depends on it.

### Where product decisions already settle the issue

| Report proposal | Decision for Companion |
| --- | --- |
| D2 p. 15 allows new evidence to start relearning immediately after Forget. | Keep [S16](prd.md#if-the-user-changes-their-mind). Only **Let them learn this again** permits learning from subsequent evidence. Undo rechecks the source. Re-reading the old message is insufficient. |
| D5 p. 4 permits local template outreach with background work off. Page 9 discusses an optional call on reopening. | Keep [S17](prd.md#when-the-phone-comes-back-online). Hold pending sends while closed with background work off. Reopening alone cannot trigger paid catch-up. A prepared message delivered without a signal still needs the right permissions. |
| D3 p. 13 suggests putting the published Bio first for caching. D1 and D2 preserve original text even after corrections. | Preserve the source on the phone. Use only eligible material in each request. The original Bio can still contain an overturned statement. A cache benefit never justifies sending excluded or irrelevant material. |
| D4 p. 7 gives permanent withdrawal on one topic as an example after repeated hurt. | Keep [S06](prd.md#hurt-and-making-up) editable. A temporary feeling, a lasting preference and a relationship change have distinct effects. The example is one characterisation, not an app-wide default. |

### Why these seven questions were selected

| Ordinary prompt | Why it can still change the design |
| --- | --- |
| [Q01 · Storage](research-assignments.md#q01) | D1 describes what to preserve. D3 and D5 assume database features. Compare Markdown, structured storage and generated views under interrupted edits and upgrades before choosing. |
| [Q02 · Tags](research-assignments.md#q02) | D1 p. 9 covers consolidating related terms. We still need ways to preserve the user's deliberate distinctions and separate a search label from a setting. |
| [Q03 · Identity](research-assignments.md#q03) | D1 handles two shops by asking which one. Reversing a mistaken merge after later edits and retaining a declined match need separate attention. |
| [Q08 · Screen drafts](research-assignments.md#q08) | D1 and D3 address sources and unpublished edits. The helper must also preserve a new manual edit while applying the rest of a coherent proposal to arbitrary fields. |
| [Q09 · Written options](research-assignments.md#q09) | Retrieving facts differs from offering a varied set of creative options offline. An unlikely combination can be exactly what the author intends. |
| [Q10 · Reply and updates](research-assignments.md#q10) | D4 p. 4 recommends free prose and separate structured updates. D5 p. 9 suggests one call returning both. Compare failure cases when a promise is immediately withdrawn. The answer may differ for urgent commitments and slower background interpretation. |
| [Q11 · Feedback duration](research-assignments.md#q11) | D4 addresses model changes and voice examples. We still need to distinguish a one-off rewrite, a preference for today and a lasting instruction that overrides an old example. |

## Five questions to set aside

- **Q04 · Partial forgetting.** D2 pp. 13–16 and D3 pp. 6–7 give enough for a first specification. Keep a mandatory check of actual outbound requests, derived records, pending work and restored data. Revisit research if a proposed mechanism cannot express a specific exclusion.
- **Q05 · Repeated evidence.** D2 pp. 9 and 12 give the needed rule. A summary, reply and diary based on one statement count as one source. Include this in the acceptance cases.
- **Q06 · Benchmarks.** D2 p. 11 and D3 pp. 13–14 identify the limits on comparisons. Check the primary study if a disputed result would drive a selection. Avoid generic rankings.
- **Q07 · When to stay quiet.** D3 pp. 8–10 and D4 pp. 12–15 cover this distinction. Calibrating how it feels with a particular character requires actual dialogue examples later.
- **Q12 · Android scheduling.** Defer to the scheduling specification when target Android versions and delivery needs are known. Verify against current official documentation before promising timing. Keep device checks for actual delivery.

## Seven ordinary answers

All seven text exports are short enough to use directly. None preserves source URLs. The local links below point to the original answers, with their actual filenames. The linked primary sources check specific claims. They do not validate the whole design. Treat unverified performance figures, vendor comparisons and psychology analogies as leads only. The recommendations below are for refinement and do not change the PRD.

### Q01 · Where the authoritative information lives

[Q1](file:///E:/Downloads/Q1.txt) fills the gap between D1's information model and the database assumed in D3 and D5. **Proposed baseline** · Extend the existing [SQLite store](../../app/src/main/java/com/companionapp/SqliteStore.kt#L27). Store the original prose, stable identities, revisions and links together. Keep Markdown as a possible human-readable view or export. A Markdown design can also use IDs and avoid rewriting every note on rename. Its open cost is coordinating changes across files when several must change together.

**Acceptance case** · Rename Keepsakes with two notes and a person link. Commit the new label and a marker for any out-of-date index together. A restart sees the old state or the new one. A stale search result cannot supply current facts or bypass an exclusion. Keep direct lookup working while rebuilding. Preserve data through upgrades. [SQLite's atomic commit documentation](https://www.sqlite.org/atomiccommit.html) supports the transaction guarantee. The rebuild and fallback are responsibilities of the app.

**Open** · Choose the index and driver later. [Android documents version differences](https://developer.android.com/reference/android/database/sqlite/package-summary) and [SQLite documents how FTS5 is built](https://www.sqlite.org/fts5.html#compiling_and_using_fts5). Check the actual supported devices before adding a bundled library. No decision to migrate to Room is implied.

### Q02 and Q03 · What a label means and who it refers to

[Q2](file:///E:/Downloads/Q2.txt) and [Q3](file:///E:/Downloads/Q3.txt) complement D1. A free tag helps search. An alias finds candidates. A confirmed link identifies a particular person. A setting changes only through the applicable approval flow. A ticket tagged “travel” establishes neither the trip nor the travelling companion. A user can also find an untagged ticket by its wording.

**Correction to Q2** · [SKOS mapping properties](https://www.w3.org/TR/skos-reference/#mapping) use exactMatch for interchangeable concepts. Use the person's own stable ID for a note about Leela. An alias must never merge records. Keep optional broader and related labels as search aids.

**Qualification to Q3** · Use the existing [People flow](prd.md#is-this-the-same-person). Do not collect contact details or treat an employer as exclusive. One person can have two jobs. Keep source entries and show them together after confirmation. On a split, return clearly attributed edits to their source. Ask about a later note that could belong to either, without duplicating or losing it. Distinguish deferring the decision from explicitly choosing to keep two people separate. [Android's aggregation exceptions](https://developer.android.com/reference/android/provider/ContactsContract.AggregationExceptions) offer a precedent for keeping a pair separate. They do not settle how to undo our edits.

### Q08 and Q09 · Suggestions the user can trust

[Q8](file:///E:/Downloads/Q8.txt) clarifies the limit of D1 and D3's source tracking. **A real quote proves the passage exists. It does not prove the proposed interpretation.** Attach the source revision and one or more passages to extracted proposals. Distinguish verbatim extraction, interpretation across passages and creative ideas in the review. Only surface an extra clarification when the difference matters. Use stable field and entry IDs for custom and repeated targets.

Check linked facts, exclusions, source and target revisions before showing and applying a proposal. Accept independent rows once. For example, keep accounting, reuse the existing bookshop and drop stale Friday hours after a manual Thursday correction. An edit away and back can matter even if the final wording is identical. [W3C Text Quote Selector](https://www.w3.org/TR/annotation-model/#text-quote-selector) describes anchors with surrounding text. [JSON Patch section 4.6](https://www.rfc-editor.org/rfc/rfc6902#section-4.6) illustrates testing a value. Neither supplies the app's revision handling or checks meaning.

[Q9](file:///E:/Downloads/Q9.txt) adds a useful rule for written options. Exclude suggestions that breach explicit constraints, rank the rest by fit, then vary the shortlist. Unknown answers stay open. A quiet person can shout a warning when there's a fire. Keep other eligible choices and free entry available. Do not silently loosen limits or add a page of ranking controls. If nothing fits, say so. Use the same draft for AI ideas and written choices.

### Q10 · When a reply can make a promise

[Q10](file:///E:/Downloads/Q10.txt) does not settle whether one call or two produces better conversation. D4 p. 4 and D5 p. 9 optimise different things. [Tam et al.](https://aclanthology.org/2024.emnlp-industry.91/) examine format constraints in other tasks. That evidence cannot establish comparative naturalness or cost here. The current [exchange loop](../../core/src/main/kotlin/com/companionapp/core/Engine.kt#L844) already interprets input and handles follow-ups before composing. Retain it as a comparison point.

**Proposed rule** · Decide what must be true before releasing a reply. A model may draft a confirmation, but the app can show it only after accepting the commitment against the latest state. If the write fails, never display success. A separate interpretation step is justified when an unresolved action would change what Mina can truthfully say. Non-binding summaries and memory suggestions can wait, subject to permission and version checks.

| Event | Required outcome |
| --- | --- |
| “Remind me at nine” is being processed when “Actually, cancel that” arrives | Identify the pending request. If the target is clear, invalidate it before the earlier response can confirm it. If ambiguous, hold the affected action and clarify. |
| Cancellation arrives after the reminder was saved | Cancel the reminder and queued delivery. Keep messages already sent as history. Recheck unsent wording. |
| An older call or retry finishes after cancellation | It cannot recreate the reminder or emit a late confirmation. A retry of the same operation cannot schedule a second reminder. |
| A background summary omits the cancellation | Current saved state still wins. The summary is not evidence of an active promise. |

**Open** · Compare call arrangements only if the choice affects quality, delay or cost after the above rules hold. Keep inputs, writer and cases comparable. Do not assume every turn needs a second model or that a single call always halves cost.

### Q11 · How long feedback applies

[Q11](file:///E:/Downloads/Q11.txt) supports four scopes already visible in [S11](prd.md#what-should-a-retry-teach). A one-off retry affects one reply. “Less joking today” expires at day end, even if the same conversation continues. An exam-specific limit stays in force for that topic. A lasting request for more directness updates the default. Retain a previous writing example without letting it override a newer limit. Apply learning only after a successful retry with learning enabled. A provider change must neither reset a preference nor extend it.

**Open** · Define which local day the user meant during travel and show the expiry. Check unsent bubbles, notification previews and a pending practice reminder when the wording rules change. Preserve the reminder when only its wording must change.

## Research stopping point

The remaining issues are product decisions, integration details or measurements on the actual implementation. The [refinement plan](technical-planning.md#refinement-order) assigns each to a pass. Reopen research only if a specific decision could change with new evidence. Keep provider, pricing and Android delivery checks close to integration. No model calls, device tests or implementation changes were needed for this synthesis.
