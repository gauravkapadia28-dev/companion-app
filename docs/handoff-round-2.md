# Round 2 handoff (15 Dec 2026)

This note is for a new session that continues round 2. It records the state of the work, the rules from the owner's
brief, and how to drive the tooling. The plan is `docs/plan-round-2.md`; read its sections for the item you work on.

## Rules from the brief (still in force)

- **Role.** The orchestrator (Opus) drives the work and rarely builds. Models on OpenRouter (`OPENROUTER_API_KEY`) do
  the work. The owner's weekly Opus limit is nearly used up (88%, it resets Sunday morning), so keep the orchestrator's
  own reading and editing small. Let `scripts/review/autopilot.py` run the build, test, fix and review loop, and
  read its `summary.md`.
- **Budget.** $13 hard stop for the round: $10 plus up to $3 for the consultant models. Spend so far is in the
  ledger (see "Ledger" below).
- **Zero retention.** Every call that carries chat content or the companion's profile goes to zero-retention
  providers only. `orcall.py` sends `zdr: true` on every call. The app's `Router` and `SafetyFloor` enforce it in
  the app.
- **DeepSeek key.** The rule, verbatim: "DEEPSEEK KEY: env var DEEPSEEK_API_KEY. Use it ONLY for search API calls,
  after a model has defined its queries, and for nothing else. Never print it or commit it." (`dsearch.py` is the
  only user.)
- **Signing.** Do not change signing or the release key setup.
- **Behaviour version.** Each PR that touches `behaviour/` bumps `behaviour/VERSION` by one. The hard-coded
  versions in `core/src/test/.../FinishTest.kt` and `UpdateServerTest.kt` then shift by exactly one.
- **PRs.** Small PRs from branch `claude/gallant-hopper-4ggsyg` into `main`, each with tests. Merge after CI is
  green: `gh api -X PUT repos/gauravkapadia28-dev/companion-app/pulls/N/merge -f merge_method=merge`.
- **Excluded.** No world-fact guards, no book or film web checks, no moon phases or lunar festivals in code.
  Realism comes from behaviour, not world events. Any guilt-trip filter stays optional and user-changeable.
- **Asking.** Ask the owner only about major conflicts. Report at the end: what was built, what waits on him, where
  the decision report is, total spend, and any changes to the brief with the reasons.

## Done (merged to main)

| PR | Item | What |
|----|------|------|
| #6 | 12 | "StandaloneCoroutine was cancelled": a new message no longer cancels a running exchange. Fixed a broken test on main left by another session. |
| #7 | 14, 5, 10 | Models switched to `deepseek/deepseek-v4.1-flash-1214`; default compose cycle; closeness daily cap (user-editable); Get Reply / Wake them button. Behaviour v9. |
| #8 | 4 | Friction limits (12–36 h, a partial repair shortens it, 2 h afterglow), editable in Settings. v10. |
| #9 | 11 | Reply-to and emoji reactions, both sides. v11. |
| #10 | 3 | Open loops for both sides: due times, follow-ups, lapse on their own; Life → Loops tab. v12. |
| #11 | 2, 6 (slice) | Shaping events (backstory) with per-field Suggest (`SuggestField` in `Common.kt`, shared); Life → "Shaped them". v13. |

- **Item 1 report:** `docs/research/decision-algorithms.md`. Its log is `docs/research/decision-algorithms-log.md`.
- **Item 14 findings:** in the plan.
  - `deepseek-v4.1-flash-1214` has 14 zero-retention endpoints and takes images.
  - `deepseek-v4-pro-0813` has 9 zero-retention endpoints and is text only.
  - Both are unmoderated.

## In progress: item 7, personality tags (pushed with this note, not yet a PR)

The code is on the branch: `Tags.kt`, `TagsTest.kt`, `behaviour/settings/tags.json` (276 tags), the `tags` field
on the card, and the Studio tag picker. Behaviour v14. The spec is in `docs/plan-round-2.md` (Item 7); the build
brief that was used is copied to `scripts/review/briefs/pr7.md`. Read "Status at handoff" at the bottom of this
note for how far it got.

