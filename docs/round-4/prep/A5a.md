# A5a · Effective facts

Source: `3a16204a899733d1b0f5d8bc4d84327173c0cb7ed6837ac9d5c2decc2ab3af9d` + working-tree changes (`FieldFromPicks.kt` batched writes; `FieldFromPicksTest.kt` +4 batch tests). No other A5a-relevant file differs from HEAD.

## Current state

No unified resolver exists. Each consumer reads the card independently:

- `SelectiveContext.select`: prose + picks on default path (F-03); photo/sensitive/greeting early returns read prose only or nothing.
- `suggestContext`: prose only, no picks. `ProfileDraft.sourceHash`/`outOfDate`: hash prose only.
- `writeFromPicks`: text with no source-ID/revision tracking. `AppearanceSheet.line`: folds appearance picks.
- `Scout.run`: interests/work prose only via saved card. `CardExport.toV2`: description from prose only; full card in extension.
- `Evolution.bibleEdits`: 20 `editableFields`; picks/appearance/profileText not included; empty on structural-only change.

## Anchors (8)

1. `SelectiveContext.kt` / `SelectiveContext.select` — early returns + `selectByTopics`
2. `SuggestContext.kt` / `suggestContext` — prose-only context
3. `Profile.kt` / `ProfileDraft.sourceHash`/`outOfDate` — sha256 of prose-only sourceOf
4. `FieldFromPicks.kt` / `writeFromPicks` — batched draft writer, no provenance
5. `Evolution.kt` / `bibleEdits` (line 1163) — empty on picks-only change
6. `AppearanceSheet.kt` / `AppearanceSheet.line` — folds appearance picks
7. `ProfileFactsInReplyTest.kt` / `unacceptedDraftAndRemovedPickNeverBecomeReplyFacts`
8. `SelectiveContextTest.kt` / `photoRequestKeepsAppearanceOnly` + `sensitiveConversationUsesMinimalContext`

## Ordered change map

| # | Today | Prescribed outcome | Consequence if missed | Observing test |
|---|-------|-------------------|----------------------|----------------|
| 1 | Consumers read card independently | One resolver emits facts with source IDs from card being edited + catalogue revision + corrections | Divergent fact sets; stale drafts leak | SelectiveContextTest photo/sensitive extended |
| 2 | `writeFromPicks` returns String, no provenance | Accepted draft stores source pick IDs + revision; dependent pick change marks draft stale | Stale text treated as active fact | ProfileFactsInReplyTest stale-draft case |
| 3 | `sourceOf`/`sourceHash` hash prose only | Include pick IDs, resolved text, notes, grouped week; deterministic order | Pick-only change does not dirty profile | ProfileTest out-of-date extended |
| 4 | Photo branch reads `card.appearance` prose only (line 237) | Resolve appearance picks for photo context; keep biography out | Picks-only appearance gets no visual facts | SelectiveContextTest photoRequestKeepsAppearanceOnly |
| 5 | `bibleEdits` empty on picks/appearance-only change | Compute structural differences independently; single History item | Structural edits invisible to History/Undo | New bibleEdits empty-case test (GAP: none) |

## GAPs

1. No test references `bibleEdits`/`withBible` — empty-case structural edit has no test anchor.
2. Photo branch (`SelectiveContext.select`, line 237) reads `card.appearance` prose only, not picks.
3. No draft provenance: `writeFromPicks` stores no source IDs/revision.
4. `Profile.sourceOf`/`sourceHash` hash prose only; pick-only changes do not dirty the hash.
5. SuggestContext, Scout, CardExport read prose only — no pick resolution.

Per-consumer trace: `A5a-trace.tsv`. Synthetic cases: `A5a-cases.tsv`.
