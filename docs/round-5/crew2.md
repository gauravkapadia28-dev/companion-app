# Crew 2 · Companion

Open the companion-app folder in VS Code. Use Codex with Astra Medium throughout. Android Studio can stay open for the emulator. Keep one writing session. In **Terminal → Run Task**, type **Companion** for status, checkpoint, both plan previews and offline self-tests. None of these tasks dispatches paid work. The owner never needs to run shell commands.

## Supervisor procedure

Use this workflow after the owner resumes development. The [resource plan](off-peak-plan.md) governs input review, local execution, off-peak windows, spending and one writer. Keep the application and paid work paused until then.

Codex runs the following actions via `python -X utf8 scripts/crew2.py ACTION TARGET`. Start with status (no target). Review the source and run plan with the JSON path. Use send on the same path only during authorized supervised work. The first pair is [B05.1 tests](b051-tests.json). The [repair](b051-fix.json) has a recorded baseline failure. Its source inputs do not depend on the two new test files. No automatic retries.

- Review each scratch report and patch in .round5/codex/JOB. Check paths, assertions, privacy, side effects and correctness. Use apply JOB --sha HASH --note REVIEW with the reviewed hash prefix shown in status. Apply is serial and changes the working tree.
- Use check JOB. Python checks syntax only. Run the device journey separately. For Kotlin the fixed runner invokes affected core test classes and the offline debug build for app changes. Gradle handles incremental work. Keep logs local. Inspect the first useful failure only.
- On failure use reject JOB --note REASON with the expected and observed result. Preserve successful siblings. Diagnose a hold before any more dispatch. For a supervised correction use a fresh single-job plan with corrects set to the rejected ID and the same outputs. Include sanitized failure evidence in the new task. Reconcile applied changes before repinning. Rejecting a job never reverts files. One correction per original. Record any necessary local takeover in the build log.
- Check the plan's acceptance criteria on the actual build, record evidence and commit reviewed outputs locally. Use finish JOB --note EVIDENCE with the outcome and evidence location. Never claim a device pass from syntax or build results. Remaining gaps stay open.

The ignored local history in .round5/crew2/history.sqlite follows this checkout across sessions. No private data in notes. These checks govern Crew 2 actions. Direct file writes, Git and older launchers remain outside the enforcement boundary. Do not use them to bypass the protocol. Device evidence and review decisions require supervisor judgment.

## Flash patch jobs

Each batch job gets one tool-free Flash request through the existing CLI relay. The launcher sends only the patch format, task, output paths and numbered source excerpts. Flash uses [Responses API](https://api-docs.deepseek.com/guides/responses_api/) reasoning effort `none` for these jobs. The 8,192 output token cap, off-peak window, pilot ledger and supervised correction rules still apply. This leaves the supervisor and legacy helper settings unchanged.

Use the optional `lines` map in a plan to choose inclusive, one-based line ranges for each input. See [the relationship repair](b051-relationship-fix.json). A file without a range is included in full. Review the selected lines at the pinned revision before sending. Offline plan output reports prompt bytes. Narrow jobs over 150,000 bytes.

The CLI runs read-only. The local launcher validates the complete JSON reply before writing assigned scratch files. It rejects missing outputs, overlapping replacements and edits outside the reviewed lines. Inspect `reply.json` locally if parsing fails. Only a successful job with a reviewed `report.md` and `changes.patch` may advance through Crew 2. A failed job cannot be replayed.
