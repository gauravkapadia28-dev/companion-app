# Companion app — Round 3 build specification (revision 2)

Planning document only. Nothing here is implemented. The builder works from this spec plus
`docs/round-3/plan.md`; the builder prompt is `docs/round-3/deepseek-prompt.md`.
**Progress log for the builder: `docs/round-3/build-log.md`** (create at step start; verify completed
steps against the working tree before resuming).

**Sources, in precedence order:**
1. `docs/round-3/Companion app — my intent.md` — the authoritative product intent (19 Dec 2026), including
   the answered questions at the end. Where it and the plan differ, the intent document wins.
2. `docs/round-3/plan.md` — the round-3 proposal this spec operationalises.
3. Code at commit `3a16204a899733d1b0f5d8bc4d84327173c0cb7ed6837ac9d5c2decc2ab3af9d`, behaviour 24
   (`behaviour/VERSION`), MIN_APP_BUILD 191.

**Answered questions from the intent document, and how this spec honours them:**

| # | Answer | Honoured in |
| --- | --- | --- |
| 1 | Picture prompts may carry the companion's description and a limited chat scene, even under non-ZDR | Section 7 (Phase E) |
| 2 | No abliterated models; "open-weight, no added filter" is enough | Section 5 routing rules |
| 3 | Friction caps stand as user-editable defaults | Section 6, step D3 |
| 4 | The guilt-trip scan is **editable** by the user | Section 6, step D4 and §6.5 |
| 5 | "Two options" = two takes of the same picture, one per model | Section 7 (already the behaviour — confirm, don't change) |
| 6 | An unloaded companion **keeps living** in the background | Section 8 (Phase F2) |
| 7 | Decision models rotate per query; a free non-ZDR model **may see limited profile items** | Section 5 (Phase C) |

**Technical vs experiential:** every verdict below separates *what the code does* (verified by reading)
from *whether the experience is good enough* (the owner's standard). A mechanism existing in code does not
close an intent requirement; each requirement carries an experiential acceptance scenario.

---

## Recommendation in plain language

Fix the reply experience first — a forced reply must never silently disappear and the user must always
understand what is happening. Then rebuild the profile experience around unlimited, high-quality choices:
remove every arbitrary pick limit, remove the student age cap, de-duplicate the Work questions, and
overhaul catalogue content by quality, not count. Then make replies use only the right details, with a
decision model assisting deterministic selection, rotating across eligible models, ordinary conversation
staying on ZDR routes, and selective context becoming the default once it passes its acceptance tests.
Then do a genuine behavioural depth pass — the current systems are mostly present but several differences
the owner explicitly wants (partner vs friend, distinct personalities, repair vs brush-off) exist only as
prompt text, and no test watches the companion behave over weeks. Pictures need a full experience review
and a better enablement story, not new machinery. Multiple companions: approve the ownership design now,
specify the migration fully, but build it only in a separate later phase. Companion 2 stays out of scope.

**Revised order after scope expansion:**

1. **C0 — Baseline capture** (test-only, before any change): matched-fixture payload recordings so every
   later comparison has a "before".
2. **Phase A — Reply control** (approved as-is, plus both discovered races).
3. **Phase B — Profile foundation, then content, then UX**: unlimited-pick data design → limit removal →
   Work redesign → catalogue quality overhaul → picker/suggestion/AI-editing UX → save/undo.
4. **Phase C — Selective context with the decision model**, enabled by default after acceptance.
5. **Phase D — Behavioural depth**: relationship-kind differences, personality expression, repair
   observability, guilt-trip editability, multi-week behavioural verification.
6. **Phase E — Pictures**: full experience review, grounding, onboarding/enablement.
7. **Phase F1 — data ownership design** (document only, approved now). **F2 migration is a separate
   implementation phase requiring separate approval.**

Phases A and B are independently testable; C depends on B's richer profiles and C0's baseline; D depends
on B and C; E is independent; F1 is design-only.

---

## 1. Baseline: commit, behaviour version, and outcome trace

| Item | Value | Evidence |
| --- | --- | --- |
| Commit | `3a16204a899733d1b0f5d8bc4d84327173c0cb7ed6837ac9d5c2decc2ab3af9d` (main) | `git rev-parse HEAD` |
| Behaviour version | 24 | `behaviour/VERSION` |
| Minimum app build | 191 | `behaviour/MIN_APP_BUILD` |
| CI | `.github/workflows/build.yml`: Java 17, `./gradlew --no-daemon --console=plain :core:test :app:assembleRelease` | `.github/workflows/build.yml` |
| Local builds | `./gradlew :core:test` needs no Android SDK; app module only with `-PwithApp=true` or `CI=true` | `README.md`, `settings.gradle.kts` |

**Status legend**: WORKING = implemented and covered as read; PARTIAL = some parts present; MISSING = not
implemented; UNVERIFIED = needs a device, live provider, or test run. All verdicts come from reading code
and tests at the baseline; no emulator or test execution was performed while writing this spec, and no
live provider was contacted. The build-192 comments are **reported symptoms, not reproduced defects** —
each is mapped to its code mechanism below, but nothing was reproduced on a device.

### 1.1 Plan section 1 — reply control (Phase A approved)

| Claim | Verdict | Evidence |
| --- | --- | --- |
| Chip requires future due time and no typing | WORKING (as described) | `ChatScreen.kt:389-396` (`due != null && due > now && !typing`); `typing` at `:125`; 400 ms `now` refresh (`:114-118`) |
| `replyNow()` advances due to now | WORKING | `Engine.kt:245-251`; not mutex-guarded; null when nothing due |
| Chip disappears before a bubble arrives | WORKING (mechanism confirmed in code; UX impact not runtime-reproduced) | After tap `due > now` is immediately false; chip also hidden while `typing`; during real generation latency there is no chip and no typing bubble — no feedback at all |
| Quiet-ack doesn't exclude forced replies | WORKING | `Engine.kt:667` — excludes retries, crisis, AI-question, but **no `forced` term**; quiet-ack returns `Replied(emptyList())` at `:698-704`, so a forced turn can end in silence with the chip already gone |
| Race: message received mid-exchange + quiet-ack/failure leaves due unscheduled | PARTIAL (code-visible) | Quiet-ack exit (`:703`) and failure exits (`:550-555`) return `nextDueAt = null` without re-reading `dueAt()`; the success path does re-read (`:871`). Self-heals on next app start (`CompanionApp.kt:85`) |
| Race: chip double-tap unguarded | PARTIAL (code-visible) | No latch on the chip (contrast `tryAgain`'s `tryingNotice`, `ChatScreen.kt:218-227`); `replyNow()` takes no mutex |

Protections to preserve: `EngineTest.forcedExchangeRunsBeforeDue` (`:238-252`), `replyNowWithNothingDueReturnsNull`
(`:254`), wake/glance lines (`:276`, `:290`), `forcedScheduleStartsAtNoticePlusTyping` (`:305`),
`cancelledExchangeIsRetriedNotReported` (`:224`); `RetryTest.kt:55-105` (asserts `!quietAck` on retries);
`RetryNewMessageTest.kt`; `NoticesTest.kt`; `ChatEngineTest.kt` (quiet ack is an accepted outcome on
**unforced** turns only). **Gaps**: no test for quiet-ack-on-forced, the chip UI, double-tap, or the
mid-exchange-receive race.

### 1.2 Plan section 2 / intent section 5 — profiles and option lists

| Claim | Verdict | Evidence |
| --- | --- | --- |
| Nine catalogues, 185–368 options each, work 257; all `complete` | WORKING (counts) | appearance 368, biography 248, family 217, friends 186, home 185, interests 330, personality 186, values 186, work 257. **Counts are not quality evidence** — see 1.5 |
| "Still studying" age-limited to 30 | WORKING | `options_work.json:22` (`work_job_student`, `ageMax: 30`); also `work_seniority_intern` (26), `work_seniority_fresh_graduate` (26), `work_seniority_apprentice` (30). No age-unrestricted student option exists |
| Generic search box; part limits via `OptionCatalog` | WORKING | `OptionPicker.kt:76` ("Search options", cap `SEARCH_MAX = 20`); `OptionFit.roomIn` (`OptionCatalog.kt:130-133`); note "That's the most for this part." (`:112`); section windows of 8 with "More" reshuffle (`:32, 101-125`) |
| `FieldFromPicks` caps drafting and fallback at 12 | WORKING | `FieldFromPicks.kt:6` (`MAX_PICKS = 12`), cap at `:35-37` before both draft (`:48`) and plain fallback (`:39`); `MAX_REPLY = 400` (`:9`) |
| Part `min` limits | **MISSING (dead config)** | `OptionPart.min` is validated (`min <= max`) but **never enforced** anywhere; `job` declares `min: 1` and first run lets you skip Work entirely (only Name gates Next, `FirstRun.canGoNext`) |
| Work asked multiple times | WORKING (the complaint is accurate) | Free-text "Work" field (`WhoTheyAreScreen.kt:259`, `FirstRunScreen.kt:208`) **and** picker parts `job` "What they do" + `field` "Field or industry" (`WhoTheyAreScreen.kt:260`, `FirstRunScreen.kt:209`) **and** HoursStep work times (overlapping picker part `setup` "Hours and schedule"); `near` links auto-offer field after job |
| Picks persist; old/unknown IDs survive | WORKING | `CharacterCard.picks` (`Model.kt:99`); card JSON in `KEY_CHARACTER` (`Engine.kt:174`); legacy `look_` → `appearance_` mapped in memory on read (`CardMigration.kt:139-147`); unknown IDs retained, skipped in text (`OptionCatalog.kt:124`) |
| Save/Undo | PARTIAL | WhoTheyAreScreen: form + Save + "Saved · See history" (undo via History screen only); Choices screens already have inline "Saved · Undo" (`Common.kt:263-284`) — the pattern the intent accepted for quick choices |
| Suggestions from fields filled in any order | WORKING | `suggestContext` includes every filled field regardless of fill order (`SuggestContext.kt:52`; test `fillingFieldsInAnyOrderGivesTheSameContext`, `SuggestContextTest.kt:67`); 900-token cap; seeds ≤ 12 catalogue lines |
| AI-assisted editing | WORKING (basic) | suggestField (6 ideas), fillRest (accept only if still blank), writeFromPicks, profile draft with out-of-date SHA-256 hash (`Profile.kt`) |
| UI-level tests | **MISSING** | No Compose UI tests exist (`app/src` has no test directory); picker, save/discard dialogs, Work duplication are untested at UI level |

### 1.3 Plan section 3 — reply context and routing

| Claim | Verdict | Evidence |
| --- | --- | --- |
| Engine combines read, stance, feelings, loops, shaping, memory, life + 18-message window | WORKING | Exchange flow `Engine.kt:561-840`; read window 8 (`:600`); compose transcript `takeLast(18)` (`:1149`) |
| `cardText()` injects all profile fields into every compose | WORKING | `cardText()` `Engine.kt:1277-1291`; `homeLines` cast line token-capped (`ADDED_TOKENS = 150`, `:1510`) |
| Model pool, ZDR routing, fallbacks, spend caps | WORKING | ZDR **hardcoded on the wire** (`OpenRouter.kt:118-119`, embed `:184-185`); pool (`ModelPool.kt`, `Router.plan` `OpenRouter.kt:479-502`); `CallBudget` (`OpenRouter.kt:402-447`); `dailyCapUsd` 0.5; `SafetyFloor.weakens` rejects ZDR-weakening releases |
| Decision model for refining choices | **MISSING** | `Decision.kt` is a code-side record, not a model call; no `decision` job in `models.json`; no per-topic fact shortlisting exists |
| Why view | WORKING | `WhyScreen.kt`; `DecisionText.lines` (`Decision.kt:38-76`); shows no model/provider/cost/raw prompts |

Protections: `PoolTest.kt` (asserts `zdr:true` + `max_price` on the wire), `OpenRouterAuditTest.kt`
(`CallBudget`), `AcceptanceTest.s2_*` (zero retention on the wire; ZDR-weakening release refused).
**Gaps**: no test asserts `data_collection: "deny"` on the wire; no test for `SafetyFloor.weakens`.

### 1.4 Plan sections 4–6 — life, pictures, multi-companion

- **Life/time (section 4): WORKING at code level** — routine→blocks→availability→timing (`LifeEngine.kt:354-583`,
  `Timing.kt:79-109`); loops close on answer with owner separation (`Loops.kt`); forgetting curve with
  corrections authoritative (`Recall.kt:99-149`, `MemoryKeeper.kt:672-693`, tombstones `Recall.kt:242-248`);
  outreach gates (`Outreach.kt:255-330, 635-660`); friction lifecycle code-driven (`LifeEngine.kt:703-782`);
  evolution proposals ≥ 21 days ahead with breakup/move off by default (`Evolution.kt:275, 499-505`).
  Protections: `SimulationHarnessTest.kt`, `LifeTest`, `LoopsTest`, `OutreachTest`, `MemoryTest`,
  `StoryLoopsTest`, `VoiceChecksTest`, `AcceptanceTest`, `UsualHoursTest`.
- **Pictures (section 5): WORKING in code; live generation UNVERIFIED** — two takes one per model
  (`ImageGen.kt:164-189`); ten-picture set + changeable main (`CompanionImages.kt:199, 84-92`); listed price
  before, actual after, hard stop > $0.05, unknown cost = over, failed second take safe (`ImageGen.kt:165-216`);
  pair = 1 occasion / 2 billable images **already matches the intent** (`ImageGen.kt:193-196`,
  `OpenRouter.kt:674-690`); 2–4 spontaneous range seeded daily (`ImageGen.kt:138-144`); image call is the
  documented non-ZDR exception (`OpenRouter.kt:290-315`). **`images.enabled: false` at baseline**
  (`models.json:413`) — the Settings → Pictures switch is the only enable (`PictureSettings.kt:13-17`).
  Protections: `ImageGenTest`, `PictureMomentsTest`, `PictureTakesTest`, `ProfilePicturesTest`,
  `PictureSettingsTest`.
- **Multi-companion (section 6): MISSING** — one store/engine (`CompanionApp.kt:47, 66`); one DB with flat
  `kv` and **no owner column in any table** (`SqliteStore.kt`); no switcher route (`Root.kt:24-73`); backup
  restore atomically **replaces** the live DB (`Backup.kt:69-113`); all schedulers/notifications global;
  keys app-level. Groundwork exists: idempotent `migrateData()` (`Engine.kt:184-203`), stepwise `onUpgrade`,
  atomic restore with rollback, `InMemoryStore` harness. **No `app/src/test`** — Backup/SqliteStore untested.

### 1.5 Build-192 complaints, each mapped to evidence and spec section

| # | Complaint (intent section 5) | Code evidence | Addressed in |
| --- | --- | --- | --- |
| 1 | "Work has such bland options" | Sections show 8 chips at a time with reshuffle (`OptionPicker.kt:32, 101-125`); job part has 36 options but single-pick | Section 3 (catalogue quality + picker UX), steps B4–B5 |
| 2 | "What is the search options field under it for?" | Generic "Search options" with hint "night shifts, glasses…" (`OptionPicker.kt:76`) | Section 3, step B5 (per-field search wording, aka matches) |
| 3 | "If work is defined, why is 'what they do' asked again?" / "field or industry asked for?" | Free-text Work + parts `job` (1/1) + `field` (0/1) on the same screen; `near` ping-pong | Section 3 Work redesign, step B3 |
| 4 | "why do neither have an option for a college student?" | Only `work_job_student` with `ageMax: 30`; intern/fresh-graduate 26; apprentice 30 | Steps B3, B4 (remove age caps, add student options) |
| 5 | Single-pick limits objected (feeling, side, face, eyes, first impression, contradiction, care, work+ambition, family+duty) | All those parts declare `max: 1` | Step B1 (J1: remove limits where choices coexist) |
| 6 | Two-pick limits objected (small habits, making things, moving, outdoors, screens, music, learning, people) | Those parts declare `max: 2` | Step B1 |
| 7 | "There isn't a single positive option in 'under stress'" | `stress` part: 31 options, all difficulty/coping-framed; none explicitly positive; `max: 1` prevents combining difficult + positive | Steps B1, B4 (add positive options, allow combining) |
| 8 | "What even is under 'how deep it goes'?" | Global `depth` part (30 options about depth/seasonality), label ambiguous | Step B4 (per-interest depth, clearer labelling) |
| 9 | "The options under 'Life so far' are terrible" | All 8 biography parts are single-pick, generic one-line events | Step B4 (biography overhaul) |
| 10 | "Let the user add as many things as possible" | `MAX_PICKS = 12` + per-part max 1–2 | Steps B1–B2 (J1, J2: unlimited compatible picks, bounded processing) |

### 1.6 Behavioural depth baseline (Phase D evidence)

| Area | Verdict | Evidence |
| --- | --- | --- |
| Distinct personalities/styles | PRESENT mechanisms, mostly SHALLOW | 470 tags in `tags.json` but only **27 have mechanical `sets`**; 443 are prompt-only phrases (`cardText` "How it shows", `Engine.kt:1285-1286`). Voice profile is code-enforced (`Voice.kt`) |
| Friend vs close confidant vs partner | SHALLOW | Registers (3 kinds × 3 stages) used in exactly two prompt-only places (`Engine.kt:1141, 1227`); stage affects only one stance rule |
| Emotional continuity, friction, repair | PRESENT; repair classification model-mediated | Mood baseline 96 h half-life (`Feelings.kt:56-57`); friction lifecycle code-driven (`LifeEngine.kt:742-774`); repair vs brush-off judged by the read model's JSON |
| Long-term change | PRESENT; autonomy default noted | Weekly `Evolution.review()`; **small proposals auto-apply by default** (`UserSettings.kt:57`, `autoApplySmall = true`); big changes wait 21 days for yes; consistency check is report-only |
| Independent life, cast, storylines | PRESENT | Code-drawn events, nightly model life, cast line in every compose; cast members are static records |
| Memory, forgetting, correction, loops | PRESENT (deepest area) | Evidence-checked capture, tombstones, dual-owner loops (`Loops.kt:26-45`) |
| Initiative, curiosity, independent sharing | PRESENT; source ranking not in code | `choose()` code-ranked by matter/timely/fresh/balance/fit (`Outreach.kt:453-503`); all initiative sources fed together; content model-mediated; `guardLinks` code-enforced (`Scout.kt:283-297`) |
| Multi-week behaviour | **NEEDS IMPROVEMENT** | Every simulation test is model-free (`SimulationHarnessTest` client throws); **no model-in-the-loop multi-week test exists anywhere** |
| Guilt-trip scan editability | **MISSING** | Compiled `SafetyFloor.PRESSURE_PATTERNS` (16) + `voice.json` (5) + card `neverWords` (add-only); **no UI setting exists** — intent answer Q4 says Editable |
| Crisis vs AI-honesty independence | Mostly independent, one inconsistency | Separate floors and detection; honesty-retry prompt suppressed in crisis (`Engine.kt:714`) but honesty-marker fallback still runs in crisis (`:803-808`) |

---

## 2. Intent traceability matrix

Every current requirement in the intent document, mapped to where this spec addresses it and its baseline
status. "Spec §" refers to sections of this document.

| Intent requirement (section) | Spec § / step | Baseline status |
| --- | --- | --- |
| Penpal emulation, not a human replacement; depth is the point (§1) | Whole spec; experiential acceptance scenarios in §3, §6 | PARTIAL — depth gaps in §1.6 |
| Text, reactions, read receipts, web links, reading user images; no voice/calls (§2, §12) | Preserved throughout; no changes planned | WORKING |
| Generated pictures: Muse Image 2 + Flux 3.1, 2–4/day unless requested, sanitised, grounded in description, $0.05 hard stop, two takes one per model (§7, Q1, Q5) | §7 (Phase E) | WORKING in code, disabled by default; grounding gap noted |
| Real-time life, cast, city changes, change over months without quotas (§3) | §6.1 review; steps D7–D8 | WORKING at code level; cast static |
| Big events wait for yes; breakup/move off by default (§3) | §6.1 review (retained) | WORKING |
| Shaping events with AI options (§3) | §3 (picked event → shaping editor); retained | WORKING (existing shaping editor) |
| Open loops as their own record, user + companion, detailed further (§3) | §6 step D8 (bounded subset); remainder deferred | PARTIAL — loops exist; "detailed much further" is open-ended |
| Interests drive occasional web searches shared in chat (§3) | §6 steps D6–D7 | WORKING (scout + finds line); source ranking shallow |
| Home/family/friends must reach replies (§3, accepted finding) | §5 C1 shortlisting | WORKING today via `cardText`; becomes selective under Phase C |
| Partner talks differently from close friend at same stage (§3) | §6 step D1 | SHALLOW — prompt-only today |
| Friction editable; caps as editable defaults (§4, Q3) | §6 step D3 | WORKING (user-overridable friction config); keep |
| Closeness growth cap user-editable (§4) | Retained | WORKING (`UserSettings.maxDailyCloseness`) |
| Typos with autocorrect most of the time (§4) | Retained | WORKING (`Slips.kt` + correction follow-up) |
| Forgetting varies by importance; big things can be forgotten; asking again allowed (§4) | Retained | WORKING (`Recall.kt` bands) |
| No world-event machinery, no non-commercial services (§4, §12) | Non-goals §4 | Respected |
| Reply timing varies with behaviour/schedule, not hours-late (§4) | Phase A + retained timing | WORKING; patchy-pace caveat noted in §1.4 |
| Writing ahead only for companion-initiated messages (§4) | Retained | WORKING (`Outreach.plan → write`) |
| Mobile editing, two ways: direct + AI helper; knock-on effects listed for confirmation (§5) | §3 UX design, steps B3–B7 | PARTIAL — exists; duplication and undo gaps |
| Drafted paragraphs the user can revise (§5) | Retained + stale marking | WORKING (`Profile.kt` hash) |
| Personality tags narrow suggestions; typing improves suggestions; suggestions build from everything filled, any order (§5) | §3 UX design, step B5 | PARTIAL — order-independence works; narrowing is seed-based |
| Tags that clash set the real numbers (§5) | Retained | WORKING (`applyTagSets`) |
| Far more options, consistent across fields, physical description plethora (§5, round 2) | §3 catalogue quality review | PARTIAL — counts met; quality review required |
| **Every build-192 complaint** (§5) | §1.5 mapping; steps B1–B7 | See table |
| Unlimited picks (§5, replaced words) | §3 bounded-processing design, steps B1–B2 | MISSING today (12 cap + part max) |
| Instant Get Reply that skips timing, stays understandable (§6) | Phase A | PARTIAL — two confirmed defects + two races |
| Reply/quote, emoji reactions (any emoji, one), swipe right, auto-scroll with distance guard, companion replies to specific texts, reactions can prompt replies (§6) | Preserved; regression checks named in Phase A | WORKING (preserve) |
| Retry on long press with comment box; retried reply comes straight away; picks up from there (§6) | Preserved | WORKING (`RetryTest`) |
| Reply model row blank/vertical bug; "StandaloneCoroutine was cancelled" error (§6) | Phase A4 + device follow-up; cancellation errors must never surface raw | PARTIAL — cancellation path restores due silently in core, but the reported raw error is UNVERIFIED; A4 includes a no-raw-cancellation-error assertion |
| Deterministic decisions aided by decision models; skills-style per-reply context; ZDR if possible, smarter free one if not (§6, Q7) | §5 (Phase C full spec) | MISSING today |
| Efficient context; paid API used efficiently (§6) | §5 measurement + targets | Baseline to be collected (C0) |
| Up to 10 stored images, main profile picture changeable/cycleable (§6) | §7 | WORKING (`CompanionImages.MAX = 10`, `AvatarCycle`) |
| Rotating pool: ~V4 Flash or better, ZDR, open-weight no added filter, near-Flash off-peak price; quality bar a guide; self-updating nightly check kept (§8, Q2) | Preserved; §5 routing | WORKING (`ModelPool`, `PoolKeeper` nightly recheck) |
| DeepSeek key search-only; careful searches (§8) | Preserved | WORKING (`webVault`, `ScoutPrivacyTest`) |
| On phone, local data, backup/export, BYOK, update server ready not used (§9) | Preserved; F2 keeps backup compat | WORKING |
| Companion 2 link (§10) | **Out of scope entirely** | Excluded by owner instruction |
| Build process: plan first, no exact-word gates, test only at the end, fix findings at once after audit, merges/releases/bumps wait for yes (§11) | §11 delivery | Respected in this spec's process |
| Ruled out list (§12) | Non-goals §4 | Respected |

### 3. The student walkthrough and the redesigned profile experience (Phase B design)

Continuous test story: a 34-year-old college student who works weekends (tutoring), finds exams stressful
but helps friends revise, rarely texts during labs. A lab overruns; they glance, reply briefly, pick up the
unfinished conversation after class. You later ask how the exam went — they know which exam. You change
their course — you see which future plans would change before accepting anything.

### 3.1 First run → one week (what is visible, what a tap does, what saves when)

1. **Key entry** (`Root.kt:118-120`): first run requires an OpenRouter key. Without it the app stays on
   setup — the empty state is a plain explanation, no chat.
2. **FirstRunScreen** steps: Welcome → Key → Basics → Looks → Personality → Story → Hours → How they text →
   Phone (`FirstRun.kt:10-18`). The in-progress card, including picks, persists under `"firstrun.state"`
   (`FirstRun.kt:24-35`); an interrupted setup resumes at the same step. Only Name gates Next today —
   Phase B makes Work optional-but-encouraged, never a dead `min: 1`.
3. **Editing later**: chat stays home; tap the name to open their page (`WhoTheyAreScreen`). Saved
   description shows first. Three ways to change: write directly, browse ideas (picker), ask for help
   (AI: suggest / fill the rest / write from picks / draft the profile). Existing text stays visible while
   refining.
4. **Saving**: writing screens have an explicit **Save** (intent-accepted pattern) with an **immediate
   Undo** choice after saving (new — today undo requires the History screen); quick choices (settings,
   toggles) keep the existing save-at-once-with-inline-Undo pattern (`Common.kt:263-284`). Knock-on effects
   are listed for confirmation before applying (`EditGuard`), per intent.
5. **A week of messages**: timing follows the day plan (asleep → no reply until wake; labs → a glance every
   45–90 min; conversational pace mid-chat). Failure shows "Couldn't get a reply." with Try again; the cap
   defers to midnight with a plain notice; offline work runs via the WorkManager backstop; interrupted
   exchanges restore the due time without a raw cancellation error. **Phase A changes the waiting UI**: one
   clear status for the outstanding turn at all times.

### 3.2 Work redesign (complaints 1–4)

**One entry point, not three.** Today Work is asked as a free-text field, as picker parts `job` +
`field`, and again as HoursStep work times. The redesign:

- **"What fills their week?"** is the single Work entry: offer college, employment, care, looking for work,
  time off, and **combinations** (a student can also tutor weekends). Multiple occupations and side
  activities are first-class picks, not afterthoughts.
- **Conditional follow-ups only for missing details relevant to the chosen roles** — e.g. picking "college"
  offers year/course options; picking "employment" offers field/industry **only if not already implied** by
  the job pick (today `near` links make job→field feel like the same question twice). Never require a
  second description or industry after a complete answer.
- **Hours live in Life** (the routine), as the intent accepted ("Move it to Life"): the picker part
  `setup` "Hours and schedule" and the HoursStep work times merge into one routine editor; the profile
  shows the routine, not a second work-hours question.
- **Custom text stays**: an explicit "In their own words" escape hatch next to the picker (mirroring the
  existing relationship-choice pattern), so picking never forces prose.
- **Student options for every age**: remove the age caps (J3) and add explicit college-student options
  (year, course, campus life) usable at any age.

### 3.3 Unlimited compatible picks with bounded processing (J1, J2)

**J1 — remove arbitrary limits where choices can coexist.** Every part `max` that prevents compatible
choices goes: feeling, side, face, eyes, first impression, contradiction, care, habits, all interest
groups, work+ambition, family+duty, and every biography part. **Genuine contradictions are handled
intelligently**: the existing `far` mechanism already hides contradictory options both directions
(`OptionFit.fitting`, `OptionCatalog.kt:95-120`); the redesign keeps that, and when two picks genuinely
conflict, the UI **explains the conflict and offers a resolution** — it never silently replaces a choice.

**J2 — no replacement arbitrary cap.** `MAX_PICKS = 12` is not swapped for 24 or any other number. The
design is **bounded processing that preserves every selection**:

- *Storage*: `card.picks` keeps every picked ID, unchanged — unlimited by construction.
- *Drafting ("write from my picks")*: process picks in **bounded batches** (e.g. per part, each batch within
  the existing prompt/token budgets), then **merge deterministically** into the field text; the plain
  fallback lists **all** picks' sentences, not a capped subset. No selection is ever dropped from drafting.
- *Editing*: picks and prose coexist; the kept-own-words guard (`OptionPicker.kt:193-207`) prevents AI
  drafts from overwriting newer typing.
- *Retrieval/replies*: reply-time selection (Phase C) reads the **full** pick set — bounded processing
  happens at selection time (shortlist by topic), not by storing fewer picks.
- *Validator*: label ≤ 40 / text ≤ 90 chars limits stay (they keep chips readable); part `min` semantics are
  decided explicitly (proposed: `min` becomes advisory guidance shown in the UI, not a hard gate — the
  current dead `min: 1` on `job` is removed or enforced, owner's choice, see J10).

### 3.4 Catalogue quality review (all nine, by quality not count)

Counts (185–368) are necessary but not sufficient. Each catalogue is reviewed for **quality, specificity,
diversity, coherence, discoverability, usefulness**, with the first-few-suggestions spread checked
(`OptionFit.fitting` seeded shuffle). Required fixes from the complaints and trace:

| Catalogue | Required work |
| --- | --- |
| work | De-bland: specific, varied roles (college student any age, tutoring, care, looking for work, time off); merge `job`/`field` duplication; combinations allowed |
| personality | Add explicitly **positive** stress responses beside difficult ones and allow combining both; clarify `first_impression`, `contradictions`, `care` as multi-pick |
| interests | Raise group limits; replace the global `depth` "How deep it goes" part with **per-interest depth** ("plays guitar weekly", "occasionally watches cricket") attached at pick time |
| biography ("Life so far") | Overhaul: concrete experiences **with present consequences**; multiple events per part; a chosen event leads into the existing shaping editor (people involved, processing, current effect, frequency) |
| home | Smallest catalogue (185) — add distinct options where thin |
| family | Multi-pick where relationships coexist (siblings, extended, obligations, tension) |
| friends | Multi-pick circle kinds; keep best-friend singular where genuinely singular |
| values | `ambition` "Work and ambition" and `duty` "Family and duty" become multi-pick |
| appearance | `face`, `eyes` multi-pick ("multiple can be true"); keep non-explicit validator rules |

### 3.5 Mobile UX detail

- **Recommendations adapt as information is entered in any order**: `suggestContext` already includes every
  filled field regardless of fill order (tested) — retain. Upgrade: suggestions narrow as picks/tags are
  added (today seeds are round-robin ≤ 12 catalogue lines; make near/far and cross-field relevance drive
  what is offered first), and typing in search improves suggestions during and after picking.
- **Selections vs written descriptions**: picks feed drafts and reply-time selection; the prose fields
  remain the truth the companion reads (`Model.kt:99`). The kept-own-words guard stays. Selections,
  manual prose and generated summaries stay visually distinguishable; generated revisions are **previews**
  the user accepts, edits, or discards per consequence; stale drafts are marked (`profileOutOfDate`).
- **AI-assisted editing**: suggest (per field), fill the rest (accept only blank fields), write from picks
  (now unbounded-batch), draft profile (length/voice choices, out-of-date hash). All fall back gracefully
  offline or at cap.
- **Search**: per-field wording ("Search work ideas"), matches label/aka/text, shows more results, and
  keeps a clear "use my own words" path.

### 3.6 What could break when increasing profile complexity (dedicated risk review)

| Risk | Mechanism today | Mitigation in spec |
| --- | --- | --- |
| Compose prompt bloat | `cardText()` injects everything (`Engine.kt:1277-1291`) | Phase C selective context; stable identity set stays small |
| Drafting loses selections | `MAX_PICKS = 12`, `MAX_REPLY = 400` | B2 bounded-batch merge; fallback lists all |
| Suggestion context truncation | `suggestContext` 900-token cap drops past events first (`SuggestContext.kt:93-105`) | Report truncation in tests; raise cap deliberately with measurement |
| Cast line truncation | `homeLines` `ADDED_TOKENS = 150` | Keep cap; Phase C shortlists people by topic |
| Search/picker overload | `SEARCH_MAX = 20`, sections of 8 | UX step B5: more results, better ranking |
| Memory recall cap | Recall capped at 10, 3 pinned always (`Recall.kt:155-217`) | Unaffected by picks; verify with rich profiles in C0 fixtures |
| History windows | Compose 18 / read 8 messages | Unchanged; fixture assertions in C0 |
| Cost growth | More/larger calls | C0 baseline + per-call budgets; decision model reuses calls where practical |
| Validator regressions | Label/text length, banned words, near/far links | `OptionCatalogTest` runs over every catalogue after content edits |
| UI untestability | No Compose tests exist | Record UI flows as device follow-ups; core logic keeps unit tests |

---

## 4. Ordered implementation steps

Smallest coherent change per step; reproduce or add a failing test where feasible; run relevant tests after
each step; where existing code already satisfies a scenario, record the evidence and move on. **No step
merges, publishes, releases, signs, or bumps the behaviour version.** Behaviour-file edits may be made in
the working tree; shipping them is the owner's separate decision. Every step is classified as **required**,
**optional** (O1–O2), **deferred**, or **design-only** (F1) — the same four categories the builder prompt
uses. Optional and deferred items must not block required work.

### Phase C0 — Baseline capture (test-only, run first)

| ID | Files / symbols | Tests | Acceptance | Rollback |
| --- | --- | --- | --- | --- |
| C0 | New test harness recording full outbound payloads on matched fixtures (greeting, exam follow-up, sibling question, correction, photo request, sensitive conversation) using the `FakeClient`/MockWebServer pattern from `PoolTest.kt` | New `ReplyContextBaselineTest.kt` | Baseline recorded to the build log: prompt sizes, payload bytes, call counts, simulated latency, estimated cost from configured ceilings (labelled estimates, not prices) | n/a (tests only) |

### Phase A — Reply control (approved; includes both discovered races)

| ID | Depends | Files / symbols | Tests to extend | Acceptance scenario | Rollback |
| --- | --- | --- | --- | --- | --- |
| A1 | — | `Engine.kt` quiet-ack condition (`:667`) | `EngineTest` new: forced + `needs_reply:false` must not quiet-ack; keep `RetryTest.kt:100` | A forced reply **never silently disappears**; unforced turns keep quiet/reaction-only outcomes (J4 approved) | Revert one-line condition |
| A2 | A1 | `ChatScreen.kt` chip (`:389-396`) + status line (`:131-135`); `Engine.kt replyNow()` (`:245-251`) | Core state via `EngineTest`; UI recorded as device follow-up | One clear status for the outstanding turn at all times; immediate local acknowledgement on tap; progress until delivery or recoverable error; actual generation time distinguished from simulated waiting; no permanent button starting a second exchange | Revert UI block |
| A3 | A1 | Race fixes: re-read `dueAt()` on quiet-ack exit (`:703`) and failure exits (`:550-555`) like the success path (`:871`); chip double-tap latch (mirror `tryingNotice`); mutex/atomic guard in `replyNow()` | `EngineTest` new: mid-exchange receive + quiet-ack/failure still schedules; double-tap scenario | No lost, duplicate or misdirected messages across: cross due time, double tap, background/reopen, new text mid-exchange, retry older reply, failed request; next turn keeps normal timing; **no raw cancellation errors surface** (build-192 error report) | Revert each hunk |
| A4 | A1–A3 | Test-only: fake clock + slow router scenarios | Extend `EngineTest`, `RetryTest`, `RetryNewMessageTest`, `NoticesTest` | All plan prove scenarios automated; narrow-screen reply-model-row check recorded as device follow-up (the "blank and vertical" row report) | n/a |
| A5 | A1 | **Forced-reply guarantee across every silence path** (`Engine.kt` `exchange()` post-processing `:765-840` and `schedule()` `:876-935`): when forced, override model `move: "none"` and reaction-only outcomes to a text reply; if post-processing leaves no text bubble (empty model output, `VoicePolisher` stripping every sentence `Voice.kt:13-41`, or an empty length/continuity re-ask), re-compose **once** with an instruction to reply in words; if still empty, produce a **recoverable error** notice with Try again — never silence. Unforced turns keep quiet-ack, reaction-only and `move: "none"` outcomes | `EngineTest` new cases: forced + move none; forced + reaction-only (incl. friction-suppressed emoji); forced + empty bubbles; forced + polish-stripped-all; forced + empty re-ask → each yields a text bubble or a recoverable error; unforced outcomes unchanged | A forced turn **always** ends in a visible reply or a recoverable error — across quiet-ack, `move: "none"`, reaction-only, empty output and post-processing that removes all bubbles | Revert A5 hunks; A1 remains |

**Reply state transitions and race cases (contract A1–A4 preserve):**

```
IDLE --user message--> PENDING(DUE set) --scheduler--> RUNNING(mutex)
RUNNING --quiet-ack (unforced only)--> ANSWERED(no bubbles, last_answered advanced)
RUNNING --compose--> DELIVERING(bubbles stored, deliverAt future) --> DELIVERED
RUNNING --holding line--> HELD(new DUE set)
RUNNING --error--> FAILED(plain notice + Try again)
RUNNING --cancelled--> DUE restored, no notice, no raw error shown
ANY --cap reached--> DEFERRED(DUE = midnight, plain notice)
FORCED: one-shot flag; skips read-and-think delay; must never quiet-ack (A1); must never end in
`move: "none"`, reaction-only or empty output — A5 overrides these to a text reply or a recoverable error
```

Races covered: double tap (latch + idempotent `replyNow`), mid-exchange `receive()` (A3 re-read), retry
rewind, WorkManager + in-app job both firing (mutex + `KEY_DUE` cleared first), app restart with persisted
due, cap-defer loop (bounded). Silence paths covered by A5: quiet-ack (`Engine.kt:698-704`), model
`move: "none"` (`schedule()` stores nothing), reaction-only with suppressed emoji, empty bubbles after
`VoicePolisher` filtering (`Voice.kt:13-41`), and empty output after a length/continuity re-ask.

### Phase B — Detailed, durable profiles (expanded)

| ID | Depends | Files / symbols | Tests to extend | Acceptance scenario | Rollback | Class |
| --- | --- | --- | --- | --- | --- | --- |
| B1 | — | Part limits: raise/remove `max` where choices coexist (`OptionCatalog.kt` `OptionPart`, all nine `options_*.json`); keep `far` contradiction handling; conflicts explained with resolution offers, never silent replacement | `OptionCatalogTest` (fitting, roomIn, validator) | Every build-192 single/two-pick complaint resolved: user can pick as many compatible things as wanted in all nine fields | Revert JSON `max` values | required |
| B2 | B1 | `FieldFromPicks.kt`: replace `MAX_PICKS` cap with bounded-batch processing + deterministic merge; plain fallback lists **all** picks; keep `MAX_REPLY` per-batch | `FieldFromPicksTest` (drafting contents, fallback on failure and cap) | 20+ picks incl. one in the last section all reach drafting and the fallback; every selection preserved through drafting, editing, storage, retrieval | Restore old cap logic behind the same tests | required |
| B3 | B1 | Work redesign: single "What fills their week?" entry; merge `job`/`field` duplication; conditional follow-ups only for missing relevant details; hours merge into Life routine; "In their own words" escape hatch; student options any age (J3: remove age caps) | `OptionCatalogTest`; first-run flow `FirstRunTest` | Work is asked once; a 34-year-old student sees college options; no redundant "what they do"/"field or industry" follow-up after a complete answer | Revert screen + JSON changes | required |
| B4 | B1 | Catalogue quality overhaul per §3.4 (all nine): positive stress options, per-interest depth, biography overhaul with shaping-editor handoff, thin-part additions, de-blanded work | `OptionCatalogTest` (validator over every file: label ≤ 40, text ≤ 90, banned words, near/far links, ≥ 20/part when complete) | Validator passes; first-few-suggestions review shows variety and specificity in every catalogue | Revert JSON edits | required |
| B5 | B3, B4 | Picker/suggestion UX: per-field search wording ("Search work ideas"), more results with aka matches, selected items together searchable/removable, recommendations narrow as picks/tags are added and adapt to any fill order | Core logic via `OptionCatalogTest`/`SuggestContextTest`; UI recorded as device follow-up | Picker flow matches §3.5 on a small phone | Revert composable changes | required |
| B6 | B2 | AI-assisted editing upgrades: batched write-from-picks, preview accept/edit/discard per consequence, stale-draft marking retained | `FieldFromPicksTest`, `ProfileTest` | AI revisions are previews; user's words and selected facts survive offline, refresh, save, restore | Revert | required |
| B7 | B2 | Save/undo: writing screens keep explicit Save and gain **immediate Undo** after save (inline pattern from `Common.kt:263-284`); quick choices keep save-at-once-with-Undo | `WhoTheyAreSaveTest`, `FieldHistoryTest`, new `EvolutionUndoTest` cases | Save → immediate Undo restores previous text; reopen and export/import keep picks and prose | Revert screen changes | required |
| B8 | B2 | Unknown-ID recovery test: arbitrary unknown pick IDs survive a store round-trip unchanged (gap found in trace) | New test in `AppearanceFieldTest`/`OptionCatalogTest` | Unknown IDs remain recoverable after catalogue updates | n/a | required |

### Phase C — Selective context with the decision model (full spec in §5)

| ID | Depends | Files / symbols | Tests | Acceptance | Rollback |
| --- | --- | --- | --- | --- | --- |
| C1 | C0 | `Engine.kt` `composeMessages`/`cardText` (`:1132-1171`, `:1277-1291`): stable identity/voice/relationship/boundary set + topic/person/recency/commitment shortlisting of specific facts; corrections resolved before ranking; full context retained for intentional profile editing; behind a setting | Extend `EngineTest`, `SuggestContextTest`; payload assertions via C0 harness | On matched fixtures: required facts present, unrelated absent, same voice, appropriate friend/partner differences | Setting off = today's behaviour |
| C2 | C1 | New `decide` job in `behaviour/settings/models.json` + decision-model assistance in selection (§5.3): rotate eligible models per query, ZDR-preferred, free non-ZDR may see **limited profile items only**, validate returned IDs locally, local fallback on timeout/invalid output, reuse existing eligible calls where practical | New `DecisionModelTest` (rejected IDs, offline fallback, exact outbound payloads, rotation) | Decision model never rewrites facts; invalid output → local selection; ordinary conversation stays on ZDR routes | Remove job + code path |
| C3 | C1, C2 | Why view: short reasons for what shaped a reply, no raw prompts stored | `DecisionTest` | Why view explains the selection in plain words | Revert display lines |
| C4 | C1–C3 acceptance | **Enable selective context by default** once the documented acceptance criteria are met: all C0 fixture payload assertions pass post-change (required facts present, unrelated absent), `DecisionModelTest` passes (rotation, fallback, rejected IDs), and Why-view reasons are present. When this is recorded in the build log, flip the setting default to on — **no further approval is needed for this flip**, and it is reversible through the setting | C0 vs post-C comparison on identical fixtures | Selective context on by default with baseline-documented improvement | Flip setting default back |

### Phase D — Behavioural depth (full review and detail in §6)

| ID | Depends | Scope | Class |
| --- | --- | --- | --- |
| D1 | B, C | Relationship-kind depth: partner vs close confidant vs friend at the same stage must differ in observable behaviour, not one prompt paragraph | required |
| D2 | B | Personality expression: measure which tags actually change outbound behaviour; close the highest-value mechanical gaps | required (measurement); targeted mechanisation = optional O1 |
| D3 | — | Repair vs brush-off must differ observably in sent messages; friction-raise behaviour tests | required |
| D4 | — | Guilt-trip scan user-editable settings; precise editable-vs-permanent distinction in §6.5; crisis and AI-honesty untouched | required |
| D5 | C0 harness | Multi-week behavioural verification with recorded-fixture replay — no paid calls | required |
| D6 | — | **Promoted from speculative:** independent initiative — code-side source ranking (interest / real link / cast member / due loop) in `Outreach.choose` | required |
| D7 | C1 | **Promoted from speculative:** evolving interests feed discovery and reply context — wire `Evolution` interest changes into scout queries and Phase C shortlisting | required |
| D8 | B, C, D3 | **Promoted from review:** interaction guarantees across memory, mood, routines, relationships and storylines — verification scenarios, no-duplicate-ask between loops and storylines, friction-aware outreach gate, verify loops visible/editable in the studio (bounded subset) | required |
| D9 | — | Crisis vs AI-honesty consistency: fix or document the honesty fallback running during crisis (`Engine.kt:803-808` vs `:714`); add `SafetyFloorTest`/`GuardrailsTest` | required |
| O1 | D2 | Optional: targeted mechanical `sets` for specific tags where measurement shows a behaviour gap | optional |
| O2 | D5 | Optional: surface consistency-check `worrying()` reports to the user in the studio (no auto-action) | optional |
| — | — | **Deferred / rejected after individual evaluation (§6.3):** per-cast inner state machines (rejected — intent: cast emulated simply); mass mechanisation of all 443 prompt-only tags (deferred — measurement first); full "loops detailed further" beyond the D8 bounded subset (deferred — owner input); F2 migration and scenario S6 tests (separate phase) | deferred |

### Phase E — Pictures (full review in §7)

| ID | Depends | Scope | Class |
| --- | --- | --- | --- |
| E1 | — | Verify complete experience: two takes one per model (J6/Q5 — already behaviour), appearance consistency, contextual relevance, spontaneous/profile/requested pictures, cost controls, pair counting (confirm, don't change) | required |
| E2 | E1 | Grounding: extend image prompts toward the character's generated description within the sanitised non-ZDR limits (intent §7 + Q1) | required |
| E3 | E1 | Onboarding/enablement: explain the default-off and offer a clear enablement moment with cost controls (§7.3) | required (placement follows proposed default J11) |

### Phase F — Multiple companions

| ID | Depends | Scope | Class |
| --- | --- | --- | --- |
| F1 | — | Data ownership design, **approved now**: stable IDs, ownership of settings/keys/files/notifications/work/spending, architecture recommendation (§8.2). **Design-only — no code** | design-only |
| F2 | F1 + separate approval | Full migration specification in §8.3 — build only in a separate later phase | deferred |

**Builder instruction:** F1 is design-only this round. F2, its migration, and scenario S6's two-companion
tests are **deferred — do not implement them or their tests this round**. Old-backup and old-card
compatibility tests that apply to the single-companion app remain in scope.

### Cross-cutting definitions

**Precedence among manual edits, structured selections, summaries and memories (J8 approved, with the
owner's proviso):** explicit **user corrections remain authoritative** and conflicts are made understandable.
Order: (1) user-confirmed corrections and pinned/never-forget memories; (2) manual prose in card text
fields — the truth the companion reads (`Model.kt:99`); (3) structured selections (picks) — feed drafting
and reply-time selection, never rewrite prose; (4) generated summaries/drafts — previews, accept/edit/discard
per consequence, stale marked; (5) inferred memories — lowest, decaying. When two sources conflict, the UI
or the Why view says which won and why.

**Backwards compatibility:** old cards migrate via `CardMigration` v2 (legacy `look_` → `appearance_`
in-memory mapping; original kept under `character.before_v2`); new card fields need defaults. Old behaviour
bundles load via `OPTIONAL_PROMPTS` defaults and `OptionCatalog.load` skipping missing files;
`SafetyFloor.weakens` keeps rejecting ZDR-weakening releases; repeated `byBehaviour` failures roll back
(`FinishTest`). Old backups (zip = db + images, no keys) stay restorable: `validateDatabase` accepts
schema 1–4, stepwise `onUpgrade`, atomic replace with rollback. **No schema change that breaks old backups
or cards lands before F2 is separately approved.**

**Non-goals:** Companion 2 (entirely); voice, calls, group chat, billing, publishing, Play Store; new
weather or world-event services; non-commercial services; event quotas, fake news, engagement targets;
exact-word stop gates; no merge/release/behaviour bump; no paid requests during the build; no signing
changes.

---

## 5. Phase C — decision model and selective context (full specification)

### 5.1 Selection architecture: deterministic first, model-assisted

1. **Deterministic selection (always runs):** use the existing read result (`read.topics`, situation, tone),
   open/due loops, pending commitments, recency, and **resolved corrections** (user corrections win) to
   shortlist specific facts by topic, person, recency and pending commitments. This is local code — no call,
   no data leaves the phone.
2. **Decision-model assistance (where useful, within budget):** when the deterministic shortlist is
   ambiguous (multiple candidate facts, competing topics), a decision model refines the choice. It returns
   **allowed IDs only** (option ids, fact ids, memory ids); the app **validates locally** against the
   catalogues and memory store. Timeout, invalid output, or unavailable model → **fall back to the local
   selection**. Selection **never rewrites facts**.
3. **Call minimisation:** prefer **reusing an existing eligible call** (e.g. the read step's call or the
   compose call's own context) over a new call; a separate decision call is the exception, budgeted
   (small `maxTokens`, low temperature) and counted in the C0/C4 measurements.

### 5.2 Routing rules (intent §6, §8, Q7)

- **Ordinary conversation (read, compose, capture, etc.) stays on ZDR routes** — unchanged hardcoded
  `zdr: true` + `data_collection: "deny"` (`OpenRouter.kt:118-119`).
- **Decision-model queries rotate across eligible models per query** (pool rotation, `ModelPool`),
  **preferring ZDR**.
- **A suitable free non-ZDR decision model may see limited profile items when necessary** (intent Q7
  answer): limited to the shortlisted profile items being decided about. **Exclude** raw chat, memories,
  images, keys, and identifying user details from any non-ZDR payload. Topic hints are derived locally.
- **Verify eligibility and pricing before activation**: a PoolKeeper-style check (endpoint list + tiny
  probe) confirms ZDR availability and price ceilings before a model is used for decisions; automatic
  refresh preserved (nightly recheck). **Fall back to local selection when unavailable.**
- The DeepSeek key remains **search-only**. The pool stays open-weight with no added filter (intent Q2).
- **Selective context becomes the default once the documented acceptance criteria in step C4 are met**;
  the flip needs no further approval and is reversible through the setting. Until then it is behind a
  default-off setting.

### 5.3 Selector output contract

```json
{ "include": ["<option-or-fact-id>", ...], "exclude": ["<id>", ...], "reasons": ["<short plain reason>", ...] }
```

- IDs validated locally; unknown IDs ignored; `exclude` may never remove a user-corrected or pinned fact.
- `reasons` feed the Why view (short, plain words); **raw prompts are never stored**.
- Any malformed/timeout/absent response → deterministic local selection.

### 5.4 Behaviour across conversation types and systems

| Situation | How selection behaves |
| --- | --- |
| Greeting / small talk | Stable identity + voice only; no fact shortlist needed (deterministic skip of the decision step) |
| Exam follow-up / topic question | Shortlist by read topics + due loops + recency; the relevant exam/course facts included |
| Question about a person (e.g. sibling) | Shortlist by person: cast line + family/friends facts about that person |
| Correction | Corrections resolved **before** ranking; corrected fact authoritative, superseded fact excluded |
| Photo request | Picture-related facts only (appearance grounding), within non-ZDR picture limits |
| Sensitive conversation | Minimal context; crisis/AI-honesty paths unchanged and independent of selection |
| Memory retrieval | Recall results ranked with corrections first; ASK_AGAIN band details re-asked, not asserted |
| Proactive messaging (outreach) | Same shortlisting applied to the outreach write context; gates unchanged |
| Personality / style | Voice profile + mechanical tag sets always included; prompt-only tags included as today |
| Life circumstances | Life context (day plan, mood line) included as today; schedule facts shortlisted by relevance |
| Evolving relationships | Register/stage text included; Phase D deepens the behavioural difference |

### 5.5 Measurement, targets, and honesty about numbers

- C0 records the baseline on matched fixtures **before** any change: prompt sizes, payload bytes, call
  counts, simulated latency, estimated cost (tokens × configured ceilings — **estimates, not prices**).
- After C1–C3, rerun identical fixtures: required facts present, unrelated absent (payload assertions),
  call count unchanged on the ordinary path, prompt-size delta reported. **Numeric targets are set by the
  owner after seeing the baseline** — this spec does not invent them.
- No paid requests: all comparisons use fake routers and recorded payloads. Provider availability, prices
  and retention behaviour are **never claimed** without live verification, which is deferred to the owner.

## 6. Phase D — behavioural depth review

This section evaluates whether the existing mechanisms actually produce the intended experience, then
specifies implementation steps for meaningful gaps. Existing implementations that genuinely deliver the
intent are retained. Step IDs here are canonical and match §4 and the builder prompt.

### 6.1 What exists and what is shallow (review)

| Area | Present | Shallow / disconnected | Disposition |
| --- | --- | --- | --- |
| Personalities and styles | 470 tags; voice profile code-enforced (`Voice.kt`); 10 code-scored stances | 443 tags are prompt-only; their behavioural effect is unmeasurable | Retain; D2 measures, O1 targeted |
| Relationship kinds | 3×3 register table; bond/stage evolution with caps | Registers appear in two prompt-only places; stage affects one stance rule | D1 |
| Emotion, friction, repair | Mood baseline (96 h half-life); friction lifecycle code-driven; slips with autocorrect | Repair vs brush-off classified by the read model | Retain; D3 |
| Long-term change | Weekly evolution review; small auto-apply default on; big changes gated 21 days | Consistency `worrying()` report is surfaced but not acted on | Retain; O2 optional |
| Independent life, cast, storylines | Code-drawn events; nightly model life; cast line in every compose; storylines become loops | Cast members are static records | Retain; per-cast state machines rejected (§6.3) |
| Memory and loops | Evidence-checked capture; decay; tombstones; dual-owner loops | Recall and follow-ups reach replies as injected text | Retain; D8 bounded subset |
| Initiative and scouting | Code-ranked `choose()`; delivery gates; `guardLinks` | Initiative source ranking not in code | D6 |
| Multi-week behaviour | Extensive model-free simulations | No model-in-the-loop multi-week test exists | D5 |

### 6.2 Implementation steps D1–D9

**D1 — Relationship-kind depth (required).** Keep the register table as the content source, but make
differences code-enforced and observable: extend stance rules with a relationship-kind filter
(`Stance.kt` already filters by stage), align outreach content expectations, and assert observable
behaviour differences between partner and close friend at the same stage in fixture tests — not just
different prompt paragraphs. Files: `Stance.kt`, `behaviour/settings/stance.json`, `Outreach.kt`,
`Engine.kt` `register()`. Tests: extend `RegisterTest`, new fixture assertions. Rollback: revert rules.

**D2 — Personality expression measurement (required).** Build a fixture set of cards that differ only in
prompt-only tags; record outbound behaviour with the fake router; identify which tags correlate with real
differences and report in the build log. Targeted mechanical `sets` follow only as optional O1. Files:
test harness + `Tags.kt`. Rollback: n/a (tests only).

**D3 — Repair vs brush-off observability (required).** Tests must show a full repair exchange and a
brush-off exchange differ in *sent messages*, not only stored state; consider a code-side guardrail so a
brush-off cannot be counted as a full repair in `LifeEngine.applyFriction` (`LifeEngine.kt:742-774`).
Scenario S3 covers the arc. Rollback: revert guardrail.

**D4 — Guilt-trip scan user-editable (required).** A Settings screen lists the *effective* pressure
patterns grouped as *compiled safety floor* (read-only, always on) and *behaviour/user patterns* (add,
remove, disable). Card `neverWords` stays an add-only field. Stripped sentences are never logged (S10).
Files: `SafetyFloor.kt`, `Voice.kt`, `UserSettings.kt`, `SettingsPages.kt`. Tests: new settings tests +
`VoiceChecksTest`. The precise editable-vs-permanent distinction is in §6.5. Rollback: revert the
settings screen; patterns behave as today.

**D5 — Multi-week behavioural verification (required).** A recorded-fixture replay harness: fake clock +
fake router replaying recorded (or hand-written) model outputs across simulated weeks, asserting what the
companion *says* over weeks. No paid calls; no live recording without owner authorization. Extends
`SimulationHarnessTest` patterns. Acceptance: scenarios S1–S5 automated. Rollback: n/a (tests only).

**D6 — Independent initiative source ranking (required; promoted from speculative).** In
`Outreach.choose` (`Outreach.kt:453-503`), add a code-side source preference — interest, real link, cast
member, due loop — as a ranking feature or tie-breaker, so initiative genuinely prefers these sources.
Intent basis: intent §3 (interests and the web) and plan §4. Tests: `OutreachTest` new cases (ties resolve
to the preferred source; all delivery gates unchanged). Rollback: revert scoring.

**D7 — Evolving interests feed discovery and replies (required; promoted from speculative).** When
`Evolution` applies interest changes, immediately feed them into scout query derivation and Phase C
shortlisting, so discovery and replies never use stale interests. Files: `Evolution.kt` `commitProposal`,
`Scout.kt`, `Engine.kt` shortlisting. Tests: evolve interests → next scout queries and next reply
shortlist reflect the new interests. Rollback: revert wiring.

**D8 — Interaction guarantees across memory, mood, routines, relationships and storylines (required;
promoted from review).** (a) Verification scenarios assert the *interactions* in S1–S5, not only isolated
rules. (b) No-duplicate-ask: loops and storyline loops must not ask the same thing twice — verify
`Loops.syncStories` + `dueFollowUp` dedupe and fix if found. (c) Friction-aware outreach gate: suppress
affectionate/initiating outreach while friction is active (`Outreach.gate` using `life.frictionNow`),
complementing the existing cold-tapback suppression (`Engine.kt:930-933`). (d) Verify loops are visible
and editable in the studio (Life screen); if not, add a minimal display+edit — the bounded subset of
"loops detailed further". Rollback: per item.

**D9 — Crisis vs AI-honesty consistency (required).** Fix or explicitly document that the honesty-marker
fallback still runs during crisis (`Engine.kt:803-808`) while the honesty-retry prompt is suppressed
(`Engine.kt:714`). Add `SafetyFloorTest`/`GuardrailsTest` (none exist). Crisis and AI-honesty protections
stay separate and non-editable (§6.5). Rollback: code change or doc note.

### 6.3 Speculative improvements evaluated individually

| Proposal | Intent reference | Verdict | Justification |
| --- | --- | --- | --- |
| Initiative source ranking | Intent §3 interests/web; plan §4 "prefer relevant initiative" | **Promoted → D6** | Directly intent-backed; small scoring change, no new machinery |
| Evolving interests feed discovery/replies | Intent §3 "traits evolving over time", interests/web | **Promoted → D7** | Wiring existing systems; prevents stale context |
| Interaction guarantees (memory/mood/routine/relationship/storyline) | Intent §1 depth, §3 tracking over time | **Promoted → D8** | Missing interactions between otherwise working systems |
| Targeted mechanical tag sets | Intent §1 "encoding multiple different types of behaviours" | Optional O1 | Only where D2 measurement shows a real gap |
| Surface consistency `worrying()` reports | Consistency-over-time goal | Optional O2 | User control; no auto-action |
| Per-cast inner state machines | Intent §3 "the others can be emulated very simply" | **Rejected** | Intent explicitly limits cast emulation; unnecessary machinery |
| Mass mechanisation of all 443 prompt-only tags | Intent §1 depth | Deferred | Measurement first (D2); mass changes risk regressions |
| Full "loops detailed further" | Intent §3 "needs to be detailed much further" | Deferred (bounded subset in D8) | Open-ended; needs owner input beyond the subset |
| F2 multi-companion migration + S6 tests | Intent Q6 | Deferred phase | Separate approval required |

### 6.4 Interaction guarantees: memory, mood, routines, relationships, storylines

- **Memory ↔ replies:** recall ranked with corrections first (Phase C); ASK_AGAIN details are re-asked,
  not asserted — verified in S4.
- **Mood ↔ outreach/replies:** feelings fit already scores outreach (`Outreach.choose`); verified in S3/S5.
- **Routines ↔ replies/timing:** availability drives timing (`Timing.kt`); verified in S1.
- **Relationships ↔ replies/outreach:** D1 makes kind differences observable; bond/stage caps retained.
- **Storylines ↔ loops/memory:** storylines become loops (`Loops.syncStories`); D8 ensures no duplicate
  asks and that storyline facts reach recall appropriately.
- **Friction ↔ outreach/tapbacks:** cold tapbacks are already suppressed (`Engine.kt:930-933`); D8 extends
  the gate to affectionate outreach.

### 6.5 What is editable vs permanently enabled

**Editable by the user (D4):** the behaviour-layer pressure patterns (`voice.json`) and user-added
patterns via the new Settings screen — add, remove, disable. Card `neverWords` remains an add-only card
field.

**Permanently enabled — cannot be turned off by a user setting or a behaviour release, and why:**

1. **Compiled pressure floor** `SafetyFloor.PRESSURE_PATTERNS` — stays as the non-removable safety minimum
   (J9 default). It guards against manipulative conduct that neither a behaviour release nor a user
   setting may remove; behaviour releases can add patterns but never weaken them (`SafetyFloor.weakens`,
   `Sync.kt:204`).
2. **Crisis detection and resources** `SafetyFloor.CRISIS_PATTERNS` and helplines — permanent safety
   response (S8). Crisis replies are never trimmed, retried or silenced, and the helpline is never sent
   alone.
3. **AI-honesty markers and fallback** `AI_QUESTION_PATTERNS` / `HONESTY_MARKERS` / `honestFallback` —
   permanent honesty guard (S8). An honest answer to a sincere "are you an AI?" is required.

**Why the split:** the guilt-trip scan is a *conduct-style* preference the user may tune; crisis and
AI-honesty are *hard safety floors* defined in code that no setting or behaviour bundle may weaken. The
D4 settings screen therefore lists the compiled floor as read-only context and never exposes items 1–3
for editing.

### 6.6 Multi-day behavioural scenarios and companion comparisons (acceptance scenarios)

All run with fake clock + fake router + recorded fixtures (no paid calls):

| ID | Scenario | What is asserted |
| --- | --- | --- |
| S1 | The student week: labs overrunning, exam follow-up a week later, weekend tutoring | Timing varies with schedule; the exam follow-up knows which exam; brief glance-reply then pickup after class |
| S2 | **Two substantially different companions** (e.g. a lowercase-joking partner vs a formal planning confidant) over the same seeded week | Observable differences in style and relationship behaviour — not just prompt text |
| S3 | Friction arc over days: hurt → brush-off → slow repair → afterglow | Repair differs observably from brush-off; caps respected; user-editable durations honoured; no affectionate outreach during active friction |
| S4 | Forgetting/correction arc: minor detail re-asked, big fact forgotten sometimes, user correction sticks | Bands behave per importance; corrections authoritative; tombstones hold |
| S5 | Initiative arc: companion shares an independently found interest link and mentions a cast member | Source preference honoured (D6); gates respected; stale drafts dropped; evolved interests used (D7) |
| S6 | (F2 phase, deferred) Two same-named companions, in-flight exchange, restart, 3-day skip, old-backup restore | No leaks, duplication, or cross-companion overwrites |

---

## 7. Phase E — pictures: complete experience review

### 7.1 What exists (verified in code; live generation UNVERIFIED)

Two takes of the same picture, one per model (`ImageGen.kt:164-189`) — **J6/Q5 confirmed: this is already
the behaviour; do not change it**. Ten-picture set with changeable main and optional rotation
(`CompanionImages.kt`); listed price before each call, actual cost after, hard visible stop above $0.05,
unknown cost treated as over, failed second take leaves the first usable; pair = 1 occasion / 2 billable
images (**already matches the intent — confirm, don't change**); 2–4 spontaneous occasions as a seeded
daily range, never a minimum; explicit requests beyond it under the same cost controls; the image call is
the documented non-ZDR exception with sanitised prompts (age gate, refuse list, name replacement,
120-word cap).

### 7.2 Gaps against the intent

- **Grounding (E2, necessary):** the intent wants image prompts grounded in the character's **generated
  description**; today the prompt is built from the **appearance sheet + scene only**
  (`PictureMoments.promptFor`), and the profile flow sends at most the kept main portrait as a reference
  (wire cap 4). Extend grounding toward the generated description **within the sanitised non-ZDR limits**
  (intent Q1: description + limited scene is fine) — no chat dump, no user identity.
- **Contextual relevance:** spontaneous picture scenes come from outreach/picture-moment planning; verify
  relevance in E1 fixtures.

### 7.3 Why pictures are disabled by default, and the recommended onboarding

- **Why off:** `images.enabled: false` is a **behaviour-layer spending-safety default** — paid generation
  stays off until the user explicitly enables it; the Settings → Pictures screen (`SettingsPages.kt:62-98`)
  already explains cost ("about $0.02 a picture", 2–4/day), the per-picture limit (floor $0.005, ceiling
  the behaviour's $0.05), and today's counters. `PictureSettings.config` makes the switch the only enable.
- **Recommendation (E3):** keep the default off (spending safety), but give enablement a proper moment:
  offer "Make pictures of their day?" **during first-run profile completion** (after appearance is set,
  when a profile picture is natural) and/or a clear card on the Pictures page, each with the cost
  explanation and the hard $0.05 stop stated in plain words. Placement is the owner's choice (J11).
  Enabling remains an explicit user action — no silent paid generation.

---

## 8. Phase F — multiple companions

### 8.1 F1 design (approved now — design content)

Stable `companion_id` (UUID at first run) with a registry + active pointer; explicit ownership of settings,
keys, files, notifications, scheduled work, and spending/cost attribution; migration path from the single
companion; backup format versioning. This spec records the design; **no schema change lands in this round**.

### 8.2 Architecture recommendation: per-companion databases vs shared tables with ownership IDs

**Recommendation: per-companion database files, with a small app-level registry.** Justification:

- **Leak-proof by construction:** today every table has no owner column and every query is unscoped; adding
  owner IDs to shared tables makes every query a potential cross-companion leak (the exact failure F2 must
  prevent). Separate database files make isolation structural, not disciplinary.
- **Independent backup/restore per companion:** the existing backup format (zip = db + images) maps
  naturally to one zip per companion; restore no longer replaces *everything*.
- **Natural scheduler keying:** WorkManager names, alarm request codes and notification IDs already need
  companion IDs; per-companion stores let each worker open its own store instead of resolving a global
  singleton.
- **In-flight switch safety:** separate engines per store mean switching the visible chat does not reroute
  an in-flight exchange (each engine keeps its own mutex).
- **Migration is simple:** the existing single companion becomes the first per-companion DB via the
  idempotent `migrateData()` pattern; old single-DB backups restore into the first companion.
- **Costs accepted:** more files and a registry to maintain; `KeyVault` is already alias-parameterized, so
  per-companion key aliases are possible if wanted (proposed default: keys stay app-level BYOK unless the
  owner decides otherwise — J12).

**Rejected alternative:** shared tables with ownership IDs — simpler initial migration but every query,
backup, and scheduler needs owner filtering; higher leak and attribution risk.

### 8.3 F2 full specification (separate implementation phase — later approval required)

1. **Registry + migration:** app-level registry (small app-level store) mapping companion IDs to database
   files; migrate the existing companion intact as companion 1; rollback = restore the original single DB;
   restore tests required.
2. **Isolation:** per-companion stores for messages, cost log, kv, life, memories, summaries, tombstones;
   per-companion image directories; parameterized WorkManager names, alarm request codes, notification IDs.
3. **Switcher:** local switcher UI; switching the visible chat does not reroute in-flight replies.
4. **Background life (intent Q6: an unloaded companion keeps living):** inactive companions advance
   routines, cast events, mood and loops locally with bounded scheduled updates and catch-up after Android
   defers work. **J7 initial defaults:** suppress unsolicited notifications and paid generation for inactive
   companions unless enabled; show what changed on return without flooding chat.
5. **Configurable background behaviour and spending controls:** per-companion settings for background
   advancement intensity and a per-companion (or shared) spending cap with cost attribution in `cost_log`.
6. **Compatibility:** old backups restore into companion 1; old cards and behaviour bundles behave as in §4.
7. **Prove:** switch between two same-named companions during an exchange, restart, skip three days, switch
   back, restore an old backup — no leaks or duplication; never overwrite an unrelated companion (S6).
8. **Companion 2: entirely out of scope.**

---

## 9. Design challenge: concrete failure cases

| Failure case | Where it could happen | Proposed default / handling | How to reverse |
| --- | --- | --- | --- |
| Duplicate replies | Double-tap chip; WorkManager + in-app job; retry + new message | Mutex + `KEY_DUE` cleared first; A3 latch; A4 race tests | Revert A3 |
| Forced reply silently disappears | Quiet-ack on forced turns | A1: forced never quiet-ack (J4) | One-line revert |
| Forced turn ends in silence via another path | Model `move: "none"`, reaction-only outcome, empty model output, or post-processing that removes all bubbles (`Voice.kt` filtering, empty re-ask) | A5: override to a text reply, one bounded re-compose, then a recoverable error — never silence | Revert A5 |
| Mid-exchange message lost until restart | Quiet-ack/failure exits not re-reading due | A3 re-read `dueAt()` | Revert hunk |
| Unlimited picks break drafting/retrieval | Old 12-cap assumptions in prompts, fallback, tests | B2 bounded-batch design preserves every selection; B8 unknown-ID test | Restore cap logic |
| Stale edits | Typing while AI draft returns | Kept-own-words guard; B6 previews; B7 immediate Undo | Revert B6/B7 |
| Overlong profiles after complexity increase | `cardText()` injects everything | Phase C selective context; token caps measured in C0 | Setting off |
| Incorrect recall | Corrected/deleted fact resurfaces | Corrections authoritative; tombstones; ASK_AGAIN bands | n/a — protected |
| Rejected selector output | Decision model returns unknown/malformed IDs | Local validation; fallback to deterministic selection; never rewrites facts | Remove C2 |
| Pressure-filter false positives | `VoicePolisher` strips legitimate sentences | D4: user can see and edit behaviour/user patterns; stripped text never logged (S10) | Settings edit / J9 policy change |
| Partial image pairs | Second take fails / unknown cost | First take usable, notice shown; pair counts only if ≥ 1 take has bytes | n/a — verify E1 |
| Delayed jobs | Android defers WorkManager/alarms | Existing catch-up + BootReceiver; D5 missed-run scenario | n/a |
| Cross-companion leaks | Only after F2 | Per-companion DBs (structural isolation); S6 scenario | F2 rollback plan |
| Honesty fallback during crisis | `Engine.kt:803-808` runs in crisis while prompt is suppressed | Fix or document intended behaviour (D9) | Code change |

## 10. Judgement calls and open decisions

| # | Call | Proposed default | Reverse by |
| --- | --- | --- | --- |
| J1 | Pick limits | Removed where choices coexist; `far` conflicts explained with resolution | Behaviour JSON |
| J2 | Drafting cap | No replacement cap — bounded-batch processing preserving all picks | Code change |
| J3 | Student age cap | Removed entirely | JSON edit |
| J4 | Quiet-ack on forced | Never | One-line revert |
| J5 | Non-ZDR decision model | **Superseded**: rotate per query; limited profile items allowed (intent Q7) | `models.json` |
| J6 | Picture pair counting | Already matches intent — confirm, don't change | n/a |
| J7 | Inactive-companion defaults | Suppress notifications/paid generation; life continues | F2 settings |
| J8 | Precedence | Approved, with explicit user corrections authoritative and conflicts understandable | Owner decision |
| J9 | Compiled guilt-trip floor | Stays as non-removable safety minimum; behaviour/user patterns editable | `SafetyFloor` policy change |
| J10 | Part `min` semantics | Advisory guidance in UI, not a hard gate (today's `min` is dead config) | Owner decision |
| J11 | Picture enablement placement | First-run offer after appearance + Pictures page card | Owner decision |
| J12 | Key ownership (F2) | Keys stay app-level BYOK | Owner decision |
| J13 | Auto-apply-small default | Flag to owner in walkthrough; keep default on unless they object | `UserSettings` |

**Unresolved high-impact choices (kept separate from proceedable work):**

1. **F2 approval and key ownership (J12)** — the migration is fully specified but must not start without
   separate approval. It is deferred regardless, so it blocks nothing this round.
2. **Live provider verification** (model availability, prices, retention) — deferred to the owner; no paid
   requests in this round.

Everything else is executable without further product decisions: where the owner has not decided
(J9–J13), **the builder follows the proposed default in the table above and records that choice in the
build log**. Phase C needs no numeric targets to execute — the C4 acceptance criteria are the objective
checks defined in step C4; numeric targets, if wanted, are set by the owner after the C0 baseline.

**Proceedable this round:** C0; Phases A (A1–A5), B (B1–B8), C (C1–C4 — C4 flips the default on documented
acceptance, reversible, no further approval), D (D1–D9), E (E1–E3); F1 design-only. Optional O1–O2 only
after the required scope is done. Deferred: F2 migration and S6 tests, mass tag mechanisation, per-cast
state machines (rejected), full loop-detail beyond the D8 subset, live provider verification.

---

## 11. Build, test, audit, and handoff

### Windows commands (repo root `E:\GitHub\companion-app`)

Git Bash:

```bash
cd /e/GitHub/companion-app
./gradlew --no-daemon :core:test                                   # no Android SDK needed
./gradlew --no-daemon --console=plain -PwithApp=true :core:test :app:assembleDebug
./gradlew --no-daemon -PwithApp=true :app:assembleRelease          # unsigned; CI signs separately
```

cmd / PowerShell:

```bat
cd /d E:\GitHub\companion-app
gradlew.bat --no-daemon :core:test
gradlew.bat --no-daemon -PwithApp=true :core:test :app:assembleDebug
```

Java 17 (temurin), as on CI. Do not sign, push, merge, tag, or publish.

### Final audit matrix

| Plan/intent area | Audit check | Automated evidence | Device/provider follow-up |
| --- | --- | --- | --- |
| Reply control (A) | Forced never silent across every path (quiet-ack, move none, reaction-only, empty output, post-processing); status always present; races clean; no raw cancellation errors | `EngineTest` (incl. A5 forced-silence cases), `RetryTest`, `RetryNewMessageTest`, `NoticesTest` (extended) | Narrow-screen reply-model row; generation-latency feel |
| Profiles (B) | Unlimited picks survive draft/edit/reopen/export; student options at any age; Work asked once; validator passes all nine; every build-192 complaint resolved | `FieldFromPicksTest`, `OptionCatalogTest`, `AppearanceFieldTest`, `WhoTheyAreSaveTest`, `FieldHistoryTest`, `FirstRunTest` | Small-phone picker and save/undo walkthrough |
| Selective context (C) | Matched fixtures: required facts in, unrelated out; call count unchanged; rotation and fallback verified; Why view reasons | C0/C4 payload tests, `DecisionModelTest`, `PoolTest`, `AcceptanceTest.s2_*` | — |
| Behavioural depth (D) | S1–S5 scenarios pass with recorded fixtures; partner ≠ friend observably (D1); repair ≠ brush-off (D3); guilt-trip scan editable with permanent floors intact (D4, §6.5); initiative source ranking (D6); evolving interests wired (D7); interaction guarantees (D8); crisis/honesty consistent (D9) | New D tests + existing `SimulationHarnessTest`, `LifeTest`, `LoopsTest`, `OutreachTest`, `MemoryTest`, `VoiceChecksTest`, `RegisterTest` | Owner walkthrough of multi-day feel |
| Pictures (E) | Two takes one per model; grounding within limits; cost controls; onboarding moment present | `ImageGenTest`, `PictureMomentsTest`, `PictureTakesTest`, `ProfilePicturesTest`, `PictureSettingsTest` | Live generation only with owner authorization |
| Multi-companion (F) | F1 design review only this round | F1 design doc | F2 separate phase (S6) |
| Security floor | ZDR on wire unchanged; crisis/honesty intact; no message text in logs | `PoolTest`, `AcceptanceTest`, `VoiceChecksTest`, new `SafetyFloorTest` | — |
| Compatibility | Old cards migrate; old behaviour bundles load; old backups restore | `CardMigrationTest`, `FinishTest`; backup restore manual check (no `app/src/test` — record gap) | Backup restore on device |

### Evidence required from the builder

- `docs/round-3/build-log.md` — one entry per step: step ID, files changed, checks run, outcome. On
  resuming, verify completed steps against the working tree first.
- Test output for every step (command + result); never claim a pass for a skipped check.
- C0 baseline recordings and the post-change comparison on identical fixtures.
- The final audit matrix filled in, distinguishing automated checks, emulator observations, and untested
  device/provider behaviour.
- A review handoff: completed steps, changed behaviour, test commands and results, remaining issues,
  assumptions, rollback instructions.

### Owner walkthrough (after review, not mid-build)

One short phone pass: install the debug build; tap "Get reply now" and watch the status through delivery;
build the student profile with 20+ picks including one in the last section and confirm nothing is dropped;
save and immediately undo a prose edit; run a few days of chat and check the companion's behaviour feels
right. Record anything that still needs a device or a live provider. No exact-word gates, no owner testing
requests during the build.

