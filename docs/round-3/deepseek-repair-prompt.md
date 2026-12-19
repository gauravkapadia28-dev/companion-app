# DeepSeek Flash repair prompt

Implement the post-audit repairs in companion-app only. Start with docs/round-3/repair-plan.md and audit-findings.md. Treat the former as the reviewed repair order and the latter as evidence to verify. Consult the Round 3 intent, spec and existing tests for product behaviour. Earlier audit-only and build prompts describe past work. Do not open Companion 2.

Preserve all current local work, including untracked code and tests. Record the starting revision and file inventory. Work through all five sections of the repair plan. Keep a resumable log in docs/round-3/repair-log.md. If resuming, check the tree and tests before repeating a step. Start each defect with a failing regression case where practical, fix the cause and run focused checks. Replace disposable observations with assertions that would fail on the original bug. Use fixtures and mock providers. Do not log real personal data or keys.

Prioritize outbound privacy, reliable forced turns and profile facts surviving into relevant replies. Include the extra timing, recovery and measurement checks from Codex. Don't treat a simulated response as evidence of model quality. Preserve prior working behaviour and backup compatibility. Investigate each suspected risk before changing its behaviour. For an uncertain high-impact change, keep the safer existing default, document the exact gap and proceed with independent work.

Keep changes local. No paid or live model calls, migrations for multiple companions, version or signing changes, release, push, merge or publication. Do not install on the owner's phone or ask for intermediate device testing.

Finish all feasible repairs and rerun the full checks. Write docs/round-3/repair-handoff.md as specified, covering every F and R item plus Codex's additional checks. Return the results for independent Codex review. Do not present the APK as ready for the owner yet.
