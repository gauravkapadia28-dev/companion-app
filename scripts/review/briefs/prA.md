Approved suggestions 5 and 2: V4 Pro for the weekly and monthly reviews; six-month simulation gates for the round-2 state.

1. behaviour/settings/models.json: jobs "evolution" (weekly review) and "consistency" (monthly check): model
   "deepseek/deepseek-v4-pro-0813", fallback "z-ai/glm-5.3" (the current model). Keep their other fields. No other job changes.
   behaviour/VERSION +1 (17 -> 18); shift the hard-coded behaviour version numbers in FinishTest.kt and UpdateServerTest.kt by
   exactly one. If any test pins the evolution/consistency model id, update it.

2. core/src/test/kotlin/com/companionapp/core/SimulationHarnessTest.kt: add gate tests that drive the real classes over a
   simulated six months (180 days) with the FixedClock and seeded Random already used in this file. Tests only; change main code
   only if a gate exposes a real bug (then fix the bug, never loosen the gate). Each test appends a line to the report like the
   existing ones.
   a. loopsLapseRatherThanNag: open ~40 user loops of mixed kinds/certainty over the period (Loops.add with various dueText),
      advance the clock in hourly or few-hour steps, each step take loops.dueFollowUp(now, emptyList()) and, when one is returned,
      markDone it as "in_reply"; call lapse(now). Gate: no loop's follow-ups are marked done more than
      max(cfg.maxChecks, number of follow-ups scheduled for its kind) and never more than 3; every loop with a dueAt is closed
      (lapsed or done) by its dueAt + lapseAfterDays + windowHours + 1 day; at most maxOpenPerOwner open per owner at any step.
   b. frictionNeverExceedsCap: over 180 days, raise friction at random moments (both levels) through the same public API the
      existing friction tests use (look at the friction tests / LifeEngine friction functions), with random partial repairs and
      brush-offs; step hourly. Gate: no friction record stays active longer than the configured hard cap (maxHours, user
      override precedence as in the code) plus one step.
   c. closenessGrowthCapped: run the nightly bond update for 180 days with consistently very positive inputs (whatever the
      bond-growth code consumes; see the closeness daily cap tests from PR #7). Gate: no single day's increase of any bond
      dimension exceeds the daily cap; values stay in range.
   d. reactionRunsVaryByDay: over 60 days with several exchanges a day, record whether reacting was allowed per exchange (the
      code path that computes canReact / the reaction propensity, see ReactionsTest). Gate: the daily allowed-rate is not
      constant (at least 5 distinct daily rates, standard deviation > 0) and the overall rate is within the configured bounds.
   Use the smallest public/internal API that exercises the real logic; if a needed function is private, test through the
   nearest public entry point rather than widening visibility, unless widening to `internal` is the only way.
