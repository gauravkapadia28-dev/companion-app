# Round 5 · one writer, local checkpoints

Start with the [integration checkpoint](handoff.md). The source branches are frozen for this plan. The owner handles GitHub. Keep Codex work and checkpoints local unless the owner requests otherwise. Neither service automatically sees the other's chat.

| Who | Assignment | When to stop |
|---|---|---|
| Codex desktop · GPT-6.3 Astra High | Orchestration only under AGENTS.md. Any other ChatGPT work requires prior explicit owner approval. | Commit a coherent checkpoint locally on `work/round-5-integration` and record tested revisions. |
| Claude Code Web · Sonnet High | One independent reviewer of a pinned commit. No implementation, new branches, PRs, merges or pushes. | Return only material findings, or state what was not verified. No repeated checks of unchanged code. |
| Claude Code Web · Opus High | Substitute for Sonnet for one specific unresolved privacy, restore or migration question. | One review of the reproducer. Skip if already resolved. |
| DeepSeek Flash or Pro | Prefer local Flash for isolated tests, fixes and evidence-based audits under the limits below. | Stop when local checks answer the question. |

No Duet or Mistral assignments. Keep OpenRouter unused. One writer and at most one independent reviewer at a time. Crew 2 can dispatch independent proposals concurrently under one shared ledger. Each job needs $0.18 of available pilot headroom, including any audit. Review results serially. No unattended automation, live provider calls from the app, or paid calls from remote sessions.

## Supervised patch batches

On an authorized local work session use Crew 1 patch mode first for eligible implementation. The default launcher and budget limits below still apply. Keep legacy Markdown crews for questions that genuinely need fixture design only.

