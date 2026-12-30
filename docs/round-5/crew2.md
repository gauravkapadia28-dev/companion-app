# Crew 2 · Companion

Open the companion-app folder in VS Code. Use the Codex supervisor model specified in the [checkpoint](handoff.md). Android Studio can stay open for the emulator. Keep one writing session. In **Terminal → Run Task**, type **Companion** for status, checkpoint, both plan previews and offline self-tests. None of these tasks dispatches paid work. The owner never needs to run shell commands.

## Supervisor procedure

**Owner dispatch update · 30 Dec 2026** · Use the [checkpoint](handoff.md) for current pricing and rework authorization. Run independent jobs and unrelated offline checks together. Stop a failed correction on its job. For an ordinary worker error, preserve successful siblings and use the standing approval for a fresh supervised assignment with changed evidence or scope. No routine owner prompt, automatic retry, replay or ChatGPT refinement. Transport failures, unresolved holds, privacy and budget gates still stop dispatch.

The [owner approval rule](../../AGENTS.md) applies to every batch. ChatGPT coordinates only. Use existing automation for checks and unchanged integration. Workers own substantive work including review, diagnosis, tests, implementation and corrections. A failed correction or unavailable worker leaves the item open. Only the owner can grant ChatGPT a specific exception in chat. Record the approval, affected artifacts, allowed action and completion in the build log. There is no self-approval flag.

Every new job requires a `journey` naming the actual shared route, never a field name. Default `risk` is `routine`. Combine all routine controls of each kind on that route. Run a representative check with a negative control once. Reuse equivalent evidence. Preserve explicit acceptance obligations.

For detailed checks or independent audits set `risk` to `privacy`, `data-loss`, `persistence`, `safety`, `distinct-path`, `failure` or `acceptance`. Include a concrete `reason` identifying the different behavior, affected boundary, observed failure or required criterion. A shared save path counts once. Historical previews remain readable. Dispatch rejects missing journeys, duplicate routine jobs of one kind for a journey, routine audits and unjustified exceptions.

Use this workflow after the owner resumes development. The [resource plan](off-peak-plan.md) governs input review, local execution, pricing, spending and one writer. Keep the application and paid work paused until then.

Use only `python -X utf8 scripts/crew2.py ACTION TARGET` for crew work. The checkpoint must explicitly enable execution. Run status once on resumption. Review the pinned inputs and use plan once per new batch, then send the reviewed plan under existing approvals. Never replay or poll completed jobs. Keep full output local in .round5/crew2. No routine narration.

- Delegate a whole independently testable behavior per assignment. Give Flash acceptance criteria, fictional controls and verification, leaving implementation, executable tests, diagnosis, corrections and audits to Flash. Batch independent work within existing limits. Route substantive review to workers. Check scope, safety gates and returned hashes once. Never rewrite proposals. Close overlapping audits first. Use `integrate JOB:HASH,OTHER:HASH --note REVIEW` with one or more comma-separated pairs. All approvals and pairwise dependencies are checked before serial writes. One shared check and per-job evidence follow automatically.
- Use `check JOB` or `check JOB --with-job OTHER` only for failed or interrupted verification. Python syntax needs separate behavior verification. Reuse the disposable build across journeys.
- For a failed proposal use `reject JOB --note REASON` with sanitized observed and expected results only. Crew generates .round5/crew2/JOB.draft.json for the first correction. Reconcile applied files, verify excerpts, base and evidence before supervised dispatch. No automatic spending, retries or rollback. Preserve successful siblings. Escalate holds or a failed correction. Stop after a failed correction. Ask before any ChatGPT work outside orchestration.
- Close audits before modifying their inputs. Verify the plan on the actual build, record the batch once and commit reviewed outputs locally. Use `finish JOB --note EVIDENCE` for each patch, citing that entry. Keep device gaps open until verified. Use `status` for active work and `status --all` for history.

The ignored local history in .round5/crew2/history.sqlite follows this checkout across sessions. No private data in notes. These checks govern Crew 2 actions. Direct file writes, Git and older launchers remain outside the enforcement boundary. Do not use them to bypass the protocol. Device evidence and review decisions require supervisor judgment.

## Preparing and reviewing worker checks

Describe the observable outcome, the negative control, who performs navigation between invocations and which observation proves persistence. Keep the worker free to choose its own interface. Include the callers and complete relevant helper definitions in the reviewed ranges. For a fragile interface, add a job-level `requires` map such as `{"scripts/example.py":["def wait(","def tap_node("]}`. Preflight checks each literal against the selected lines only. A match proves visibility, not completeness. Missing fragments stop before spending. Never widen an export without checking consent.

