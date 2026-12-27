# Research round log: complexity comparison

Question (the owner): how does the companion app compare in complexity with what already exists to emulate a
human or a human interaction? Panel: DeepSeek V4.1 Flash (L0), GLM 5.3 Flash (L0b), Mistral Small 2603 (P3),
all through OpenRouter, zero-retention providers only, priced at or under $0.15/M in and $0.60/M out.
Ledger cap $2.

Status: **finished after round 6.** The report is [complexity-comparison.md](complexity-comparison.md).

Roles: the panel proposed every round's search terms, read the results and wrote the findings. A second model
checked each finding against the raw material, and a third was the blind critic. Claude (orchestrator) ran the
searches only in round 1. From round 2 on, at the owner's request, every search and page fetch was run by a script on
the panel's own queries through DeepSeek's Search and Fetch API. Claude wrote the briefs, judged disagreements and
checked the claims the report rests on against the fetched text.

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

**Process change for round 2 (from the owner):** searches run by the panel, not by Claude.

## Round 2: panel searches start

**Change from round 1:** searches move from Claude to the panel. DeepSeek Search ($0.75 per 1,000 requests) runs
on a key the owner added as a network secret; this has no zero retention, as agreed. Pipeline per round
(`round.py`): DeepSeek V4.1 Flash and GLM 5.3 Flash each propose 10–14 queries (deduplicated, up to 26) → DeepSeek
Search, 6 results each → DeepSeek Flash picks up to 8 pages → DeepSeek Fetch → DeepSeek Flash extracts findings with
URLs, marked primary or secondary → GLM marks each SUPPORTED, WEAK or UNSUPPORTED against the raw text and lists what
was missed → Mistral Small, blind, lists missed categories, weak claims and next queries, and says whether the round
added something material.

**Brief:** the 8 gaps from round 1 (proactive design in shipped apps, deletion and relearning, graded confidence,
a single character's simulated life, relationship progression, editing with propagation, longitudinal studies,
open-source companions).

**Found:** Nomi's official wiki (four frequency tiers, quiet hours 10 PM–8 AM); Kindroid docs; marinara-engine
schedules; OpenAkita (≤3 a day, ≥2 h, quiet 23–07); Zep/Graphiti invalidation; CALM; aura-life; virtual-life;
Auri/CTEM; WASABI; MATE; SillyTavern lorebooks (no provenance or propagation).

**Problem:** the page-fetch step picked 0 pages, because the model's URLs didn't exactly match the results.
**Fixed** for round 3 by normalising URLs.

## Round 3: scale and non-Western products

**Brief changes:** added XiaoIce and Chinese, Japanese and Korean products; generative-agent successors with needs
and closeness; texting-latency norms between people; scale of the closest open-source projects; embodied companions;
realism evidence over weeks; character change over time.

**Found:** XiaoIce design paper (660M users, CPS 23); Talkie prospectus (~20M MAU); Humanoid Agents (needs,
emotions, closeness); Stephanie2 (send or wait, thinking plus typing latency); human texting latency data;
aura-life at 49k lines; Miru; ElliQ; Soul Machines.

**What changed in the answer:** life simulation and timing moved from "more involved" towards "comparable", and the
app is clearly smaller than aura-life.

**Critic:** proposed testing the "no precedent" claims directly.

## Round 4: falsification round

**Process change:** the brief listed the 7 "no precedent" claims and asked the panel to find precedents, in other
people's words rather than the app's jargon.

**Found:**
- dsh-huoren (confusable-word typos with self-correction)
- girl-agent and xiyu-ai (sleep, schedules, presence-gated replies)
- Mystic Messenger
- an IBM patent on imperfect conversational text
- ACT-R / IEEE vague memory
- ChatGPT's memory-deletion behaviour
- a W3C use case for derived-memory erasure
- AI Dungeon and NovelAI editing without propagation
- PromptPressure and holomime drift monitoring

**What changed:**
- Typos, schedule-driven timing and drift auditing lost "no precedent".
- Four claims survived: consent-gated life changes, edit propagation, tombstones, and the hedge/ask policy.

## Round 5: read the closest precedents in full

