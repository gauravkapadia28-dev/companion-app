# Companion · one final personal version

> **Current resource plan, 27 December 2026.** Follow [the off-peak plan](off-peak-plan.md) for model assignments, spending, and handoffs. It supersedes the older Nano, Flash, Sol and Claude allocation instructions below. Keep the product checks, repair limits, independent reviews and evidence rules. Do not invoke legacy paid helpers in this plan.

[Queue](build-queue.md) · [Evidence](build-log.md) · [Task boundaries](implementation-briefs.md) · [PRD](prd.md) · [Technical checks](technical-planning.md#section-by-section-checks)

## Start here

Read [the shared checkpoint](handoff.md) and run `python -X utf8 scripts/round5.py` from companion-app. Follow the current scope and branch authorization. Verify the exact revision before relying on device results. Keep local credentials and real app data out of all tests.

<details>
<summary>Historical staffing and budget, superseded by the current plan</summary>

## Who does what

| Resource | Default assignment | Spending decision |
| --- | --- | --- |
| Mistral 5 Nano | Local code search, failing test, implementation, repairs, UI wiring, fixture runs and evidence | Plan against the low estimate of $10 until verified. Check actual use after B01 and B02 and after each B number. Keep $2 of the first $10 for fixes. |
| Direct DeepSeek Flash | Missing acceptance examples, difficult design choices, independent inspection of risky changes and diagnosis after repeated failure | Starting display $8.82. Allocate up to $1 for clarification, $4 for build reviews and diagnosis, $1.82 for integrated checks. Leave $2 unallocated. |
| Claude Code web, if available | Substitute for a difficult Flash review or provide a second opinion on a reproducible critical disagreement. Can fix one isolated defect with a regression test. | Optional. Skip when its allowance is low or the current files are unavailable. |
| OpenRouter · GPT-6.2 Sol | Independent consultant for unresolved blockers and material decisions after Flash. Use the [consultant procedure](#consult-sol) only. | Local allowance of ten attempts for Round 5, reserving USD 0.03 each. No fallback, automatic retries or other OpenRouter calls. |
| ChatGPT | One audit and critical repair session after B17 | No routine planning, handoffs or intermediate sign-offs. If allowance runs out, preserve the packet for renewal. |

These are suggested ceilings, not a forecast. Compare the last two tasks' spend with remaining work at B02, B06, B10 and B15. Reduce repeated context before adding funds. Only consider the optional $5 DeepSeek top-up if observed spend would consume the reserve before the remaining high-risk checks. The four days describe the allowance window. Keep the build order even if it takes longer.

</details>

## Work by journey

The [checkpoint](handoff.md) selects the work. Use [Crew 2](crew2.md) for current staffing, checks and corrections. Keep the full personal scope and acceptance criteria. Internal checkpoints let work resume without asking the owner to try partial builds.

1. Pick one complete screen or journey. Check prerequisites, the matching brief and existing evidence. Trace all actual callers once, including any separate creation, editing and Settings routes. Group related defects and controls on the same build.
2. Reproduce each gap. Reuse a failing test or recorded reproduction when the relevant code and fixture still match. Delegate independent work together. Keep small related changes with the same inputs in one proposal. Reserve independent audits for required boundaries or specific unresolved risks.
3. For repeated controls sharing the same implementation and persistence path, cover field mappings and edge cases with focused offline tests. Exercise a representative control on each distinct device route. Check the changed behavior and a negative control. Repeat on device for unique behavior, explicit device requirements, failures or changed shared dependencies. Preserve field-specific obligations in the queue.
4. For data loss, privacy, identity, billing, permissions, unwanted contact, migration and recovery, verify success and failure for each affected path. Inspect stored state and side effects. Exercise interruption, retry and stale results where relevant. Block final handoff on unresolved critical failures or a broken primary journey.
5. Run one combined build and affected tests per integrated batch. Run broader suites when shared behavior changes and at integration boundaries. At B closure compare evidence to the full brief and section checks. Fill gaps and reuse equivalent results from the same candidate. Keep mandatory independent reviews.
6. Make one coherent local commit when practical. Record revision, outcomes, checks, exceptions and open gaps in one short log entry. Reference Crew 2 history for job details. Keep routine plans and corrections in local scratch once closed unless needed for reproducibility. Continue to the next eligible journey.

### Independent review without ChatGPT

Use one fresh Flash or Claude review at each boundary below. Review the relevant changes together. A concrete failure found earlier gets checked immediately. Skip a duplicate review if the same revision and risks were already checked.

| After | Try to disprove |
| --- | --- |
| B02 | Unsupported or failed upgrades cannot write, lose data or launch workers. |
| B06 | Drafts survive interruption. A cancelled or shared key cannot leak context, switch roles or spend twice. |
| B10 | A mistaken join, correction or Forget cannot leak through search, a quote, a late result or background work. |
| B12 | Helper acceptance and Retry cannot replace newer work, send an unapproved draft or learn twice. |
| B15 | Dated facts, reminder delivery, media and web actions respect revocation, timing and spend even after restart. |
| B16 | Upgrade, import, restore, switching, deletion and rollback preserve only permitted data and authority. |

> Review only this change against the attached rule. Try an interruption, a stale result and a nearby valid control. Return at most three concrete defects with severity, file and symbol, triggering sequence, expected versus actual outcome, and the smallest regression test. Separate hypotheses from observed failures. If none, say what remains untested. Ignore style. Do not edit files.

Workers verify findings or Astra invokes existing checks. AGENTS.md requires explicit owner approval for any non-orchestration work by ChatGPT. Delegate eligible regressions and repairs through Crew 2. Close the audit against its pinned inputs before integrating changes. Follow the checkpoint for local-only work and the single writer.

### Local commands

From the repo root in a fresh PowerShell session, run paid development calls separately from app tests. The following clears keys and live-test flags only for the current shell and its children.

~~~powershell
Remove-Item Env:DEEPSEEK_API_KEY,Env:OPENROUTER_API_KEY,Env:MISTRAL_API_KEY,Env:LIVE_PROBES,Env:UPDATE_GOLDEN -ErrorAction SilentlyContinue
.\gradlew.bat --offline :core:test --tests '*CardMigrationTest' --console=plain
.\gradlew.bat --offline :core:test --console=plain
git diff --check
git diff --cached --check
git status --short
$env:ANDROID_HOME = Join-Path $env:USERPROFILE 'AppData\Local\Android\Sdk'  # use the SDK containing platforms\android-35
.\gradlew.bat --offline -PwithApp=true :app:assembleDebug --console=plain
~~~

Replace the focused test filter after B01. Stop on a failing command. Offline Gradle needs cached dependencies. For a fresh final run add `--rerun` immediately after `:core:test`. The Android module is opt-in locally. A successful core run says nothing about installation, TalkBack, battery, latency or real delivery.

<details>
<summary>Legacy provider commands, disabled for this plan</summary>

### Direct Flash on demand

In the shell with `DEEPSEEK_API_KEY`, create an ignored `.round5` directory if absent. Put the prompt and only the selected, sanitised material in a uniquely named UTF-8 text file such as `.round5/B06-review.txt`. Start with the review prompt above or a single missing decision. Use only fictional examples. No raw logs, private records, keys or whole workspace dumps. Review the preview before sending.

~~~powershell
New-Item -ItemType Directory -Force .round5 | Out-Null
# After preparing .round5/B06-review.txt
python -X utf8 scripts/round5_flash.py B06-review
python -X utf8 scripts/round5_flash.py B06-review --send
~~~

Only `--send` calls direct `deepseek-flash`. It checks the USD balance first, stops at or below $2, limits input to 24,000 bytes and output to 2,400 tokens, and writes advice to `.round5/B06-review.reply.md`. Read usage in `.round5/usage.jsonl`. One packet name permits one attempt. If interrupted, check billing and the reply before resubmitting. The balance check is a preflight, not a hard dollar cap. Monitor actual spend and keep calls serial. Existing Round 2 review scripts use OpenRouter and are outside this process.

### Consult Sol

Mistral implements and tests. Use Flash for analysis and the existing independent reviews. For an unresolved blocker, disputed interpretation, candidate selection or other material judgement, obtain Sol's decision before committing to that course. Reuse a recorded decision when its facts still hold. Routine implementation within those decisions needs no paid consultation. A consultant cannot change owner intent, grant permissions, increase spend, reset repair limits or waive evidence.

1. Read the latest build log and existing replies first. For a new question put one sanitized summary in `.round5/NAME.txt` under 6,000 UTF-8 bytes. Include the relevant rule, observed evidence, negative control, Flash's recommendation, alternatives and remaining limits. No private data, credentials, raw logs or workspace dumps.
2. Run `python -X utf8 scripts/round5_consult.py NAME` from the repository root. Review the entire preview. If safe and needed, run its printed command once in a separate development shell with OPENROUTER_API_KEY. Never expose keys to builds or app tests.
3. Read `.round5/NAME.sol.md` as advice. Check against the owner instructions, PRD and actual code. Record the decision, reported cost, controls and remaining work in the build log. Require local evidence before marking work complete. If inconsistent, unsafe or unavailable, preserve the blocker for Claude or the owner. Continue only independent authorized work.

The script requests only `openai/gpt-6.2-sol`, zero retention, no data collection, no fallback and at most 1,000 output tokens. Price ceilings are USD 2/10 per million input/output tokens. The USD 0.30 allowance is a conservative local reservation, not an account-wide billing limit. Keep the original ignored `.round5/sol-*.json` slots and usage.jsonl on this machine. Do not reset them, rename a repeat request, or run this from a fresh clone. An uncertain send blocks further calls pending billing review. Run `python -X utf8 scripts/test_round5_consult.py` for offline checks.

</details>

## Final personal handoff

Review the complete personal candidate internally against the PRD, queue and section checks. Run the full offline suites and integrated emulator journeys on the candidate. Verify the installed artifact and record its hash. Keep the owner-facing handoff to the final build, how to use it, verified behavior and material limitations. Keep release-only gates, physical-phone evidence and deferred TalkBack review visible in the internal tracker.

Prioritize data loss, permission leaks, unwanted sends, incorrect charges, stale results, broken upgrade or recovery and blocked core journeys. Reproduce critical findings, repair them under the supervisor procedure and rerun the affected checks. Record unresolved risks and missing evidence.

Keep release decisions with the owner. The personal handoff grants no publication authority.
