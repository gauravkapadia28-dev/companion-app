INTENT (from the owner; you, the engineer, design the details and build it, in one PR). Today the companion's inner state is
mood, energy, stress and social battery (Life.kt / LifeEngine.kt), reaching the reply model as one plain line. Add three layers,
all deterministic code (no new model calls), driven ONLY by things that actually happened, never by guessing the user's feelings:

1. Short-lived named emotions. Events set a named feeling (e.g. proud, worried, hurt, excited, relieved, lonely, irritated,
   grateful) with an intensity that fades over hours on its own. Sources: the reader's labels on the user's message (their news,
   friction/repair), the companion's own storyline steps and day-plan events, open loops opening/closing, shaping events
   surfacing. Several can coexist; only the strongest one or two reach the reply, as words, never numbers (A9/A10).
2. A slower mood underneath: emotions accumulate over days into a baseline (upbeat / flat / tense, etc.) that replaces plain
   decay-to-neutral, with its own slow half-life; it colours which emotions arise and how fast they fade.
3. Needs: connection, rest, novelty (you may add one or two if clearly useful). They rise and fall from what happens (long gaps
   without talking, busy days, sleep, sameness) and gently steer it (e.g. raise share_own/curious stances, a wish to text first
   inside the existing outreach gates, a tired tone). DEFAULT MODERATE: noticeable, never dominant, never guilt-tripping,
   never withholding comfort, never delaying replies; hard rules (crisis, honesty, no guilt) always win.

CUSTOMISABLE (user, in the studio): a "Feelings" section where the person can (a) see the current emotions, mood and needs in
words, (b) set or clear a current emotion and optionally write the reason(s) in their own words (the reason then reaches the
reply as part of the line), (c) tune dials per layer: on/off, how strong (gentle / moderate / strong), how fast emotions fade,
how quickly needs build, and which emotions are allowed; (d) turn each need on/off. Defaults live in a new behaviour/settings
file; user overrides are nullable fields in UserSettings, validated and clamped like the existing caps.

Integrate with what exists: ExchangeDecision gets the emotions/mood/needs that reached the prompt, shown in plain words in
"What it decided"; the stance picker (Stance.kt) may take mood/needs as extra rule conditions (add a few rules); the existing
friction system stays the source of hurt (don't duplicate it, read from it). Storage via the generic record/kv store, wiped
with its life, never sent anywhere but through the Router (no new calls needed anyway). Six-month SimulationHarnessTest gate:
needs and mood stay within bounds, no emotion line ever contains guilt phrasing, and moderate defaults keep emotion lines in a
minority of replies. Unit tests for decay, accumulation, needs, overrides and the user-set reason reaching the prompt.
behaviour/VERSION +1 with the usual test version shifts. App UI must compile on CI (exact imports, @Composable).
