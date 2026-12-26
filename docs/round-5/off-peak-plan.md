# Companion · off-peak work plan

**Current assignment** [Duet owns B04 and B05](handoff.md) on `work/round-5`. Use Sonnet 4.6 High with one writer. A second checker is optional. Keep the shared checkpoint current. No routine consultation loop.

[Evidence](build-log.md#device-results-and-decision) · [Queue](build-queue.md) · [Dependencies](implementation-briefs.md) · [Product checks](build-process.md#repeat-for-each-task)

## Start a Duet session

> Work on companion-app, branch work/round-5. Verify you have the shared checkpoint, read AGENTS.md and docs/round-5/handoff.md, then run python -X utf8 scripts/round5.py. Own B04 through B05. Begin by implementing and testing the diagnostic runner. Commit and push checkpoints only to work/round-5. Continue on verified evidence without routine approvals. If blocked on a device, return one runnable command and wait for the results on this branch. No paid API calls, releases or changes to main.

## Resource choices after the handoff

Duet owns implementation, tests, focused repairs and evidence while it holds the branch. Windows owns installed verification when the remote lacks a suitable device. Use local DeepSeek only for narrow work on copies. Keep Claude Code Web on a frozen revision until assigned a separate scope or ownership transfers. Hand off via Git instead of manually copying routine progress.

Use Claude Code Web only after its limits actually recover. Give it the exact local snapshot for a bounded review, or let it implement one self-contained module on a matching base. Keep Duet on a single model until the stage ends. Use Sonnet Medium for straightforward tasks, High for cross-file state changes. Move to Opus High once for a hard causal or privacy question. Extra is optional only for a concrete unresolved disagreement. Check available credits at handoffs. Preserve ChatGPT for decisions and the final audit. A fresh Claude session can replace a Duet review, or vice versa.

| Gate | Primary work | Independent work and stop condition |
|---|---|---|
| B04 still blocked | Claude Sonnet reviews the trace or Opus examines one unresolved cause. Duet carries out one supported fix once cleared. | Recheck locally. Without a choice, only prepare fixtures or acceptance examples for later work. |
| B04 passed | Duet owns B05 and the local operator verifies the UI. Claude Code Web Sonnet High can draft B06 provider tests and spending logic against a matched snapshot. | Agree on interfaces first. Serialize shared UI/store changes. Flash supplies fake endpoints and negative cases. Fresh review after B06 for stale drafts, role isolation and double charges. |
| B05 passed | Sonnet owns B07 → B08 → B09 in order. B06 can finish alongside these. | Flash can draft tests for ambiguous identities, dated jobs and manual overrides. Require B06 through B09 before memory. |
| B10 | One senior writer owns memory, correction, Forget and invalidation. | Fresh reviewer checks late results and indirect leaks. Escalate one reproduced conflict to Opus or a high-effort ChatGPT session. |
| B10 passed | Local writer integrates B11 with Duet review. Claude Code Web Sonnet High can propose isolated B12 Retry changes against a matched snapshot. | Integrate serially and review both together after B12, including late acceptance, partial Retry and repeat learning. |
| B12 passed | One writer runs B13 → B14 → B15. B11 can finish separately. | Flash drafts clock and revocation tests. Fresh B15 review covers restart, delivery, media and spend. |
| B11–B15 passed | Duet Opus High or Claude Opus tackles B16 data operations after the inventory is final. | Independent restore, export, switch and rollback review. Require a real decision on unresolved data policy. |
| B16 passed | Sonnet completes B17 installed guide and prepares a short evidence packet. | Owner walks the two device paths. Use one fresh high-effort ChatGPT audit for remaining critical risks. Keep missing evidence open. |

Use the [review questions](build-process.md#independent-review-without-chatgpt) at each boundary. A reviewer should not approve their own patch. Use Astra, Sol or Luna only if already covered by the chosen subscription and useful for that one decision. Skip pay-per-call routes outside the launcher. Haiku and extra teams add little when Flash and Sonnet are available.

## DeepSeek lane

[Provider pricing](https://api-docs.deepseek.com/quick_start/pricing/) · [Codex integration](https://api-docs.deepseek.com/quick_start/agent_integrations/codex/) · [Responses usage](https://api-docs.deepseek.com/guides/responses_api/)

Use DeepSeek only off-peak. Weekends in UTC are entirely off-peak. India time this weekend stays open through Monday 28 December at 06:20 IST, including the launcher's ten-minute stop margin before the 06:30 peak. Regular weekday dispatch windows in IST are 00:00–06:20, 09:30–11:20 and 15:30–midnight. The launcher conservatively treats Chinese holidays as weekdays. Work already accepted by the provider can outlast a cutoff. Keep long runs away from the boundary. Recheck rates and hours if the provider changes them.

Use the local launcher for all metered model requests in this plan. Run from the companion-app root. The first three commands are offline. The last command is a paid **example** with a fresh job name and explicitly selected files.

```powershell
python -X utf8 scripts/round5.py
python -X utf8 scripts/round5_codex.py
python -X utf8 scripts/test_round5_codex.py
python -X utf8 scripts/round5_codex.py picker-review-01 scripts/b041.py docs/round-5/b041-runs.json --task "Check the warm timing calculation and propose one deterministic negative control. Quote the exact formula. No edits." --send
```

- Flash and read-only are the defaults. Add `--edit` for a proposed patch in a scratch copy. Add `--model pro` only for a specific unresolved review. Use one job per small assignment. A job stops at 16 requests, a 15-minute CLI timeout or the budget check. The limit on each response is 8,192 tokens. No automatic retry or subagents. No change to the desktop profile.
- The launcher copies listed files into `.round5/codex/JOB/files`. Use only reviewed source or synthetic data, never real keys, signing material, conversations, account logs or private documents. The CLI can send the prompt, file excerpts and tool output to DeepSeek. Scratch copies limit edits. They do not constitute a confidential read sandbox. The provider key stays in the relay process. Logs, reports and patches stay local. The CLI uses fallback model metadata for these model IDs. Both routes were exercised.
- Read `report.md`, inspect `changes.patch` and verify paths. Run `git apply --check .round5/codex/JOB/changes.patch` on the intended checkout. Only integrate a reviewed patch on a matching base. Run focused local tests, the required negative control and relevant device journey. Build and run Gradle outside the model session with live flags and keys removed as in [Local commands](build-process.md#local-commands). One local integrator updates evidence and the queue.
- The ledger `.round5/codex/usage.sqlite` charges estimated USD from provider token counts, rounded up per response. Preserve it across sessions and days. Missing usage retains the full per-request reserve. The default cumulative pilot ceiling is **$2**. Assess actual accepted work per dollar before using `--after-pilot` on individual calls. This raises the cumulative ceiling to **$8.50 including the pilot**. Each Flash job is capped at $0.25 and Pro at $0.90. Conservative reservations of $0.18/$0.77 before each call can stop a job early. Do not delete the ledger, use a second checkout for billing, or bypass a stop with direct calls. This is local accounting, not a provider account limit. Old helpers, other clients and paid tests are outside it. Keep those off.
- Suggested cumulative checkpoints are $2 after setup and early B04–B06 work, $4 after B10, $6 after B15, $7.50 after B17 with $1 held for regressions. At a checkpoint move work to Duet or the recovered subscription. Leave the remaining $1.50 of the $10 outside the launcher. No API spend target.

## Handoff between sessions

Copy only the current task, matching brief and latest evidence, the few affected files or diff including new files, and one failure with its valid control. Use the shared Git revision. If branch access fails, transfer a current snapshot and ask for a patch against those exact bytes. Never assume Claude Web can see an uncommitted local revision. Do not spend a model turn polling a build.

> Task and prerequisite evidence … | Current revision plus local changes … | Files owned and files off limits … | One observable outcome and one counterexample … | Commands run and observed results … | Remaining uncertainty … | Return a small patch or up to three reproducible findings, with tests and the next action. Stop at the assignment boundary.

**Pilot result.** Flash used five requests ($0.003686) to compute the eight warm values and produce a scratch patch. Pro used three ($0.007341) for read-only review. Both called the 29th of 30 the third highest. Pro used the wrong rank despite counting 59/240 samples above target correctly. Local tests independently verify the table. No pilot patch was applied. Use executable checks for timing, identity, money and state transitions. These two short runs do not predict the cost of 56 assignments.
