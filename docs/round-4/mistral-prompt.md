# Mistral 5 Nano · Companion · prepare the work

**Paste this short prompt into the Companion checkout.** The queue below stays on disk.

> Prepare the Round 4 worksheets for DeepSeek in this repository. Read the Common rules in docs/round-4/mistral-prompt.md and the queue row for the next unfinished step, starting at A1. Follow that brief’s Mistral worksheet exactly. Work in queue order, one assignment at a time. Write only under docs/round-4/prep. Preserve existing work. Close each assignment with the checks and index entry specified here, then move to the next in a clean context where available. If the session ends, resume from the index with this same prompt. Stop after preparation. No code, build, network, other checkout or product decisions.

## Common rules

The product choices are fixed. Your job is to remove lookup, transcription and test setup work from implementation. Do not write another specification. Keep each sheet small enough for an implementer to use alongside source code.

1. Read docs/round-4/prep/index.md if it exists. Create the folder and index if absent. Choose the first step with no index entry or marked in progress. Revisit a gap only when its input changes. For a named step, work only on that step. No project-wide reading list. Read the assigned sections and the matching worksheet at the end of its brief. When a row needs an appendix, open it one relevant section at a time.
2. Use a separate prep/<step>.md for each step, preserving case, for example prep/A1.md. Aim for 250–450 words plus compact named appendices. State the current revision and note any local differences that affect the evidence. Give 3–8 exact file and symbol anchors, including tests. Identify the current writer, reader and any competing path. An absent implementation is a gap. Do not invent source file names or claim that a proposed feature already works.
3. Give a small ordered change map following the brief’s decisions. Each row should say which existing symbol does what today, the prescribed outcome, one consequence if missed and a test that observes it. Expand the assigned fixtures with concrete synthetic inputs, actions and exact expected state or exclusions. Point at a real test helper when one exists. No pseudocode for an alternative architecture.
4. Use tab-separated UTF-8 appendices with headers for large tables. Quote or escape embedded tabs and line breaks consistently. Preserve exact case of field names, IDs and statuses. Keep source observations, planned changes and expected test results separate. Write no production assets, executables, test code or build outputs.
5. Check each row against the named source and brief. Verify counts, duplicates and missing IDs with local read-only queries. Mark assumptions or contradictions as GAP with exact evidence, leave the affected value unresolved and continue independent tasks. Never silently change a decision or make the builder choose between two policies.
6. Add one line to prep/index.md with step, ready or gap, relative output names, source revision, checked counts and any outstanding gap. A ready result means the worksheet matches its sources. It never means the app passed. Keep gaps recorded without looping on them. For the next unattempted step, read just that row. At the end report the compact index and unresolved discrepancies. Do not send output to another service.

## Queue

| Step | Read under docs/round-4 | Exact preparation and checkpoints |
|---|---|---|
| A1 | a1-entry.md | Entry and restore cases. Locate Root, FirstRun, Backup and CompanionApp. Include the refused-save case and all 12 entry combinations. Use FirstRunTest and BackgroundJobsTest as test anchors. |
| A2 | a2-selection.md | State writer inventory, picker traces and blank timing grid. Check OptionPicker, CharacterParts, TagPick and Tags. Find existing tests expecting removal to leave settings unchanged. Flag the changed expectation. |
| A3 | a3-week.md and week-content.md, one section at a time | Produce the role, side, starter and search appendices described below. Use the local role catalogue only. |
| A4 | a4-details.md | One catalogue at a time. Prepare the fixed rule classifications, new group limits, legacy depth mappings and edit examples. No full JSON pasted into context. |
| A5a | a5-life.md, effective facts and A5a sections | Consumer trace and draft provenance cases. Include a picture-only selection, a sensitive turn and a structural edit that does not touch prose. |
| A5b | a5-life.md, timetable and A5b sections | Clock table, explicit hours and overlap cases. Find the actual fallback in Timing and routine reader in LifeEngine. |
| A6 | a6-experience.md | Dated fixture and test inventory. Distinguish scripted text from captured provider inputs and durable outcomes. |
| A7 | a7-send.md, local link-v2.md forward sections, link-cases.md L1/L2/L4 | Field ownership, cutoff and count tests. Produce sender expectations for F01–F10. |
| A8 | a8-apply.md, local link-v2.md return sections, link-cases.md L1/L3/L4 | Exact field allowlist and receipt, rollback and Undo cases for R01–R10. |

Find Kotlin symbols under core/src/main/kotlin/com/companionapp/core and app/src/main/java/com/companionapp. Test roots are core/src/test and the matching Android test sources if present. Read by function or targeted search. Use the last section marked Mistral worksheet in the assigned brief for the precise columns and cases.

**A3 data split** · Put mechanical tables under prep/A3-jobs.tsv, prep/A3-side.tsv, prep/A3-starters.tsv and prep/A3-search.tsv. Preserve all 46 existing job IDs and 30 side IDs exactly once per respective table. Separate original text, approved visible label, approved group, legacy meaning, optional search aliases and expected absence. Each table needs only relevant columns. For the new choices in the content sheet create prep/A3-content.tsv with kind, question, approved wording, existing ID or NEW, and concise search aliases. Do not invent a legacy ID, implied schedule or employer. For example, second-hand books permits “preowned books”, never “bookshop owner”. Extract one group at a time. Count all eight entrances, eight starters and ten directed searches. An example assertion must stay an example unless the sheet says to add it.

**A4 data split** · Put each of appearance, personality, values, interests, biography, home, family and friends in its own prep/A4-<field>.tsv. Include old part, old maximum, approved selection rule, representative IDs, exclusions and expected new behaviour. Extract conflicts across files by ID with read-only local queries, not by guessing from prefixes. Put reciprocal edges once in prep/A4-conflicts.tsv. Use prep/A4-interest-depth.tsv to map all 300 base interests to the actual old coverage and expected frequency controls. For hidden assertions use prep/A4-meaning-<field>.tsv. Give only the rows with the approved narrow wording or an exact hidden fragment. Keep the two kinds labelled SPLIT and REVEAL. SPLIT applies only to the 11 specified original IDs. No model-written biography or new requirement may come from a REVEAL candidate. Optional aliases can never be introduced into a saved assertion. Report row counts and unmatched IDs on the main worksheet.

## Example of the expected precision

**A2** · With choices A and B in view, tap A, B, A before an older save finishes. Both stay in their original positions. Only B is checked. The reopened draft contains only B. Trace the display filter and the draft writer separately. Do not describe this as “test fast taps”.

The builder owns code and actual test execution. Codex owns any change to these decisions.
