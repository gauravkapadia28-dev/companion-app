# Decision-algorithm research: round log

Panel research for [decision-algorithms.md](decision-algorithms.md), 15 Dec 2026.

## Brief given to the panel

```
QUESTION (from the app's owner): "Decisions should be made by deterministic processes, helped by small decision
models where useful, and then a reply model writes from the result." Research the possible methods for doing this
and their trade-offs, so he can choose one. Research only; nothing is being built yet.

THE APP: a private Android app; ONE user texts ONE AI companion that behaves like a close friend/partner with a life
of its own. Plain Kotlin core, SQLite on the phone, models via OpenRouter (cheap: DeepSeek V4.1 Flash, GLM 5.3 Flash,
~$0.1/M input). Today: a small model "reads" each incoming message into JSON (tone, situation, needs_reply, friction
0-2, repair, crisis...), code updates four state numbers (mood, energy, stress, social battery; decay to baseline),
relationship numbers, friction, a timed day plan (asleep/busy/free) that sets reply timing, memory recall with a
forgetting curve; then ONE compose model gets a long prompt with all of that in words and decides AND writes at
once (reply / holding line / nothing, what to bring up, how warm, whether to mention its day). The owner wants the
deciding pulled out of the writing model: what move to make, what to talk about, emotional stance, whether to raise
a grievance, react with an emoji or reply to a specific message, ask a follow-up about an open loop, etc.

DECISIONS IN SCOPE: per incoming message (move, stance, topics, length, follow-ups), proactive outreach (whether and
what to text first), and slower state (mood, friction, closeness). Constraints: runs on a phone, cheap, debuggable by
one person, behaviour tunable via JSON dials, must stay natural (not robotic or predictable), must keep hard safety
rules (crisis, honesty about being an AI, no guilt or pressure).

WANTED FOR EACH METHOD: how it works, ELI5 explanation, what it is good and bad at here, cost/latency, how
predictable/varied it feels, authoring and debugging effort, real precedents (games, chatbots, companion apps,
papers), and how a small model could feed it (as a sensor/classifier) without making the decision itself.
```

## Queries by member

### FLASH

- LLM router classifier small model structured output cost latency
- constrained decoding grammar JSON schema small LLM phone
- plan then write LLM dialogue manager separation decision generation
- companion chatbot architecture decide then write persona engine
- enum constrained LLM dialogue decision accuracy vs free text
- deterministic safety layer chatbot crisis detection rules
- Replika Character.AI Pi companion app architecture engineering blog
- two-call LLM pipeline latency mobile on-device classifier
- offline policy evaluation replay logged conversations dialogue policy
- LLM instruction following adherence to specified action plan
- OpenRouter small model latency cost per request benchmark
- chatbot decision generation disagreement fallback reconciliation
- dialogue policy error propagation classifier misclassification cascading
- Rasa dialogue policy TED policy small model action selection
- LLM plan adherence instruction following constrained action list
- companion app proactive outreach decision timing model

### GLM

- utility AI response curves companion chatbot decision design
- behavior trees vs GOAP vs HTN dialogue NPC decisions
- blackboard architecture chatbot decision pipeline debuggability
- deterministic decision tables rule engine chatbot tuning JSON
- utility AI top-k sampling noise avoid predictable NPC behavior
- behavior tree dialogue manager chatbot authoring cost
- hybrid rule engine LLM disagreement failure modes
- rule count maintainability threshold single developer expert system
- sampling vs argmax action selection NPC believability
- LLM proposes actions rules validate gate architecture
- small language model emotion intent classification accuracy benchmark
- utility AI solo developer tuning curves pitfalls
- proactive messaging timing companion chatbot Replika engagement
- seeded randomness dialogue variety perceived naturalness NPC
- hybrid utility behavior tree dialogue escalation architecture
- long-term perceived repetitiveness deterministic chatbot behavior study

### HAIKU

- OCC appraisal model emotion implementation game agents Gratch Marsella EMA
- PAD pleasure arousal dominance mapping LLM persona emotional state
- Sims needs motive utility decay agent behavior selection evaluation
- Bayesian filter user affect tracking dialogue companion robot emotion
- appraisal model chatbot believability user study
- PAD emotion model small LLM persona consistency
- companion app mood state naturalness perceived by users
- deterministic safety rules outside LLM emotional AI
- deterministic affect model vs single prompt LLM companion longitudinal naturalness study
- companion chatbot repetition drift rule-based emotion decay long-term evaluation
- emotional stance safety constraints AI disclosure guilt companion system
- noisy classifier output effect on utility-based action selection robustness
- single-user chatbot evaluation replay of logged conversations
- structured decision fields prompt leakage into LLM generated text
- LLM writer decision injection naturalness evaluation persona
- companion app A/B testing single user message history