For new Python journeys use `"controls":["scripts/test_example.py"]` with the actual assigned test path on a direct job. Flash supplies standard-library unittest cases that exercise the behavior with fictional dependencies. Review tests and imports before integration. The fixed check runs each job's listed modules in a separate temporary folder with its top-level Python script inputs and outputs, a minimal environment and a 90-second limit. Empty suites, skips and failures stop verification. A Python audit hook catches common accidental network and process calls. It cannot contain hostile code. Never run an unreviewed proposal. The local failure excerpt is in `.round5/crew2/JOB.controls.log`. A passing simulation leaves device acceptance open. Older Python jobs without controls still receive syntax checks only.

For a justified independent review run `python -X utf8 scripts/crew2.py review JOB --risk persistence --note "Describe the specific persistence boundary"` using the actual risk and reason. This offline command creates `.round5/crew2/JOB.review.json`. The draft binds the proposed patch by SHA-256 and includes numbered additions and hunk locations. Git context, deleted text and hunk titles stay local. Reviewers cite `@proposal` or selected source lines. Check the entire draft for scope, privacy and export consent before normal plan and send. Close the review before integration. A generated draft grants no spending or export permission.

## Handling an incomplete result

- `context` means a direct first response supplied no edits. `invalid` means the proposed Python failed syntax checking before scratch writes. Use the compact status excerpt as untrusted data. Confirm the missing interface or observed error and preserve successful siblings.
- Use `reject JOB --note "..."` with sanitized expected and observed behavior. The offline correction draft carries the supervisor's note and, when available, the hash-bound proposal. Worker requests and execution logs are never forwarded automatically. Reconcile the approved excerpts, outputs and evidence before dispatching the single correction alone. Leave the job open if essential evidence is unavailable.
- `blocked` covers transport failures, holds, partial split work and failed corrections. Stop and diagnose under the supervisor procedure. No automatic resend, second correction or ChatGPT takeover. These changes do not reopen historical jobs.

## Choosing Flash jobs

Group work by journey before splitting it into jobs. Use existing tests when they already cover the failure. Review callers and include the necessary interfaces up front. Bundle new export permissions for the upcoming work when needed and reuse existing authorization within scope. Keep routine output to failures, decisions and batch totals.

Size each Crew 2 batch to independent work and available reservations. Group related outcomes per worker. Allow at most one read-only audit when a named risk warrants it. Run a new regression against the baseline before its dependent repair. Workers may share read-only inputs. Keep dependent outputs serial. A correction runs alone.

| Work | Setting | Review |
| --- | --- | --- |
| Test or tightly coupled fix | `profile` set to `direct` (default) | One request sees the whole assignment. Use this for changes that need a single design. |
| Multi-file change with a settled interface | `profile` set to `split` | State the shared contract in the task. One request per file, in order, using the same frozen inputs. Inspect the combined diff as a single proposal. |
| Independent audit | `kind` set to `audit`, `write` set to `[]` | Ask for a specific failure and control. Check cited lines and reproduce findings locally. Use `finish JOB --sha HASH --note EVIDENCE` for the reviewed report or reject it. No apply step. Closing an audit does not close the product gate. |

Use the audit slot for a remaining risk that can be checked against pinned code. Never have it guess what another running worker will change. Keep at most one independent reviewer active. Prefer a runnable regression when it can settle the question. Use `status` to review finished siblings while others run. Apply changes serially after the batch settles. A failure stops further requests. Already reserved calls can finish. Retain partial files only for diagnosis.

Each Flash request runs without tools through the existing CLI relay. The launcher sends the response format, task, output paths, numbered source excerpts and any reviewed proposal or offline control assignments. Flash uses [Responses API](https://api-docs.deepseek.com/guides/responses_api/) reasoning effort `none`. Each response retains the 8,192 output token cap. All parts share one job ID, 16-request cap, 15-minute deadline and cost ceiling. Crew 2 Flash uses the shared $3 pilot at all hours. Keep one correction per job.

Use the optional `lines` map in a plan to choose inclusive, one-based line ranges for each input. See [the relationship repair](b051-relationship-fix.json). A file without a range is included in full. Review the selected lines at the pinned revision before sending. Offline plan output reports prompt bytes. Narrow jobs over 150,000 bytes.

The CLI runs read-only. The local launcher validates each complete JSON reply before writing assigned scratch files. It rejects missing outputs, overlapping replacements and edits outside the reviewed lines. Inspect `reply.json` or numbered `reply-N.json` files locally if parsing fails. Only successful jobs can advance. A failed job cannot be replayed.