**Process change:** the brief can name pages to fetch (`FETCH:`); xiyu-ai, girl-agent, dsh-huoren and Stephanie2
were read in full. There was a second falsification pass in new wording, plus user studies of companion humanness
and more projects from the same family.

**Found:**
- xiyu-ai in detail: the absence rule, OCC, conflict arc, open loops, forgetting with pin and lock, 45+ CI gates.
- MaiWeave.
- The CHI 2026 Replika vs ChatGPT study.
- JCMC "goldfish" memory complaints.
- Reconsider (an ask-first memory policy).
- OpenHer, ClawSoul and whalecare.

**What changed:**
- xiyu-ai became the closest overall precedent.
- The four claims survived, but the verifier noted they hold only for open source and that commercial apps weren't
  checked.

## Round 6: commercial check and scale numbers

**Brief:** commercial products on the four surviving claims; stars, contributors and lines for the precedents;
commercial apps with a simulated day.

**Found:**
- Kindroid's full memory docs: deprioritize, not delete; AI-suggested journal entries wait for approval; backstory
  edits don't reconcile memories.
- Nomi's memories can't be edited.
- Arcana ("their own clock").
- OceanBase anti-relearning tombstones and an IETF non-revival draft.
- Scale numbers for marinara (aggregator), girl-agent, MaiWeave and aura-life.

**What changed:** tombstones now have an enterprise and standards precedent. The other three claims survived.

**Stop:** the blind critic's output repeated earlier points and proposed only jargon queries of the kind round 4
showed find nothing. The material changes in this round were confirmations and one downgrade. I judged that a
seventh round would add nothing material.

## Disagreements judged by Claude

- **Life simulation** (DeepSeek: more involved than Smallville; GLM: comparable). Judged **comparable, and smaller
  than aura-life**: round 3 found aura-life's 49k lines and round 5 found MaiWeave.
- **Typing slips** (split). Judged **comparable**: dsh-huoren and the IBM patent do the same thing; the app's rate
  modifiers are the difference.
- **Voice polish** (split). Judged **comparable**: anti-AI-tone filters are common in the family.
- **Testing harness** (split). Judged **comparable, untested where it matters**: xiyu-ai has more CI gates, and
  neither has human ratings.
- **Phone-state timing** (round 6 extractor said finer-grained than any precedent; verifier said WEAK). Kept as
  "comparable in kind, finer-grained", marked inferred, because closed apps like Arcana don't document theirs.
- **Round 3 extractor** called aura-life larger than the app; the verifier said the app's size wasn't in the
  material. Confirmed from the repository: life and feelings code is about 1,100 lines.

## Claims checked against fetched text

For each of these I read the fetched page text:
- xiyu-ai: the absence rule ("沉默不是事件"), forgetting curve with pin and lock, open loops, sleep window,
  availability from the schedule, 45+ CI gates, 46+ life events.
- girl-agent: "sometimes replies an hour later".
- dsh-huoren: 40 confusable-word pairs and self-correction.
- aura-life: 48,971 lines at 0.6.0.
- Kindroid: Deprioritize; AI-suggested journal entries.
- marinara-engine: Online/Away/Busy/Offline statuses and busy delays.
- Humanoid Agents: needs, emotions and closeness.
- Nomi: quiet hours.
- Arcana: "their own clock".
- OceanBase: 防重学墓碑 (anti-relearning tombstones).
- Stephanie2: latency as thinking plus typing time.
- XiaoIce: CPS.


<details><summary>Round 2 queries (26)</summary>