## Debate after round 1

**Settled:**

- Tiered inference and cascade routers are irrelevant to a single-user phone companion. → Agreed. These solve multi-tenant cost/latency routing, not deterministic decision-making. With one user and cheap models, routing adds failure modes without benefit. Drop from consideration.
- ReAct, plan-and-act, GOAP, and HTN are for tool-using agents with environments, not per-message dialogue decisions. → Agreed. The app has no environment or long-horizon tool use; a per-message move is a single-step choice. These methods do not transfer. Drop.
- Constrained decoding guarantees only syntactic validity, not semantic correctness. → Agreed. A grammar-valid JSON can still contain a wrong decision. Constrained decoding is useful for ensuring structured output from a small model, but it does not replace the decision logic. Keep as a technique, not a decision method.
- Enum-constrained LLM output + rule-based state machine is the most directly relevant pattern but has weak evidence. → Agreed. The hybrid dialogue-management pattern and Rasa's Decision Rule Table are conceptually aligned with the owner's goal, but no ablation or naturalness study exists. This is a primary candidate requiring further research.
- Utility AI with deterministic argmax is predictable and repetitive. → Agreed. The Sims precedent shows utility AI can feel scripted if always picking the top action. Need evidence on sampling among high scorers or noise injection to preserve variety. Keep utility AI as a candidate but with this caveat.
- OCC, appraisal theory, and PAD are emotion/state models, not decision architectures. → Agreed. They inform the state layer (mood, energy, friction) but do not decide moves, topics, or stances. Keep for state modeling, not for the decision layer.
- Sentipolis believability gains drop for smaller models. → Agreed. The caveat is directly relevant because the app uses flash-tier models. Continuous PAD may not yield benefits here. Treat as unproven for small models.
- revive-my-lover is a weak precedent with no adoption evidence. → Agreed. It is a PyPI toy, not a validated system. Drop as evidence, but its probabilistic outreach idea may be noted as an untested concept.
- Project Sue's principle that channel facts should be defined by deterministic facts, not guessed by the LLM, is relevant. → Agreed. This supports the owner's direction: deterministic layer should own facts like time, state, and safety rules. Keep as a design principle.
- DLBP and sr-zero are relevant deterministic decision models. → Agreed. DLBP provides a traceable pipeline with typed state; sr-zero offers rule-based decisions with provenance. Both are candidates for the decision layer. Keep.

**Dropped:**

- Tiered inference (Fireworks, dynamic-model-router) — off-target cost routing.
- ReAct vs plan-and-execute (Atlan) — agent-task trade-off, not dialogue.
- PLAN-AND-ACT (Aliyun) — long-horizon tool use, not per-message.
- LD-Agent — memory/persona retrieval framework, not a decision method.
- Multi-model persona architecture (Zenodo) — contradicts on-device constraints.
- revive-my-lover — no adoption evidence, toy.
- Sentipolis — believability gains drop for small models; not usable as stated.
- OCC and Smith & Lazarus as decision support — theory only, no mapping to texting decisions.
- Bayesian/DBN and fuzzy logic as decision methods — thin evidence, mostly mood estimation from sensors.
- Grammar Pruning — entity extraction, not decision quality.

**Next angles:**

- FLASH: Research enum-constrained LLM decision quality vs free-text, latency of two-call pipeline on phone, authoring cost of rule tables/utility curves, safety enforcement in deterministic layer, and precedents from actual companion apps. Angles: compare decision accuracy and naturalness when a small model outputs only an enum vs a full plan; measure end-to-end latency for classifier+decision+writer on a mid-range phone; survey Replika/Character.AI/Pi public engineering posts for decision-layer patterns. Search terms: "enum constrained LLM dialogue decision", "rule-based dialogue manager LLM", "companion app architecture decision layer", "deterministic safety layer chatbot", "two-call LLM latency mobile".
- GLM: Research utility AI sampling/noise to avoid predictability, behavior tree suitability for per-message dialogue decisions, authoring cost comparison between utility AI and FSM/BT, and hybrid rule+LLM failure modes. Angles: test top-k sampling over utility scores in a simulated companion; quantify number of rules/curves a single maintainer can manage before behavior degrades; document cases where rule layer and writer model disagree. Search terms: "utility AI sampling variety", "behavior tree dialogue manager", "hybrid LLM rule decision failure", "authoring cost utility AI vs FSM", "deterministic decision layer naturalness".
- HAIKU: Research appraisal models in text companions, PAD for small models, state-driven vs prompt-driven naturalness, decay-driven mood failure modes, and safety constraints in emotional models. Angles: run A/B tests comparing state-driven decisions vs prompt-only on perceived naturalness; simulate long-term mood decay to detect sticky/oscillating states; examine how hard safety rules can be enforced outside the LLM. Search terms: "appraisal model chatbot believability", "PAD emotion model small LLM", "companion app mood state naturalness", "deterministic safety rules emotional AI", "state-driven vs prompt-driven dialogue".

