# Round 2 report (15 Dec 2026)

This is the end-of-round report the brief asks for. The plan is [plan-round-2.md](plan-round-2.md). The handoff
between the two sessions is [handoff-round-2.md](handoff-round-2.md).

## What was built

Every item from 2 to 12 has been merged into `main`, each with tests. Item 1 was research only, and item 13 is
the list of exclusions.

| PR | Item | What | Behaviour |
|----|------|------|-----------|
| #6 | 12 | Fixed "StandaloneCoroutine was cancelled": a new message no longer cancels a running exchange. | – |
| #7 | 14, 5, 10 | Models switched to flash-1214, with a default compose cycle. Daily cap on closeness growth (you can edit it). Get Reply / Wake them button. | v9 |
| #8 | 4 | Friction limits: 12 to 36 h, partial repair shortens it, 2 h afterglow. Editable in Settings. | v10 |
| #9 | 11 | Reply-to and emoji reactions, from both sides. | v11 |
| #10 | 3 (part 1) | Open loops for your side: due times, follow-ups, closing on their own. Life → Loops. | v12 |
| #11 | 2, 6 (slice) | Shaping events (backstory), and the shared per-field Suggest button. | v13 |
| #12 | 7 | Personality tag picker: 276 tags with near and far links, search, AI suggestions. | v14 |
| #13 | 9 | Profile text. The AI drafts it (length and voice options); a redraft asks first and can be undone once; Share button. "Use in replies" is off by default. | v15 |
| #14 | 8 | Companion images: up to 10 pictures. The main one shows in the chat header and on notifications and can change daily or weekly. Each picture is described, and the descriptions are merged into one image prompt you can copy. | v16 |
| #15 | 3 (part 2) | The companion's own open loops, from its life's storylines. They move as the story moves and close when it ends. Code only, no model calls. | v17 |

**Item 1 (decision algorithms):** the report is [research/decision-algorithms.md](research/decision-algorithms.md),
with simple explanations of each method. Its log is
[research/decision-algorithms-log.md](research/decision-algorithms-log.md).

## Second batch (approved by the owner after the first report)

The owner approved all five orchestrator suggestions, option B from the item 1 report, and the full Studio redesign.

| PR | What | Behaviour |
|----|------|-----------|
| #16 | V4 Pro for the weekly and monthly reviews. Six-month simulation gates for loops, friction, closeness and reactions. The closeness gate found a real bug: the daily cap limited only the average of the four bond dimensions, so trust could rise past it. Fixed. | v18 |
| #17 | One decision record per exchange (`ExchangeDecision`). It is shown as "What it decided" in the long-press sheet, and the reply prompt is unchanged. | – |
| #18 | Studio: earlier versions of each field, with "Use this". | – |
| #19 | "Find events in their story": drafts shaping events from the biography, each kept by hand. | v19 |
| #20 | Item 1 decision method (option B): a rule table (`stance.json`, 10 stances, 32 rules) picks how to answer, with a seeded pick and a repeat penalty. The writer gets one "How to answer this time" line. | v20 |
| #21 | Item 6 Studio redesign: one review screen for every kind of change (before and after, Accept, Edit or Skip per field); a guard that restores sentences the AI wasn't asked to touch; at most 3 fields per AI proposal. | v21 |
| #22 | Feelings: short-lived emotions, a slower mood and needs, editable in the studio. | v22 |

Caught by the orchestrator:
- In #19, the build had added home, family and friends to the card text that feeds every reply prompt. That was reverted, and they go only to the seeding request.
- In #21, the new Suggest note was reworded so it is true where the button is used: the backstory-event editor saves without review.
- The intimacy bridge's `snapshotJson()` now returns nothing while the `intimacyModule` setting is off, and its test compiles again, with a new test for the off state.

## Waiting on you

Nothing is blocked. Things to try and judge in the app:
- **The stance rules.** If replies feel stiff, the next step from the report is option A's scoring with dice on top of the table. The rules can also be tuned in `behaviour/settings/stance.json` without an app update.
- **The Studio review screen.** Save now always shows it. If that feels like too many taps for small edits, a "skip review when nothing else is affected" switch is a small change.

## Changes to the brief, and why

- **Flash switched to `deepseek-v4.1-flash-1214`.** You asked for it.
- **Zero retention stays on for image calls,** which is stricter than the brief allowed. Both image models have
  zero-retention providers, so no exception was needed.
- **Get Reply overrides the night rule (A1).** You asked for an explicit "answer now". It's labelled, it's the only
  way to get an instant reply at night, and the reply is written as if just woken up.
- **Saving a shaping event skips the knock-on check.** A backstory event adds to the card rather than changing a
  field, so the knock-on list would always be empty (plan, item 2).
- **Qwen4-Max isn't used.** It has no zero-retention provider.
- **Consultant models took over planning and judging from item 7 on.** Your Opus limit was nearly used up, so
  GPT-6.2 Sol, Gemini 4 Hydrogen and Kimi K3.1 Pro ran the build, test, fix and review loop
  (`scripts/review/autopilot.py`). The orchestrator only wrote the briefs, checked the privacy-critical parts and
  merged.
- **Companion images go in the existing `images/` folder** with a `companion_` prefix, not a new
  `companion_images/` folder. That way backup, restore, the path guard and delete-everything already cover them.
- **The companion's loops come from storylines only, not from plan blocks.** Storylines already cover the "outcome
  pending" cases, and building loops in code keeps the nightly cost flat.
- **Branch.** The second session could only push to `claude/optimistic-edison-fzk9sd`, so PRs #13 to #21 came
  from that branch instead of `claude/gallant-hopper-4ggsyg`.

## Spend

**$6.71 of the $13 hard stop.** That's $2.49 in the first session and $4.22 in the second ($1.56 for items 3 to 9, $2.66
for the second batch), all through `orcall.py` with zero retention on every call.

Second session, by model (first batch):

| Model | Spend |
|---|---|
| GPT-6.2 Sol | $1.18 |
| Gemini 4 Hydrogen | $0.25 |
| Kimi K3.1 Pro | $0.10 |
| GLM 5.3 Flash | $0.02 |
| Haiku 5.5 | $0.01 |
