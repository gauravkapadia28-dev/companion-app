Follow-up to the decision-record change already in the working tree (Decision.kt, Engine.kt exchange(), ChatScreen): the
engine-level tests are missing. Add them to core/src/test/kotlin/com/companionapp/core/DecisionTest.kt, driving REAL exchanges
the way EngineTest.kt does (its private engine(...) helper and FakeClient; copy the helper into DecisionTest as needed, with a
FakeClient that answers the read job and the compose job with valid JSON and records every request). Do not change main code
unless a test exposes a real bug.
   - an ordinary exchange stores a decision: decisionFor(exchangeId of the reply) is not null, availability and topics (from
     the read reply) and move are filled.
   - a Get Reply (forced) exchange stores forced = true (use the same API EngineTest uses for Get Reply / KEY_FORCE).
   - with a loop whose follow-up is due (Loops.add with a dueText that makes a follow-up due at the exchange time; see
     LoopsTest), the decision has followUpLoopId and followUpLine, and the recorded compose request contains followUpLine.
   - a crisis exchange (a message the crisis rule catches, as EngineTest does): crisis = true, followUpLoopId null,
     canReact false, shapingIds empty.
   - the quiet-ack path (read reply with needs_reply false and a seeded Random that takes the 50% branch; try seeds until one
     does and hard-code it) stores quietAck = true.
   - DataWiper.wipe(store, CHAT) removes the stored decision.
