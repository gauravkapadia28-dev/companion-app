# Research round log: complexity comparison

Question (Gaurav): how does the companion app compare in complexity with what already exists to emulate a
human or a human interaction? Panel: DeepSeek V4.1 Flash (L0), GLM 5.3 Flash (L0b), Mistral Small 2603 (P3),
all through OpenRouter, zero-retention providers only, priced at or under $0.15/M in and $0.60/M out.
Ledger cap $2.

Status: **paused after round 1** (Gaurav asked to pause and to move searching to the panel).

## Round 1

**Terms (panel-proposed, run by Claude's web search):** Kindroid proactive messages and journals; Nomi memory
and proactive messages; Replika memory architecture; MemoryBank / Ebbinghaus forgetting curve; chatbot response
delay and perceived humanness; Jones & Bergen Turing test 2025; generative agents successors (1,000 people,
Concordia, AgentSociety, Project Sid); deliberate chatbot typos and humanness; proactive dialogue agents 2025;
Inworld / Convai / NVIDIA ACE; LoCoMo / LongMemEval / Mem0 / Zep / Letta; Character.AI chat memories;
De Freitas manipulative farewells; open-source companions (AIRI, Open-LLM-VTuber, SillyTavern); persona drift;
MIT/OpenAI affective-use study; Beyond Words typing behaviours; Radiant AI, RimWorld, Dwarf Fortress.

**Process:** panel (3 models) proposed ~40 queries each → Claude searched (18 searches) → notes with links →
two models built a feature-by-feature matrix → Mistral Small as blind critic.

**Findings so far (to be verified before the report):**
- Closest precedents per area: MemoryBank (same exp(-t/S) forgetting curve, companion chatbot); Generative
  Agents (daily plans, recency+importance+relevance retrieval); Gnewuch et al. and "Beyond Words" (delays,
  hesitation, self-editing); Bluvstein et al. 2024 (typo then correction reads as more human); Kindroid/Nomi
  (proactive messages on an inactivity timer); PaRT (proactive social chatbot in production); De Freitas 2025
  (manipulative goodbyes in 37% of farewells on 6 apps); Li et al. 2024 and "Persistent Personas?" (persona drift).
- Panel agreed the app is *simpler* in scale (one agent vs 25 to 10,000; no benchmarked memory; text only) and
  *more involved* in state-driven reply timing, graded forgetting (sure/hedge/ask), outreach gating and
  relationship change. No precedent found yet for tombstoned deletion, consent-gated life changes, or studio
  edits with per-effect knock-on confirmation.
- Panel disagreement for Claude to judge: life simulation (DeepSeek: more involved than Smallville; GLM:
  comparable), typing slips and voice polish (split), testing harness (split).

**Critic (blind) said:** "no precedent" for deletion is too strong (Replika/C.AI allow deletion; the tombstone +
derived-rewrite part may still be new); reply timing is a different mechanism rather than "more"; voice polish
is code enforcement of known persona techniques; harness lacks alignment with LoCoMo/LongMemEval; check whether
any product limits web search to the agent's own interests.

**Gaps for round 2:** outreach gate design in shipped apps (rate limits, quiet hours, no double-texting);
deletion and relearning in companions and agent memory (Letta/Mem0 delete semantics); graded memory confidence
in speech; field evidence on deployed typo insertion; verify Character.AI "Story Memory" (May 2026) and Miru's
AttentionEngine; missing categories: Sims-style needs models, affective computing (PAD/OCC), relationship
models in games/visual novels, longitudinal companion user studies (CHI/CSCW), AI-mediated "digital twin" /
deceased-person bots.

**Process change for round 2 (from Gaurav):** searches run by the panel, not by Claude.

## Spend

| Round | OpenRouter spend | Running total |
|---|---|---|
| 1 | $0.0052 | $0.0052 |
