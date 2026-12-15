Item 1 decision, approved: option B, a rule table. Code picks the reply's STANCE from the reader's labels and the state, with a
seeded pick among equally good rows, and hands the writer a short imperative "move card". The compose model still writes and
still chooses reply/reaction/holding/none; it no longer decides the stance. Hard rules (crisis, honesty, no guilt) stay where they
are and always win. Builds on ExchangeDecision (Decision.kt): the pick is stored in it and shown in the long-press sheet.

CORE
1. New core/src/main/kotlin/com/companionapp/core/Stance.kt:
   - `@Serializable data class StanceRule(val id: String, val stance: String, val weight: Double = 1.0,
     val situation: List<String> = emptyList(), val tone: List<String> = emptyList(), val mattersMin: Int = 0,
     val mattersMax: Int = 5, val stage: List<String> = emptyList(), val availability: List<String> = emptyList(),
     val hourFrom: Int? = null, val hourTo: Int? = null, val needsFollowUp: Boolean? = null, val friction: Boolean? = null)`
     Empty list = any. hourFrom/hourTo local hour window (wraps past midnight when from > to).
   - `@Serializable data class StanceDef(val id: String, val card: String)` - card = one or two imperative sentences,
     with {{user}} and {{name}} placeholders.
   - `@Serializable data class StanceConfig(val enabled: Boolean = true, val stances: List<StanceDef> = emptyList(),
     val rules: List<StanceRule> = emptyList(), val topN: Int = 2, val repeatPenalty: Double = 0.5)`
   - `object StancePicker { fun pick(cfg: StanceConfig, facts: StanceFacts, recent: List<String>, seed: Long): String? }`
     where `data class StanceFacts(situation, tone, matters, stage, availability, hour, followUp: Boolean, friction: Boolean)`.
     Matching rules -> score = weight * (repeatPenalty if its stance is among the last 2 entries of `recent`, else 1.0).
     Group by stance keeping each stance's max score; sort desc (ties by first rule order); take topN; pick one with
     kotlin.random.Random(seed) weighted by score. No match or disabled -> null.
2. Behaviour.kt: new LAST constructor parameter `stance: StanceConfig = StanceConfig()`, loaded from "settings/stance.json"
   like loops/shaping.
3. behaviour/settings/stance.json - about 10 stances and 25-35 rules. Stances (ids and cards, short and imperative, no numbers):
   comfort ("Be there for {{user}}. Listen first, don't fix, don't change the subject."), celebrate, curious (ask one real
   question about what they said), banter (tease back, keep it light), share_own (bring in something from your own day that
   fits), plain_answer (answer the question directly, then stop), warm_short (short and warm, no question), plan_together
   (get concrete about the plan), wind_down (it's late: soft and brief), reassure. Rules mapping the reader's situation
   (banter, news, plans, question, comfort, venting, affection, goodnight, greeting, logistics, photo, other), tone
   (light | normal | serious | heavy), matters and hour to them, with several stances possible for common situations so the
   seeded pick varies (e.g. news+light -> celebrate 1.0, curious 0.8, share_own 0.4; venting -> comfort 1.0, reassure 0.6,
   never banter; heavy tone -> comfort only; goodnight or hour 23-5 -> wind_down; logistics -> plain_answer). Include at least
   one catch-all row (situation any) -> curious 0.5, warm_short 0.5, share_own 0.3.
   behaviour/VERSION +1; shift hard-coded behaviour versions in FinishTest.kt and UpdateServerTest.kt by exactly one (only if
   not already bumped in this diff).
4. Engine.kt exchange(): when not crisis and not aiQuestion and cfg enabled: facts from read (situation, tone, matters),
   card.stage, state.availability.name, local hour of noticeAt, followUp != null, frictionToRaise != null. recent = the
   stances of the last 6 stored decisions (kv "exchange.stances", a JSON list kept to 6; the "exchange." prefix is wiped
   with the chat). seed = noticeAt xor the engine's seeded rnd value used elsewhere (keep it deterministic under FixedClock
   + seeded Random in tests). Put `stance` (id) on ExchangeDecision (new field `val stance: String = ""`) and append to the
   compose `extra` one line: "\nHow to answer this time: " + filled card. Crisis/aiQuestion: no stance line (their own
   prompts lead). DecisionText.lines adds "Its approach: <stance in words>" (comfort -> "being there", celebrate ->
   "celebrating with you", etc.; a small map in DecisionText).
5. Tests core/src/test/kotlin/com/companionapp/core/StanceTest.kt:
   - repo stance.json loads via repoBehaviour(); every rule's stance exists; >= 8 stances; ids unique; every reader situation
     value is covered by some rule; no rule maps venting or heavy tone to banter.
   - picker: matching filters (situation, tone, matters range, hour window wrapping midnight); topN; same seed -> same pick;
     different seeds over 200 trials pick more than one stance for news+light; repeat penalty lowers a stance used twice
     just before; disabled or no match -> null.
   - engine: an ordinary exchange stores a decision with a stance and the compose system prompt contains "How to answer this
     time:"; a crisis exchange has no stance and no such line.

APP: none beyond what DecisionText shows in the existing sheet.
