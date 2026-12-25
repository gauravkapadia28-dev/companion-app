# Build Companion with one final ChatGPT review

> **Superseded.** Work from [the build plan](../PLAN.md). This page is kept as history.

[Queue](build-queue.md) · [Evidence](build-log.md) · [Task boundaries](implementation-briefs.md) · [PRD](prd.md) · [Technical checks](technical-planning.md#section-by-section-checks)

## Start here

Open **companion-app** in the coding client that already runs Mistral 5 Nano. Use the current working tree. A remote checkout won't see local planning edits until they are shared. Keep ordinary implementation sessions outside ChatGPT. Paste this once per fresh Nano session.

> Run `python -X utf8 scripts/round5.py` from the repository root. Follow the printed assignment and docs/round-5/build-process.md. Implement, test and record the result. Continue through verified steps of the same B number while the checks stay green. Stop at the end of that B number, a blocker or the repair limit. Return the evidence and the exact next action. No publishing, real app data or paid calls from the app.

The command runs offline and prints the first unchecked step. B01 is one assignment. It reproduces a newer save being silently downgraded. Start it now even without an Android SDK. Before B02, make **Android SDK Platform 35** available in the SDK used by Gradle, then repeat the debug build below. Leave the project's SDK versions unchanged. A working Android build environment elsewhere can supply the same evidence for the same revision.

## Who does what

| Resource | Default assignment | Spending decision |
| --- | --- | --- |
| Mistral 5 Nano | Local code search, failing test, implementation, repairs, UI wiring, fixture runs and evidence | Plan against the low estimate of $10 until verified. Check actual use after B01 and B02 and after each B number. Keep $2 of the first $10 for fixes. |
| Direct DeepSeek Flash | Missing acceptance examples, difficult design choices, independent inspection of risky changes and diagnosis after repeated failure | Starting display $8.82. Allocate up to $1 for clarification, $4 for build reviews and diagnosis, $1.82 for integrated checks. Leave $2 unallocated. |
| Claude Code web, if available | Substitute for a difficult Flash review or provide a second opinion on a reproducible critical disagreement. Can fix one isolated defect with a regression test. | Optional. Skip when its allowance is low or the current files are unavailable. |
| OpenRouter · GPT-6.2 Sol | Independent consultant for unresolved blockers and material decisions after Flash. Use the [consultant procedure](#consult-sol) only. | Local allowance of ten attempts for Round 5, reserving USD 0.03 each. No fallback, automatic retries or other OpenRouter calls. |
| ChatGPT | One audit and critical repair session after B17 | No routine planning, handoffs or intermediate sign-offs. If allowance runs out, preserve the packet for renewal. |

These are suggested ceilings, not a forecast. Compare the last two tasks' spend with remaining work at B02, B06, B10 and B15. Reduce repeated context before adding funds. Only consider the optional $5 DeepSeek top-up if observed spend would consume the reserve before the remaining high-risk checks. The four days describe the allowance window. Keep the build order even if it takes longer.

## Repeat for each task

1. **Resume.** Check `git status --short`, the last log entry, dependencies and the matching [brief](implementation-briefs.md). Use the relevant PRD heading, linked technical section and nearby source and tests. Avoid loading the whole tracker. Preserve unrelated changes. Work only in companion-app.
2. **Resolve just the missing detail.** If two outcomes are plausible, have Flash propose one fictional starting state, action, expected result and counterexample. Require the supporting PRD heading. Nano checks the text and adds only a supported clarification to the PRD. If it changes user intent, permissions, spending or destructive behaviour, log a specific owner decision and continue independent work. Before B16, resolve format and switching decisions against the finished data inventory. Inactive companions stay deferred.
3. **Build one observable change.** Reproduce the defect or specify the new behaviour with a failing test or repeatable phone steps. Make the smallest complete change through its real callers. Run the focused check, a negative control and a restart or interruption where relevant. For UI, include Help, Back, focus, accessibility and offline recovery. Use fake endpoints and disposable fixtures.
4. **Repair with a limit.** Nano gets two focused attempts at the same failure. Then send Flash the invariant, small relevant excerpt, observed failure, controls and attempted fixes. Try one evidence-backed repair. If still blocked, use Claude if available or record the smallest reproducer and proceed only with independent work whose prerequisites passed. Never weaken a test to close a step.
5. **Check the whole B number.** Replay the full brief and matching [S rows](technical-planning.md#section-by-section-checks), including controls missed by the checklist. Run full core tests, diff checks and an Android build for app changes. Check new files too. Compare installed behaviour on a disposable device for Android journeys. Keep the final box open until combined checks and any required review pass.
6. **Record and continue.** Append one short [evidence entry](build-log.md). Tick only verified steps. Include unverified checks explicitly. If blocked, resume from that entry instead of rewriting working code. When moving past a blocker, select an independent task manually from the dependency table in the briefs. The offline helper always points to the first open item.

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

Nano reproduces each finding, adds the regression, fixes and reruns affected checks. A review response alone cannot close a check. Use Claude Code web only on the intended revision or a reviewed excerpt. For a fix, replace the last instruction with “Fix only the reproduced issue and add the regression. Report the diff and test evidence.” Keep one writer per file. Verify the returned diff locally. Never paste keys or private history into a remote session. Check branch automation before any push, since this repo has build and conditional behaviour publishing workflows.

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

## One final ChatGPT session

Have Nano assemble a one-page summary at B17. Include the baseline and candidate revisions, uncommitted files, a diff summary, each B and S mapped to test names or phone evidence, exact commands and counts, high-risk fixes, skipped checks, remaining decisions and the shortest repro for each open defect. Link evidence instead of pasting transcripts. Run tests on the actual candidate. Record device model, Android version, build, fixture and timings. Keep private data out.

> Audit the Companion Android candidate against docs/round-5/prd.md, the section checks and build-log.md. Start with the evidence and inspect the actual changed paths and tests. Prioritise data loss, permission leaks, unwanted sends, incorrect charges, stale results, broken upgrade or recovery and blocked core journeys. Reproduce critical findings, add failing regression tests, fix them in this session and rerun focused, full and affected Android checks. Preserve unrelated work. Report remaining issues by severity, unverified evidence and a release recommendation. Do not publish.

Release stays open for data loss, privacy breaches, unauthorised contact or spending, broken recovery or a blocked primary journey. Keep missing device and owner evidence visible. If the final session is unavailable, Nano and Flash can continue the same repair loop and refresh the packet. Completion should never depend on ChatGPT rewriting the app.