Next steps:
1. Run `autopilot.py test` (and `review` if it hasn't run) until core tests pass.
2. Open the PR and merge it once CI is green. If CI fails in `app/`, save the log and run `autopilot.py cifix`.

## Still to do (in this order)

1. **Item 9, profile text.** Plan section "Item 9". Job `profile_draft`; card fields `profileText` and a "use in
   replies" switch (default off). Reuse `SuggestField` and the Studio screen.
2. **Item 8, companion images.** Plan section "Item 8". Up to 10 images, a main image, daily or weekly cycling,
   job `companion_image_read` (flash-1214, fallback glm-5.3-flash, zero retention kept on), and job
   `image_prompt` for the combined prompt. If the budget runs short, cut item 8 first.
3. **Second loops PR.** The companion's own loops, created from LifeEngine storylines (plan, Item 3).
4. **Final report** to the owner, covering:
   - Changes to the brief, with reasons:
     - Flash was switched to -1214 (the owner asked).
     - Zero retention is kept on for image calls, which is stricter than the brief allowed.
     - Get Reply overrides the night rule.
     - Shaping-event saves skip the knock-on check (see the plan).
     - Qwen4-Max is not used: it has no zero-retention provider.
     - Consultants replaced the Pro-led planning and judging from item 7 on.

## Tooling (`scripts/review/`)

- **`orcall.py`:** guarded OpenRouter calls (zero retention, secrets stripped, ledger, budget). Roles:
  - FLASH = v4.1-flash-1214
  - PRO = v4-pro-0813
  - GLM = glm-5.3-flash
  - HAIKU = claude-haiku-5.5
  - Consultants: SOL = `openai/gpt-6.2-sol`, HYDRO = `google/gemini-4-hydrogen`, KIMI = `moonshotai/kimi-k3.1-pro`
    (zero retention via Fireworks)
- **`autopilot.py`:** use this.
  - `build BRIEF.md FILE...`: Sol writes the change, then the test loop (Kimi fixes, Sol takes over), then the
    review loop (Hydrogen, GLM and Haiku review; Sol judges and applies the fixes), then tests again. It writes
    `$BUILD_OUT/summary.md`.
  - The other modes are `review`, `test`, and `cifix LOG`.
- **`build.py`:** the older Flash/Pro loop.
- **`research.py`:** research rounds and debates.
- **`dsearch.py`:** DeepSeek search.
- **`failures.py`:** failing JUnit tests.
- **Environment for every run:**
  `REVIEW_BUDGET_USD=13 REVIEW_LEDGER=$HOME/.round2_ledger.json BUILD_OUT=<scratch dir>`.
- **Brief size.** A brief names the files to edit. Keep it to the spec; the models read the files themselves.
- **CI.** The app module builds only on CI. The workflow runs on pushes to `claude/**`, and logs land on the
  `ci-logs` branch.

## Ledger

The ledger lives in `$HOME`, so a new container starts without it. Seed it before the first call with the spend at
handoff (from "Status at handoff" below), for example:

```
python3 -c "import json,os;json.dump({'total_usd': SPENT, 'calls': 0, 'by_model': {}, 'seen_changes': {}}, open(os.path.expanduser('~/.round2_ledger.json'),'w'))"
```

## Repo quirks

- Git objects are SHA-256.
- `git fetch -q` sometimes exits 1 silently. Rerun it without `-q`.
- `build.py` and `autopilot.py` run `git add -N .`, which breaks `git stash`. Run `git reset` first.
- `./gradlew :core:test` needs network for the first build.

## Status at handoff (15 Dec, about 02:50 UTC)

- **Item 7 tags.** The autopilot review ran: Gemini Hydrogen, GLM and Haiku reviewed, and Sol judged and applied
  29 fixes. Core tests pass. The fixes: behaviour-version shifts corrected, cancellation no longer swallowed in the
  UI, stale and overlapping suggest requests handled, a picked custom label can't come back from a suggestion,
  whole-word matching for punctuation. The work is committed and pushed, and the PR is opened with this note.
  **Next:** wait for CI on that PR. If `app/` fails, save the log from the `ci-logs` branch and run
  `autopilot.py cifix`. Merge when green.
- **Lesson from that run.** The judge "tidied away" the tooling under `scripts/` because it was in the diff.
  `autopilot.py` now leaves `scripts/` out of the diff and drops any edit block aimed at `scripts/`. Keep tooling
  changes in their own commits.
- **Spend at handoff: $2.49 of $13.** Seed the ledger with 2.49.
