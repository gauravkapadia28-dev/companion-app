# Batch 3 brief (not run yet: budget used up). Run with scripts/review/autopilot.py build.

INTENT (one PR; fixes from a verified audit; minimal changes; add core unit tests where practical):

Life simulation (LifeEngine.kt):
1. ~345-350: awake time must stop accumulating at sleep onset (energy must not keep falling while asleep).
2. ~472-473: a full repair that only softens level-2 friction must return null (friction still present), not "cleared".
3. ~445-453: frictionNow() returns null for now < f.since, without changing stored friction.
4. ~522-523: after rain lowers the high, clamp high >= low.
5. ~510-525: weather for a date must not depend on whether the previous day is cached; derive prior-day inputs deterministically.
6. ~171-172: prune illness-draw marker keys older than the replanning window.
Other verified bugs:
7. Recall.kt ~198, 212-215: apply the tombstone (deleted memory) check before splitting into scored and pinned paths, so deleted memories are never returned.
8. Evolution.kt ~521-531: applyProposal() must apply only pending small proposals or approved, due big ones, once (mark applied atomically). ~517, 585-589: one failing proposal must not abort the batch (but cancellation and cap exceptions still propagate). ~759-764: reject effects with empty options before clamping. ~337-345: dedupe `seen` IDs and new items against items accepted in the same run.
9. Engine.kt ~537-538: gate the legacy reaction path on canReact && !crisis. ~761: unknown compose moves default to reply.
10. Web.kt ~137, 154-160: enforce HTTPS on every redirect hop (no downgrade to HTTP).
11. Outreach.kt ~396-398: skip expired ideas, require sendAt < staleAt; ~409-415: require slotMinutes > 0 (fall back to default); ~171-176: find the latest user message by role without the 200-message window; ~293-295/530-534: store the follow-up's id on the draft and mark that one done.
12. Loops.kt: ~132-138 "this <weekday>" = this calendar week, "next <weekday>" = next calendar week; ~141-144 on Sunday "this weekend" = today/current weekend; ~128,160-209 explicit 12:00/12pm is a parsed time, not "no time".
13. MemoryKeeper.kt: ~63-65 invalid nightlyAt falls back to the default time; ~96-102 non-positive capture window falls back to default; ~267, 310 compute "tomorrow 00:05" and the week's Thursday with local calendar dates (DST-safe); ~475-477 validate embedding count before writing any vector; ~157, 438 dedupe needs more than one shared token (and compatible kind).
14. Small: Slips.kt ~55-65 add the core offset before editing the token; Timing.kt ~62-67 require finite 0<lo<=median<=hi; JsonExtract.kt ~7-29 keep scanning after an invalid brace candidate; Evolution.kt ~297 compute the absence gap in local dates.
Behaviour of the companion must otherwise stay the same. Do not touch behaviour/ files.
