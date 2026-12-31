# Deciding first, writing second: methods for the companion's decisions

December 2026, item 1 of round 2 (research only, nothing built). The owner's ask: decisions made by deterministic
processes, helped by small decision models where useful, then a reply model that writes from the result. This
report lays out the methods and their trade-offs so he can choose; it deliberately does not pick one.

**How it was made.** A panel of three cheap models each took a sub-domain, wrote its own search queries, built on
the others' earlier findings, and refined its queries between rounds:
- DeepSeek V4.1 Flash-1214: LLM-assisted deciding, dialogue managers, companion engines.
- GLM 5.3 Flash: game-AI and robotics decision methods.
- Claude Haiku 5.5: emotion, appraisal and needs models.

There were four rounds: 48 searches through DeepSeek Search, plus page fetches, for 100 findings. After each
round every member attacked the others' findings, and DeepSeek V4 Pro judged the disputes, dropped weak
findings and set the next round's angles. V4 Pro drafted this report from the surviving findings.

The orchestrator (Claude Opus) then:
- checked six load-bearing sources against the fetched page text;
- removed citations the debates had dropped;
- fixed the comparison table;
- added "Where the app is today".

Queries, debates and drops are in [decision-algorithms-log.md](decision-algorithms-log.md).

Markers: a link after a claim is its source. **[inference]** means it was reasoned from sources and the app, not
stated anywhere.

## Where the app is today

Today the app is mostly method 3.7 plus a model that decides and writes at once:
- **Sensor.** A small model (the read step) turns each message into labels: tone, situation, needs reply,
  friction, repair, crisis.
- **State.** Code keeps the state: four feeling numbers with decay, closeness, friction, the day plan that sets
  reply timing, and memory strength.
- **Gates.** Code already decides some things outright:
  - timing and "seen";
  - crisis handling and AI honesty;
  - outreach gates (count, gap, quiet hours, back-off);
  - since this round, Get Reply, the reaction rate and the friction limits.
- **Writer.** Everything else (reply or not, holding line, what to bring up, how warm, whether to mention its day)
  is decided *inside* the compose model while it writes.

Pulling those choices out means adding one of methods 3.1–3.4 or 3.8–3.9 between the read step and compose. The
compose prompt would then receive a short move card (section 4) instead of the whole situation.

## 1. The question

You want to pull the *deciding* out of the compose model: what move to make, what stance to take, what to talk about, whether to text first. The reply model should only write from a decision that deterministic code (helped by small models as sensors) has already made. This report lays out the candidate methods and their trade-offs so you can choose.

## 2. The short answer

The panel converged on these points:

