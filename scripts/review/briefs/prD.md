Approved suggestion 3: seed shaping events from the existing biography, once. Existing characters start with an empty
"Shaped them" list. A one-time "Find events in their story" reads the card's biography (plus family/friends/home for
context) and drafts up to 5 shaping events. The user reviews each draft and keeps, edits or skips it; nothing is saved
without a tap. After it has run once (whatever the outcome) the offer goes away, but a "Look again" button stays available.

CORE
1. Shaping.kt ShapingAssist: `suspend fun seedFromBiography(): List<ShapingEvent>`:
   - card = engine.character(); if card.biography is blank -> emptyList() with no call.
   - system = behaviour prompt "shaping_seed_system" filled with name/user like systemPrompt().
   - user = "THE CARD\n" + engine.cardTextFor(card) + "\n\nEVENTS ALREADY RECORDED\n" + (existing events' titles, one per
     line, or "(none)") + "\n\nFIND THE FORMATIVE EVENTS IN THE BIOGRAPHY ABOVE."
   - job "shaping_seed". Parse {"events":[{title, when, what_happened, people:[..], processed, effect_now, triggers:[..],
     shows_up}]} with the same field rules as draft() (factor the per-event parsing of draft() into one private function and
     use it in both). Drop events with a blank title or blank what_happened, and events whose title matches an existing
     event's title (case-insensitive, trimmed). take(5). id = "" (the UI assigns ids on save via ShapingEvents.newId()).
   - Any exception -> emptyList(); rethrow CancellationException.
   - kv "shaping.seeded" = "1" once a call returned (success or empty) - `fun seeded(): Boolean` / set inside the function.
     ShapingEvents/Data.wipe LIFE must clear it (check the "shaping." prefix is wiped there; add if not).
2. behaviour:
   - prompts/shaping_seed_system.txt: you read the biography of {{name}}, a companion character {{user}} wrote, and pick
     out the few formative experiences in it that would still shape how {{name}} acts now (a loss, a move, a breakup, a
     win, a family pattern). Use only what the card says or plainly implies; never invent events, people or details that
     aren't there; if the biography has none, return an empty list. For each: a short title, when (as the card says it, or
     ""), what happened in one or two sentences, people involved by the names the card uses, processed (raw | working
     through it | mostly at peace | resolved), effect_now (one sentence: how it shows in the way {{name}} texts or reacts
     today), triggers (2 to 4 short words or phrases), shows_up (rarely | sometimes | often). At most 5. Nothing sexual,
     no diagnoses. JSON only: {"events": [...]}.
   - models.json job "shaping_seed": model "z-ai/glm-5.3", fallback "deepseek/deepseek-v4.1-flash-1214", maxTokens 1600,
     temperature 0.4, reasoning enabled false.
   - Behaviour.kt: add "shaping_seed_system" to the prompt list (as profile_draft_system was added).
   - behaviour/VERSION +1; shift the hard-coded behaviour version numbers in FinishTest.kt and UpdateServerTest.kt by exactly
     one (only if not already bumped in this diff).
3. Tests core/src/test/kotlin/com/companionapp/core/ShapingSeedTest.kt (see ShapingTest.kt):
   - blank biography -> no model call, empty.
   - parses two events from a FakeClient reply; drops a blank-title one, one duplicating an existing title, and caps at 5.
   - the request has the biography text and existing titles; job is shaping_seed.
   - seeded() is false before, true after a call (also after an empty result); failure (throwing client) returns empty.
   - Data wipe of life clears seeded and the events.

APP app/src/main/java/com/companionapp/ui/LifeScreen.kt, ShapedTab:
   - At the top: when the character has a non-blank biography, show either (not seeded and no events) a Note "Their story
     may already hold the events that shaped them." + Button "Find events in their story", or (otherwise) a TextButton
     "Look again in their story".
   - Tapping runs app.engine.shapingAssist.seedFromBiography() in app.scope.launch (try/catch, rethrow
     CancellationException; "Reading their story…" while running; Note "Nothing found this time." on empty).
   - Results show as a list of draft cards (title, when, what happened, effect now) each with buttons "Keep" (save with
     id = app.engine.shaping.newId(), createdAt/updatedAt = app.clock.now(), then remove from the drafts list and refresh
     the tab the way the tab's existing save does), "Edit" (open the tab's existing event editor pre-filled with the draft,
     if it has one that takes an event; otherwise Keep then open it), and "Skip". Use whatever names the tab already uses
     for the engine's ShapingEvents (check how ShapedTab saves events today).