1. Select concrete unchecked outcomes. Follow the [Crew 2 batch rules](crew2.md#choosing-flash-jobs). Combine independent fictional tests, reproduced fixes and a read-only audit where possible. Keep a regression and its dependent repair in separate plans. Give each a failure condition and a successful control. Ask for runnable test code or a source patch. Astra coordinates worker review and existing automation only. When local checks already settle an outcome, close it with the evidence.
2. Inspect every proposed input and task before dispatch. Only reviewed shareable source and fictional cases may leave the machine. Keep private project context, raw logs, app data and credentials local. The CLI scratch copy is not a confidentiality boundary. Use the pinned source revision while all selected files still match. The plan's verification text is local and is never run as a command.
3. Validate offline with `python -X utf8 scripts/crew2.py plan PLAN.json`. For approved Crew 2 jobs at any hour replace `plan` with `send` on the reviewed plan. Use the network-enabled local execution environment for dispatch. A sandbox connection failure after reservation can consume a full hold. Do not dispatch from remote environments or test connectivity with a paid prompt.
4. For audits verify the report hash and cited lines, then close through Crew 2. For patches inspect each job's `.round5/codex/JOB/report.md` and `changes.patch` serially. The adapter uses Flash in separate scratch directories, one shared pilot ledger and no automated reviewer. A review status means the patch matches assigned paths and passes `git apply --check`. Inspect actual changes, imports, assertions, data exposure and failure paths before integrating. Never execute unreviewed worker code. Check applicability again after any intervening change.
5. For a wrong proposal, isolate the failed assertion and relevant context in one fresh correction job. Include the prior job ID, expected and observed behavior and only reviewed excerpts. Never replay the full batch. A transport failure or hold stops further dispatch until diagnosed. Preserve successful siblings and the ledger. Leave failed work open. Ask the owner before any ChatGPT takeover. No paid retry loops.
6. Batch affected tests and build once per integrated change. Run scripted journeys on the same disposable build where possible. Stop a failing journey at its first useful diagnostic. Avoid repeated screen inspection and unchanged routes. Record one short result per outcome in the build log with job ID, accepted or rejected patch, revision, test result, remaining gap and any Astra takeover. Track verified outcomes and accepted patches per batch alongside requests, estimated cost and holds. The provider balance and ChatGPT quota are separate measurements.

## Claude Code Web · reusable prompt

> Read-only review of companion-app. Fetch work/round-5-integration and report its exact SHA. Read AGENTS.md and docs/round-5/handoff.md. Follow only the current reviewer assignment. Compare the pinned source revisions if available. Stop if you cannot access the specified checkpoint. Return at most three reproducible material defects or missing controls, each with source symbol, consequence and smallest regression test. Distinguish executed checks from static analysis. No code changes, commits, branch creation, pushes, PR changes, downloads of dependencies or paid calls.

## How a review reaches the writer

Codex checks the local branch, index and exact staged contents before committing. The owner controls publication. Each checkpoint records tested code SHA, scope, evidence, open risks and next action. The first planning checkpoint is not a combined app build. A report on an older SHA stays tied to that SHA.

Claude can read the published revision. For a finding that changes the plan, give Codex the single consolidated review with its SHA. If there are no actionable findings, no relay is needed. No need to paste routine updates or intermediate diagnoses. Do not switch the active checkout during a build. Use detached worktrees for comparisons.

## DeepSeek lane

[Provider pricing](https://api-docs.deepseek.com/quick_start/pricing/) · [Codex integration](https://api-docs.deepseek.com/quick_start/agent_integrations/codex/) · [Responses usage](https://api-docs.deepseek.com/guides/responses_api/)

Crew 2 Flash may run at any hour. The following windows apply to legacy launchers only. Weekends in UTC are entirely off-peak. India time this weekend stays open through Monday 28 December at 06:20 IST, including the launcher's ten-minute stop margin before the 06:30 peak. Regular weekday dispatch windows in IST are 00:00–06:20, 09:30–11:20 and 15:30–midnight. The launcher conservatively treats Chinese holidays as weekdays. Work already accepted by the provider can outlast a cutoff. Keep long runs away from the boundary. Recheck rates and hours if the provider changes them.

Use Flash for isolated implementation patches, test fixtures, read-only audits and failure summaries. Use Pro for a narrow second opinion only when a subscription reviewer is unavailable. Local checks decide correctness. Use the local launcher for all metered model requests in this plan. Run from the companion-app root. The first three commands are offline. The last command is a paid **example** with a fresh job name and explicitly selected files.

```powershell
python -X utf8 scripts/round5.py
python -X utf8 scripts/round5_codex.py
python -X utf8 scripts/test_round5_codex.py
python -X utf8 scripts/round5_codex.py picker-review-01 scripts/b041.py docs/round-5/b041-runs.json --task "Check the warm timing calculation and propose one deterministic negative control. Quote the exact formula. No edits." --send
```

- Flash and read-only are the defaults. Add `--edit` for a proposed patch in a scratch copy. Add `--model pro` only for a specific unresolved review. Use one job per bounded assignment. A split proposal shares its limits across all files. A job stops at 16 requests, a 15-minute CLI timeout or the budget check. Flash fixture writers in the Crew 1 helper phase have up to 16,384 output tokens including reasoning. All other responses retain the 8,192-token limit. Keep the final fixture short. No automatic retry or subagents. No change to the desktop profile.
- The launcher copies listed files into `.round5/codex/JOB/files`. Use only reviewed source or synthetic data, never real keys, signing material, conversations, account logs or private documents. The CLI can send the prompt, file excerpts and tool output to DeepSeek. Scratch copies limit edits. They do not constitute a confidential read sandbox. The provider key stays in the relay process. Logs, reports and patches stay local. The CLI uses fallback model metadata for these model IDs. Both routes were exercised.
- Read `report.md`, inspect `changes.patch` and verify paths. Run `git apply --check .round5/codex/JOB/changes.patch` on the intended checkout. Only integrate a reviewed patch on a matching base. Run focused local tests, the required negative control and relevant device journey. Build and run Gradle outside the model session with live flags and keys removed as in [Local commands](build-process.md#local-commands). One local integrator updates evidence and the queue.
- The ledger `.round5/codex/usage.sqlite` charges estimated USD from provider token counts, rounded up per response. Preserve it across sessions and days. Missing usage retains the full per-request reserve. The default cumulative pilot ceiling is **$3**. Assess actual accepted work per dollar before using `--after-pilot` on individual calls. This raises the cumulative ceiling to **$8.50 including the pilot**. Each Flash job is capped at $0.25 and Pro at $0.90. Conservative reservations of $0.18/$0.77 before each call can stop a job early. Do not delete the ledger, use a second checkout for billing, or bypass a stop with direct calls. This is local accounting, not a provider account limit. Old helpers, other clients and paid tests are outside it. Keep those off.
- Keep the $3 pilot ceiling for integration. Use the subscriptions for routine work. Leave the remaining $1.50 of the $10 outside the launcher. No API spend target.

**Pilot result.** Flash used five requests ($0.003686) to compute the eight warm values and produce a scratch patch. Pro used three ($0.007341) for read-only review. Both called the 29th of 30 the third highest. Pro used the wrong rank despite counting 59/240 samples above target correctly. Local tests independently verify the table. No pilot patch was applied. Use executable checks for timing, identity, money and state transitions. These two short runs do not predict the cost of 56 assignments.
