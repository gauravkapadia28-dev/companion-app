# A8 · Accept exactly what the owner approved elsewhere

Read local link-v2.md. Main app only. Implement the explicit return receiver, core validation and the existing editing surfaces. No new approval dialog, notification, navigation to chat or paid generation. Actual companion state stays in this app. The private peer sends a narrow typed command.

**Start here** · CompanionShare, share/ShareAndroid, Android manifest, SqliteStore.transaction, Evolution.ChangeSet and CardPatch, MemoryKeeper.addByYou, ClosenessScreen, WhoTheyAreScreen, History and the effective facts reader.

1. Verify caller before extras. Keep the activity transient and content-free. Apply only documented v2 shapes. Check active character, grant, receipt, acknowledged sequence, field tokens and present-day eligibility under one writer. No dynamic property lookup from incoming text. Unknown result after commit is an idempotency problem, never a reason to retry with a different ID.
2. Map plain replacements to exact scalar fields. Apply enumerated pace, mood or typo changes as explicit manual overrides only when individually approved and compatible. Leave all other controls alone. For voiceNotes and petPhrases preserve every other VoiceProfile property. For add_ fields append a stand-alone editable line under **Additional details** in that topic, with its own ID. Surface it in facts, edit, remove, backup and card export. Never reinterpret a note as a schedule, permission, tag action or instruction. Reject a conflicting structured replacement as STALE. If an in-progress main-app editor is dirty, never let its old base silently overwrite an accepted change.
3. Map a memory to the existing user-added path with kind fact, about “Us together”, importance 6 and normal protection. Validate before calling it because addByYou truncates. A relationship note is a separate dated entry on Closeness under **About us**. Show Edit and Remove. Include a relevant note as relationship context, never as a numerical vote. A kind change updates relationshipKind alone. Preserve the starting stage, live Bond, trust, history, custom controls and caps.
4. Commit all selected changes, receipt and one History entry together. Use the existing store transaction without suspension. If any operation fails, roll everything back. Durable receipts hold the transfer ID and payload fingerprint only under the grant. Never log raw content. Show “From Companion 2” with the ordinary fields touched. Never include a private chat preview or a rejected idea. Invalidate affected profile and scheduled context after commit. Do not automatically sync back.
5. Undo only unchanged returned values, precisely the created memory and added notes, preserving later edits. Show conflicts by field and never restore a deleted item on replay. Keep a receipt through Undo. Forgotten data must also leave derived context according to ordinary deletion controls. Reset and revocation invalidate pending grants. A later profile sync reports only active facts.

**Proof** · Run every return example locally, including an injected failure after memory insertion but before writing the note. Verify storage after restart, lost acknowledgement, duplicate delivery, Undo after a later manual edit, dirty editor, concurrent restore, wrong caller, revoked grant and malformed extra. Assert exact values, visibility, unchanged unrelated settings, zero model calls, zero unsolicited sends and no secondary approval. Report Android-only gaps to Codex.

## A8.1 · Validate the whole proposed change before applying a part

Use an explicit list of legal operations and typed parsers for each. A payload is data, never a patch path or instruction to evaluate. Validate the complete set together. Reject a plain field and its add_ form arriving together, duplicate entries, unsupported controls, a kind without its token, or an unchecked item represented by null. Character, memory and relationship counts come from accepted operations, not the size of the changes array alone.

| Incoming data | Compare at apply | Direct edit only |
|---|---|---|
| Voice note or pet phrases | Current subfield version and eligibility. Later edits to unrelated emoji settings are allowed. | Copy the current voice with just the selected member changed. |
| Pace, mood or typo control | Exact supported enum, current version, no tag effect requiring a second edit. | Change one scalar and its override provenance. Do not alter messages-first, hours or notification permissions. |
| Character prose | Compare current original text and all active linked picks or dependants for that field. | No implicit rewriting of other fields. If replacement would need review return STALE. |
| Supplemental detail | Check its topic version and an eligible addition token. | Add one new detail ID. Never parse a sentence as a command to replace occupation, delete a fact or reschedule anything. |
| Memory or relationship note | Active person, grant and acknowledged base. No target token exists for a new note. | One new local ID per approved item. Never deduplicate against unrelated existing sentences by substring. |
| Relationship kind | Kind token and current custom label. | Set relationshipKind only. Do not recalculate the bond, reset fromStage or touch stage. |

Validate before acquiring the store for expensive work, then recheck every mutable precondition while holding the transaction. Do not suspend or switch threads inside SqliteStore.transaction. Its nested transaction state is thread-local. A refused Boolean save is an error. Roll back if a write or receipt insert fails. Treat a programming exception as an error, not a successful empty change. Return success after the transaction finishes. Defer cache refresh and scheduling to a revision-aware post-commit step. Repeated result delivery must not repeat those effects.

### A8.2 · Undo is a conditional edit, not a database rewind

Evolution.undoInTransaction currently restores record snapshots unconditionally and deletes IDs in memoriesAdded. That is unsafe for imported changes after a user edits them. Add a specific conditional inverse for this source, retaining existing history readability. Do not register the same addition under both the generic blind-removal path and the conditional path.

- Record a stable local object ID and the after-version for each addition. Undo removes the object only if it still exists with that user-edit version. Strength decay or read count alone is not a user correction. A later edit, pin, reassignment or deliberate removal must remain intact. Do not resurrect a forgotten memory from history.
- For an edited scalar compare the affected leaf against the approved after-state and version. Undoing a voice note cannot roll back a later emoji change. Preserve newer manual overrides. If a newer edit already restored the prior value, show Already changed and leave it alone.
- A transfer with three items may undo two and skip one. This is deliberate. Initial application is atomic, later Undo is conditional per item. Show which item was skipped and why. Retain the original success receipt even after full Undo. Never use History as the replay store. A life reset can delete history records while a grant remains active.
- Keep receipts in an active-grant namespace separate from chat, memory and life wipes. Record only routing identifiers and the approved-body fingerprint needed for replay. On grant invalidation reject old packets even after restore. Do not log or retain unselected values. Use ordinary deletion policies for user-facing content.

**Worked failure** · Start with s7. Commit r1. The OS discards the result. Owner edits the new memory, changes emoji frequency and presses Undo. The memory and emoji edit survive, the earlier voice note returns, and the unchanged relationship note disappears. A retry of r1 now reports already received without applying any item again. Check this on the actual SQLite store as well as a fake.

## Mistral worksheet · A8

Use local link-v2.md, link-cases L1/L3 and L4. Extract a field-by-field allowlist with destination, limit or enum, required token and prohibited coupled effect. Expand R01–R10 into initial versions, proposed operations, expected status, signed change in each table's row count and resulting History state. Write the worked Undo example as an ordered fixture plus a crash just before and just after commit. Name the existing generic undo branches to avoid and the nearest relevant unit tests. Leave unknown schema names marked for inspection.