- Replika proactive message frequency quiet hours settings (L0)
- Kindroid proactive messages schedule character daily life (L0)
- Nomi AI companion proactive messaging timing design (L0)
- Talkie Tolan Sesame AI companion proactive outreach design (L0)
- Friend pendant Dot app proactive messaging companion (L0)
- Letta MemGPT memory deletion update contradiction handling (L0)
- Mem0 Zep Graphiti A-MEM memory update contradiction resolution (L0)
- LLM calibrated abstention personal facts uncertainty hedging dialogue (L0)
- AI companion simulated daily routine schedule mood illness weather (L0)
- OCC PAD WASABI emotion model agent appraisal implementation (L0)
- dating sim visual novel affinity relationship stage system design (L0)
- Inworld AI relationship model character affinity progression (L0)
- SillyTavern lorebook world info consistency retcon editing character history (L0)
- longitudinal user study Replika Character.AI companion app months CHI CSCW (L0)
- open source AI companion simulated life proactivity AttentionEngine Ocean (L0)
- Replika proactive messages frequency settings quiet hours (L0b)
- Nomi AI proactive messaging schedule design (L0b)
- Tolan alien companion app proactive notifications (L0b)
- Friend pendant AI companion always listening design (L0b)
- Letta MemGPT memory edit delete update contradictions (L0b)
- Zep Graphiti temporal knowledge graph invalidating facts (L0b)
- A-MEM agentic memory note evolution update (L0b)
- LLM calibrated uncertainty personal facts hedging I don't remember (L0b)
- chatbot memory confidence abstention instead of hallucinating user facts (L0b)
- WASABI PAD emotion model LLM agent mood simulation (L0b)
- AI companion simulated daily routine own schedule illness weather (L0b)

</details>

<details><summary>Round 3 queries (26)</summary>

- XiaoIce social chatbot design empathy proactive CPS paper (L0)
- MiniMax Talkie Xingye companion app scale users (L0)
- ByteDance Doubao Maoxiang AI companion emotional (L0)
- Zeta Japanese AI companion app users engineering (L0)
- Humanoid Agents needs emotions closeness LLM paper (L0)
- Lyfe Agents affordable generative agents cost (L0)
- LLM agent daily routine basic needs emotion relationship simulation (L0)
- chatbot response delay typing indicator read receipt humanization (L0)
- texting latency norms friends response time study (L0)
- marinara-engine github autonomous messages schedule (L0)
- aura-life virtual-life alive-ai github companion agent (L0)
- ElliQ Moxie Furhat proactive companion memory study (L0)
- companion chatbot user study weeks anthropomorphism uncanny memory failure (L0)
- LLM agent personality drift character growth over time consent (L0)
- XiaoIce design empathy CPS metric chatbot paper (L0b)
- MiniMax Talkie Xingye companion app architecture scale (L0b)
- ByteDance Doubao Maoxiang AI companion product (L0b)
- Humanoid Agents LLM basic needs emotion closeness paper (L0b)
- Lyfe Agents generative agent self-motivation paper (L0b)
- affordable generative agents cost reduction simulation (L0b)
- LLM chatbot human-like response delay typing indicator double texting (L0b)
- texting response latency norms friends romantic partners study (L0b)
- marinara-engine github autonomous messages schedules (L0b)
- Miru open source AI companion github life simulation (L0b)
- ElliQ proactive engagement architecture memory Intuition Robotics (L0b)
- Soul Machines digital brain architecture autonomous digital people (L0b)

</details>

<details><summary>Round 4 queries (26)</summary>

- AI chatbot simulated typos autocorrect mistakes humanizer (L0)
- Turing test chatbot intentional spelling errors correction asterisk (L0)
- AI girlfriend app realistic response time delayed replies schedule (L0)
- game character texts you on their own schedule NPC messaging (L0)
- marinara engine online away busy offline schedule (L0)
- Stephanie2 chatbot typing latency simulation (L0)
- chatbot human-like forgetting memory decay uncertain recall (L0)
- AI companion memory delete forget permanently Replika (L0)
- ChatGPT memory delete removed from summaries (L0)
- machine unlearning personal assistant right to be forgotten chatbot (L0)
- NovelAI lorebook edit consistency retcon detection (L0)
- AI Dungeon story cards memory edit world info consistency (L0)
- generative agents major life events simulation consent (L0)
- persona drift sycophancy monitoring character eval production chatbot (L0)
- chatbot simulate typing mistakes autocorrect errors humanizer (L0b)
- bot sends correction message after typo asterisk fix (L0b)
- Kindroid Nomi realistic delayed response time feature (L0b)
- game NPC texts you on their own schedule phone (L0b)
- AI girlfriend app delayed replies when character busy asleep (L0b)
- chatbot fallible memory uncertain recall hedging was it (L0b)
- generative agents memory decay forgetting Stanford smallville (L0b)
- Replika delete memory permanently forget information (L0b)
- AI Dungeon story cards edit past event consistency check retcon (L0b)
- NovelAI lorebook edit ripple effects consistency (L0b)
- generative agents life events user consent simulation Park et al (L0b)
- life sim game character life events base rate scheduling (L0b)