## Debate after round 2

**Settled:**

- Lilo Engine's benchmark numbers (100% recall, <5% FPR, 96.4% intent) are not credible evidence for this app; use only its architectural pattern (deterministic safety pipeline, structural invariants) as inspiration.
- Constrained decoding findings are not directly actionable on OpenRouter because the owner has no serving-side token-masking control; however, the abstention principle (always include an escape token in any schema) is a valid safeguard if structured output is ever used.
- Game AI FSM/BT/GOAP/HTN comparisons and production standards are not transferable to a single-user companion; only utility scoring with sampling among top actions is relevant.
- MATE, Project Sue, DLBP, revive-my-lover, sr-zero, and the multi-model persona architecture are unvalidated hobby artifacts and should be dropped as evidence.
- Sentipolis, Auri, PAIR, PAD activation steering, ReAct loops, and preference-aligned distillation are irrelevant or too weak for this decision.
- Utility AI, appraisal theory, and Bayesian/fuzzy state modeling are the viable deterministic core candidates.
- The hybrid pattern (LLM proposes moves, deterministic rules gate them) is the strongest fit but lacks direct precedent.

**Dropped:**

- ReAct-style loops outperform static planning (ALFWorld 34-point gain) — irrelevant to a texting companion.
- Tiered inference router cost reduction (60–80%, 10–40x faster) — cloud-serving context, no phone/OpenRouter numbers.
- Cascade router (free keyword rules → ML classifier → heavier model) — same cloud-serving irrelevance.
- Constrained decoding benchmarks (StructureBench, Grammar Pruning) — not actionable without serving-side control.
- Multi-model companion architecture (Zenodo) — unvalidated.
- Project Sue — unvalidated design sketch.
- Lilo Engine bench numbers (100% recall, 28.7ms, etc.) — overclaimed self-reported synthetic benchmark.
- MATE emotional kernel — unvalidated solo preprint.
- PhantomFill and MetaTool abstention experiments — specific token-masking results not actionable; keep only the escape-token principle.
- Field order inside constrained schema — folklore from a GitHub interview repo, not tested on target models.
- Behavior trees production standard, GOAP declining, HTN, Bitpart Aesop, FSM/BT prototyping times — game-studio multi-NPC context, not solo companion.
- NPC dialogue experiment (FSM 2.3 vs LLM 4.8) — strawman FSM, irrelevant to decision layer.
- Static rule systems cannot handle novel situations (~40% missing rules) — not applicable to a small curated move set.
- Deterministic gate-only rule methods and LLM judge same-source bias — weak sources, unproven.
- revive-my-lover, sr-zero, DLBP — unvalidated PyPI/Zenodo artifacts.
- Sentipolis, Auri, PAIR — small-sample studies, model-dependent, not evidence for deterministic kernels.
- PAD activation steering — requires local model/logit access, not available on OpenRouter.
- Preference-aligned distillation (PAD) — about training small models, not decision architecture.
- Cognitive reappraisal chatbot scripted feel — keep only as a risk note, not as a method.

**Next angles:**

