# DeepSeek V4.1 Flash · Companion only

**Paste this short prompt into the Companion checkout after Mistral preparation.** Keep the rest on disk.

> Implement Round 4 for this checkout only. Follow docs/round-4/deepseek-prompt.md. Read the operating rules and the queue row for the next unfinished step starting at A1. Use its own product brief and matching Mistral worksheet. Verify relevant code before editing. Finish in order, test as you go and record progress. Keep each step in a fresh working context when available. Resume with this prompt if interrupted. End with the local implementation handoff for Codex. No release or independent audit.

## Operating rules

1. Inspect git status and retain unrelated work. Read the latest relevant line of docs/round-4/progress.md if present. Take the next unfinished queue item or resume its incomplete substep. All brief and worksheet paths below are relative to docs/round-4. Stay in this repo. Never open a sibling checkout or require one for a passing local test.
2. For each step start with prep/<step>.md if present, then read the matching authoritative brief section. Open only the appendix for the current code change. Verify the cited symbol and at least one representative mapping against the current source before using prepared rows. Treat unverified or stale rows as leads only. The task is implementation. Do not spend a turn rewriting the plan.
3. The agreed link documents govern exchange behaviour. The assigned brief governs the product. Mistral supplies mechanical preparation, never a new requirement. If a worksheet lacks a row or disagrees, use the explicit higher-priority rule, log the mismatch and continue. If the actual decision is missing or two authoritative rules conflict, isolate only the affected action and record the exact issue for Codex. Do not invent defaults for identity, user approval, destructive changes or billing.
4. Start with a failing regression or an observable baseline for the named outcome. Make the smallest coherent change through storage, state, UI and tests. For a new stored format, prove the old reader path and interrupted migration before enabling the new writer. Verify both a success and a failure from the worksheet. Test what actually persisted after restart. No passing-by-deleting tests, scripted provider answers presented as evidence of intelligence, or accepting a debug build as evidence of interaction quality.
5. Record one concise progress entry per step with touched paths, focused command and result, remaining device evidence and next step. Keep detailed failures in a separate short note if needed. Move on once the local step passes. If blocked, label the specific blocker and continue independent checks. Do not ask the owner to reauthorize each routine step. A fresh session needs only this prompt and the next row. Never concatenate past model logs, both apps' specs or all preparation appendices.

## Implementation queue

| Step | Local brief | Work order and stopping evidence |
|---|---|---|
| A1 | a1-entry.md | Prove readiness and atomic finish first. Then build topics, key and offline flow, file preview and finally restore recovery. Test every transition with missing key and existing data. |
| A2 | a2-selection.md | First reproduce checked IDs versus rendered IDs. Implement shared state writer and stable display, then conflicts, tag provenance and persistence. Time the same fixture before and after. |
| A3 | a3-week.md and only the needed section of week-content.md | Land lossless reading before writing. Test one old compound job and two new activities through persistence before completing the content. Use A3 appendices one at a time. |
| A4 | a4-details.md | Apply the central selection rules before catalogue changes. Process one field at a time, then cross-field cases and rollback. Use only approved SPLIT rows for new meanings. REVEAL rows keep their meaning. Test legacy interest meanings before removing any generation dependency. |
| A5a | a5-life.md, effective facts and A5a | Establish resolver and revision tests first. Wire each consumer, including early return branches. Compare actual captured output. |
| A5b | a5-life.md, timetable and A5b | Commitments and clear semantics, then interval tests, daily projection, exceptions, background invalidation and Undo. |
| A6 | a6-experience.md | Run separately by journey. Start with state and provider evidence. Fix confirmed regressions only within the stated outcomes. Record actual results beside worksheet IDs in the build log. |
| A7 | a7-send.md with link-v2.md forward sections and link-cases.md L1/L2/L4 | Assemble the sample without Android, then wire grant lifetime and transport. Demonstrate F01–F10 and capacity boundaries locally. |
| A8 | a8-apply.md with link-v2.md return sections and link-cases.md L1/L3/L4 | Validate and test atomic apply, receipt replay and conditional Undo before exposing the Android receiver. Demonstrate R01–R10, the L3 subset fixture with e4, and an interrupted transaction. |

### Local evidence

Core is under core/src/main/kotlin/com/companionapp/core. Android UI and platform code are under app/src/main/java/com/companionapp. Preserve all existing local Round 3 work. Use the relevant existing test classes and synthetic data. Run gradlew.bat :core:test --tests "*ClassName" with the actual class, then the affected suite. For Android work use gradlew.bat -PwithApp=true :app:assembleDebug with ANDROID_HOME set. Recheck full :core:test and the app build after A8. UpdateServerTest needs Git Bash, OpenSSL and a python3 executable. Separate build-environment issues from product regressions. Keep live probes disabled.

Changes to deletion, profile migration, import, restore, scheduling and edit history must be exercised on reversible test copies. Mocked core logic cannot prove the SQLite and Android lifecycle paths. Report those gaps. Do not change the production release format or bump the behaviour number to make local data changes appear.

## Handoff

No live calls, secrets, signing, version changes, releases, external publishing, commits, pushes, merges or resetting unrelated work. No changes to the agreed wire documents. Do not ask the owner to run an interim build.

When local work is complete write docs/round-4/implementation-handoff.md. Use the step and fixture IDs. For each state what changed, exactly what was measured, expected versus actual results, confirmed regressions fixed, untested device paths, migration and recovery evidence and remaining risks. Clearly separate local simulation from actual pairing. Return to Codex for implementation review. The independent audit, repair recommendations and final go decision come later.
