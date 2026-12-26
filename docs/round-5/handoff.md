# Round 5 · shared checkpoint

**Owner** Duet Sonnet 4.6 High on `work/round-5`. **Scope** B04 then B05 only.
The current owner can implement, test and commit proposals on this branch. A second
agent, if useful, checks a frozen revision or writes tests in disjoint files.
Only the owner integrates and pushes. Keep one Duet model active at a time.

## Resume here

- **Current** B04.1, waiting for one device run of the picker reopen diagnostic. Code at
  `3bb124fab3d571df5eb20cae2801f7b493a70db5ad9a950e81c45e2b8d4e1e9c`, [log entry](build-log.md#b041--26-december-2026--reopen-diagnostic-ready-device-run-needed).
  Ignore the older Claude handoff for current status.
- **Device return** Pull `work/round-5`, start a fresh disposable emulator and run this from
  the repo root (change the serial if `adb devices` shows another):

  ```powershell
  python -X utf8 scripts/b041_trace.py --serial emulator-5554 --disposable
  ```

  **Needs** Python 3, the SDK with Platform 35 and the cached Gradle dependencies used for
  earlier offline builds. The script builds the debug APK, installs it and clears the app's
  data before every block. It refuses an emulator that already has Companion.
  **Expect** one verdict line each for `editing 0 picks` and `editing 150 picks`
  (`rejected`, `not_rejected`, `host_load`, `not_reproduced` or `incomplete`), and
  `docs/round-5/b041-trace.json`. Send that file back, or commit and push only it.
  **Resolves** whether composing and measuring the rebuilt picker accounts for reopens over
  200 ms. A build error is also a useful result: send its first error lines.
- **After the result** Pause remote writing during the transfer. Leave the queue open. A
  production repair needs a new authorization, since the earlier allowance is exhausted.

## Diagnosis already agreed

The measured Interests button in `SharedEditor.kt` sets `open = true` for both candidates.
It calls `PickedField` then `StableOptionPicker`. It bypasses `FirstRunScreen.openTopic`.
Timing runs from ACTION_UP to the first instrumented option draw. Back is separate.
All eight warm P95s exceeded 200 ms. Verify the baseline using
`python -X utf8 scripts/test_round5_codex.py` (offline). For n=30 use sorted index 28.

Test whether reopening rebuilds the picker and composes enough rows to account for the
delay. Correlate input, PickerVisit.start, visible row count, composition, layout and
draw. Check whether refresh and navigation persistence run before the measured endpoint.
Use system traces where available and add small debug markers when necessary. Do not
infer individual Kotlin timings from generic Perfetto slices. Compare same-picker
toggles as a host-load control. Record host memory and scheduling limits. State the
rejection rule before timing. No causal conclusion from correlated delays alone.

Start with one failing fixture. Counterbalance A/B/B/A and B/A/A/B, keep fields and
host load comparable, discard an explicitly identified warmup per block and save raw
samples including failures. Preserve the original benchmark as the acceptance check.
Do not pool different fixtures. Use a fresh disposable emulator only. The previous
AVD was removed. The scripts clear app data. Confirm the target and never assume a serial.

The old performance repair allowance is exhausted. This assignment covers gathering
new evidence. Do not retry speculative production fixes. If evidence requires a new
repair authorization, return one precise decision with the reproducer and expected
effect. Do not select an editor without meeting the existing behavior, accessibility
and timing checks and recording the decision.

## Continue without routine sign-offs

1. Check branch, status and remote HEAD. Fetch and fast-forward only on a clean matching
   branch. Never reset or overwrite divergent work. Read the latest log, the next
   [queue](build-queue.md) line and its [brief](implementation-briefs.md). Load only
   the relevant PRD, technical sections, source and tests.
2. Follow the [build checks](build-process.md#local-commands) and the existing repair
   limits. Use the platform's own model. Skip legacy prompts to call other providers.
   Run focused tests and negative controls, then combined tests at each milestone.
   Do not treat a missing SDK, a proposed command or a passing JVM test as device proof.
3. After verified B04.1, implement B04.2 and B04.3 in order. Check name-only activation,
   unnamed Bio, no key or greeting, nested return, Settings, Back, quote, unsent text,
   photo and restart. After all of B04 passes, continue through B05 field inventory,
   local search, duplicate labels, stable return, guide routing and Help. Stop before B06.
4. Commit implementation and executable checks separately from evidence when possible.
   Update **Resume here**, append a compact build-log entry and tick verified items only.
   Name the tested code SHA, exact commands, counts, failures, controls and remaining risk.
   Review staged paths and diff. Push only `git push origin HEAD:refs/heads/work/round-5`
   if authorized. If the remote advances, stop and reconcile before sharing more changes.
5. No progress relay through ChatGPT. At a device boundary, finish the runner and
   offline validation, push one checkpoint and give the owner **one** local command.
   Local operator checks out the same SHA, reviews the runner, runs it on a disposable
   target, then commits only sanitized results and the checkpoint to the same branch.
   Pause remote writing during that transfer. Resume from the updated checkpoint.
   A remote environment without push access should return a patch against its exact base.
   Report only a milestone, a real blocker, a required decision or a device handoff.