- FLASH: Research offline evaluation of decision policies by replaying logged conversations against candidate policies; measure cost/latency of a second small-model call per message on OpenRouter (DeepSeek/GLM Flash); test plan adherence of the compose model when given a fixed move; identify fallback patterns when decision layer and writer disagree. Search terms: 'offline policy evaluation conversational agent replay', 'LLM plan adherence instruction following fixed action', 'OpenRouter small model classifier latency cost', 'decision-writer disagreement fallback chatbot'.
- GLM: Research sampling vs argmax in utility action selection for perceived naturalness; estimate authoring effort for a solo developer building a utility/BT hybrid; find hybrid precedents where an LLM proposes moves and deterministic rules gate them; measure small-model classifier error rates on conversational tone/situation labels. Search terms: 'sampling top-k utility actions believability', 'solo developer authoring utility AI companion', 'LLM propose rules gate chatbot', 'small language model emotion classification error rate'.
- HAIKU: Run or find a head-to-head comparison of deterministic state kernel + small sensor vs single-prompt compose on the same conversations, rated for naturalness and variety over multi-day runs; investigate longitudinal drift and repetition in decay-rule systems; examine whether a deterministic affect layer can violate hard safety rules (AI disclosure, no guilt) through emotional stance choices; test how noisy sensor JSON affects utility curves. Search terms: 'deterministic affect model vs LLM single prompt longitudinal naturalness', 'companion repetition drift rule-based emotion', 'safety constraints deterministic emotional stance', 'noisy emotion classification utility AI'.

## Debate after round 3

**Settled:**

- Hard safety rules must be deterministic gates outside any LLM; lower layers override higher; no second LLM judge for gating because it shares blind spots with the first model.
- The decision layer should be deterministic or rule-based, with small models used only as sensors/classifiers; learned policies can collapse to near-unity intervention and need explicit deterministic gating rules for deployment.
- For variety, avoid argmax over utility scores; use seeded random among top-N candidates (deliberate dither) or temperature-based sampling, with the seed logged for replayability.
- Structured output from small models: put reasoning before the answer in the schema; include a legal escape/abstain enum; pin a known-good provider and disable fallbacks for strict decoding.
- Utility action selection with response curves is the most promising classical method for move/stance/topic selection, but it must be hybridized with an LLM writer.
- Persistent emotional state (mood, energy, stress, social battery) improves perceived coherence; the existing four-state decay is sufficient, and MATE/PAD/quantum models are unnecessary.
- Proactive outreach timing and day-plan scheduling are best handled by a deterministic scheduler or state machine, not by an LLM.

**Dropped:**

- medRxiv crisis bench stats (100% recall, 28.7 ms latency) as unverified preprint; keep only the Simplex architectural principle of safety as structural invariant.
- MATE papers (both versions) as single-author, non-peer-reviewed, with decorative quantum density matrices.
- PAD-space activation steering (requires local model weights, irrelevant to OpenRouter API).
- SENTIPOLIS and Auri/PAIR specific effect sizes as evidence; keep only the general motivation that persistent emotion state is valued.
- dsh-companion-persona plugin magic thresholds (shock>=0.20, etc.) as unvalidated design choices.
- solvi 150M cross-encoder zero-shot numbers as evidence for small-model decider; keep only the hash-chained replay trace idea if needed.
- NPC FSM/BT/GOAP benchmark numbers as low-resolution ordinal data; keep only the hybrid recommendation and the utility/dither concept.
- PhantomFill/MetaTool benchmark fabrication percentages as overgeneralized; keep only the field-order and escape-enum lessons for constrained decoding.

**Next angles:**

- FLASH: Research concrete decision-boundary architectures for a single-user companion: compare one small model emitting a full move-plan JSON vs multiple narrow classifiers vs rules-over-state. Include authoring cost, on-phone latency, and error propagation from reader mislabels. Search terms: 'companion chatbot decision layer utility AI', 'small model classifier action selection companion', 'deterministic dialogue manager LLM writer', 'error propagation classifier dialogue policy'.
- GLM: Research proactive outreach timing and hybrid composition: how to combine utility for stance with a behavior tree/state machine for escalation and a hard safety gate. Measure repetition and perceived naturalness over weeks. Search terms: 'proactive messaging timing companion app', 'hybrid utility behavior tree dialogue', 'perceived repetitiveness deterministic dialogue', 'seeded randomness dialogue variety'.
- HAIKU: Research evaluation method for one person and how the compose prompt should receive the decision without rigidity: replay logs, A/B on own message history, structured fields vs prose leakage. Search terms: 'single-user chatbot evaluation replay', 'prompt leakage structured decision fields', 'LLM writer decision injection naturalness', 'companion app A/B testing one user'.

## Debate after round 4

**Settled:**

