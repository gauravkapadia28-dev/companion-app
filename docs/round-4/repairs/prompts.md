# Companion • repair runbook and copy-ready prompts

Open only E:/GitHub/companion-app in the model's extension. Use a fresh session per block. Copy the fenced prompt alone. Start A-M1 and A-N1 together. A-D1 may start after A-M1 while editorial work finishes. A-D2 needs both. Then run remaining D sessions in order. Both repositories may proceed independently. Only one production writer per repository. The earlier round-4 prompt files predate these repairs.

| Session | Model | Read | Requires |
|---|---|---|---|
| A-M1 | MiMo V2.6 Pro | [safety.md in full](safety.md) | none |
| A-N1 | Mistral 5 Nano | [editorial.md](editorial.md) | none |
| A-D1 | DeepSeek V4.1 Flash | [implementation.md section A-D1](implementation.md) | A-M1 |
| A-D2 | DeepSeek V4.1 Flash | [implementation.md section A-D2](implementation.md) | A-D1, A-N1 |
| A-D3 | DeepSeek V4.1 Flash | [implementation.md section A-D3](implementation.md) | A-M1, A-D2 |
| A-D4 | DeepSeek V4.1 Flash | [implementation.md section A-D4](implementation.md) | all prior lanes |

## Working rules

- The current working tree is the baseline, including uncommitted code and untracked files. Preserve prior work and audit records. Check status before and after. Do not reset, clean, stash, switch branches, commit, push, sign, publish, install, bump versions or use live services, real keys or personal data. Keep scope in this repository. No protocol changes or weakened safeguards.
- Read only assigned sections and relevant symbols. The numbered repair decisions here supersede conflicting audit suggestions. References to AD or BD are local DeepSeek audit IDs. BM and AM refer to local Mistral findings. Follow relative paths from the referenced plan file. No need for sibling checkout or original intent documents.
- A prerequisite completes when its handoff records implemented scope and passing relevant checks. Hardware-only blocks may carry forward. Do not build on a failed prerequisite affecting your lane. Record the dependency, complete independent work and report the blocker. Never invent policy to fill a gap.
- Code lanes own production and regression tests for their section. Confirm the old failure where possible and include healthy controls. Use temporary synthetic fixtures. Protect existing tests. Use focused offline Gradle tests during development and compile changed Android code. Final D session runs fresh full suites and counts tests from XML, recording skips and infrastructure errors. No APK delivery at this stage.
- Write docs/round-4/repairs/handoffs/SESSION.md replacing SESSION with the exact lane ID. Include status per task, changed paths, API or data compatibility notes, before/after observations, commands, results, outstanding tests and dependencies. For N1 a short pointer to editorial/summary.md and validation totals suffices. N1 may write only that handoff and its own preparation folder. Keep audit reports immutable.

### Offline verification from repository root

```powershell
.\gradlew.bat :core:test --offline --rerun-tasks --console=plain
.\gradlew.bat -PwithApp=true :app:assembleDebug --offline --console=plain
```

Audit reference was 847 tests with one gated skip. Check ANDROID_HOME and Git Bash, OpenSSL and Python availability if needed. These counts are comparison points only. Explain missing coverage. Do not turn on live probes.

## Prompts

### A-M1 • MiMo V2.6 Pro

```text
Work only in Companion (companion-app), session A-M1. Read docs/round-4/repairs/prompts.md only from Working rules through Offline verification, then docs/round-4/repairs/safety.md in full. No prerequisite handoff.
Implement A1, A2 and the A8 return boundary. Own readiness, transfer consistency, URI lifecycle and receipt handling. Preserve all existing A7/A8 changes. Run L01–07 with fake peers and the recovery probes. Leave explicit API notes for subsequent sessions.
Execute this assignment now. Follow the working rules, validate your output, write handoffs/A-M1.md under that repairs folder and stop. Do not start another lane.
```

### A-N1 • Mistral 5 Nano

```text
Work only in Companion (companion-app), session A-N1. Read docs/round-4/repairs/prompts.md only from Working rules through Offline verification, then docs/round-4/repairs/editorial.md. No prerequisite handoff.
Produce the four editorial tables and summary only. Process one filtered batch at a time. Never edit product files or decide ambiguous legacy meanings.
Execute this assignment now. Follow the working rules, validate your output, write handoffs/A-N1.md under that repairs folder and stop. Do not start another lane.
```

### A-D1 • DeepSeek V4.1 Flash

```text
Work only in Companion (companion-app), session A-D1. Read docs/round-4/repairs/prompts.md only from Working rules through Offline verification, then docs/round-4/repairs/implementation.md section A-D1. Read the A-M1 handoffs in docs/round-4/repairs/handoffs/ first.
Implement profile review, conflict isolation, reliable draft state and Send. Reproduce AD P2–4 and P15.
Execute this assignment now. Follow the working rules, validate your output, write handoffs/A-D1.md under that repairs folder and stop. Do not start another lane.
```

### A-D2 • DeepSeek V4.1 Flash

```text
Work only in Companion (companion-app), session A-D2. Read docs/round-4/repairs/prompts.md only from Working rules through Offline verification, then docs/round-4/repairs/implementation.md section A-D2. Read the A-D1, A-N1 handoffs in docs/round-4/repairs/handoffs/ first.
Implement the reviewed catalogue corrections, context-sensitive week editor and complete routine controls. Work in tested batches. Report unresolved editorial cases separately.
Execute this assignment now. Follow the working rules, validate your output, write handoffs/A-D2.md under that repairs folder and stop. Do not start another lane.
```

### A-D3 • DeepSeek V4.1 Flash

```text
Work only in Companion (companion-app), session A-D3. Read docs/round-4/repairs/prompts.md only from Working rules through Offline verification, then docs/round-4/repairs/implementation.md section A-D3. Read the A-M1, A-D2 handoffs in docs/round-4/repairs/handoffs/ first.
Implement safe backup recovery, native validation, detail identity and candidate key promotion. Exercise failure boundaries.
Execute this assignment now. Follow the working rules, validate your output, write handoffs/A-D3.md under that repairs folder and stop. Do not start another lane.
```

### A-D4 • DeepSeek V4.1 Flash

```text
Work only in Companion (companion-app), session A-D4. Read docs/round-4/repairs/prompts.md only from Working rules through Offline verification, then docs/round-4/repairs/implementation.md section A-D4. Read the all prior lanes handoffs in docs/round-4/repairs/handoffs/ first.
Run the final local regression pass. Add missing tests, fix reproducible regressions introduced by these repairs only and rerun affected suites. Hand off to Codex.
Execute this assignment now. Follow the working rules, validate your output, write handoffs/A-D4.md under that repairs folder and stop. Do not start another lane.
```

## Codex final review

After A-D4, inspect actual diffs including untracked files against the audit findings and open items. Independently reproduce critical failures with negative controls, review compatibility and resolve flagged decisions. Review editorial exceptions, old-profile round trips, simulation fixture changes, device performance and SQLite recovery. Run [paired cases](link-checks.md) with both repaired builds in an isolated trusted test environment, including a wrong-signer control. Preserve production trust pins. Verify Android-only gaps on available hardware or report exact blockers. Codex owns remaining fixes and the final readiness decision.
