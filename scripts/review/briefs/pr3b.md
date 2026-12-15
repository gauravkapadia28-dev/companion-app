Item 3, second PR: the companion's own open loops, made from its life's storylines (plan, "Item 3", companion side).
Pure code, no new model calls. The loop record, follow-up schedule, reply line and outreach use already exist in Loops.kt
(owner "companion" is supported); this PR creates, advances and closes companion loops from LifeEngine storylines.

CORE
1. Loops.kt
   - OpenLoop: add `val storyId: String = ""` (the storyline it follows; blank for loops from chat) and
     `val storyNote: String = ""` (the storyline's latest step, for the reply line). Both at the end of the constructor.
   - LoopsConfig: add `val fromStories: Boolean = true`. behaviour/settings/loops.json: add "fromStories": true.
     behaviour/VERSION +1 and shift the hard-coded behaviour version numbers in FinishTest.kt and UpdateServerTest.kt by
     exactly one (only if not already bumped in this diff).
   - New `fun syncStories(stories: List<Storyline>, now: Long = clock.now())`, idempotent, does nothing when
     !cfg().enabled || !cfg().fromStories:
     - Story ids already turned into loops are remembered in kv "loops.stories" (JSON list of ids), so a loop the user
       deleted is never recreated.
     - For each storyline with active && stage < 4 that is not remembered: create a loop owner "companion",
       what = title (prefixed "<who>'s " when who is not blank/"self"; e.g. "Meera's visa appeal"), kind "waiting_on",
       importance 3 when who is self/blank else 2, storyId = id, storyNote = last step text (take 200),
       dueAt = the storyline's nextStepOn (ISO LocalDate) at 18:00 in the clock's zone (clock.zoned / the same zone the
       DueParser uses), certainty "likely", dueText = e.g. "around Thu 17 Dec" (EEE d MMM, Locale.ENGLISH),
       createdAt/updatedAt = now, followUps = schedule(loop, now). Go through the same path as add() for the per-owner cap
       (enforceCap) but do NOT dedupe against an existing open companion loop by text if that loop has a different storyId.
       Remember the id.
     - For each loop with a non-blank storyId:
       - story gone from the list -> delete the loop.
       - story inactive or stage >= 4, loop open or muted -> state "done", closedAt = now, outcome = story's last step text
         (take 200).
       - loop open or muted and the story's nextStepOn date differs from the loop's due date -> new dueAt/dueText as above,
         followUps rebuilt with schedule(), storyNote = last step text; muted stays muted.
       - otherwise only refresh storyNote if it changed. Save only when something changed (updatedAt = now).
   - line(): for a loop with storyId, ignore the kind-based companion wording and return
     "Still going on in your life: <what>" + (if storyNote not blank: " (latest: <storyNote>)") +
     ". Bring it up only if it fits the moment." for every follow-up kind. Chat loops keep their wording.
   - lapse(): skip loops with a storyId (their story closes them).
2. LifeEngine.kt: add `var onNightlyDone: (Long) -> Unit = {}` and call it at the end of nightly() (inside the lock, after
   the steps ran, with clock.now()), wrapped in runCatching so it can never fail the nightly report.
3. Engine.kt:
   - in the init/where `life` and `loops` exist: `life.onNightlyDone = { now -> loops.syncStories(life.records.storylines(), now) }`
     (if Engine has an init block use it; otherwise set it right after `val loops` is declared, in an init block).
   - in the exchange, right before `loops.lapse(noticeAt)`: `loops.syncStories(life.records.storylines(), noticeAt)`.
4. Data.kt: no change needed (loops are records of kind "loop"); but make sure Data.wipe(LIFE) also clears kv
   "loops.stories" if it does not already clear the "loops." prefix — check and add only if missing.

TESTS core/src/test/kotlin/com/companionapp/core/StoryLoopsTest.kt (see LoopsTest.kt for setup):
   - an active storyline makes exactly one companion loop with storyId, due at nextStepOn 18:00, kind waiting_on; calling
     syncStories twice keeps one.
   - "<who>'s" prefix for a cast member's story; importance 3 for self, 2 for others.
   - advancing the story (new nextStepOn and a new step) moves dueAt, rebuilds follow-ups, updates storyNote.
   - story reaching stage 4 / inactive closes the loop as done with the last step as outcome; a muted loop is closed too.
   - a removed story deletes its loop; a loop the user deleted is not recreated on the next sync.
   - fromStories=false creates nothing.
   - line() for a story loop contains the title and the latest step and not "you mentioned".
   - lapse() leaves a story loop open past its due date.
   - LifeEngine.onNightlyDone wiring: after engine.life.nightly() with the fake model (or by invoking life.onNightlyDone
     directly if nightly needs too much setup), a saved active storyline has a loop.

APP: no change required. If app/src/main/java/com/companionapp/ui/LifeScreen.kt lists loops, add a small "from their life"
note under a loop whose storyId is not blank and show storyNote when present; keep it to a few lines.