- kzndotsh/companion ADR: settled as a directly applicable design template for proactive outreach gating and shadow-mode evaluation, but not as evidence of efficacy.
- Deterministic gate/core pattern: settled as a useful architectural pattern for safety and debuggability, but it does not guarantee correctness and must be paired with evaluation.
- Utility AI dispatch spectrum (argmax → seeded top-N → softmax with hysteresis): settled as a practical mechanism for trading variety against predictability; source is anecdotal but actionable.
- Small models as sensors/classifiers: settled as cheap and fast, but their misclassification risk must be handled by code, not by letting them decide.
- Proactive outreach should be code-gated, not model-decided: settled across multiple independent findings (kzndotsh, openakita, ProactiveContactEngine), though evidence quality varies.
- LLM-proposes / code-disposes split: settled as a relevant pattern for keeping decisions deterministic while using an LLM for proposal or drafting.
- Rasa RulePolicy + ML policy tandem: settled as a precedent for deterministic override with ML fallback, with the caveat that it comes from task-oriented dialogue systems.
- Emotion readings are guesses and crisis replies should be fixed templates: settled as a safety constraint for this app.
- Evaluation beyond shadow mode is needed: settled as a gap; no finding offers a method to measure whether pulling decisions out of the writer improved naturalness.

**Dropped:**

- revive-companion Poisson/Bayesian engagement engine
- FLAP constrained decoding
- Dialogue-policy robustness under NLU noise paper
- Dialogue-act reward-function paper
- Planning-representation study for LLM agents
- MATE quantum-probability affective middleware
- EU AI Act / Barrett facial-emotion findings
- ICE v2 / LSREP retrieval middleware findings
- Deco dual-embodiment companion study
- Empathy-perception and AI-written disclosure studies
- System-prompt leakage and TUPLE-Bench findings
- Unslop style-emulation findings
- ACT-R utility inexpressibility claim
- Asimov/IETF safety architecture draft
- Go orchestrator pattern
- Echoshell hybrid LLM+FSM/behavior tree report
- Usurper coherence pipeline
- dsh-companion-persona numeric constants
- Companion-app initiative statistics
- Relational framing and cue-triggered personality attribution
- Dark-pattern taxonomy and loneliness statistics

**Next angles:**

- FLASH: Research head-to-head comparisons of deterministic gate vs utility AI vs behavior trees for text-companion cadence, including FSM failure modes (state explosion, dead states) and evaluation methods beyond shadow mode. Suggested angles: blinded human raters, replay-based A/B tests, longitudinal logs. Revised search terms: "utility AI vs behavior tree dialogue", "finite state machine dialogue manager state explosion", "proactive messaging companion evaluation", "deterministic dialogue policy naturalness", "small model classifier latency mobile", "shadow deployment chatbot evaluation".
- GLM: Research how scalar state numbers (mood, energy, stress, social battery) map into utility curves with normalization and hysteresis, and authoring/debugging effort for utility AI vs behavior trees in non-real-time text. Suggested angles: jitter prevention at minutes-hours ticks, cost of utility scoring per message on phone, empirical parameter ranges for decay/homeostasis. Revised search terms: "utility AI response curves dialogue", "behavior tree dialogue authoring", "hysteresis utility AI text", "affective state decay parameters companion", "utility scoring mobile latency", "deterministic decision model chatbot".
- HAIKU: Research empirical studies on perceived naturalness of deterministic vs stochastic selection in chat, decay/homeostasis parameter ranges with user studies, and how to test "feels alive" without owner bias. Suggested angles: blind evaluation, third-party raters, longitudinal logs, classifier misclassification impact on deterministic policy. Revised search terms: "perceived naturalness dialogue policy stochastic deterministic", "companion mood decay user study", "blind evaluation chatbot naturalness", "Markov state model companion believability", "classifier error deterministic policy chatbot", "longitudinal companion app evaluation".

## Sources checked against fetched text

- The Sims advertisement dispatch (moollm): "refused argmax", find-best-N with deliberate dither. Confirmed.
- kzndotsh/companion ADR 0015: outreach through a code gate, firm plans only. Confirmed.
- thousand-token-terrarium bench: ministral-3b/8b reliable on a nested JSON schema, ~282 µ$/call, ~4.8 s p50. Confirmed.
- Rasa policies doc: RulePolicy, and priority on equal confidence. Confirmed.
- simgrammar utility selection: The Sims 3 samples with a modified Boltzmann distribution. Confirmed.
- Kharkiv NPC dialogue experiment (FSM 2.3/5, GOAP 4.6/5, LLM 4.8/5): page didn't load. Marked unverified in the report.

## Spend

Research, debates and drafting: about $0.25 of OpenRouter and DeepSeek Search (the round's ledger stood at $0.96 including build work).
