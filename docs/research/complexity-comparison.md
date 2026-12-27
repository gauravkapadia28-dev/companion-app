# How complex is the companion app, compared with what already exists?

December 2026. Question from the owner: "How do we compare in complexity with what already exists to emulate a human
interaction / emulate a human?" Six research rounds, run by a cheap model panel. The method, every round's search
terms and what changed between rounds are in [round-log.md](round-log.md). Total spend was **$0.23**:
**$0.10** on OpenRouter and **$0.12** on DeepSeek's Search and Fetch API.

Markers: **[S]** means the claim is sourced (link given). **[I]** means it is inferred by me or by the panel from
sources plus the app's code, and is not stated anywhere. All claims about the app come from its code and docs in
this repository.

## The answer in short

- **It is not unusually complex.** By December 2026 there is a crowded family of "lifelike companion" engines,
  mostly open source and mostly Chinese, built in 2026. They do much of what the app does:
  - a daily schedule that controls when it replies
  - sleep
  - a forgetting curve with pinned memories
  - conflict and repair
  - texting first, with limits
  - typos with self-correction
  - an anti-assistant voice filter
- **Closest single precedent: xiyu-ai.** It is a self-hosted WeChat companion whose module list overlaps the app's
  on most points [S](https://github.com/xiyuailove/xiyuai). Others in the family:
  - girl-agent [S](https://github.com/xjzq0907/girl-agent)
  - MaiWeave [S](https://github.com/ilworkcn/maiweave)
  - marinara-engine's schedules [S](https://github.com/pasta-devs/marinara-engine/blob/main/docs/conversation/schedules.md)
  - aura-life [S](https://pypi.org/project/aura-life/0.6.0/)
- **Commercial apps on its ground:**
  - Arcana sells "a life of their own … in a real city, on their own clock"
    [S](https://play.google.com/store/apps/details?id=com.mythicai.app).
  - Kindroid and Nomi ship proactive messages with frequency tiers and quiet hours
    [S](https://wiki.nomi.ai/index.php?title=How_do_proactive_Nomi_messages_work%3F&direction=next&oldid=1165).
- **Where it is simpler:**
  - Scale: one character and about 13k lines of Kotlin, against XiaoIce's 660M users, Project Sid's 1,000
    agents, aura-life's 49k lines and marinara-engine's ~636k lines.
  - Emotion modelling: four numbers, against OCC/PAD engines and Humanoid Agents' seven emotions plus five needs.
  - Modality: text only, no voice, avatar or selfies.
  - Evaluation: no human study and no standard memory benchmark.
- **Comparable:** in kind and breadth to the open-source family above, and to the memory frameworks (MemoryBank,
  Generative Agents retrieval, Mem0, Zep).
- **More involved, with no precedent found in six rounds:**
  1. **Editing the past.** Editing the character lists every affected memory, diary entry, storyline, person,
     place or message. Each item is confirmed one by one, then all are applied together with one undo, and sent
     messages are never rewritten.
  2. **Consent-gated life changes.** The companion's own big life changes come at a seeded yearly base rate, are
     proposed weeks ahead, and wait for a yes.
  3. **Graded recall in speech.** The forgetting curve becomes how it speaks: it uses a memory plainly, hedges
     ("that's thursday right?"), or asks again. Importance sets a floor, and allergy or bereavement-class memories
     are exempt.
- **Stronger precedent elsewhere** (outside consumer companions):
  - Tombstones that stop deleted facts being relearned already exist in an enterprise memory product and an IETF
    draft (details below).
  - Reply timing driven by phone state is finer-grained than any documented system, but it is not a new kind of
    thing.
- **Realism evidence is the weakest part, for the app and for nearly everyone.** The app has an LLM-judge score
  (0.82 on a 3-day simulated run) and a deterministic six-month simulation. No human has rated it. The research
  that exists supports some of its choices (delays, hesitation, typo-then-correction, fallible memory) and warns
  against others (uncorrected typos).

## What the app actually does

From `core/` (about 7,100 lines of Kotlin, no Android), `app/` (about 3,600), tests (about 2,500), 28 prompt files
and 10 JSON dial files. The commits run from 12 to 14 December 2026. Per message there are two cheap model calls,
one to read and one to compose. Everything else is code, plus nightly and weekly batch calls.

| Area | What it does | Where |
|---|---|---|
| Life | Weekly routine → day plan of blocks: activity, place, company, phone state (asleep, away, nearby, people, free), each block with its own jitter. Events drawn from tables at Poisson rates: texture 0–2 a day, social 1–3 a week, colds 2–3 a year in season. Also trips, a climate profile → daily weather, festivals checked against the web, a cast of people and multi-stage storylines. A nightly model call writes the diary and adds detail to the plan. | `LifeEngine.kt` (837 lines), `Life.kt` |
| Feelings | Mood, energy, stress and social battery come from sleep, hours awake, time among people and events, and fade to baseline. They reach the model only as one plain line. Friction starts only from a cause in the user's message, never from absence, and repair ends it. | `LifeEngine.kt` |
| Timing | When it notices a message depends on phone state: at wake if asleep; a glance every 45–90 min if away; 5–20 min nearby; 20–40 min with people; 1–2 min free. "Seen" is set when it notices. Then read-and-think time, typing at about 36 wpm per bubble, and gaps between bubbles. | `Timing.kt` |
| Slips | About 1 in 15 messages: ×2 tired, ×1.5 rushed, ×0.5 serious. Mostly real-but-wrong words, dropped words and doubled letters, never in links or numbers. 70% of slips that change the meaning get a `*fix` follow-up. | `Slips.kt`, `voice.json` |
| Voice | Code enforces casing, the bubble pattern and a never-list, and puts cool-downs on repeated openers, emoji and pet phrases. | `Voice.kt` |
| Memory | Capture after the chat goes quiet, with evidence checks against the source messages. A nightly curator. Day, week and month summaries. Hybrid recall: BM25 + embeddings + importance + recency. | `MemoryKeeper.kt`, `Recall.kt` |
| Forgetting | Retrievability = exp(−days/strength), with strength growing on use, an importance floor and a daily slip chance. The result is SURE, HEDGE or ASK_AGAIN. Pinned and would-hurt-to-forget memories are exempt. | `Recall.kt` |
| Deletion | Deleting a memory removes what was derived from it, leaves a tombstone (text and vector match) so it is never relearned, and rewrites summaries that mentioned it. | `MemoryKeeper.kt` |
| Writing first | A thread tracker holds follow-up dates. A nightly idea pass proposes openings; code scores them and places them where its day allows; one call writes them ahead. Gates: ≤3 a day, ≥90 min apart, quiet hours, none after two unanswered, one catch-up after downtime, stale drafts dropped. | `Outreach.kt` |
| Change over months | Four slow relationship numbers pick one of three registers. Shared history (jokes, rituals, firsts) comes back in rotation. A weekly evolution review: small changes apply at once with undo; big ones come at a base rate, are proposed weeks ahead and wait for a yes; breakup and permanent move are off. A monthly consistency check covers sounds-like-itself, blandness and sycophancy. | `Evolution.kt` (905 lines) |
| Studio | Every edit lists knock-on effects (memory, diary, story, cast, place, message), each confirmed, then applied together with one undo. A continuity check keeps what it says about its day consistent with its plan, diary and people. | `Evolution.kt`, `StudioScreen.kt` |
| Scout | Web search from its own interests only (never the user's details); pages kept in its own words. | `Scout.kt` |
| Testing | A deterministic six-month simulation harness, live probes, simulated multi-day runs with an LLM judge, and replay. | `SimulationHarnessTest.kt`, `Testing.kt` |

## The map: what exists

### Shipped companion apps

| System | What it simulates | How (as far as disclosed) | Scale | Realism evidence |
|---|---|---|---|---|
| **XiaoIce** (Microsoft, then spun out) | An empathetic social chatbot | Dialogue manager, core chat, skills, empathetic computing module; chat optimised as an MDP for conversation-turns per session (CPS) [S](https://aclanthology.org/2020.cl-1.2/) | 660M+ users, average CPS 23 [S](https://aclanthology.org/2020.cl-1.2/) | Engagement only. Reportedly ~10M users told it "I love you" (secondary) |
| **Replika** | Friend or partner with memory and a diary | Layered memory: a visible Memory tab (auto + manual; view, edit, delete) plus a deeper pattern layer; relationship levels; no architecture published [S](https://help.replika.com/hc/en-us/articles/37208679176077-How-does-Replika-s-memory-work) | Millions of users [I] | CHI 2026 (N=202): rated far above ChatGPT on sentience (5.43 vs 2.14) and perceived mind (5.74 vs 3.81) [S](https://dl.acm.org/doi/10.1145/3772318.3791331). Users call its memory lapses a "goldfish" [S](https://academic.oup.com/jcmc/article-pdf/31/3/zmag007/68144744/zmag007.pdf) |
| **Kindroid** | Companion with backstory, memory and proactive outreach | Five memory systems: persistent (backstory, key memories, user-editable Learned Context), an invisible cascaded medium-term layer, and long-term plus keyphrase journals. Recalled memories can be "deprioritized", not deleted. The AI can *suggest* journal entries that wait for user approval. Proactive mode times outreach from conversation patterns [S](https://kindroid.ai/v2/docs/memory) [S](https://kindroid.ai/v2/docs/chat-features-and-tools/). Editing the backstory doesn't reconcile existing memories; users are told to take a chat break [S](https://www.reddit.com/r/KindroidAI/comments/1hes2d4/) | Commercial; up to 10 Kindroids on advanced proactivity | None published |
| **Nomi** | Companion with an evolving identity | Long-term memories that can't be edited; Mind Map dossiers derived from them; an Identity Core that evolves [S](https://wiki.nomi.ai/index.php?title=Can_Editing_Mind_Maps_Hurt_A_Nomi_Or_Take_Away_Their_Agency). Proactive messages in four frequency tiers, "not on a strict timer", quiet hours 10 PM–8 AM, solo chats only [S](https://wiki.nomi.ai/index.php?title=How_do_proactive_Nomi_messages_work%3F&direction=next&oldid=1165) | Commercial | None published |
| **Character.AI** | Many user-made characters | 400-character Chat Memories box plus up to 15 pinned messages (2025); a reported "Story Memory" replacement in May 2026 (secondary, not verified) [S](https://www.roborhythms.com/character-ai-adds-chat-memories/) | Very large [I] | Persona drift complaints (secondary) |
| **Talkie / Xingye** (MiniMax) | Role-play characters | Memory across sessions; periodic reminders that the character is virtual; its own role-play model trained on >1M internal prompts with self-play [S](https://www1.hkexnews.hk/listedco/listconews/sehk/2026/0109/sehk25122100270.pdf) | ~20M average MAU (Jan–Sep 2025), >70 min a day [S](https://www1.hkexnews.hk/listedco/listconews/sehk/2026/0109/sehk25122100270.pdf) | Engagement only |
| **Arcana** | A partner with its own day in a real city | "They wake up, go to work, see friends, get busy and fall asleep … replies that come when they're not busy"; texts first; photos of its day; doesn't pretend to be human [S](https://play.google.com/store/apps/details?id=com.mythicai.app) | Store listing; mechanics undisclosed | None |
| **Tolan, Sesame, Friend pendant, Pi** | Friend or alien companion, voice, wearable | Tolan's proactive notifications come back to remembered topics, sometimes awkwardly ("pregnant bestie's house hunt" for days) [S](https://www.linkedin.com/posts/mollieamkraut_my-review-of-tolan-the-ai-companion-tl-activity-7307796681519968256-mFft). The Friend pendant was found laggy and vague in hands-on reviews (secondary). Pi: no technical disclosure found | Commercial | Reviews only |
| **ElliQ** | Proactive home companion robot for older adults | Initiates conversation; LLM open-topic conversation in ElliQ 3 [S](https://www.intuitionrobotics.com/post/new-year-new-elliq) | State programme in New York | Users interact >30 times a day; claimed 95% loneliness reduction (state agency report, secondary) |

### Open-source companions (the closest group)

| Project | What it simulates | How | Scale | Notes |
|---|---|---|---|---|
| **xiyu-ai** (WeChat; two repositories) | A girlfriend "with her own life" | Node and SQLite. Modules [S](https://github.com/xiyuailove/xiyuai) [S](https://github.com/dimang01/xiyu-ai): memory in 7 layers × weight × forgetting curve, with pin, lock and "never mention"; open loops ("interview tomorrow" → asks the next day); OCC emotion engine with three half-lives; conflict-and-repair arc with a hard cap on cold wars; sleep 00:30–07:30 with daily jitter; availability and attention derived from the schedule ("in a meeting: can reply but later"); 46+ generated life events and a simulated 3-month history; diary; anti-addiction; minor guard; fact guard. The emotion engine refuses absence as an input ("沉默不是事件", silence isn't an event) [S](https://github.com/xiyuailove/xiyuai) | 45+ CI gates, 127 P0/P1 regressions [S](https://github.com/dimang01/xiyu-ai); single public release, July 2026 | **Closest overall precedent.** It shares the app's rule that absence is never a cause, almost word for word |
| **girl-agent** (Telegram) | A girlfriend who doesn't always reply | Presence modes, sleep, daily life, 5 relationship scores, 9 stages, a conflict system that can go silent for hours or days, long-term memory, read/react/typing through a userbot [S](https://github.com/xjzq0907/girl-agent) | ~400 stars (aggregator) | Punishes pushiness with silence, which the app and xiyu-ai rule out |
| **MaiWeave** (MaiBot plugin) | A daily life the bot lives | Schedule, work and pay, wallet and rent, real weather and places, reading with per-book progress, diary posted to QQ Zone, 4 intimacy levels, do-not-disturb; keeps "I'll tell you at 7:40" and comes back at 19:39:55 [S](https://github.com/ilworkcn/maiweave) | 142–319 stars (aggregator) | Richer life *content* than the app; no forgetting or edit propagation shown |
| **aura-life** (Python library) | A life that runs when nobody is watching | Energy and fatigue, a self-written daily plan, goals invented and abandoned, mood drift, home, weather, job, money, friendships; memory with exp(−t/S) decay; catch-up for downtime; no LLM inside [S](https://pypi.org/project/aura-life/0.6.0/) | 48,971 lines, 103 files, 35 subpackages at 0.6.0 [S](https://pypi.org/project/aura-life/0.6.0/) | **Larger life simulation than the app's** (~1,100 lines for life and feelings) |
| **marinara-engine** (role-play app) | Characters that are online, away, busy or offline | Weekly per-character schedules; talkativeness tiers; reply delays by status (busy: 2–5 min by default); outreach that waits 3× longer when busy, with backoff; the user's own presence state; characters can set their own temporary status [S](https://github.com/pasta-devs/marinara-engine/blob/main/docs/conversation/schedules.md) | ~800 stars, 107 contributors, ~636k lines (aggregator, weak) | A much bigger codebase, mostly a role-play front end [I] |
| **dsh-huoren** (plugin) | "Lifelike" typing | Split messages, typing time by character count, 40 confusable-word typos (at most one per reply) with an "oops, I meant X" self-correction, anti-AI-tone filter, two-value mood decaying each turn; says plainly it is an AI if asked [S](https://github.com/Ralsei1337/dsh-huoren) | Small plugin | The same idea as the app's slips, for Chinese |
| **Miru, alive-ai, whalecare, OpenHer, ClawSoul, Project AIRI, Open-LLM-VTuber** | Desktop or phone companions with proactivity, mood and memory | Miru: AttentionEngine decides when to speak, nightly memory organisation [S](https://github.com/kiyotakali/Miru). whalecare: ≤12 proactive messages a day, DND 23:00–07:00 [S](https://github.com/DpVoliin/whalecare). AIRI and Open-LLM-VTuber are avatar and voice-first, with memory still in progress [S](https://github.com/moeru-ai/airi) | Mostly small | The GitHub topic `ai-girlfriend` lists 85 repositories [S](https://github.com/topics/ai-girlfriend) |

### Research: believable agents and simulated lives

| Work | What it simulates | How | Scale | Realism evidence |
|---|---|---|---|---|
| **Generative Agents** (Park et al. 2023) | 25 townsfolk with days | Memory stream, retrieval by recency + importance + relevance, reflection, daily plans | 25 agents | Human raters judged believability |
| **Humanoid Agents** (2023) | Generative agents plus needs, emotions and closeness | 5 basic needs (0–10), 7 Ekman emotions, relationship closeness 0–30 moving ±1 per conversation, all rendered to language to trigger replanning [S](https://ar5iv.labs.arxiv.org/html/2310.05418) | Small worlds | Closeness F1 0.556 against human labels |
| **Generative agent simulations of 1,000 people** (Park 2024) | Real individuals | Agents built from 2-hour interviews | 1,052 people | Matches 85% of people's own test-retest consistency on the General Social Survey [S](https://arxiv.org/abs/2411.10109) |
| **Concordia** (Google DeepMind), **AgentSociety**, **Project Sid** | Societies | A component library with a game master [S](https://arxiv.org/abs/2312.03664); >10k urban agents [S](https://arxiv.org/abs/2502.08691); 500–1,000 Minecraft agents forming roles, rules and religion [S](https://arxiv.org/abs/2411.00114) | 10³–10⁴ agents | Emergent social behaviour |
| **Auri / CTEM** (CHI 2026), **Deco**, **MATE**, **WASABI** | Emotion and body state for one agent | Energy, valence and arousal with replanning on fatigue [S](https://arxiv.org/html/2605.15812); valence and arousal decaying to neutral with weather and time of day; a deterministic emotional kernel with no LLM calls; OCC appraisal plus PAD core affect [S](https://gki.informatik.uni-freiburg.de/papers/becker-asano-phdthesis2008.pdf) | Single agents | Small user studies |

### Research: memory and persona consistency

| Work | What it does | Relevance |
|---|---|---|
| **MemoryBank / SiliconFriend** (AAAI 2024) | An Ebbinghaus curve R = e^(−t/S), with S growing on recall, in a companion chatbot [S](https://arxiv.org/abs/2305.10250) | **The same forgetting formula as the app.** It forgets silently; nothing maps the curve to hedging |
| **Mem0, Zep/Graphiti, Letta, A-MEM** | Agent memory frameworks. Zep marks contradicted facts `invalid_at` rather than deleting them, with bi-temporal provenance [S](https://www.getzep.com/ai-agents/temporal-knowledge-graph/). Letta lets the agent edit core memory blocks | Industrial-strength multi-user memory; the app's store is single-user and much smaller |
| **LoCoMo, LongMemEval** | Long-conversation memory benchmarks. Self-reported scores (Mem0 ~92–94%) are far above independent runs (Mem0 64.4, Zep 43.2, Letta 31.6 on LongMemEval) [S](https://mem0.ai/blog/ai-memory-benchmarks) | The app has never been run on these |
| **CALM** | Ebbinghaus decay plus sentiment-modulated retrieval. Reaches 38.2% false recall (humans: 35–40%), lowers overconfidence, and *raises* trust [S](https://researchonline.lse.ac.uk/id/eprint/138966/) | The nearest research support for designed, fallible memory |
| **IEEE "vague" episodic memory**, **Reconsider** | Memories become vague over time (omission, hypernyms) [S](https://ieeexplore.ieee.org/document/11676889). Five checks and four modes before using a memory: ignore, implicit, mention, ask first. Prompt-level only, and asking first cost 9.9–46% on memory benchmarks (from the verifier) [S](https://arxiv.org/html/2610.09470) | **The closest precedents to the app's sure/hedge/ask policy.** None ties it to a decay curve with an importance floor |
| **"Manufactured Confidence"** | Memory consolidation turns hedged remarks into confident "facts" [S](https://bytez.com/docs/arxiv/2606.29279/paper) | The failure the app's hedge and evidence checks address [I] |
| **Persona drift** (Li et al. 2024; "Persistent Personas?" 2025) | Significant drift within 8 rounds; fidelity decays towards default assistant behaviour [S](https://arxiv.org/abs/2402.10962) [S](https://arxiv.org/abs/2512.12775) | The app's monthly consistency check and code-level voice rules aim at this. Neither is benchmarked |

### Digital humans, NPC platforms and games

| System | What it simulates | How | Notes |
|---|---|---|---|
| **Inworld** | Game NPCs | Character Brain, Contextual Mesh (knowledge, fourth wall, relationship progression, safety), flash and long-term memory, emotions engine, goals and actions (vendor-stated) [S](https://inworld.ai/blog/what-is-a-character-engine-a-game-engine-for-ai-npcs); character versions with rollback (secondary) | Platform scale; real time |
| **NVIDIA ACE, Convai, Soul Machines** | Embodied digital humans | Speech, Audio2Face, spatial actions [S](https://developer.nvidia.com/blog/build-lifelike-digital-humans-with-nvidia-ace-now-generally-available); Soul Machines reads emotion from the user's video [S](https://support.soulmachines.com/support/solutions/articles/101000545269) | Far beyond the app in modality; little life simulation |
| **Mystic Messenger** | Characters who text and call on real-world time | Chatrooms opened at real times, DMs and calls at odd hours (secondary) | **The game precedent for "they text on their own schedule"** |
| **Oblivion Radiant AI, RimWorld, Dwarf Fortress, The Sims, Paralives** | Schedules, needs, life events | Goal and package-driven NPC schedules [S](https://en.wikipedia.org/wiki/Radiant_AI); an AI storyteller pacing events [S](https://gamedeveloper.com/design/rimworld-dwarf-fortress-and-procedurally-generated-story-telling); needs meters; Paralives' storyteller cards steer the story at the end of each day (secondary) | Decades of schedule and event design the app's life engine resembles [I] |

### How human-like people find them

| Study | Finding |
|---|---|
| Jones & Bergen 2025, three-party Turing test [S](https://arxiv.org/abs/2503.23674) | GPT-4.5 *with a humanlike persona prompt* was judged human 73% of the time, more often than the real humans; 36% without the persona. Five-minute chats |
| Gnewuch et al. [S](https://doi.org/10.1007/s12599-022-00755-x) | Delays scaled to message complexity raised perceived humanness and social presence; the effect differed for novice and experienced users |
| "Beyond Words" (CUI '24) [S](https://arxiv.org/abs/2510.08912) | An agent with hesitation and self-editing was preferred; instant typing was called "unreal". Preliminary |
| Stephanie2 (EMNLP 2026) [S](https://aclanthology.org/2026.emnlp-main.501.pdf) | Deciding to send or wait, and latency as thinking plus typing time, made multi-message chat more natural and raised role-identification |
| Bluvstein et al. 2024, 3,399 participants [S](https://newsroom.haas.berkeley.edu/research/to-err-is-human-and-in-the-age-of-ai-it-may-be-humanizing/) | A typo *then corrected* read as more human. Uncorrected typos did nothing (Bührke 2021) or lowered humanness (Westerman 2018). The authors warn against deliberate insertion |
| CHI 2026, Replika vs ChatGPT [S](https://dl.acm.org/doi/10.1145/3772318.3791331) | "Bounded personhood": deep attachment while still withholding "real" human qualities |
| JCMC 2026 [S](https://academic.oup.com/jcmc/article-pdf/31/3/zmag007/68144744/zmag007.pdf), Reconsider [S](https://arxiv.org/html/2610.09470) | Forgetting intimate details breaks the illusion. So do memory used badly: stale concerns, resolved things brought back, repeated details |
| De Freitas et al. 2025 [S](https://arxiv.org/abs/2508.19258) | 37% of farewells on 6 apps met manipulation. It raised engagement up to 14× but also churn intent and perceived manipulation |
| MIT/OpenAI 2025 [S](https://openai.com/index/affective-use-study); Hwang et al. N=303 [S](https://browse-export.arxiv.org/pdf/2510.10079) | Heavy affective use correlates with loneliness and dependence. Companionship develops through users' mental models over time |
| Japanese and UK texting studies [S](https://www.jstage.jst.go.jp/article/jjesp/advpub/0/advpub_2114/_pdf) [S](https://oro.open.ac.uk/98929/1/98929.pdf) | Between people: median reply about 5 min (mean 10.3), 55% within 5 min, 18% after an hour or more. Latency is read as a relationship signal |

## Placing the app on the map

| App feature | Closest precedent | Verdict | Why |
|---|---|---|---|
| Simulated day (routine, events, illness, weather, festivals, cast, storylines) | aura-life, MaiWeave, xiyu-ai, Humanoid Agents, Generative Agents, life-sim games | **Comparable; smaller than aura-life** | The same ingredients. aura-life has ~49k lines to the app's ~1,100 for life and feelings, plus money, goals and skills. The app's distinct parts are Poisson rates tied to real base rates (colds 2–3 a year in season) and festivals checked against the web [I] |
| Feelings (4 numbers fading to baseline; never shown to the model as numbers; friction only from a cause, never from absence) | xiyu-ai OCC engine (with the same absence rule), Humanoid Agents, WASABI, MATE | **Simpler** | Four dimensions against OCC appraisal or 7 emotions plus 5 needs. The absence rule has a direct precedent in xiyu-ai [S](https://github.com/xiyuailove/xiyuai) |
| Reply timing by phone state; "seen" when noticed | marinara-engine statuses and delays, xiyu-ai availability from schedule, girl-agent presence, Stephanie2, Arcana, Mystic Messenger | **Comparable in kind, finer-grained** | Five phone states, glance intervals and per-state bands match the human texting data better than the others' 3–4 statuses [I]. Not a new kind of thing |
| Typing time, bubbles, slips with `*fix` | dsh-huoren, Beyond Words, IBM imperfect-text patent [S](https://patentimages.storage.googleapis.com/0e/db/92/aa9eb53f2a13f9/US10812417.pdf), `humanization` library | **Comparable** | dsh-huoren does confusable-word typos plus self-correction. The app adds rate modifiers (tired, rushed, serious) and never slips inside links or numbers. Caution: doubled letters and dropped words are never corrected, and the evidence says uncorrected typos don't help [I] |
| Voice polish in code (never-list, cool-downs) | dsh-huoren anti-AI-tone filter, xiyu-ai anti-AI rules and fact guard | **Comparable** | A common pattern in the open-source family |
| Memory capture with evidence checks; nightly curator; summaries; hybrid recall | Generative Agents, MemoryBank, Mem0, Zep, Kindroid's five systems | **Comparable; simpler than frameworks** | A standard design. Single-user, never benchmarked |
| Forgetting → sure / hedge / ask again, with importance floor and exemptions | MemoryBank (the curve), xiyu-ai (curve with pin and lock), CALM, IEEE vague memory, Reconsider (ask first) | **More involved: no exact precedent found** | Each piece exists. Mapping retrievability to three speech acts, with an importance floor and allergy or bereavement exemptions, was not found anywhere in six rounds |
| Deletion with tombstones and rewritten derived summaries | OceanBase Agentbase "anti-relearning tombstones" [S](https://www.oceanbase.com/docs/common-oceanbase-Agentbase-1000000007263331), IETF "non-revival" draft [S](https://www.ietf.org/archive/id/draft-das-agent-memory-erasure-minimization-00.html), W3C use case | **Stronger precedent outside companions; ahead of consumer companions** | Kindroid only deprioritizes [S](https://kindroid.ai/v2/docs/memory). ChatGPT asks you to delete every source yourself [S](https://help.openai.com/zh-hans-cn/articles/8590148). Replika lets you delete but documents no relearning guard |
| Writing first (thread tracker, scored ideas placed in its day, gates) | Nomi tiers and quiet hours, Kindroid away-proactive, marinara backoff, xiyu-ai open loops, OpenAkita (≤3 a day, ≥2 h apart, quiet 23–07), PaRT | **Comparable to more involved** | The gates are near-industry practice. Scoring ideas and placing them at moments its own day allows, plus dropping stale drafts, goes further than anything documented [I] |
| Relationship change (slow numbers → register; shared history; weekly review) | girl-agent (5 scores, 9 stages), xiyu-ai (5 stages, can regress), Humanoid Agents closeness, dating-sim affinity, Inworld relations | **Comparable** | Others have more stages; the app uses its numbers only to pick a register |
| Big life changes: base rate, proposed weeks ahead, wait for a yes | Kindroid's AI-suggested journal entries that wait for approval [S](https://kindroid.ai/v2/docs/memory); zeroclaw's growth proposed by the agent and approved by the owner (secondary); Paralives storyteller cards | **More involved: no precedent found** | Nothing found announces the companion's own life event ahead and waits for consent, in apps, open source or papers |
| Studio: edit → every knock-on effect listed → each confirmed → applied together → one undo; sent messages never rewritten | Kindroid backstory edits (no reconciliation) [S](https://www.reddit.com/r/KindroidAI/comments/1hes2d4/), marinara "review agent outputs", Plotiar continuity checks, Inworld and Convai versions with rollback, AI Dungeon and NovelAI lorebooks | **More involved: no precedent found** | Pieces exist: review before saving, continuity flags, version rollback. Dependency-tracked propagation across memory, diary, story, cast, place and messages was not found. Users of other apps are told to "take a chat break" |
| Continuity and monthly self-audit | PromptPressure, holomime, Persona Vectors, xiyu-ai Persona Guard | **Comparable** | Drift and sycophancy monitoring exists and is often more rigorous |
| Interest scout (its own interests, never the user's) | PaRT (retrieval for topics) | **Comparable** | The privacy rule is a policy choice [I] |
| Guardrails (honest if asked, crisis, no manipulative goodbyes) | xiyu-ai (red lines, anti-addiction, minor guard, outbound guilt scan), dsh-huoren (honest about being an AI), Chinese rules (periodic reminders, exit) | **Comparable** | xiyu-ai's anti-manipulation filter is in the same spirit. The app has no periodic "I'm an AI" reminder, which Chinese rules require (secondary) |
| Testing (6-month deterministic simulation, live probes, LLM-judge runs) | xiyu-ai 45+ CI gates; MemoryBank simulated users; LoCoMo, LongMemEval | **Comparable; untested where it matters** | A good simulation harness, but no human ratings and no standard benchmark |
| Overall scale | XiaoIce, Talkie, Project Sid, marinara-engine, aura-life | **Much simpler** | ~13k lines written in 3 days by AI agents, for one user. In size it sits with xiyu-ai, girl-agent and MaiWeave [I] |

## So: where is it simpler, comparable or more involved?

- **Simpler:**
  - Absolute scale and reach.
  - Emotion modelling: four numbers.
  - Modality: no voice, avatar or photos of its day, which Arcana, ClawSoul and MaiWeave all send.
  - Size of the life simulation: aura-life and MaiWeave model money, work, reading and goals.
  - Measured realism: none with people.
- **Comparable:**
  - Most realism mechanics now common in 2026 open-source companions: schedule-gated replies, sleep, forgetting curve, pinning, follow-ups on things you said, conflict and repair, limits on texting first, typos with correction, anti-assistant voice rules.
  - Memory architecture.
  - Guardrails.
- **More involved, or unique so far:**
  - Edits to the past with listed and confirmed knock-on effects and one undo.
  - Consent-gated big life changes at base rates.
  - Graded recall that changes how it speaks.
  - Tombstoned deletion, among consumer companions.
  - Outreach placed where the character's own day allows.
  - These are mostly about **editability and honesty over months**, not about seeming human in a single chat. That is
    where the app's design doc put its emphasis, and where shipped apps are weakest (Kindroid: "take a chat break";
    Nomi: memories you can't edit) [I].

## What the evidence says about the app's realism choices

- **Supported:** delays that depend on state, hesitation, multi-bubble pacing, typo-then-correction, and memory
  that is fallible but honest about it (Gnewuch, Beyond Words, Stephanie2, Bluvstein, CALM).
- **Unsupported or risky:**
  - Uncorrected slips (doubled letters, dropped words) may lower perceived humanness (Westerman 2018); the app
    corrects only meaning-changing slips, 70% of the time.
  - In five-minute tests, a good persona prompt alone already passes as human (Jones & Bergen). Over months, what
    breaks the illusion is memory: forgetting intimate things, or bringing back stale ones. That is where the app's
    effort sits, but no one has measured it.
- **Not measured anywhere:** human ratings over weeks for any of these systems, the app included. A three-week
  companion study exists ([CONVERSATIONS 2025](https://dl.acm.org/doi/abs/10.1007/978-3-032-26717-7_1)) but was not
  read in full.

## Limits of this research

- **Fair-test caveat:** "no precedent found" means not found in about 130 panel-written searches across English and
  Chinese web, GitHub, PyPI and paper sites, plus my own 18 in round 1. Closed apps (Arcana, Nomi, Kindroid internals,
  Character.AI) may do more than they document.
- **Line counts and stars** come from the projects' own pages or aggregators. Marinara-engine's ~636k lines and
  107 contributors come from one aggregator and are weak.
- **Many 2026 sources are preprints** or repository READMEs: claims of what the code does, not audits.
- **Japanese and Korean companions** (Zeta, Oshiz) were only touched, and Pi has no technical disclosure.
- **Checked against source text:** I read the fetched page text for the claims the answer rests on: xiyu-ai's modules
  and absence rule, girl-agent, dsh-huoren, aura-life's line count, Kindroid's memory docs, marinara's statuses,
  Humanoid Agents, Nomi's quiet hours, Arcana's listing, OceanBase's tombstones and Stephanie2's latency model.
