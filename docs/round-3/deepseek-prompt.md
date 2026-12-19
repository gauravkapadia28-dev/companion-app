# Prompt for DeepSeek Flash in Cline

Implement the approved improvements in companion-app only. Read docs/round-3/plan.md,
docs/round-3/deepseek-spec.md and docs/round-3/Companion app — my intent.md first. The intent document is
the authoritative product intent, including its answered questions at the end; where it and the plan
differ, the intent document wins. Use the detailed spec for build order and acceptance checks. Use the
high-level plan to resolve intent. If the spec is missing, report that dependency before editing. Ignore
historical builder prompts. Do not access Companion 2.

Check git status, current commit, behaviour version and local build instructions. Preserve existing user
changes. Compare the spec with live code and record any material differences. Keep a resumable log at the
path in the spec, defaulting to docs/round-3/build-log.md. On resuming, verify completed steps against the
working tree before continuing.

**Work categories — follow them exactly:**

- **Required implementation:** C0; Phase A steps A1–A5; Phase B steps B1–B8; Phase C steps C1–C4; Phase D
  steps D1–D9; Phase E steps E1–E3. Do all of these in dependency order.
- **Optional improvements:** O1 (targeted mechanical tag sets, only where D2 measurement shows a real
  gap) and O2 (surfacing consistency-check reports in the studio). Do these only after all required steps
  are complete; they may be skipped without failing the round.
- **Deferred work — do not implement or test this round:** F2 multi-companion migration and scenario S6's
  two-companion tests; mass mechanisation of prompt-only tags; per-cast inner state machines (rejected);
  full "loops detailed further" beyond the D8 bounded subset; live provider verification. Old-backup and
  old-card compatibility tests for the single-companion app remain required.
- **Design-only work:** F1 data-ownership design. Produce the design content in the spec; write no code
  for it.

Where the spec lists a proposed default for an undecided judgement call (J9–J13), follow that default and
record the choice in the build log — do not stop to ask the owner.

Work through all required steps in dependency order. For each step, reproduce the issue or add a failing
test where feasible, make the smallest coherent change, then run the relevant tests. Record step ID, files
changed, checks and outcome. Reuse the current engine, UI patterns, simulations and update system. Where
the existing implementation already satisfies the scenario, record the evidence and move on. Do not stop
between routine steps for approval.

Protect these outcomes throughout the build.

- Get reply now bypasses artificial waiting for one turn and can never end in silence: not via quiet
  acknowledgement, not via model move "none", not via a reaction-only outcome, not via empty output, and
  not via post-processing that removes all bubbles. A forced turn ends in a visible reply or a recoverable
  error with Try again. Test slow generation, quiet acknowledgement, retries, concurrent sends, double
  taps and app restarts without duplicate or lost delivery, and with no raw cancellation errors shown.
- Every selection is preserved: no arbitrary pick limits. Detailed picks and manual writing survive
  editing, drafting, refresh and backup, with any number of picks including one in the last section.
  Verify a college student of any age with weekend work. Test what reaches the actual reply request,
  including unrelated facts that should stay out.
- Use seeded clocks and fake routers for week-long continuity, model routing and picture cost tests.
  Assert outbound payloads per route. Ordinary conversation stays on ZDR routes; any decision-model call
  rotates eligible models, prefers ZDR, and a non-ZDR fallback sees limited profile items only — never raw
  chat, memories, images, keys or identifying user details. Never send real chats, keys or personal images
  to test providers. Keep search credentials separate and existing crisis and honesty protections intact.
  The guilt-trip scan becomes user-editable without weakening the compiled safety floor, crisis detection
  or AI-honesty guards.
- Selective context becomes the default once the spec's documented acceptance criteria (step C4) are met
  and recorded in the build log; that flip needs no further approval and is reversible through the
  setting.
- Keep data migrations reversible. Test old backups and old cards. The multi-companion migration (F2) and
  its two-companion tests are deferred and must not be implemented or executed this round. If an
  unresolved choice risks data loss, broader data sharing or new paid background calls, defer only that
  part, explain it and continue independent work.

Run the spec's full checks at the end, including the core suite and an Android debug build where available.
Audit the integrated journeys against the plan, collect findings with evidence, then fix in-scope defects
together and rerun affected checks. Distinguish automated checks, emulator observations and untested device
or provider behaviour. Never claim a pass for a skipped check.

Finish with a review handoff listing completed steps, changed behaviour, test commands and results,
remaining issues, assumptions, rollback instructions and one short phone walkthrough. Keep changes local.
Do not change signing, use paid services, push, merge, publish, release or bump behaviour without separate
authorization.
