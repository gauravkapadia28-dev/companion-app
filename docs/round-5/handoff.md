# Round 5 · shared checkpoint

**Writer and integrator** Local Codex on `work/round-5`. **Scope** B04 and B05.
Claude Code Web can independently review the frozen revision. Only the writer changes
the branch. See [resource assignments and the review prompt](off-peak-plan.md).

## Resume here

- **Current blocker** At `4fb3029`, offline Android compilation failed before installation.
  FirstRunScreen.kt references a missing FirstRun.State.field on lines 131, 132 and 167
  and passes it to copy on lines 134 and 147. The three verifier unit tests passed.
  No B05 device result exists. The queue helper still prints the intentionally open B04.1.
- **Next local task** Reproduce the failure. Check the intended field ID and saved format,
  test old drafts with no field plus new drafts across serialization, restart and focus
  changes. Fix the mismatch and compile locally before launching an emulator. Use the
  cached Android SDK and Gradle dependencies. Do not start another benchmarking cycle.
- **Device return** Run `python -X utf8 scripts/b05_verify.py --serial emulator-5554 --disposable`
  on a fresh disposable emulator, substituting its verified serial. This clears app data.
  Record the exact tested revision, checked steps, failures and omissions. Review and
  commit only sanitized evidence including `docs/round-5/b05-verify.json`. A passing walk
  alone does not establish accessibility, photo recovery or every B05 inventory item.
- **Owner decision, 27 December** Shared editor B is the architecture. B04.2 through B05 proceed
  as an explicit exception to the B04.1 sequencing gate, not a waiver. B04.1 stays unticked.
- **Outstanding, revisit in B05 integration and before release** Against the unchanged targets:
  B's toggle P95 in creation with 0 picks was 150 ms against 100. The full option list is
  drawn after the first choices (deferred rendering). TalkBack is unchecked. No physical phone.
  No standalone performance repair cycles for now.
- **Scope gaps** Check gender, creation pictures and user-named fields against the PRD
  and the Not built entries in the build log. Track each missing requirement explicitly.
  Resolve existing requirements locally. Escalate only genuine product choices.
- **Stop** Do not start B06 before the device check of B04 and B05.

## Verification and handoff

1. Use the [briefs](implementation-briefs.md), [queue](build-queue.md) and matching PRD
   sections. Preserve the B04.1 decision above. Verify creation, activation exactly
   once without a key or greeting, nested navigation, quote, photo and restart. Check
   both callers, search, duplicate labels, stable return, guide routes and Help.
2. Apply the [build checks and repair limits](build-process.md#repeat-for-each-task).
   A remote review never substitutes for a build or an installed test. Use fictional data.
   No remote paid calls, workflow dispatch, releases, force pushes or changes to main.
3. Append a compact entry to build-log.md, tick verified items only and update Resume here
   with the tested SHA, evidence, unresolved controls and next owner. Transfer ownership
   only on a clean matching revision. If a cloud session cannot access the intended base,
   stop there. Return a patch for local review when branch writes are unavailable.
4. Report at a milestone, blocked device check, exhausted repair limit or required owner
   decision. Avoid model-to-model progress relays. Historical B04.1 diagnosis and raw
   samples remain in the build log and benchmark files.
