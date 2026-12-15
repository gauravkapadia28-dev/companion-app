Approved suggestion 1: one decision record per exchange. Code already decides several inputs to each reply (Get Reply
force, busy/holding, crisis and honesty, a loop follow-up line, a friction line, whether a reaction is allowed, which shaping
events surface). Collect them into ONE object, built before the compose prompt, stored with the exchange like the recalled
memories, shown in the chat's long-press sheet, and asserted directly in tests. This is the single place a future decision
method (item 1) will plug in. Behaviour does not change: the same prompt text must come out as today.

CORE
1. New file core/src/main/kotlin/com/companionapp/core/Decision.kt:
   - `@Serializable data class ExchangeDecision(val exchangeId: Long, val at: Long, val availability: String,
     val forced: Boolean = false, val busy: Boolean = false, val held: Boolean = false, val crisis: Boolean = false,
     val aiQuestion: Boolean = false, val needsReply: Boolean = true, val quietAck: Boolean = false,
     val canReact: Boolean = false, val followUpLoopId: String? = null, val followUpIndex: Int? = null,
     val followUpLine: String = "", val frictionCause: String = "", val shapingIds: List<String> = emptyList(),
     val topics: List<String> = emptyList(), val move: String = "", val holding: Boolean = false,
     val replyTo: Int? = null, val reacted: Boolean = false)`
     `quietAck` = the "closing ok, seen is the whole answer" path was taken. `move`, `holding`, `replyTo`, `reacted` are
     filled in after compose/schedule (what came out), the rest before.
   - `fun ExchangeDecision.promptLines(...)`: NOT needed; instead keep the prompt assembly in Engine but make it read every
     code-decided value from the decision object (see 2), so the decision is the one source.
   - `object DecisionText { fun lines(d: ExchangeDecision): List<String> }` - plain words for the UI, no raw numbers or ids:
     e.g. "You tapped Get Reply, so it answered at once.", "It was asleep and woke up to answer." (forced + ASLEEP),
     "It was busy." / "It sent a holding line first.", "Safety mode: it answered with care and support resources.",
     "You asked if it's an AI, so it answered honestly.", "It followed up on an open loop: <followUpLine>",
     "Something still bothered it: <frictionCause>", "A reaction was allowed this time." / "It reacted with an emoji.",
     "Its past came into it: <n> shaped events" (use words: "one", "two", "a few"), "It didn't need to reply; seeing it was
     enough." (quietAck), "It replied to a specific message." Skip lines for false/empty fields.
2. Engine.kt exchange():
   - Build `var decision = ExchangeDecision(...)` right after followUp/picked/canReact are known (and for the quietAck early
     return, store a decision with quietAck = true before returning). Then build `extra` from decision fields
     (decision.forced, decision.busy, decision.held, decision.crisis, decision.aiQuestion, decision.frictionCause,
     decision.canReact, decision.followUpLine) - the produced prompt text must be byte-identical to today's for the same
     inputs. Compute frictionToRaise once (today it's called twice) and use it for both the line and raisingFriction.
   - After compose and schedule, copy in move, holding (isHolding), replyTo, reacted (whether a reaction was scheduled) and
     store it: `store.put(decisionKey(noticeAt), json)` with `private fun decisionKey(id: Long) = "exchange.decision.$id"`
     (the "exchange." prefix means the chat wipe already removes it; check Data.wipe CHAT deletes the "exchange." kv prefix,
     add it if not).
   - Public `fun decisionFor(exchangeId: Long): ExchangeDecision?`.
   - S9: in receive(), where undelivered companion messages are deleted, also delete the decision and recall keys of the
     exchanges those messages belonged to when no other message of that exchange remains (read their exchangeId before the
     delete). If Store offers a message-delete path for user-initiated deletes in core, do the same there.
3. Tests core/src/test/kotlin/com/companionapp/core/DecisionTest.kt (see EngineTest/ReactionsTest/LoopsTest for engine and
   FakeClient setups that drive a full exchange):
   - an ordinary exchange stores a decision with availability, topics and move filled; decisionFor returns it.
   - a Get Reply (forced) exchange has forced = true.
   - with a due loop follow-up, followUpLoopId/followUpLine are set and the compose system prompt contains followUpLine.
   - a crisis exchange: crisis = true, followUpLoopId null, canReact false, shapingIds empty.
   - quietAck path stores quietAck = true (seed the Random/FakeClient so needsReply=false takes that path, or test via a
     deterministic setup the existing tests use).
   - Data wipe of the chat removes decisions.
   - DecisionText.lines contains no digits for a decision with two shaping ids and a friction cause.
   - the existing EngineTest prompt assertions still pass unchanged (no prompt drift).

APP app/src/main/java/com/companionapp/ui/ChatScreen.kt: in the long-press "How did this one land?" dialog, under "What it
remembered for this reply", add a section "What it decided" (titleSmall like the others) with
`m.exchangeId?.let { app.engine.decisionFor(it) }?.let { DecisionText.lines(it) }` as bodySmall lines, or "Nothing recorded
for this one." when null or empty. Remember it keyed on m.id like `remembered`. Import com.companionapp.core.DecisionText.
