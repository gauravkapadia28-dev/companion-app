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

## Waiting on you

1. **Item 1: which decision method to adopt.** The report compares them and lists the open questions in §7.
   Nothing is built until you pick one.
2. **Item 6: a fuller Studio redesign.** What's built is the shared Suggest button, used by shaping events, tags
   and profile text. Whether to go further is your call (plan, "Item 6").
3. **The orchestrator's five suggestions** (plan, "Orchestrator's own suggestions"). None of them is built
   without a yes:
   - one combined decision record per exchange;
   - extending the six-month simulation to the new features;
   - seeding backstory events from the existing biography;
   - showing each Studio field's recent past values;
   - using V4 Pro only for the weekly and monthly reviews.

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
- **Branch.** The second session could only push to `claude/optimistic-edison-fzk9sd`, so PRs #13 to #15 came
  from that branch instead of `claude/gallant-hopper-4ggsyg`.

## Spend

**$4.05 of the $13 hard stop.** That's $2.49 in the first session and $1.56 in the second, all through
`orcall.py` with zero retention on every call.

Second session, by model:

| Model | Spend |
|---|---|
| GPT-6.2 Sol | $1.18 |
| Gemini 4 Hydrogen | $0.25 |
| Kimi K3.1 Pro | $0.10 |
| GLM 5.3 Flash | $0.02 |
| Haiku 5.5 | $0.01 |