- **The split you want is well-precedented.** Games, dialogue systems, and companion projects all separate "what to do" from "how to say it." The strongest matches are utility AI from game NPCs, Rasa-style rule policies, and the LLM-proposes/code-disposes pattern. ([Game AI patterns](https://github.com/SuperInstance/MineWright/blob/main/docs/research/GAME_AI_PATTERNS.md), [Rasa policies](https://raw.githubusercontent.com/RasaHQ/rasa/refs/heads/main/docs/docs/policies.mdx), [example only: a small Go package, weak evidence](https://pkg.go.dev/github.com/KKloudTarus/synapse-ce@v0.2.4/internal/usecase/orchestrator))

- **Hard safety rules must be deterministic gates outside any model.** Crisis, honesty-about-AI, no guilt/pressure: these live in code that runs before and after every model call, and no model output can override them. ([Lilo Engine architecture](https://www.medrxiv.org/content/10.64898/2026.02.17.26346507v1.full), [deterministic gate pattern](https://zenodo.org/records/25108975), [guardrail review](https://zenodo.org/records/23393568/files/emotionally-aware-ai-guardrails.pdf?download=1))

- **Small models are sensors, not deciders.** The existing reader model should emit noisy labels (tone, friction, open loops) that feed deterministic rules. Its outputs must be filtered by code, never trusted directly. ([kzndotsh/companion ADR](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md), [small models as classifiers](https://pypi.org/project/jul/0.1.0/#files))

- **Avoid argmax over scores.** Always picking the single highest-scoring move feels robotic. Use seeded random among top-N candidates ("deliberate dither") or temperature-based sampling, with the seed logged for replay. ([The Sims advertisement auction](https://raw.githubusercontent.com/SimHacker/moollm/refs/heads/main/designs/korz/korz-prime/examples/sims-advertisements.md), [utility action selection](https://raw.githubusercontent.com/yoheinakajima/simgrammar/3b97d7546cd4704eca2d51b803f6f2bf1612595c/dist/web/mechanic/utility-action-selection/index.html))

- **Proactive outreach should be code-gated, not model-decided.** Quiet hours, rate caps, cooldowns, back-off after unanswered messages: all deterministic dials. The model only drafts the message after every gate passes. ([kzndotsh/companion ADR](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md), [openakita proactive skill](https://github.com/openakita/openakita/blob/dc0861de9f30d513e01644936b8f5357c834f1a4/skills/system/toggle-proactive/SKILL.md))

- **The decision layer should output a short, imperative "move card" to the writer**, not a descriptive block. Verbose structured descriptions can push a small writer model into analysis mode instead of writing. ([plan-compliance study](https://research.ibm.com/publications/from-plan-to-action-how-well-do-agents-follow-the-plan), [field-order finding](https://github.com/rohitg00/ai-engineering-from-scratch/blob/8c09d890956fdef7d75d888aa8efecc16ff3846c/interviews/questions/prompting-structured-output/answer-before-reasoning.md))

- **Two or three sensible combinations stand out** (detailed in section 3.10): utility scoring + hard gates + seeded top-N; decision table + small-model sensor + hard gates; or a small decider model proposing a constrained move card that code validates and gates.

---

## 3. The methods

From simplest to most involved.

---

### 3.1 Decision tables / rules over state

**Like you're five:** A recipe book. If the kitchen has these ingredients (mood is low, friction is 2, it's 11 PM), you follow this recipe (send a short warm holding line, don't raise anything). Every situation has a row in the book.

**How it would work here:** You write a table in Kotlin (or JSON) mapping conditions to moves. Conditions come from your four state numbers, relationship numbers, friction, day plan, and the reader model's labels. Example rows: `friction >= 2 AND crisis == false → move = repair, stance = warm, length = short`; `open_loop exists AND social_battery > 0.6 AND free → move = follow_up, topic = open_loop_id`. The first matching row wins. A default row catches everything else.

**Good at:**
- Fully deterministic and debuggable: you can see exactly which row fired and why.
- Zero cost, zero latency.
- Easy to tune via JSON dials: each row is a condition and a move.
- Hard safety rules fit naturally as top-priority rows.

**Bad at:**
- Combinatorial blowup: mood × friction × topic × open loops × time of day quickly becomes hundreds of rows. ([ACT-R utility inexpressibility](https://cloud.tencent.com.cn/developer/article/2664813?policyId=1003))
- Feels robotic if the same row always produces the same move. Needs a variety mechanism (see 3.4).
- Uncovered situations fall through to the default, which can feel broken in unscripted emotional moments. ([static rule systems](https://theneuralbase.com/ai-for-gaming/learn/beginner/classical-game-ai-fsms-behavior-trees/))

**Cost and speed:** Zero model calls, sub-millisecond. **Feels natural?** Only if you add variety (seeded top-N or noise) and keep the writer model free to phrase. **Effort to build and debug:** Low to start, but grows fast as you add rows. Debugging is easy: log which row fired.

**Where it's been used:** Rasa's RulePolicy is the highest-priority policy and overrides ML policies when its rules match. ([Rasa policies](https://raw.githubusercontent.com/RasaHQ/rasa/refs/heads/main/docs/docs/policies.mdx), [Rasa thesis](https://repozitorij.uni-lj.si/Dokument.php?id=143243&lang=slv)). Rasa's LLM Command Generator uses an explicit Decision Rule Table mapping conditions to actions. ([Rasa LLM Command Generator](https://rasa.com/docs/reference/config/components/llm-command-generators)). The kzndotsh/companion project uses a pure-function gate with ordered checks and named reasons for proactive outreach. ([kzndotsh/companion ADR](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md))

---

### 3.2 Finite and hierarchical state machines

**Like you're five:** A vending machine. You're in one state (chatting, holding, cooling off). Each input (message, timer, friction change) moves you to a new state. You can't skip states; the machine only does what the current state allows.

**How it would work here:** Define states like `CHATTING`, `HOLDING`, `REPAIR`, `CRISIS`, `SLEEPING`, `COOLING_OFF`. Transitions are triggered by events: incoming message, reader labels, timer expiry, friction crossing a threshold. Each state has allowed moves. `CRISIS` only allows the crisis template. `COOLING_OFF` only allows short, low-warmth replies. A hierarchical version nests states (e.g., `FREE` contains `CHATTING` and `IDLE`).

**Good at:**
- Makes skipped steps structurally impossible: you can't raise a grievance while in `SLEEPING`. ([state machine vs free LLM planning](https://bbs.huaweicloud.com/blogs/536586))
- Deterministic, debuggable, zero cost.
- Hard safety rules are states you can't leave except through a safe transition.

**Bad at:**
- Authoring effort grows with the number of states and transitions. ([FSM/BT prototyping time](https://theneuralbase.com/ai-for-gaming/learn/beginner/classical-game-ai-fsms-behavior-trees/))
- Pure FSMs scored worst for dialogue quality in one NPC experiment (2.3/5 vs 4.8/5 for LLM; the source page didn't load for checking, so treat as unverified). ([NPC dialogue experiment](https://repositorygt.kpi.kharkov.ua/bitstreams/151fb0d4-db2b-43e3-9677-a32a5b8b8481/download))
- Feels rigid if states are too coarse or transitions too abrupt.

**Cost and speed:** Zero model calls, sub-millisecond. **Feels natural?** Only if states are fine-grained and the writer model has latitude in phrasing. **Effort to build and debug:** Moderate. Debugging is easy: log state transitions.

**Where it's been used:** FSMs are the production standard for NPC decision-making under ~8 states. ([classical game AI](https://theneuralbase.com/ai-for-gaming/learn/beginner/classical-game-ai-fsms-behavior-trees/)). The hybrid dialogue-management pattern constrains the LLM to enum values that a rule-based state machine acts on. ([hybrid dialogue management](https://hai-conference.net/symp2026/proceedings/pdf/P2-27.pdf))

---

### 3.3 Behaviour trees

**Like you're five:** A flowchart of questions. Start at the top: "Is this a crisis?" If yes, do the crisis thing and stop. If no, "Is friction high?" If yes, do repair. If no, "Is there an open loop?" And so on. Each question is a node; the tree ticks top to bottom every time.

**How it would work here:** A priority selector at the root: `crisis? → repair? → grievance? → open_loop_follow_up? → emoji_react? → chat`. Each node checks a condition (from state + reader labels) and either runs its move or falls through to the next. Leaves are moves. Decorators can add cooldowns ("don't raise grievance more than once per day") or randomness.

**Good at:**
- Structured, prioritized, reactive: the most important check always runs first. ([behaviour trees](https://github.com/SuperInstance/MineWright/blob/main/docs/research/GAME_AI_PATTERNS.md))
- Deterministic, debuggable, sub-millisecond. ([BT cost](https://theneuralbase.com/ai-for-gaming/learn/beginner/classical-game-ai-fsms-behavior-trees/))
- Hard safety rules are top-priority nodes that short-circuit everything else.

**Bad at:**
- Authoring a full BT is heavier than a utility scorer for a one-person project. ([game AI synthesis](https://raw.githubusercontent.com/SuperInstance/MineWright/refs/heads/main/docs/research/DISSERTATION_SYNTHESIS.md))
- Pure BTs still feel scripted without variety injection.
- Overkill for a handful of moves; BTs shine above ~15 concurrent decision branches. ([FSM vs BT threshold](https://theneuralbase.com/ai-for-gaming/learn/beginner/classical-game-ai-fsms-behavior-trees/))

**Cost and speed:** Zero model calls, sub-millisecond. **Feels natural?** Only with variety and a free writer model. **Effort to build and debug:** Moderate to high. Debugging is easy: log which nodes fired.

**Where it's been used:** Production standard for reactive, prioritized, event-driven NPC decisions. ([game AI patterns](https://github.com/SuperInstance/MineWright/blob/main/docs/research/GAME_AI_PATTERNS.md)). Hybrid BT/LLM is a 2025 trend where the BT is the decision layer. ([AI agent patterns 2025](https://github.com/SuperInstance/MineWright/blob/main/docs/research/AI_AGENT_PATTERNS_2025.md)). ---

### 3.4 Utility AI (scoring, with argmax vs seeded top-N vs softmax)

**Like you're five:** A points game. Every possible move gets a score based on how well it fits right now. "Reply warmly" gets 7 points because mood is good and social battery is high. "Raise grievance" gets 2 because friction is low. You usually pick the highest, but sometimes you roll a dice among the top few so it's not always the same.

**How it would work here:** Enumerate candidate moves: `reply_warmly`, `holding_line`, `nothing`, `emoji_react`, `raise_grievance`, `follow_up_open_loop`, `bring_up_own_day`, `text_first`. Score each from your state numbers via response curves: mood, energy, stress, social battery, friction, closeness, time-of-day, open-loop existence. Each dial maps to a curve (linear, logistic, exponential) times a weight. Then select: argmax (deterministic but predictable), seeded top-N (random among the best few, seed logged), or softmax (temperature over scores). Hysteresis: give the currently active move a small bonus so you don't flip-flop on near-ties. ([utility AI pitfalls](https://github.com/gamedev-skills/awesome-gamedev-agent-skills/commit/96a5d5318064f3801d793a2ce8377037855c9f86))

**Good at:**
- Smooth, context-aware blending: no abrupt if-then switches. ([utility action selection](https://raw.githubusercontent.com/yoheinakajima/simgrammar/3b97d7546cd4704eca2d51b803f6f2bf1612595c/dist/web/mechanic/utility-action-selection/index.html))
- JSON dials map naturally to curve weights; tuning is adjusting numbers, not restructuring.
- Seeded top-N gives organic variety while staying replayable. ([Sims dither](https://raw.githubusercontent.com/SimHacker/moollm/refs/heads/main/designs/korz/korz-prime/examples/sims-advertisements.md))
- Cheap, offline, deterministic-plus-seeded-RNG.

**Bad at:**
- Argmax over scores is fragile: scores are approximations, and always picking the top one is "being deterministically conned." ([Sims auction warning](https://raw.githubusercontent.com/SimHacker/moollm/refs/heads/main/designs/korz/korz-prime/examples/sims-advertisements.md))
- Requires careful tuning of scoring functions. ([game AI synthesis](https://raw.githubusercontent.com/SuperInstance/MineWright/refs/heads/main/docs/research/DISSERTATION_SYNTHESIS.md))
- Un-normalized considerations let one factor dominate; near-ties cause jitter without hysteresis. ([utility AI pitfalls](https://github.com/gamedev-skills/awesome-gamedev-agent-skills/commit/96a5d5318064f3801d793a2ce8377037855c9f86))
- Pure utility deciding still needs the writer model for naturalness. ([NPC dialogue experiment](https://repositorygt.kpi.kharkov.ua/bitstreams/151fb0d4-db2b-43e3-9677-a32a5b8b8481/download))

**Cost and speed:** Zero model calls, sub-millisecond. **Feels natural?** Best of the classical methods when using seeded top-N or softmax with hysteresis. **Effort to build and debug:** Moderate. Debugging is inspecting scores per candidate; tuning is iterating on curves and weights.

**Where it's been used:** The Sims 3 used utility scoring with a modified Boltzmann distribution whose temperature rises when a decision is hard. ([utility action selection](https://raw.githubusercontent.com/yoheinakajima/simgrammar/3b97d7546cd4704eca2d51b803f6f2bf1612595c/dist/web/mechanic/utility-action-selection/index.html)). The Sims' advertisement auction used find-best-N with deliberate dither instead of argmax. ([Sims advertisements](https://raw.githubusercontent.com/SimHacker/moollm/refs/heads/main/designs/korz/korz-prime/examples/sims-advertisements.md)). Utility AI with weighted-random selection and hysteresis is a documented pattern. ([gamedev skills](https://github.com/gamedev-skills/awesome-gamedev-agent-skills/commit/96a5d5318064f3801d793a2ce8377037855c9f86))

---

### 3.5 Planners (GOAP/HTN)

**Like you're five:** A travel agent. You give it a goal ("make the user feel better about their bad day") and it works backwards: what steps would get there? First acknowledge, then ask a question, then offer a distraction. It plans a sequence, then executes it.

**How it would work here:** Define goals (repair friction, deepen closeness, maintain presence, respect quiet hours) and actions (send holding line, ask follow-up, share own day, emoji-react). A planner picks a sequence of actions to satisfy the current goal, given state. HTN (hierarchical task network) decomposes high-level goals into sub-tasks. GOAP (goal-oriented action planning) scores goals by current need and plans backwards.

**Good at:**
- Makes proactive outreach and open-loop follow-ups feel goal-driven rather than reactive. ([Bitpart Aesop](https://caimpare.ai/tool/16666))
- Handles multi-step sequences (e.g., "acknowledge → ask → offer") that single-move selectors can't.

**Bad at:**
- Overkill for a one-user companion with a handful of moves. ([game AI synthesis](https://raw.githubusercontent.com/SuperInstance/MineWright/refs/heads/main/docs/research/DISSERTATION_SYNTHESIS.md))
- Debugging and predictability suffer. ([game AI synthesis](https://raw.githubusercontent.com/SuperInstance/MineWright/refs/heads/main/docs/research/DISSERTATION_SYNTHESIS.md))
- The app has no environment or long-horizon tool use; per-message decisions are single-step. [inference from settled debate: ReAct/GOAP/HTN dropped as irrelevant to per-message dialogue]

**Cost and speed:** Zero model calls, sub-millisecond to low milliseconds. **Feels natural?** Can feel goal-driven but also mechanical if plans are too rigid. **Effort to build and debug:** High. Planners are the most complex classical method here.

**Where it's been used:** Bitpart AI ships a deterministic HTN planner (Aesop) for autonomous NPCs, built by Halo/FEAR/The Last of Us veterans. ([Bitpart AI](https://caimpare.ai/tool/16666)). GOAP scored best among classical methods in one NPC dialogue experiment (4.6/5 vs LLM 4.8/5; unverified, the page didn't load). ([NPC dialogue experiment](https://repositorygt.kpi.kharkov.ua/bitstreams/151fb0d4-db2b-43e3-9677-a32a5b8b8481/download)). The panel settled that GOAP/HTN are for tool-using agents with environments, not per-message dialogue decisions. [settled debate]

---

### 3.6 Appraisal/emotion models feeding the above (OCC/PAD/needs)

**Like you're five:** A mood thermometer with rules. When something good happens, the thermometer goes up. When something bad happens, it goes down. The rules say how fast it changes and how long it stays. The thermometer reading then tells the decision layer what to do.

**How it would work here:** This is not a decision method by itself; it's a state layer that feeds methods 3.1–3.4. OCC (Ortony, Clore, Collins) gives decision-tree rules for mapping events to emotions: "user shares bad news → sadness + concern." PAD (Pleasure-Arousal-Dominance) gives a continuous 3D vector with fast and slow decay. Your existing four state numbers (mood, energy, stress, social battery) are already a simplified version. The reader model's labels (tone, friction) become events that update these numbers via deterministic transition functions.

**Good at:**
- OCC is computationally tractable and the most-used appraisal theory in affective computing. ([OCC](https://ar5iv.labs.arxiv.org/html/2307.10031))
- Persistent emotional state improves perceived coherence and continuity. ([Sentipolis](https://bytez.com/docs/arxiv/2601.18027/paper), [Auri study](https://dl.acm.org/doi/10.1145/3772318.3790917))
- Deterministic, debuggable, zero cost.

**Bad at:**
- Theory gives only high-level requirements; you must design the concrete mechanisms yourself. ([Smith & Lazarus](http://people.ict.usc.edu/~gratch/talks/AAMAS04-gratch.pdf))
- Believability gains from continuous PAD drop for smaller models. ([Sentipolis](https://ar5iv.labs.arxiv.org/html/2601.18027))
- Affect labels from small models are noisy; mood numbers should modulate pacing and tone, never be the sole basis for a move. ([guardrail review](https://zenodo.org/records/23393568/files/emotionally-aware-ai-guardrails.pdf?download=1))

**Cost and speed:** Zero model calls, sub-millisecond. **Feels natural?** Improves continuity but doesn't by itself make replies natural. **Effort to build and debug:** Low to moderate. You already have most of this.

**Where it's been used:** OCC is the most-used appraisal theory in affective computing. ([OCC survey](https://ar5iv.labs.arxiv.org/html/2307.10031)). Sentipolis integrates continuous PAD with dual-speed decay and emotion-tagged memory. ([Sentipolis](https://ar5iv.labs.arxiv.org/html/2601.18027)). Auri carried emotional state across days with energy recovery and context references, improving perceived coherence. ([Auri study](https://dl.acm.org/doi/10.1145/3772318.3790917)). The panel settled that OCC/PAD are state models, not decision architectures. [settled debate]

---

### 3.7 Small models as sensors only (classifiers with structured output)

**Like you're five:** A weather station. It doesn't decide whether you need an umbrella; it just reports temperature, wind, and rain chance. You look at the numbers and decide.

**How it would work here:** Your existing reader model already does this: it emits JSON (tone, situation, needs_reply, friction, repair, crisis). The key change is that its output feeds deterministic code (methods 3.1–3.4), never decides directly. For proactive outreach, a small extractor labels open loops (kind, sensitivity, certainty, about-companion flag) and code keeps only firm, non-sensitive, user-life loops. ([kzndotsh/companion ADR](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md))

**Good at:**
- Cheap and fast: a 2B-class model classified emotion at ~64 ms p50. ([small model benchmark](https://pypi.org/project/jul/0.1.0/#files))
- Keeps the decision deterministic and debuggable.
- The sensor's noise is handled by code (confidence thresholds, fallback moves), not by letting it decide. [inference]

**Bad at:**
- Misclassification risk: if the sensor misreads tone/friction, a deterministic policy built on those labels makes wrong moves. [inference]
- Small-model extraction is noisy; labels must be validated by code. ([kzndotsh/companion ADR](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md))
- A tiny local model (150M cross-encoder) scored only 54.5% zero-shot on typed questions; it needs fitting on 30–60 labelled examples. ([solvi](https://pypi.org/project/solvi/1.3.0/))

**Cost and speed:** One cheap model call per message (~$0.0001–0.0003, a few seconds). **Feels natural?** Depends entirely on the decision layer consuming it. **Effort to build and debug:** Low; you already have this. Debugging is logging the sensor's label per turn.

**Where it's been used:** kzndotsh/companion uses an extractor model as sensor with a pure-function gate as decider. ([kzndotsh/companion ADR](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md)). Rasa's DIETClassifier feeds multiple policies that predict actions with confidence scores. ([Rasa policies](https://raw.githubusercontent.com/RasaHQ/rasa/refs/heads/main/docs/docs/policies.mdx)). The hybrid dialogue-management pattern constrains the LLM to enum values that a rule-based state machine acts on. ([hybrid dialogue management](https://hai-conference.net/symp2026/proceedings/pdf/P2-27.pdf))

---

### 3.8 LLM-proposes / code-disposes

**Like you're five:** A suggestion box. The model writes down three ideas on cards ("maybe ask about their exam?" "maybe send a funny emoji?"). You read the cards, check the rules ("it's 2 AM, no messages"), and pick one — or none. The model doesn't get to decide; it only suggests.

**How it would work here:** The small model (or a slightly larger cheap model) proposes candidate moves as structured JSON: `[{move: "follow_up", topic: "exam", confidence: 0.7}, {move: "emoji_react", confidence: 0.5}]`. Code validates each proposal against the valid-move catalog, scores them with utility curves, applies hard gates, and picks one — or picks "nothing" if all fail. The model can never make an out-of-catalog decision. ([example only: a small Go package, weak evidence](https://pkg.go.dev/github.com/KKloudTarus/synapse-ce@v0.2.4/internal/usecase/orchestrator))

**Good at:**
- Keeps decisions deterministic while using the model's language understanding to propose moves code wouldn't think of.
- The model's proposals are filtered by code, so safety and policy are enforced structurally.
- Debuggable: log proposals, scores, and the final pick.

**Bad at:**
- More expensive than pure code (one extra model call per message).
- The model may propose the same moves repeatedly; needs a variety cache. [inference]
- If the model proposes nothing useful, the fallback move fires often, which can feel repetitive.

**Cost and speed:** One cheap model call per message (~$0.0002–0.0003, a few seconds). **Feels natural?** Potentially the most natural of the deterministic methods, because the model's proposals capture nuance code misses. **Effort to build and debug:** Moderate. Debugging is logging proposals vs picks.

**Where it's been used:** The orchestrator pattern where a typed state machine owns control flow and the LLM only fills a "plan" slot, with out-of-scope proposals denied deterministically. ([example only: a small Go package, weak evidence](https://pkg.go.dev/github.com/KKloudTarus/synapse-ce@v0.2.4/internal/usecase/orchestrator)). The "fuzzy proposes, deterministic decides" library pattern with hash-chained replayable traces. ([solvi](https://pypi.org/project/solvi/1.3.0/)). sr-zero is a rule-based decision model that escalates uncertain decisions to a neural model. ([sr-zero](https://pypi.org/project/sr-zero/0.9.2/))

---

### 3.9 One small "decider" model that outputs a move plan

**Like you're five:** A junior manager. You give them the situation ("user is sad, friction is 1, there's an open loop about their exam") and they fill out a form: "Move: follow up. Stance: warm. Topic: exam. Length: short." Then the writer takes the form and writes the actual message.

**How it would work here:** This is the closest to your current design, but with the deciding pulled out of the compose model. A small model (3–8B non-reasoning) gets the state + reader labels as input and emits a structured "move card": `{move, stance, topics, length, follow_up_id, raise_grievance: bool}`. The card is grammar-constrained to a fixed schema. Code validates it, applies hard gates, and passes it to the compose model. A ~3–8B model can reliably emit a multi-field decision JSON at ~$0.0002–0.0003/call and a few seconds latency. ([small-model benchmark](https://huggingface.co/spaces/build-small-hackathon/thousand-token-terrarium/blob/c4b42779ebee0023c04cb80622d78b29020fab61/bench/results/FINDINGS.md))

**Good at:**
- Captures nuance that pure code misses: the model can weigh mood × friction × topic × open loops in ways a rule table can't.
- Structured output makes the decision auditable and debuggable.
- Separates deciding from writing, so the compose model can't drift.

**Bad at:**
- The model is still making the decision; it's just smaller and constrained. This is less deterministic than code.
- Constrained decoding can force fabrication: if the schema has no "none" option, the model invents a move. Every enum must include an escape value. ([PhantomFill](https://huggingface.co/buckets/huggingchat/papers-content/tree/2607/2607.20492.md?code=true))
- Field order matters: put reasoning before the decision fields, or the model commits to a decision token and rationalizes after. ([field-order finding](https://github.com/rohitg00/ai-engineering-from-scratch/blob/8c09d890956fdef7d75d888aa8efecc16ff3846c/interviews/questions/prompting-structured-output/answer-before-reasoning.md))
- Strict grammar-constrained decoding can deadlock on some OpenRouter providers; pin a known-good provider and disable fallbacks. ([structured-output latency](https://huggingface.co/spaces/build-small-hackathon/thousand-token-terrarium/blob/c4b42779ebee0023c04cb80622d78b29020fab61/bench/results/FINDINGS.md))

**Cost and speed:** One cheap model call per message (~$0.0002–0.0003, a few seconds). **Feels natural?** Potentially good, but the model's decisions can be wrong or repetitive without code-side validation. **Effort to build and debug:** Moderate. Debugging is logging the move card per turn.

**Where it's been used:** A small-model benchmark found ministral-8b and ministral-3b reliably emitted a 9-field nested JSON schema at ~$0.0002–0.0003/call. ([small-model benchmark](https://huggingface.co/spaces/build-small-hackathon/thousand-token-terrarium/blob/c4b42779ebee0023c04cb80622d78b29020fab61/bench/results/FINDINGS.md)).

---

### 3.10 Hybrids (combinations)

**Like you're five:** A kitchen with a head chef and a sous-chef. The head chef (code) decides the menu based on what's in the fridge and the rules. The sous-chef (small model) suggests tweaks ("maybe add more salt"). The line cook (compose model) actually cooks the dish. Nobody does everything alone.

**How it would work here:** Combine methods. The most sensible combinations for this app:

1. **Utility scoring + hard gates + seeded top-N.** Code scores candidate moves from state + reader labels, hard gates veto unsafe moves, seeded top-N picks among the best. The compose model writes from the pick. Zero extra model calls for deciding.

2. **Decision table + small-model sensor + hard gates.** The reader model emits labels; a rule table maps conditions to moves; hard gates override. Simplest to build and debug.

3. **Small decider model + code validation + hard gates.** A cheap model proposes a move card; code validates it against the catalog, applies hard gates, and passes it to the writer. Most natural, least deterministic.

All three share: hard safety gates outside any model, a short imperative move card to the writer, and a logged seed or trace for replay.

**Good at:**
- Balances determinism, variety, and naturalness.
- Hard rules stay hard; soft decisions stay tunable.
- Debuggable: log every layer's output per turn.

**Bad at:**
- More moving parts than any single method.
- Each layer adds a failure mode (sensor noise, rule gaps, model drift).

**Cost and speed:** Depends on the mix: zero to one extra model call per message. **Feels natural?** Best when the writer model has latitude and the decider injects variety. **Effort to build and debug:** Moderate to high, but each layer is independently debuggable.

**Where it's been used:** Hybrid BT/LLM is a 2025 trend where the BT is the decision layer. ([AI agent patterns 2025](https://github.com/SuperInstance/MineWright/blob/main/docs/research/AI_AGENT_PATTERNS_2025.md)). The Sims' advertisement auction is a hybrid of utility scoring with seeded top-N dither. ([Sims auction](https://raw.githubusercontent.com/SimHacker/moollm/refs/heads/main/designs/korz/korz-prime/examples/sims-advertisements.md))

---

## 4. How the decision reaches the reply model

Whatever decides, the reply model should receive a short, imperative card, not a paragraph of context. The card says what to do, not how to feel about it. A move card like `{move: follow_up, stance: warm, topic: exam, length: short, follow_up_id: 42}` gives the writer a narrow target. The writer's job is execution, not judgment.

The card should be validated before it reaches the writer. If the decider is a model, code checks the card against the catalog of legal moves and rejects out-of-scope proposals deterministically. ([example only: a small Go package, weak evidence](https://pkg.go.dev/github.com/KKloudTarus/synapse-ce@v0.2.4/internal/usecase/orchestrator)). If the decider is code, the card is already valid by construction.

Hard gates run after the card is produced and before the writer is called. A gate is a pure function: quiet hours, scene in progress, rate limits, back-off after unanswered outreach, crisis override. The first failing check is recorded as the reason, and a hold never drops the loop. ([companion gate](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md)). Crisis detection sits outside the conversational model entirely, with fixed pre-approved templates for crisis replies. ([guardrail review](https://zenodo.org/records/23393568/files/emotionally-aware-ai-guardrails.pdf?download=1))

The writer gets the card plus the minimal context it needs: the user's message, the relevant memory, the persona state. Not the full trace. The card constrains what the writer can do; the context constrains how it says it. If the writer ignores the card, that's a bug to log, not a prompt to strengthen. ([plan-compliance study](https://research.ibm.com/publications/from-plan-to-action-how-well-do-agents-follow-the-plan))

Every decision is logged: the state that went in, the card that came out, the gate results, the seed if any randomness was used, and the final message. A hash-chained trace makes replays possible and lets you detect when the model or the rules changed. ([solvi](https://pypi.org/project/solvi/1.3.0/))

---

## 5. How to tell if it worked, with one user

Run in shadow mode first. The tick drafts and records "would send" without sending. Shadow drafts never count toward back-off. Going live requires the owner to mark drafts as wanted or not, and to record outcomes — seen, replied, stop signal — for each live reach-out. ([companion shadow mode](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md))

With one user, you're not measuring statistical significance. You're measuring whether the loop closes. Track per reach-out: did the user see it, did they reply, did they signal stop? Track per decision: what the state was, what the card said, what the gates did, what the user did next. After a week, you can see whether the decisions match the user's actual patterns — not whether the model felt confident.

The user's stop signals are the ground truth. If they say "stop asking about that," and the system asks again, that's a decision failure, not a writing failure. If they never reply to a certain kind of reach-out, the decider should learn that — either through a rule you add or a label the reader emits. ([companion ADR](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md))

For emotional quality, the user's own report matters more than any model's emotion estimate. Emotion readings are guesses to be checked with the person. ([guardrail review](https://zenodo.org/records/23393568/files/emotionally-aware-ai-guardrails.pdf?download=1)). Ask the user directly: did that feel like the right thing at the right time? Log their answer against the decision trace.

---

## 6. Comparison table

| Method | Deterministic? | Variety | Extra cost per message | Build effort | Debug effort | Fit here |
|---|---|---|---|---|---|---|
| 3.1 Decision table / rules | Fully | Low unless dithered | $0 | Low, grows with rows | Low | Good for gates and a first version; gaps in unscripted moments |
| 3.2 State machine | Fully | Low | $0 | Low to moderate | Low | Good for flow (asleep, holding, crisis), weak on nuance |
| 3.3 Behaviour tree | Fully | Low to moderate | $0 | Moderate | Low to moderate | Works, heavier than needed for about 10 moves |
| 3.4 Utility AI with seeded top-N | Yes, with a logged seed | Moderate to high | $0 | Moderate | Moderate (scores per move) | Strong fit; curves need tuning |
| 3.5 GOAP / HTN planner | Fully | Moderate | $0 | High | High | Overkill for one-step choices |
| 3.6 Appraisal / emotion state | n/a (feeds the others) | n/a | $0 | Low (mostly exists) | Low | Already there as four numbers |
| 3.7 Small model as sensor only | Labels are not; the decision is | n/a | ~ one cheap call (exists today) | Low | Low | Already there as the read step |
| 3.8 Model proposes, code disposes | Partly (code vetoes and picks) | High | ~ one extra cheap call | Moderate | Moderate | Good balance; proposals need a variety guard |
| 3.9 Small decider model (move card) | No (constrained) | High | ~ one extra cheap call | Moderate | Moderate | Closest to today; least deterministic |
| 3.10 Hybrids | Depends on the mix | Depends | $0 to one call | Moderate to high | Each layer separately | See the three combinations above |

---

## 7. Open questions the research didn't settle

**Does a deterministic decider feel worse than a model decider?** Deterministic methods are more debuggable, but no study directly compares a utility-scored move pick against a small-model move pick in a companion setting with the same writer model. [inference]

**How much variety does one user actually need?** The Sims' dither argument says argmax feels robotic, but that's for NPCs observed over thousands of interactions. A companion for one user may need less variety and more consistency. No research found settles the right temperature for a single-user companion. [inference]

**Can a small decider model be made safe enough through constrained decoding alone?** PhantomFill shows constrained decoding can force fabrication when no escape value exists. ([PhantomFill](https://huggingface.co/buckets/huggingchat/papers-content/tree/2607/2607.20492.md?code=true)). But whether a well-designed schema with escape values plus code validation eliminates the failure mode in practice is not established. [inference]

**Does the user's stop signal generalize?** The companion project enforces back-off in code after unanswered reach-outs. ([companion gate](https://github.com/kzndotsh/companion/blob/main/docs/adr/0015-initiative-reaches-out-only-about-their-own-firm-plans-through-a-code-gate.md)). But whether a stop signal about one topic should suppress related topics, or only that exact topic, is an open design question. [inference]

**How much emotional state should the decider see?** SENTIPOLIS argues for persistent first-class emotion variables. ([SENTIPOLIS](https://ar5iv.labs.arxiv.org/html/2601.18027)). But the guardrail review warns emotion readings are guesses. ([guardrail review](https://zenodo.org/records/23393568/files/emotionally-aware-ai-guardrails.pdf?download=1)). Whether the decider should act on an emotion estimate at all, or only on observable behavior (reply latency, message length, explicit statements), is unresolved. [inference]

**Does the writer model need to know why the move was chosen?** The field-order finding says reasoning before decision improves structured output. ([field-order finding](https://github.com/rohitg00/ai-engineering-from-scratch/blob/8c09d890956fdef7d75d888aa8efecc16ff3846c/interviews/questions/prompting-structured-output/answer-before-reasoning.md)). But whether the writer benefits from seeing the decider's reasoning, or just the card, is not studied. [inference]