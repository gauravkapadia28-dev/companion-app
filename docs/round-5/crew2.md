# Crew 2 · Companion

Open the companion-app folder in VS Code. Use Codex with Astra Medium throughout. Android Studio can stay open for the emulator. Keep one writing session. In **Terminal → Run Task**, type **Companion** for status, checkpoint, both plan previews and offline self-tests. None of these tasks dispatches paid work. The owner never needs to run shell commands.

## Supervisor procedure

Use this workflow after the owner resumes development. The [resource plan](off-peak-plan.md) governs input review, local execution, off-peak windows, spending and one writer. Keep the application and paid work paused until then.

Codex runs the following actions via `python -X utf8 scripts/crew2.py ACTION TARGET`. Start with status (no target). Review the source and run plan with the JSON path. Use send on the same path only during authorized supervised work. Use the active plans in [the checkpoint](handoff.md). Earlier B05.1 detail proposals are closed. No automatic retries.

- Review each scratch report and patch in .round5/codex/JOB. Check paths, assertions, privacy, side effects and correctness. Use apply JOB --sha HASH --note REVIEW with the reviewed hash prefix shown in status. Apply is serial and changes the working tree.
- Use `check JOB --with-job OTHER` for two independent applied jobs at one base. It checks both snapshots, compiles Python and combines affected Kotlin tests and the debug build. Use `check JOB` for a single proposal or to isolate a failure. Python syntax alone needs separate behavior verification. Reuse the same disposable build across journeys. Keep logs local.
- On failure use reject JOB --note REASON with the expected and observed result. Preserve successful siblings. Diagnose a hold before any more dispatch. For a supervised correction use a fresh single-job plan with corrects set to the rejected ID and the same outputs. Include sanitized failure evidence in the new task. Reconcile applied changes before repinning. Rejecting a job never reverts files. One correction per original. Record any necessary local takeover in the build log.
- Close audits before modifying their inputs. Verify the plan on the actual build, record the batch once and commit reviewed outputs locally. Use `finish JOB --note EVIDENCE` for each patch, citing that entry. Keep device gaps open until verified. Use `status` for active work and `status --all` for history.

The ignored local history in .round5/crew2/history.sqlite follows this checkout across sessions. No private data in notes. These checks govern Crew 2 actions. Direct file writes, Git and older launchers remain outside the enforcement boundary. Do not use them to bypass the protocol. Device evidence and review decisions require supervisor judgment.

## Choosing Flash jobs

Group work by journey before splitting it into jobs. Use existing tests when they already cover the failure. Review callers and include the necessary interfaces up front. Bundle new export permissions for the upcoming work when needed and reuse existing authorization within scope. Keep routine output to failures, decisions and batch totals.

A batch can contain two independent tests or isolated fixes in any combination and one read-only audit. Run a new regression against the baseline before its dependent repair. Workers may share read-only inputs. Keep dependent outputs serial. A correction runs alone.

| Work | Setting | Review |
| --- | --- | --- |
| Test or tightly coupled fix | `profile` set to `direct` (default) | One request sees the whole assignment. Use this for changes that need a single design. |
| Multi-file change with a settled interface | `profile` set to `split` | State the shared contract in the task. One request per file, in order, using the same frozen inputs. Inspect the combined diff as a single proposal. |
| Independent audit | `kind` set to `audit`, `write` set to `[]` | Ask for a specific failure and control. Check cited lines and reproduce findings locally. Use `finish JOB --sha HASH --note EVIDENCE` for the reviewed report or reject it. No apply step. Closing an audit does not close the product gate. |

Use the audit slot for a remaining risk that can be checked against pinned code. Never have it guess what another running worker will change. Keep at most one independent reviewer active. Prefer a runnable regression when it can settle the question. Use `status` to review finished siblings while others run. Apply changes serially after the batch settles. A failure stops further requests. Already reserved calls can finish. Retain partial files only for diagnosis.

Each Flash request runs without tools through the existing CLI relay. The launcher sends only the response format, task, output paths and numbered source excerpts. Flash uses [Responses API](https://api-docs.deepseek.com/guides/responses_api/) reasoning effort `none`. Each response retains the 8,192 output token cap. All parts share one job ID, 16-request cap, 15-minute deadline and cost ceiling. The supervisor, legacy helpers, off-peak window, pilot ledger and one-correction rule are unchanged.

Use the optional `lines` map in a plan to choose inclusive, one-based line ranges for each input. See [the relationship repair](b051-relationship-fix.json). A file without a range is included in full. Review the selected lines at the pinned revision before sending. Offline plan output reports prompt bytes. Narrow jobs over 150,000 bytes.

The CLI runs read-only. The local launcher validates each complete JSON reply before writing assigned scratch files. It rejects missing outputs, overlapping replacements and edits outside the reviewed lines. Inspect `reply.json` or numbered `reply-N.json` files locally if parsing fails. Only successful jobs can advance. A failed job cannot be replayed.