</details>

<details><summary>Round 5 queries (26)</summary>

- xiyu-ai github AI girlfriend architecture lines (L0)
- girl-agent xjzq0907 github companion memory (L0)
- dsh-huoren github AI companion simulation (L0)
- AI companion asks permission before changing backstory (L0)
- character arc approval AI roleplay life events (L0)
- life events probability per year simulation character (L0)
- memory blocklist never remember again chatbot (L0)
- forget this permanently chatbot delete memory (L0)
- uncertain memory if I remember right chatbot (L0)
- dependency tracking edit propagation story bible (L0)
- consistency check after editing lore undo character (L0)
- perceived humanness Replika Character.AI anthropomorphism study (L0)
- what breaks perceived humanness social chatbot memory study (L0)
- github AI 女友 数字人 陪伴 拟人化 聊天机器人 (L0)
- xiyu-ai github AI girlfriend architecture (L0b)
- girl-agent github 数字人 陪伴 架构 (L0b)
- dsh-huoren github companion agent features (L0b)
- aura-life github 49k lines virtual life simulation (L0b)
- character arc approval life events consent chatbot (L0b)
- life events probability per year simulation companion app (L0b)
- forget this permanently chatbot memory tombstone (L0b)
- uncertain memory if I remember right chatbot hedging (L0b)
- edit propagation story bible consistency check lore (L0b)
- Replika perceived humanness anthropomorphism study (L0b)
- Character.AI Xiaoice anthropomorphism ratings users (L0b)
- 拟人化 聊天机器人 作息 开源 github (L0b)

</details>

<details><summary>Round 6 queries (26)</summary>

- Kindroid retcon backstory edit memory journal docs (L0)
- Nomi AI Mind Map identity core edit backstory forgetting (L0)
- Replika edit memory delete backstory life events trip (L0)
- ChatGPT memory forget delete edit behavior (L0)
- Inworld character versioning backstory update migration (L0)
- xiyu-ai github stars contributors commits (L0)
- TheSashaDev girl-agent github stars forks (L0)
- MaiBot MaiWeave github stars contributors (L0)
- marinara-engine github stars commits lines of code (L0)
- AI companion character busy at work own schedule availability (L0)
- AI girlfriend life updates photos of her day app (L0)
- Chinese AI companion app daily schedule busy status 虚拟女友 日程 (L0)
- Korean Japanese AI companion app character daily life schedule (L0)
- AI companion simulated life events announce ask permission (L0)
- Kindroid backstory edit retcon existing memories reconcile (L0b)
- Nomi AI Mind Map edit backstory memory consistency (L0b)
- Replika memory edit delete backstory life events consent (L0b)
- AI companion app character has own schedule busy status (L0b)
- AI girlfriend app simulated daily life photos of her day (L0b)
- AI character app availability schedule work busy Korean Japanese (L0b)
- xiyuai github stars contributors (L0b)
- MaiBot MaiWeave github stars contributors commits (L0b)
- girl-agent TheSashaDev github repository (L0b)
- Inworld character versioning backstory update memory (L0b)
- LLM agent memory deletion tombstone never relearn (L0b)
- generative agents simulated daily life schedule companion app (L0b)

</details>


## Spend

| Round | OpenRouter (panel) | DeepSeek Search and Fetch | Notes |
|---|---|---|---|
| 1 | $0.005 | — | Claude searched (no OpenRouter cost) |
| 2 | $0.017 | $0.020 | 26 searches, 0 fetches (bug) |
| 3–6 | $0.083 | $0.103 | 104 searches, 33 fetch requests (5 failed, still counted in the ledger) |
| **Total** | **$0.105** | **$0.123** | **$0.228** of the $2 cap; 203 logged calls |

Panel models: DeepSeek V4.1 Flash $0.054, GLM 5.3 Flash $0.044, Mistral Small 2603 $0.007. OpenRouter calls went
only to zero-retention providers priced at or under $0.15/M in and $0.60/M out. DeepSeek Search and Fetch has no
zero retention (agreed by the owner); only generic research queries and public URLs were sent to it.
