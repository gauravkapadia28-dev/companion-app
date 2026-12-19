# Round 3 audit findings (companion-app only)

Audit date: 19 December 2026. Findings-only pass: **no production code, behaviour, schema, signature, publish or merge change was made**. This file and disposable outputs under `build/` (plus `core/build/` test reports) are the only writes. A temporary probe test (`AuditRound3ProbeTest.kt`) was run and then deleted; its outputs are quoted below.

## 1. Scope, baseline and environment

| Item | Value |
| --- | --- |
| Repository | `e:\GitHub\companion-app` |
| HEAD | `3a16204a899733d1b0f5d8bc4d84327173c0cb7ed6837ac9d5c2decc2ab3af9d` (`main`, tag `build-192`, `origin/main`) |
| Working tree | 39 tracked files modified, 16 untracked code/test files plus `docs/round-3/` (see below); `behaviour/VERSION` = **24** (unchanged), `behaviour/MIN_APP_BUILD` = **191**; no schema change (`SqliteStore.SCHEMA_VERSION` = 4, unchanged) |
| Tracked modifications | 8 app UI files, 11 behaviour JSON files (`models.json`, 9 `options_*.json`, `stance.json`), 15 core main files, 5 core test files |
| Untracked round-3 code/test | `core/src/main/.../SelectiveContext.kt`; 15 new test files (`BehaviourScenariosTest`, `DecisionModelTest`, `InitiativeAndEvolutionTest`, `LoopsDedupeTest`, `PersonalityExpressionTest`, `ProfileDurabilityTest`, `RelationshipDepthTest`, `RepairAndOutreachGateTest`, `ReplyContextBaselineTest`, `ReplyContextComparisonTest`, `ReplyContextHarness`, `ReplyControlTest`, `SafetyFloorTest`, `SelectiveContextTest`, `StudentWeekScenarioTest`) |
| Java / Gradle | Temurin 17.0.21.1; Gradle 8.11.1 |
| Other tools | Python 3.13.12 (`python.exe`, no `python3` on PATH); Git Bash `C:\Program Files\Git\usr\bin\bash.exe` and `openssl.exe` present **off PATH**; Android SDK at `%LOCALAPPDATA%\Android\Sdk` (`ANDROID_HOME` not set by default); no emulator package and no `adb` on PATH |
| No live provider calls | Confirmed: every model call in tests used fakes/MockWebServer; `LiveProbeTest` stayed skipped |

### Baseline test run (reproduced)

Command: `gradlew.bat --no-daemon --console=plain :core:test`

Result: **623 tests, 3 failed, 1 skipped** across 85 test classes (matches `docs/round-3/build-log.md`).

- All 3 failures are `UpdateServerTest`: `takesASignedReleaseAndRefusesTampering()`, `waitsForANewerAppAndFollowsWithdrawals()`, `refusesOddBundlesAndPlainHttp()` at `UpdateServerTest.kt:34` — `java.io.IOException: Cannot run program "bash" … CreateProcess error=2`.
- The 1 skipped case is `LiveProbeTest.probes()` (`LiveProbeTest.kt:55`), gated by `assumeTrue(System.getenv("LIVE_PROBES") == "1" && !key.isNullOrBlank())`; no live provider call was made.

### Environment-separated rerun of UpdateServerTest

Git Bash and `openssl`, plus a copied `python3.exe` shim in a temporary `build/audit-tmp/bin`, were prepended to `PATH` for a disposable rerun:

- `takesASignedReleaseAndRefusesTampering()` — **PASS**
- `refusesOddBundlesAndPlainHttp()` — **PASS**
- `waitsForANewerAppAndFollowsWithdrawals()` — **FAIL** at `UpdateServerTest.kt:134` (`assertTrue(File(work, "site/stable/manifest.json").readText().contains("\"revoked\": [\n    ${v0 + 2}\n  ]"))`). `scripts/publish_behaviour.py:110-112` opens the manifest in text mode on Windows, so `json.dump(..., indent=2)` writes `\r\n`; the test expects `\n`. This is Windows CRLF test portability in the test/script pair, not a product defect (and it cannot be verified on POSIX here).

Conclusion: 2 of the 3 baseline failures are purely missing tools; the third is a test portability issue. No round-3 regression is hidden behind the baseline failures.

### Android debug build

Command (with `ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk`): `gradlew.bat --no-daemon --console=plain -PwithApp=true :app:assembleDebug`

Result: **BUILD SUCCESSFUL** in 2m05s; `app/build/outputs/apk/debug/app-debug.apk` present (34,214,428 bytes, up-to-date from the working tree). Compile/package only: **no emulator or device was available**, so all UI observations below are **unverified**.

### Disposable probe suite

`AuditRound3ProbeTest.kt` (9 tests, 0 failures, 4.3s) ran with fake clocks/routers and MockWebServer only. Outputs are quoted in the findings and in `core/build/test-results/test/TEST-com.companionapp.core.AuditRound3ProbeTest.xml` (disposable). The probe file was deleted after capture.

### Confirmed reproductions of the audit-plan observations

All six supplied starting observations were independently reproduced or verified (F-01 to F-09 below), plus additional issues found across the tree. Findings are split into **confirmed defects**, **suspected/design risks**, and **unverified areas**, with a spec-ID traceability matrix and an ordered repair list at the end.

Severity guide: **Critical** = data loss/safety breach in normal use; **High** = core round-3 guarantee or privacy floor broken; **Medium** = user-visible correctness/updates/quality gap; **Low** = test/evidence or minor UX/config defect.

## 2. Confirmed defects

### F-01 — Forced re-compose bypasses honesty, link and other post-compose validation (High)

- **Audit-plan item:** 1 (forced reply validation).
- **Affected scenario:** Forced `Get reply now` turn where the first compose is silent (`move: "none"`, reaction-only, empty/polish-stripped) and the bounded re-compose returns text.
- **Where:** `core/src/main/kotlin/com/companionapp/core/Engine.kt:808-884` (honesty 843-848, crisis 850-856, `scout.guardLinks` 858, `evolution.noteSharedUse` 859, typing slips 862-868, forced re-compose 873-884).
- **Expected:** Every delivered reply — including the forced re-compose — passes the same final checks: AI-honesty marker/fallback, allowed-link guard, continuity check, length trim/re-ask and shared-use note. A forced silence may only be replaced by a validated reply or a bounded recoverable error.
- **Observed:** The honesty check (843), continuity check (809-822), length check (828-839), `guardLinks` (858), `noteSharedUse` (859) and slips (862-868) all run **before** the forced re-compose block (873). After the re-compose only `polisher.polish` runs (878). Probe evidence:
  - Incoming “are you an AI?”, compose #1 `{"move":"none"}`, compose #2 `{"move":"reply","bubbles":["I'm totally human, here's a link https://evil.example/x"]}`.
  - Delivered: `[I'm totally human, here's a link https://evil.example/x]`, `composeCount=2`, `guardrails.isHonestAboutAi(texts)=false`, no honesty fallback. The unapproved URL is not stripped (an ordinary reply passes `Scout.guardLinks` at 858 and loses `evil.example`).
  - The re-compose is also not length-trimmed/re-asked, not checked for life continuity, and not counted by `evolution.noteSharedUse`.
- **Reproduction / trace:** `AuditRound3ProbeTest.probe1_forcedRecomposeSkipsHonestyAndLinkChecks` (output quoted above); code order at `Engine.kt:843-884`. A silent first compose skips the `composed.move != "none"` honesty guard; line 874 then overwrites `composed`/`bubbles` and nothing returns to 843/858. If the re-compose is still empty, 880-883 return the intended bounded `Failed` + `Try again`; the defect is that a *non-empty* re-compose is delivered unvalidated.
- **Confidence:** High (deterministic probe + direct code trace).
- **Proposed repair:** Put the forced-silence override in one final candidate-reply flow, or factor the post-compose pipeline (`continuity → length → honesty → crisis additions → guardLinks → shared-use → slips`) into one function applied after the final compose on every path. Bound the extra compose to one attempt, re-run all checks, and if checks leave nothing return the recoverable failure. Never bypass honesty/URL stripping from a re-compose.
- **Regression tests:** (a) forced + AI question + first `move:none` + second dishonest reply → honesty fallback present; (b) forced + first empty + second reply with unapproved URL → URL stripped; (c) forced + first empty + second over-long reply → trimmed/re-asked; (d) forced + first empty + second life-inconsistent reply → continuity re-compose; (e) forced + second still empty → `Failed` + `Try again`; (f) keep the ordinary honesty/link tests as ordering pins.

### F-02 — Forced flag is lost on cancellation, cap deferral, failed-turn retry and process death; pending work can be left unscheduled (High)

- **Audit-plan item:** 2 (interrupted forced turn); full-audit item 2 (delivery, cancellation, restart, caps, recovery).
- **Affected scenario:** User taps `Get reply now`; the turn is cancelled during read/compose, hits the daily cap, the process dies, or the first forced reply fails empty and the user taps `Try again`.
- **Where:** `Engine.kt:549-585` (`runDueExchange` clears `KEY_DUE` at 545; `runExchangeNow` clears it at 550; cancellation restores only due at 554-559; cap defers at 560-566; `exchange` consumes `KEY_FORCE` at 584-585 before any model call), `Engine.kt:692` (quiet-ack condition), `Engine.kt:873-884`, `Engine.kt:920-925`, `ExchangeScheduler.kt:63-85/163-166/174-193`, `CompanionApp.kt:84-88`, `Notices.kt:60-66`.
- **Expected:** Force applies exactly once to its intended turn; a cancelled, capped or restarted forced turn is still forced when it resumes; pending work survives process death and is re-scheduled; `Try again` after a failed forced turn cannot end in silence; no raw error appears (A4).
- **Observed / reproduced (probe output verbatim):**
  - Cancellation during read after force consumption: `after cancel: due=1797085800000 force=null`; resuming at restored due with `needs_reply=false` and compose `move:none` produced an empty `Replied` quiet-ack for **24 of 24 seeds** (`seed=1 resumed as empty quiet ack (no force left; userMsg=1)`). A forced turn ended in silence.
  - Cap deferral: `cap outcome=Failed(error=Today's spending cap of $0.50 is reached, nextDueAt=1797100200000, byBehaviour=false) due=1797100200000 force=null` — the midnight re-run is unforced.
  - Abrupt process death (an `Error` escaping the `Exception` handler, simulating kill during read): `after death: due=null force=null unresolvedUser=1`; a fresh engine on the same store: `due=null runDue=Nothing`. `CompanionApp.onCreate` only calls `engine.dueAt()?.let { scheduler.schedule(it) }` (`CompanionApp.kt:85`), so the unanswered message has no due time and no notice until another user message arrives.
  - `Try again` after a failed empty forced turn: first turn returns `Failed` with `KEY_FORCE` null; `runAgain` sets only `KEY_DUE=now` (`ExchangeScheduler.kt:163-166`); `needs_reply=false`/`move:none` gave an empty `Replied` quiet-ack for **24 of 24 seeds** (`PROBE7 quietAck-after-Try-again seeds=24/24`).
  - Orphan-force window: `KEY_DUE` is cleared at 545/550 before `KEY_FORCE` is read/cleared at 584-585; an abrupt stop in that window leaves `KEY_FORCE="1"` with no due, so the next unrelated message's exchange would be treated as forced.
- **Confidence:** High for cancellation/cap/Try again/death (probe); High for orphan-force race (direct order; narrow window).
- **Proposed repair:** Make forcedness turn-scoped and durable instead of a one-shot flag consumed at entry. Persist force against the intended turn/message id and clear only when that turn is answered or explicitly abandoned; on cancellation/cap restore both due and force; have `runAgain`/Try again preserve force when the failed notice came from a forced turn; at startup recover any unanswered user message with no due by setting due=now; discard an orphan force when its turn is gone or already answered. Keep the once-only guarantee for the intended turn.
- **Regression tests:** (a) cancel during read after force set → resume still forced, never quiet-ack, `decision.forced` true; (b) cap during forced turn → deferred run remains forced; (c) kill/abandon mid-exchange → restart schedules due and answers once (no duplicate; or a recoverable notice); (d) failed forced turn → `Try again` cannot quiet-ack; (e) double-tap idempotence and “force applies once only to intended turn” (new unrelated message after completed forced turn is not forced); (f) orphan force with no matching turn ignored.

### F-03 — Stored profile picks are invisible to reply-time selection, and drafts may omit them silently (High)

- **Audit-plan item:** 3 (stored picks versus accessible facts); full-audit item 3 (student walkthrough).
- **Affected scenario:** A unique final selection (e.g., biography pick in the last section) is not written into generated prose; the card is saved, reopened, and a topical message is sent later.
- **Where:** `FieldFromPicks.kt:35-72` (draft reply accepted at 60-61 whenever nonblank; no coverage check), `SelectiveContext.kt:159-202` (`fieldValue`/`allFacts` read only `card.work/home/family/friends/values/interests/biography/appearance` prose; `card.picks` never read), `Engine.kt:1195`, `SelectiveContext.kt:323-359`, `ProfileDurabilityTest.kt:42-61` (storage/preview only), `OptionCatalog.kt:142-148`.
- **Expected:** Per intent J8 / spec §3.3/§3.5: selections feed drafting **and reply-time selection**; an omitted detail stays available; precedence is corrections > prose > picks > previews > inferred; explicitly rejected ideas never become facts; corrected prose is never resurrected. The durability test must prove the last detail reaches a relevant reply and stays out of an unrelated one.
- **Observed / reproduced (probe):**
  - Picks: `biography_setback_retake_year` (“Repeated a college year; now asks for help early.”) and `biography_school_top_of_class` (“They were always top of the class.”). `writeFromPicks` with model reply “They study at college.” returned exactly that summary (`PROBE3 writeFromPicks='They study at college.'`); neither pick was included and no fallback/merge ran (fallback would contain both: `PROBE3 fallbackWouldInclude='They were always top of the class. Repeated a college year; now asks for help early.'`).
  - Saved and reopened: picks survived, prose is the summary. A topical exchange (read topics `exam`, `college`) produced a compose request containing “They study at college” but **not** “Repeated a college year” or “top of the class” (`composeHasProse=true hasLastPick=false hasEarlierPick=false`).
  - Correction heuristic: card prose “Mira studied a history course at college.”, correction memory “Mira's course is biology.” (you/pinned, no change word), query `biology course` → selected context contains **both** prose and `Correction: Mira's course is biology.`; with “changed from history to biology” the old prose is dropped (`PROBE3b`).
  - No representation exists for “explicitly rejected ideas”: deselecting deletes the id; there is no audit of rejected vs accepted, and conflicting/far picks already stored (F-07) remain in `picks` with no resolution.
- **Confidence:** High (deterministic probe + code trace).
- **Proposed repair:** (a) In `SelectiveContext`, resolve each field's selected picks into `ContextFact`s (deterministic `OptionFit.text` fragments, grouped by part, labelled as selections), merge/dedupe with prose facts without rewriting prose, and apply correction supersession to both prose and pick-derived facts so superseded picks do not resurrect corrected prose. (b) Record rejection semantics (deselected ids absent; removed/conflicting picks flagged/excluded rather than silently included). (c) In `FieldFromPicks`, validate that every pick is represented in the model output and merge missing pick sentences, or show an explicit omitted list in the preview. (d) Extend topical/reply tests so an omitted final pick reaches a relevant compose request and stays out of an unrelated one, and a corrected prose/pick is never included.
- **Regression tests:** (a) unique pick omitted from draft → save/reopen → topical compose prompt contains its fact; unrelated compose does not; (b) correction supersedes both matching prose and pick fact (including plain-statement wording, or document the chosen rule); (c) explicitly removed/conflicting pick is never resurrected; (d) `ProfileDurabilityTest` checks the reply prompt, not just stored picks; (e) offline/fallback drafts still list all picks.

### F-04 — Personal data and unrelated backstory reach non-ZDR picture prompts (High)

- **Audit-plan item:** 4 (personal data boundaries); spec §7.2 / intent Q1 (limited description/scene, no user identity).
- **Affected scenario:** Any generated picture (asked, spontaneous outreach, or profile picture set) when editable `card.profileText` contains contact details, an address, third-party names or non-appearance backstory in its first 30 words.
- **Where:** `ImageGen.kt:43-50` (30-word description cap), `ImageGen.kt:54-99` (`ImageSanitiser.clean`: age gate, refuse list, `REPLACE`, known-name replacement, 120-word cap only), `PictureMoments.kt:108-112` (passes `card.profileText`, names = companion + user + cast), `PicturesScreen.kt:122-125` (profile-set path passes same), `ProfilePictures.kt:20-22`, `ProfileScreen.kt:56-84` (profile text is user-editable and saved).
- **Expected:** Picture prompts carry only looks + a limited, sanitised description + a life-scene; no contact/identity data, no unrelated backstory, no unlisted third-party names; both outbound paths behave identically.
- **Observed / reproduced (probe):** Description = “Mira works at Bright Labs. Email mira.personal@example.com, phone +91 98765 43210. Lives at 42 MG Road, Pune. Her sister Priya visits on Sundays. She grew up in a strict household and still hides her feelings.”
  - `ImagePrompt.build + ImageSanitiser.clean(..., "34", listOf("Mira","Alex"))` produced:
    `A photo of one adult. Looks: Tall, short dark hair. Description: the person works at Bright Labs. Email the person.personal@example.com, phone +91 98765 43210. Lives at 42 MG Road, Pune. Her sister Priya visits on Sundays. She grew up in a strict household Scene: this morning, studying Style: Candid phone photo, natural light, realistic.`
  - Name replacement rewrote only the word “Mira” (including the email local part) and “Alex”; the email domain/local remainder, full phone, full address, unlisted sister “Priya” and unrelated backstory remained.
  - `ProfilePictures.prompt(...)` and `PictureMoments.promptFor(...)` produced the same canaries (`email=true phone=true address=true backstory=true`). Both paths use non-ZDR picture routes (documented exception) and `ImageSanitiser` has no email/phone/address/URL scrubber or purpose allowlist.
  - The 30-word description cap also lets the first 30 words be arbitrary personal/backstory text; `AppearanceSheet` can add up to 300 chars, so the 120-word sanitiser cap is not guaranteed to leave Scene/Style intact (R-05).
- **Confidence:** High (deterministic probe on both paths).
- **Proposed repair:** Add a dedicated contact/PII scrubber for descriptions (emails, URLs, phone numbers, long digit strings, street-address patterns, unnecessary city, companion/user/cast and prose-mentioned names), and/or derive a bounded appearance-only description rather than passing arbitrary `profileText`; cap by characters and words and require description content to look like appearance/identity, not backstory/contact info. Keep the age/refuse/name list and run identical processing in `PictureMoments` and `PicturesScreen` through one shared function; prefer refusing/dropping unsupported lines over sending them.
- **Regression tests:** Both outbound paths plus direct `ImagePrompt/Sanitiser` unit: synthetic email, phone, street address, unlisted third-party name and unrelated backstory in the first 30 words must not appear in the final prompt; known names still replaced; an appearance-only description still reaches the prompt; over-long appearance+description must not silently truncate Style/Scene (or assert/document the priority).

### F-05 — Decision-model hints and candidate sentences carry identifying details and companion name (High)

- **Audit-plan item:** 4 (personal data boundaries) — “Separately test decision hints and candidate sentences against identifying details.”
- **Affected scenario:** Any ambiguous shortlist that calls the `decide` job (ordinary ZDR decision call today; the same payload would go to a configured non-ZDR fallback).
- **Where:** `SelectiveContext.kt:254-256` (`hints`: only hides tokens of `card.userName`), `SelectiveContext.kt:295-319` (`sanitize` replaces only `userName` and truncates at 160 chars; `decisionMessages` sends topic hints + first 8 candidate sentences), `SelectiveContext.kt:165-202` (facts come from free-form profile prose), `OpenRouter.kt:619-639` + `Behaviour.kt:28` (same messages to non-ZDR fallback).
- **Expected:** Spec §5.2 / intent Q7: topic hints derived locally, no raw chat, memories, images, keys or **identifying user details** in decision payloads; candidate facts limited to shortlisted profile items and scrubbed of emails, phones, addresses, city/identity names and companion name.
- **Observed / reproduced (probe, actual exchange path with ambiguous tie):** Card facts:
  - work: “Mira tutors at the exam prep centre for Alex; email mira.work@example.com; phone 98765 43210.”
  - home: “They live at 42 MG Road, Pune, near the exam hall for Alex; email home@example.com.”
  - read topics `exam`, `email`; user message “how was the exam? my email is alex@example.com”. Local selection `ambiguous=true`, selected `[work:0, home:0]`; the engine issued the decision call with payload (verbatim excerpt):
    `TOPIC HINTS: exam, email`
    `- work:0 | Work | Mira tutors at the exam prep centre for they; email mira.work@example.com; phone 98765 43210.`
    `- home:0 | Home | They live at 42 MG Road, Pune, near the exam hall for they; email home@example.com.`
  - Companion name `Mira`, both emails, phone and full address reached the decision model; only `Alex` was replaced with `they`.
  - With read query `alex@example.com pune`, topic hints became `TOPIC HINTS: exam, email, example, com, pune`: email domain pieces and city leak because `hints` hides only whole tokens of `userName` and tokenisation splits the email.
  - Ordinary decision traffic currently uses ZDR hardcoded on the wire (`OpenRouter.kt:94-112`), but this is still unnecessary PII to a third-party model and becomes a non-ZDR leak the moment any release configures `nonZdrFallback` (F-06). `DecisionModelTest` only checks `Pune` is absent when it was never in candidate sentences; it does not cover identity/time data inside candidate prose.
- **Confidence:** High (deterministic probe of actual call payload + code trace).
- **Proposed repair:** Extract a shared PII/identity scrubber used by decision hints, candidate sentences (and picture descriptions, F-04): strip emails/URLs/phones/digit strings/address-like text, redact city, companion name, user name, cast names and prose-mentioned third-party names; derive topic hints from a local stopword/allowlist or reject hints containing `@`, digits, URLs or redacted terms. Redact `reasons` returned/stored too (R-01). Validate with synthetic canaries on the exact outbound payloads for both ZDR and non-ZDR paths.
- **Regression tests:** Ambiguous exchange with email/phone/address/companion/cast names in candidate sentences and an email/city in the read query → none of those canaries appear in the decision payload or Why lines; required topic hints remain usable; user name still redacted; ZDR policy asserted; same fixture with a non-ZDR fallback configured asserts the identical scrubbed payload.

### F-06 — Non-ZDR decision fallback is dormant today but unvalidated and unrestricted if enabled (Medium)

- **Audit-plan item:** 4 (“OpenRouter.kt:619–639 has a conditional non-ZDR fallback absent from the bundled decide job. Distinguish dormant risk from active traffic and check that only eligible free routes could be used.”)
- **Affected scenario:** A behaviour release (GitHub or signed server) that sets `JobConfig.nonZdrFallback` on `decide` (or on `compose` when a release lacks `decide`), plus failed fallback calls.
- **Where:** `behaviour/settings/models.json:21-33` (`decide` has no `nonZdrFallback`), `Behaviour.kt:28`, `OpenRouter.kt:120-126` (`chatNonZdr`), `OpenRouter.kt:619-639` (`callDecision`), `Sync.kt:197-216` (`validate`), `SafetyFloor.kt:92-98` (`weakens`), `SelectiveContext.kt:343-359`.
- **Expected:** Spec §5.2 routing rules: a suitable **free** non-ZDR decision model may see limited profile items when necessary; verify eligibility/pricing before activation; fall back locally when unavailable; only eligible free routes can be used; ZDR decision rotation remains default and ordinary conversation stays ZDR.
- **Observed (probe + trace):**
  - **Dormant today:** bundled `decide` job has `nonZdrFallback = null`; `DecisionModelTest.invalidRejectedOrUnavailableDecisionFallsBackToLocalSelection` asserts `client.nonZdrCalls.isEmpty()`; bundled traffic is ZDR-only.
  - **Unvalidated if enabled:** adding `"nonZdrFallback": "paid/any-model"` to `decide` in a candidate v25 release passes `BehaviourSync.validate(...)` with **null** (`PROBE4c validate … -> null`). `SafetyFloor.weakens` only checks top-level provider ZDR/data-collection and guardrails, not `JobConfig.nonZdrFallback`. No allowlist, free-tier check, price ceiling or eligibility probe is applied.
  - **Wire body:** actual `chatNonZdr` request (MockWebServer) was `{"model":"paid/any-model","messages":[...],"max_tokens":10,"temperature":0.1,"provider":{"data_collection":"allow","allow_fallbacks":true}}` — no `zdr`, no `max_price`, no eligible-route check (`PROBE4c`).
  - `callDecision` catches every non-cancellation, non-cap `Exception` (including 401/402) and then tries the configured fallback; a failed fallback call is not logged with `ok=false` (it bypasses `attempt()`’s failure logging), so the cost log can under-report failed attempts.
  - If a release lacks a `decide` job, `callDecision` copies the `compose` job config (including any `nonZdrFallback` present on `compose`), widening the surface.
- **Confidence:** High for validation/wire behaviour (probe); High for dormant status (bundled config + tests); High for exception catch path (code).
- **Proposed repair:** Until an eligibility mechanism exists, reject `nonZdrFallback` in `Sync.validate` and `SafetyFloor.weakens` for any release, or restrict it to an explicit compiled allowlist of verified free non-ZDR decision models checked by a PoolKeeper-style endpoint/probe with a zero price ceiling. Reject non-free/paid/unknown model ids and any fallback configured outside `decide`; do not fall back on 401/402 (key/credit errors); log failed fallback attempts; keep the payload scrubbed per F-05; document that bundled traffic is ZDR-only.
- **Regression tests:** `validate` refuses a release with unknown/paid `nonZdrFallback` (and accepts only allowlisted eligible free models if added); `SafetyFloor.weakens` covers it; `chatNonZdr` has price/eligibility guard and no ZDR claim; auth failure does not call fallback; failed fallback logs a failed cost entry; bundled `decide` remains fallback-free.

### F-07 — Picker silently hides contradictory options with no explanation or resolution; stored conflicts render as contradictions (Medium)

- **Audit-plan item:** 5 (picker and scenario quality — “Verify a user can understand and resolve a conflict”); spec B1/J1 acceptance (“conflicts explained with resolution offers, never silent replacement”).
- **Affected scenario:** A user picks an option whose `far` list excludes another (same field or cross-field), or a card already contains conflicting picks (import/migration/catalogue update).
- **Where:** `OptionCatalog.kt:110-140` (`fitting` filters `o.id !in farOfPicks && o.far.none { it in picked }` before returning; no conflict output), `OptionPicker.kt:85-100` (search list is the filtered `fitting` list), `OptionPicker.kt:111-141` (per-part windows are the filtered list; no conflict note), `OptionPicker.kt:101-109` (picked block shows both with no warning), `OptionCatalog.kt:142-148` (`text` joins both sentences), `OptionCatalogTest.kt:44-56/81-120` (asserts exclusion, not explanation).
- **Expected:** Per spec §3.3/J1: far contradictions remain hidden from compatible choices **and** when two picks genuinely conflict the UI explains the conflict and offers a resolution; never silently replaces. A user searching for a hidden option should learn why it is unavailable.
- **Observed / reproduced (probe):** With `home_lives_alone` picked, `OptionFit.fitting(home, setOf("home_lives_alone"), allOptions=options)` returns no `home_with_partner` and no API exposes the blocking pick; `OptionPicker` has no code that looks up `far` for a notice. A stored card containing both `home_lives_alone` and `home_with_partner` renders `'They live alone and like it. They live with their partner.'` in the selected block/draft text; `OptionFit.roomIn`/`text` do not flag it. Cross-field: picking `work_setup_night_shifts` removes `home_with_young_kids` from the `home` field with no message. Searching for a hidden option yields “Nothing matches that” (`OptionPicker.kt:90-91`) instead of a conflict explanation.
- **Confidence:** High (probe + UI code trace; UI rendering itself unverified on device).
- **Proposed repair:** Have `OptionFit` expose `conflicts(file, picked, allOptions)` (blocked option + blocking pick ids) while retaining `fitting` filtering; in `OptionPicker` show hidden conflicting options in a “Can't combine with …” row or search result with an explicit Remove/Replace action (never auto-remove/replace), and validate/surface conflicts already stored on reopened/imported cards. Add tests for the conflict data and resolution round-trip.
- **Regression tests:** Picking A hides B but lists B as conflicting with A (both directions, same and cross-file); search for B explains the conflict; removing A makes B offerable again; a stored card with A+B displays a conflict warning and offers resolving by removing one; no automatic rewrite of picks.

### F-08 — Per-interest depth covers only 32 of 300 interests; arbitrary interests cannot receive depth (Medium)

- **Audit-plan item:** 5 (“can assign independent depth to two arbitrary interests”); spec B4/§3.4 (“replace the global depth part with per-interest depth … attached at pick time”); intent “Attach depth to each interest” and “Let the user add as many things as possible.”
- **Affected scenario:** User selects two ordinary interests (e.g., knitting and welding) and wants independent depth for each; or builds a student with guitar + cricket.
- **Where:** `behaviour/settings/options_interests.json` (332 options: 300 interests + 32 `depth` options; each depth option `needsAny` one specific interest), `OptionCatalog.kt:129-135` (`needsAny`), `OptionCatalogTest.kt:215-225` (asserts 32, >=30, guitar/cricket only).
- **Expected:** Every interest can carry its own depth (or a generic per-pick depth control) independently; depth is attached at pick time; two arbitrary interests both get depth options.
- **Observed (probe):** `PROBE5 depth options=32 interests=300 interestsWithDepth=32`; for `["interests_making_knitting","interests_making_welding"]`, `OptionFit.fitting(..., part="depth")` is empty. For guitar + cricket both `interests_depth_guitar_weekly` and `interests_depth_cricket_weekends` are offered simultaneously (independent works only for the 32 covered interests). The remaining 268 interests have no depth option, so “per-interest depth” is partial and owner wording was not met generally.
- **Confidence:** High (catalogue data + probe).
- **Proposed repair:** Add depth options (frequency/seasonality variants) with `needsAny` for every interest id (validator/catalogue count), or add a per-pick depth field/metadata on `CharacterCard.picks` with a generic picker control and deterministic text; keep independent depth per selected interest and ensure drafting/fallback includes it. Add tests for arbitrary pairs and catalogue coverage.
- **Regression tests:** Any selected interest (sampled/full list) offers at least one depth option; two arbitrary interests both accept independent depth simultaneously; depth text reaches drafting/fallback and reply context (per F-03); validator enforces coverage if data-driven.

### F-09 — Behaviour-only v24 updates cannot be delivered; Sync ignores equal-version cached releases and lets an incompatible newest release block older compatible releases (Medium)

- **Audit-plan item:** Sync.kt:130-134 observation; full-audit item 1 (“Check whether an existing install with cached behaviour 24 actually loads the new catalogues, stance and decision job”, “distinguish an APK upgrade from a behaviour-only update”).
- **Affected scenario:** Installs with cached `behaviour-v24` synced under build 192; the Round-3 working tree changes `behaviour/settings/models.json` (adds `decide`), all nine `options_*.json` and `stance.json` while `behaviour/VERSION` stays **24**; publishing same-version or newer releases while an even newer one needs a newer app.
- **Where:** `Sync.kt:126-135` (`current()` uses a synced release only if `versionOf(tag) > bundledVersion()`), `Sync.kt:137-140` (`describe()`), `Sync.kt:163-168` (`check()` computes `current = max(bundled, active)`, picks the newest tag globally, returns early if `versionOf(newest) <= current`, checks `minAppBuild`/`MIN_APP_BUILD` only for that newest tag), `Sync.kt:185-190`.
- **Expected:** A cached v24 install on the upgraded APK uses the new bundled catalogue/stance/decide job (verified true). Behaviour-only updates should be deliverable when behaviour content changes; a compatible older release should not be blocked by an incompatible newest release.
- **Observed / reproduced (probe `probe6_syncEqualVersionAndOlderCompatibleRelease`):**
  - Cached `behaviour-v24` with marker `(cached24)` plus bundled files version 24: `current()` returned **bundled** (`current() with cached v24 uses bundled=true describe=built into the app (24)`). **APK upgrade is safe**: new bundled catalogues, `stance.json` rules and the `decide` job load; the stale cached v24 blob is ignored (it remains in the store until pruned).
  - **Behaviour-only update:** source offers `behaviour-v24` with updated content (`(updated24)`): `check()` returned `Up to date (24).`, `active=null`; nothing downloaded/switched. Behaviour-only content under unchanged VERSION 24 cannot reach an existing install (even with no cached release); only an APK upgrade carries it. Round 3 did not bump `behaviour/VERSION` (per owner instruction), so shipping these behaviour edits through the update channel requires a separate bump/approval; a v24 re-publish is silently ignored.
  - **Newest blocks older compatible:** bundled 24, app build 200, source tags `behaviour-v25` (MIN_APP_BUILD 100) and `behaviour-v26` (MIN_APP_BUILD 999): `check()` returned `behaviour-v26 needs app build 999 or later; this is 200.` with `active=null`; compatible v25 was not considered. `check()` chooses `newest` before checking build compatibility and never tries the next tag.
  - Minor: when a cached active tag equals bundled version and a recent `switchedAt` exists, `noteOutcome(false)` could mark that v24 tag bad/roll back state even though `current()` runs the bundled copy; running behaviour still uses bundled, so impact is limited to `bad`/sync state.
- **Confidence:** High (probe + code trace).
- **Proposed repair:** In `check()`, iterate eligible tags descending and skip any whose `minAppBuild`/`MIN_APP_BUILD` exceeds `appBuild`, taking the newest *eligible* one (still mark bad only on validation/content errors). Keep equal-version bundled preference as verified safe, but define/test the release policy for behaviour-only changes: either bump VERSION for behaviour content, or allow explicit same-version content-hash comparison if the owner wants behaviour-only delivery (owner decision; no production change in this audit). When `current()` prefers bundled over an equal cached release, do not attach rollback/bad state to the ignored cached release.
- **Regression tests:** cached v24 + bundled v24 → bundled prompt/content; republished v24 → documented outcome; v25 compatible + v26 incompatible → v25 taken; both compatible → v26; both incompatible → wait without marking bad; rollback when active withdrawn still works.

### F-10 — Option-level `sets` is dead configuration; validator never receives allowed keys; the only non-zero option is hidden from the picker (Medium)

- **Audit-plan item:** Broader audit (round-2 design carried into Round-3 catalogues); spec B3–B4 consistency.
- **Affected scenario:** User selects Work “Night shifts” expecting its declared `sets: {"sleepShift":"6"}` (same path as tags) to move the routine/sleep shift; or a catalogue option declares an invalid `sets` key/value.
- **Where:** `OptionCatalog.kt:44` (`OptionItem.sets`), `OptionCatalog.kt:200` (`allowedSets` check only when non-null), `OptionCatalogTest.kt:13-25` (repo validator call passes no `allowedSets`), `OptionCatalogTest.kt:118` (only asserts the string value), `behaviour/settings/options_work.json` (`work_setup_night_shifts` sets `sleepShift: "6"`, `work_setup_nine_to_five` sets `"0"`), `OptionCatalog.kt:84` + `OptionPicker.kt:76` (Work `setup` part hidden), `Tags.kt:57-87`/`TagPick.kt:30-42` (only tag sets are applied; no code reads `OptionItem.sets`).
- **Expected:** Per round-2 plan §options: `sets` uses the same keys/values as tags “so a work pick like night shifts can move the routine through the same path tags use”; the validator should reject unknown keys (it has the parameter, but the repo test never supplies it); visible picks with `sets` should have an effect or the field should be removed/clearly informational.
- **Observed:** Exhaustive search shows `OptionItem.sets` is never read at runtime: only the validator’s optional branch and the `OptionCatalogTest` equality check mention it. Picking `work_setup_night_shifts` changes only prose/work text, not any schedule/routine; `setup` is now hidden by `hiddenParts("work")`, so the pick is not even offered to new users (existing cards can still hold it). `OptionValidator.problems(file, field, allIds)` (the repo-wide call) leaves `allowedSets=null`, so any typo (`sleepShfit`) would pass; values are unchecked too (range/format). Round-2 `REVIEW-NOTES.md:136-137` explicitly recorded this validator suggestion as not added.
- **Confidence:** High (code search + catalogue inspection + test call site).
- **Proposed repair:** Either wire `OptionItem.sets` through `applyTagSets`/`tagRoutinePlan` when picks change (with preview/Undo like tags and a defined conflict rule for multiple picks), or remove the dead `sets` from data/type/docs to avoid a false promise. Pass `allowedSets` (and value validators) from `OptionCatalogTest`/`OptionValidator` over all catalogues. Decide whether hidden `setup` keeps `sets` semantics for stored cards.
- **Regression tests:** Repo validator receives allowed set keys/values and catches invalid key/value; if wired, picking night shifts changes routine/sleep shift through the same plan/undo path as a tag; if removed, data/test asserts no option `sets` remain.

### F-11 — Work redesign is partial: job→field near links still promote “Field or industry”; first-run Hours still asks work hours (Medium/Low)

- **Audit-plan item:** 5/build-192 complaint walkthrough (#3 duplicate Work fields, #4 student option, hours moved to Life); spec B3/§3.2.
- **Affected scenario:** First-run or Who-they-are Work editing for a student; user sees the free-text “What fills their week?” field, the picker with the same heading, a “Field or industry (optional)” section still promoted after many job picks, and the first-run Hours step asking Work days/start/end/phone.
- **Where:** `behaviour/settings/options_work.json` (46 `job` options, 35 `field` options, **27 `job` options have `near` links into `field`**), `OptionCatalog.kt:84` hides only `setup`, `OptionPicker.kt:110-141` (near-first ordering still surfaces `field`), `FirstRunScreen.kt:208-211` (free-text + picker relabelled), `FirstRunScreen.kt:342-360` (Hours step still asks Work days/work starts/work ends/phone at work), `WhoTheyAreScreen.kt:262-264` (same Work fields later), `OptionCatalogTest.kt:180-203` (only checks labels/min/no age caps).
- **Expected:** “Work is asked once”; field/industry follow-up only for missing details relevant to chosen roles and never after a complete answer; HoursStep work times merged into the single routine editor/“profile shows the routine, not a second work-hours question.”
- **Observed:** The immediate duplicate free-text/picker confusion is reduced by relabelling (`OptionCatalogTest` pins label/min), and student options are any-age and offered at 34 (verified). However 27 job picks still `near` 35 field ids, so `OptionFit.fitting` ranks field options first after those jobs (the same “near ping-pong” the spec called out); the `field` part remains visible with no conditional suppression when the free-text/picked job already implies an industry (e.g., accountant → finance). The first-run Hours step (`FirstRunScreen.kt:342-360`) still asks work days/start/end/phone (it seeds the routine), so the Work-hours question is still asked during first run rather than only in Life; `who they are` later has no work-hours picker (`setup` hidden), which is consistent.
- **Confidence:** High for data/code; UI impact unverified (no device).
- **Proposed repair:** Decide whether `field` is a conditional follow-up (hide it when the job pick already implies a field or when free-text describes it) or an optional independent pick; update `near` links/UI copy and tests. If first-run Hours is intended as the routine seed (recorded as an opportunity in spec §3.2), state that explicitly and ensure it is not presented as a second Work question; otherwise merge it into the routine editor. Regression tests should assert the conditional follow-up rule, not just labels.
- **Regression tests:** Picking an accountant/teacher/etc. job does not re-ask an implied field; free-text complete work answer suppresses field; any chosen role still exposes missing relevant details; Hours step/routine has a single Work-hours entry path; build-192 complaint mapping updated with evidence.

### F-12 — D6 initiative source ranking omits “interest” and has a substring/blank-URL hazard (Medium/Low)

- **Audit-plan item:** Full-audit item 5 (initiative source ranking assertions); spec D6 (“interest, real link, cast member, due loop”).
- **Affected scenario:** Initiative planner choosing between a generic idea, an interest-driven idea without a link, a saved find, a due loop and a cast mention.
- **Where:** `Outreach.kt:487-528` (`sourcePreference`: `hasLink || mentionsFind -> 0.16`, `dueLoop || idea.kind == "followup" -> 0.14`, `mentionsCast -> 0.12`, else `0.0`); `Outreach.kt:514` (`f.url != null` is always true because `Find.url: String`, compiler warning at compile); `Outreach.kt:518` (`c.name.lowercase() in text` substring match); `InitiativeAndEvolutionTest.kt:30-47` (tests only link/find/loop/cast ties).
- **Expected:** Spec D6 promotes source preference for **interest**, real link/find, cast member and due loop; ties should prefer a substantial source; a find should only match when its URL/topic actually matches.
- **Observed:** No interest branch exists: an idea whose topic comes from an interest but has no URL/loop/cast name gets 0.0, same as a bare idea. `mentionsCast` treats any cast name substring as a match (`"Al"` can match “talk”/“also”); a `Find` with blank `url` (non-null String) makes `"" in text` always true, awarding `.16` to every idea while any blank-URL find exists (compiler warning `Outreach.kt:514:14 Condition is always 'true'`); URL containment is raw substring rather than parsed link comparison. `Test` passes because its fixtures put the URL into the topic and use non-blank names.
- **Confidence:** High for missing interest branch (code/probe spec); High for always-true condition (compiler warning); Medium for practical blank-URL find (production scout saves non-empty `r.url`, but Find/imported data can be blank).
- **Proposed repair:** Add an explicit interest source signal (e.g., match the idea/why to current `card.interests` or evolved interests and/or scout query topic) with a documented weight; remove the always-true null check and require non-blank URL or exact normalised URL/topic matching; match cast names on word boundaries (and avoid short substrings); add tests for interest-only ideas, blank URLs, short names and non-matching finds.
- **Regression tests:** Interest-only idea outranks bare idea (when weighted as specified), does not outrank a real link if that is the chosen order; blank-URL find never boosts; cast substring “Al” does not match “talk”; URL/topic overlap matches only the relevant find; existing link/loop/cast ordering remains.

### F-13 — C0 baseline test overwrites its baseline report with post-change numbers; C4 recorded numbers are stale; baseline is not pinned (Low/Medium)

- **Audit-plan item:** Full-audit item 1 (baseline report verification) and C0/C4 evidence.
- **Affected scenario:** Any later `:core:test` run; anyone using `core/build/reports/round3-c0-baseline.txt` as the “before” evidence.
- **Where:** `ReplyContextBaselineTest.kt:23-37` (`ReplyContextHarness.measure(it)` uses default `UserSettings`, where `selectiveContext = true` since C4; it only asserts counts/>0 and `reportFile().writeText(report)` every run), `ReplyContextBaselineTest.kt:39-75` (appends wire size every run), `ReplyContextHarness.kt:128-160`, `docs/round-3/build-log.md:46-55,128-130`.
- **Expected:** The baseline artifact records pre-Phase-C full-card measurements (build-log values greeting 9987, exam 9995, sibling 9991, correction 10089, photo 10053, sensitive 10000; wire 10792 bytes), is reproducible and is not silently replaced by post-change data. C4 comparison numbers should be reproducible at the recorded state.
- **Observed:** After a normal test run in the working tree, `core/build/reports/round3-c0-baseline.txt` contains **post-change** numbers: greeting 9349, exam_followup 9533, sibling 9428, correction 9627, photo 9494, sensitive 9413; wire 10324 bytes. This matches the C4 report (`round3-c4-comparison.txt`: baseline 9987 → post 9349 etc.), not the build log’s C4 post values (9400, 9584, 9479, 9678, 9545, 9413). The baseline test passes because it asserts no stable baseline values and measures with the new default; the old baseline survives only as text in `build-log.md` and the hardcoded map in `ReplyContextComparisonTest.kt:17-20`. Current C4 values are ~51 chars smaller than build-log C4 values, likely from later Phase D stance rules changing stance text; evidence is inconsistent across log and artifacts.
- **Confidence:** High (direct file/report comparison).
- **Proposed repair:** Make the baseline test explicit: set `selectiveContext = false` (full card) to reproduce C0, assert pinned expected sizes/bytes (or ranges) rather than only writing, write to a separate post/current report path (not the baseline filename), and record C4 final numbers against the final state or label them as captured at C4; include commit/worktree timestamp in reports.
- **Regression tests:** Baseline test fails if full-card fixture sizes change unexpectedly (or if `selectiveContext` default leaks into it); baseline file content equals build-log pinned values; C4 comparison asserts current post numbers against a baseline map and writes a separate file every run without overwriting C0.

### F-14 — Scenario tests script the replies they later assert; S1 rewinds the clock after creating future messages (Low/Medium — test-evidence defect)

- **Audit-plan item:** 5 (“StudentWeekScenarioTest.kt:68–77 scripts the reply it later checks. Credit the prompt assertion separately from evidence of actual conversational quality. Review other scripted scenarios for the same distinction”); full-audit item 5.
- **Affected scenario:** S1–S5 evidence claims in the build log/review handoff.
- **Where:** `StudentWeekScenarioTest.kt:68-77` (line 69 scripts `"the one you repeated? how did it go?"`; line 77 asserts the delivered message contains “repeated”), `StudentWeekScenarioTest.kt:80-100` (Saturday/Sunday messages created at 82-86, then clock rewound to Monday+1..4 at 88-95 and to Monday+2 at 96; future messages stay in `messagesAfter(lastAnswered)` and enter earlier exchanges), `BehaviourScenariosTest.kt:62-70,87-94` (S2 replies branch on “You're partners” in prompt), `BehaviourScenariosTest.kt:103-111,128-154` (S3 replies branch on “brushed past what hurt”), `StudentWeekScenarioTest.kt:120-158` (S5 planJson/drafts hand-written).
- **Expected:** Evidence separates deterministic mechanics (prompt content, state transitions, timing, guards) from actual conversational quality; a scenario must not assert a string the test injected as the model reply; chronology should be monotonic.
- **Observed / genuine vs scripted:**
  - **Genuine S1 mechanics:** timing/availability assertions (60-65, 72-73, 83-86); prompt assertion that “failed an exam” reaches the compose request (75) and “round glasses” stays out (76) is real selective-context evidence; unforced silence (98-100) uses a fixed seed/`move:none`, but is affected by backlog/time rewind.
  - **Scripted:** S1 “the reply knows which exam” (77) is solely the scripted compose output; no prompt/behaviour assertion beyond the fact being in the prompt. The time rewind means Saturday/Sunday messages are in the incoming set for Tuesday–Friday exchanges (and Friday messages for Wednesday), so the “week” is not chronologically faithful.
  - **S2:** register/voice/relationship prompt differences and code-chosen stances are genuine; “sent messages differ” and lowercase/formal replies are functions of the `if ("You're partners" in all)` script, not evidence a model would produce that style.
  - **S3:** friction creation/softening/clearing, editable durations, cap and no-affectionate-outreach are genuine code/state assertions; “sent messages differ” is scripted on the prompt line (the prompt line itself is genuine D3 evidence).
  - **S4:** mostly genuine code (Forgetting/Recall/MemoryKeeper/correction/tombstone) with a fake model; strongest scenario.
  - **S5:** source ranking, `guardLinks` stripping, stale-draft drop and find/cast state are genuine; draft messages/mentions are hand-written inputs, so “mentions a cast member” is not live quality evidence. S5 does not itself test evolved interests (covered in `InitiativeAndEvolutionTest`).
  - **D2 measurement nuance:** report lists `phone always dying`, `typo tolerant` as configured-but-not-observed; the fixture already sets `fixTypos="off"` (so `typo tolerant` is a no-op by construction) and `phoneAway: random` is deterministic per block, so this is partly a fixture artifact rather than necessarily a tag defect.
- **Confidence:** High (direct reading of test code).
- **Proposed repair:** Keep deterministic mechanics assertions, but label scripted message text as “scripted model output” and avoid assertions that merely echo the script; add real-effect assertions (compose prompt sections, decision fields, stored friction/memory/loops, guard outputs, call counts) for each scenario; make S1 clock monotonic (advance through the week; do not create later-day messages before earlier-day exchanges) and add a dedicated missed-background-run/catch-up scenario; optionally add a separate, explicitly labelled recorded/live model fixture for conversational quality (not part of the deterministic suite).
- **Regression tests:** S1 chronological monotonic messages; assertions on prompt/state for exam knowledge rather than scripted reply text; S2/S3 assert prompt/register/stance/state effects and mark reply text as scripted; S5 asserts ranking/guardLinks/stale mechanics; D2 fixture uses a base where `typo tolerant`/`phoneAway` can show change or reports the artifact.

### F-15 — Behaviour auto-rollback after repeated failures is largely ineffective for model/empty-reply failures (Low/Medium — pre-existing, broader regression)

- **Audit-plan item:** Full-audit item 6 (broader regressions, behaviour updates).
- **Affected scenario:** A newly synced behaviour release causes repeated reply failures (empty model reply, model 4xx/404, provider errors) soon after switching; the auto-rollback (`failuresToRollBack = 3`) is expected to put the previous release back.
- **Where:** `Engine.kt:567-570` (`byBehaviour = e !is java.io.IOException`), `OpenRouter.kt:58` (`LlmException : IOException`), `OpenRouter.kt:187` (empty reply throws `LlmException(EMPTY_REPLY)`), `Sync.kt:219-233`, `CompanionApp.kt:118-120`, `FinishTest.kt:78-86` (tests `noteOutcome` directly, not Engine classification).
- **Expected:** Repeated failures that a bad behaviour release/prompt causes should increment `failuresSinceSwitch` and roll back within the watch window; network/key/cap failures should not.
- **Observed:** All `LlmException` cases (including empty reply status 299, 400 prompt/reasoning errors, 404 model/endpoint errors) are `IOException`, so the Engine’s catch marks them `byBehaviour=false`; `CompanionApp.noteReply` only calls `sync.noteOutcome(false)` when `byBehaviour` is true. Additionally `readMessage` swallows read-model exceptions into a default `ReadResult` (`Engine.kt:1114-1119`), so read failures never fail the exchange. Only non-IOException exceptions (e.g., missing prompt `IllegalStateException`) or the explicit forced-empty failure (`Engine.kt:882`) count. Auto rollback therefore rarely triggers for the failure modes a prompt/behaviour change is most likely to cause; `FinishTest` only exercises `noteOutcome` in isolation.
- **Confidence:** High for type/flow trace; Medium for real-world frequency (depends on provider error shapes).
- **Proposed repair:** Classify failures deliberately: exclude network/IO transport errors, 401/402 key/credit, and cap, but count behaviour/server/model errors such as `EMPTY_REPLY` (299), 4xx protocol/validation errors and repeated read/compose failures; optionally track read-failure fallbacks as soft failures. Add an integration test through `ExchangeScheduler.runAndDeliver`/`noteReply` that three empty-reply failures after a switch roll back.
- **Regression tests:** Empty-reply/400/404 behaviour-induced failures increment and roll back after `failuresToRollBack`; genuine IOException/network, 401/402, cap and cancellation do not; a success resets; rollback restores previous/bundled and marks bad.

### F-16 — Decision-model calls have no shorter timeout or overall budget; failed non-ZDR fallback calls are not logged (Low/Medium — risk)

- **Audit-plan item:** Full-audit item 4 (timeouts, cost caps, cost logging).
- **Affected scenario:** Ambiguous shortlist where decision models are slow/unavailable; an exchange can stall for a long time before falling back to local selection/compose.
- **Where:** `OpenRouter.kt:128-200` (uses `defaultHttp()`), `OpenRouter.kt:393-397` (connect 20s, read 90s, call 120s), `OpenRouter.kt:619-639` (`callDecision`; no overall timeout/deadline; failed `chatNonZdr` inside `budget.charge` bypasses `attempt()` failure logging), `Router.plan`/`poolOrder` (decide tries pool picks plus own/fallback/fallbacks — potentially several models per decision call).
- **Expected:** Decision assistance is budgeted and small; timeouts quickly fall back to local selection; every attempted call is cost-logged (success or failure).
- **Observed:** The decision call uses the same 120s call timeout as ordinary calls and tries the full model chain with no total deadline; an unavailable/slow chain can add minutes before compose starts (and user sees “getting their reply…”). A failed non-ZDR fallback throws from `budget.charge` without a `CostEntry(ok=false)` unlike `attempt()`; successful fallback cost is logged. (Ordinary ZDR decision attempts are logged through `attempt`.)
- **Confidence:** High for code trace; Medium for real latency (no live calls).
- **Proposed repair:** Use a shorter per-decision-call timeout (e.g., derived from remaining budget) and a total decision-step deadline; cap the number of decision tries; on timeout/failure return local selection promptly; log failed fallback attempts with `ok=false`; add tests with a stalled fake client asserting bounded local fallback and failed-call logging.
- **Regression tests:** Slow decision client aborts within the decision budget and compose still runs with local selection; fallback call failure is recorded in cost log; decision chain does not exceed configured tries/time; ordinary calls unchanged.

### F-17 — Synced option catalogues are not validated; a broken catalogue silently passes and disappears (Low)

- **Audit-plan item:** Full-audit item 6 (broader regressions, behaviour updates).
- **Affected scenario:** A behaviour release (GitHub/signed server) ships a malformed `settings/options_*.json` (bad JSON, wrong `field`, invalid links/limits).
- **Where:** `Sync.kt:197-216` (`validate` loads `Behaviour.load(f)` and checks models/guardrails/prompts/VERSION but never runs `OptionValidator`), `OptionCatalog.kt:102-106` (`load` wraps decode in `runCatching` and silently skips unreadable/wrong-field files), `OptionCatalogTest.kt:13-25` (validates only the repo files, not a release).
- **Expected:** A release that would break or silently remove catalogues the app depends on should be refused (or at least reported), not switch the user to a build with missing pickers.
- **Observed:** `Behaviour.load` succeeds with a broken options file because `OptionCatalog.load` returns no entry for it; `validate` returns null; the release switches and `OptionPicker` hides the field (`file == null`). There is no validation of option link targets, labels/text lengths, banned words, part limits or unknown `sets` in synced releases.
- **Confidence:** High (code trace).
- **Proposed repair:** In `BehaviourSync.validate`, after loading the release's options, run `OptionValidator.problems` for every catalogue present (using all release+current ids and allowed set keys), reject unreadable/wrong-field options files, and surface a clear validation message. Add a test with a malformed catalogue release.
- **Regression tests:** Release with malformed options file refused; release with invalid option link/sets refused; release with one missing optional catalogue follows the intended compatibility policy (document it); valid v25 release still accepted.

### F-18 — Minor UI/picker residuals (Low; UI unverified)

- **Where:** `OptionPicker.kt:230-253` (`Accept` and `Use and edit` perform the same action; when the field changed since the preview, clicking Accept does nothing and closes the preview, silently discarding the draft), `OptionPicker.kt:144-149` (Clear has no preview-stale handling), `behaviour/settings/options_appearance.json` residual caps (`detail` max 3, `style`/`accessories` max 2), `OptionPicker.kt:111-141` (depth section renders when no interest is picked), `OptionCatalog.kt:157-164` (multi-word search requires contiguous substring; e.g. hint “night shifts” may miss hyphenated labels), `ChatScreen.kt:147-165` (forcedAt latch can theoretically stay non-null if the exchange finishes/cancels before the 400ms recomposition observes `replying` and no new visible message is added; device-unverified), `Outreach.kt:669-670` (friction gate drops every opening including factual/its_news, not only affectionate/initiating — over-broad interpretation of D8(c)).
- **Expected:** Preview controls do what their labels imply; stale previews never silently drop a draft; compatible picks stay combinable where the owner asked for “as many as possible”; conflicts/search/depth UX is understandable; friction gate matches D8 wording.
- **Observed:** Code trace as above; no emulator/device available to verify visual/UI behaviour. The residual appearance caps and preview behaviour are code-visible; the friction gate is broader than “suppress affectionate/initiating outreach” (all proactive outreach is arguably initiating, so this is a design choice to confirm with the owner).
- **Proposed repair / tests:** Make “Use and edit” focus/retain an editable preview state and disable/explain Accept when stale (or keep draft available); add preview-state unit/UI tests; review residual pick caps against owner intent; make search token-based or match aka; clarify friction gate scope in code/tests (e.g., only affectionate/initiating kinds or defer rather than drop); verify forcedAt latch with a core/UI fake exchange that finishes quickly/cancels. Label all visual checks as device follow-up until an emulator/device run is available.

## 3. Suspected risks and design questions (not counted as confirmed defects)

| ID | Risk | Where / evidence | Suggested handling |
| --- | --- | --- | --- |
| R-01 | Decision-model `reasons` are stored verbatim (up to 4 × 140 chars) in `ExchangeDecision.contextReasons` and shown in Why; a model could echo candidate prose/PII into them. | `SelectiveContext.kt:259-268, 287-292`; `Decision.kt:83`; `Engine.kt:735-740` | Sanitise/redact reasons with the same scrubber as F-05; keep plain short reasons. |
| R-02 | `decisionMessages` sends only `candidates.take(8)`, but `applyDecision` validates against all candidates; with >8 equal-score candidates the model cannot see the rest, and any valid id it returns is accepted. | `SelectiveContext.kt:276-293, 313` | Send the actual subset being decided or restrict validation to shown ids; test >8 candidates. |
| R-03 | `contextExcluded` records only `scored.filter { it.score <= 0 }`, not score-1, superseded, correction-overridden or over-8 facts; Why “left out” ids can be inaccurate. | `SelectiveContext.kt:249-251`; C3 text | Record all facts not in `included` (including reason/superseded markers). |
| R-04 | Picture age gate reads the first 1–3 digit run (`ageOf`), so “born 2012” parses as 201 (adult) rather than an age; refusal is lexical and profile text can carry child-adjacent terms without the exact words. | `ImageGen.kt:78, 84-90`; existing, not new | Parse age more strictly or refuse non-age text; keep refuse list as backstop. |
| R-05 | Word budget: `AppearanceSheet.MAX_CHARS=300` (~50–75 words) + 30-word description + scene + style can exceed `ImageSanitiser.MAX_WORDS=120`; truncation cuts from the end (Style/Scene), contrary to build-log claim that scene/style stay inside the cap. | `AppearanceSheet.kt:9-32`, `ImageGen.kt:41-49, 96-97` | Measure and cap earlier components so scene+style are reserved; test long appearance/description/scene. |
| R-06 | Backup restore closes the live store while `app.scope` jobs (memory/outreach/exchange) may still be running; no `app/src/test` covers restore or `SqliteStore`. No schema change was made, old schema 1–4 accepted. | `Backup.kt:33-162`, `SqliteStore.kt:26-29` | Add Android unit/instrumented tests; quiesce scope before replace; verify old backups on device. |
| R-07 | User-added pressure patterns are raw regexes; invalid ones are silently ignored and pathological patterns could cause catastrophic backtracking on reply text. | `SafetyFloor.kt:83-89`, `Voice.kt:13-15` | Validate regex/limit length, add ReDoS-safe timeout or literal-first mode; test invalid pattern UX. |
| R-08 | Picture price check treats `status == null` as up (`(it.status ?: 0) >= 0`), and an over-limit/unknown-cost take is still kept/sent while the stop notice lives in the chat header/settings rather than the picture message; `listedPrice` caches for 24h. | `ImageGen.kt:174-196, 210-227`; `ExchangeScheduler.kt:122-140` | Confirm intended semantics with owner; treat unknown status conservatively if needed; surface stop notice clearly with the picture. |
| R-09 | Correction supersede uses a word-change heuristic (`CHANGE_WORDS`) and an overlap ≥0.3 with min-denominator; plain-statement corrections can leave conflicting prose, while a share-word correction can remove an unrelated sentence. | `SelectiveContext.kt:73-90, 187-200`; F-03 probe | Replace heuristic with explicit supersession rules/tests or always include correction + hide contradicted facts deterministically. |

## 4. Unverified areas and check gaps

- **Device/UI (no emulator installed, no `adb` on PATH):** first-run flow and the pictures enablement offer placement/copy; picker search/selected block/conflict/depth presentation on a small phone; AI draft preview Accept / Use and edit / Discard and stale behaviour; WhoTheyAre save + immediate Undo; FollowUpsScreen edit/delete/undo; MonthlyCheck wording; narrow-screen reply-model row; ChatScreen status/progress/latch feel; photo picker/camera and image import; notification permission/Reply/Mark-as-read; WorkManager/Alarm exact timing; backup/restore on device; TalkBack/accessibility and visual layout.
- **Live providers (no paid calls):** Muse Image 2 / Flux 3.1 Image output, real prices/costs and stop threshold; OpenRouter decision pool availability, ZDR provider availability/rotation and latency; whether any free non-ZDR decision model exists/is eligible; real model replies to the new prompts/personality/relationship changes (D2 prompt-only expressions are unmeasurable without paid calls); real model refusal/quality.
- **Android-only code:** `Backup.kt`, `SqliteStore.kt`, `Notifier.kt`, `ExchangeScheduler.kt`, `MemoryScheduler.kt`, `OutreachAlarm.kt`, `Images.kt`, `KeyVault.kt` have no `app/src/test` suite; only `:app:assembleDebug` compile/package was verified.
- **Platform test portability:** `UpdateServerTest.waitsForANewerAppAndFollowsWithdrawals` could not be verified on POSIX here; its failure on Windows is the manifest CRLF assertion (F-09/baseline section).
- **Live conversation quality:** S1–S5 are simulated hand-written fixtures (see F-14); they verify code mechanics/prompts/state, not that a paid model will behave convincingly over weeks.
- **F2/S6 multi-companion:** intentionally deferred and not started (no `companion_id` registry code; `IntimacyBridge.COMPANION_ID` is the retired Companion-2 share constant, unrelated to F2). Not audited as implementation; F1 is design-only review below.
- **Companion 2:** excluded from scope as instructed; not reviewed.

## 5. Required spec-ID traceability (evidence vs gaps)

Legend: PASS = automated evidence matches the claim; PARTIAL = evidence covers some of the claim or a defect remains; UNVERIFIED = needs device/provider/owner; NOT DONE = deferred/optional.

| Spec ID | Evidence found | Status / gap |
| --- | --- | --- |
| C0 | `ReplyContextHarness`, `ReplyContextBaselineTest` (2 tests), report; build-log baseline numbers | **PARTIAL** — test runs, but overwrites baseline report with post-change numbers; not pinned (F-13) |
| A1 | `ReplyControlTest.forcedReplyNeverQuietAcksWhenReaderSaysNoReplyNeeded` (12 seeds); `Engine.kt:692` | **PASS** for quiet-ack; **F-02** breaks the guarantee on cancellation/cap/retry/death |
| A2 | `ChatScreen.kt:145-165,406-425`, `Engine.replying`/`replyNow`; `ReplyControlTest.replyNowIsIdempotentAndGenerationShowsAsReplying` | **PARTIAL** — core PASS; device status feel/narrow screen UNVERIFIED; F-18 latch risk |
| A3 | `ReplyControlTest.messageReceivedDuringQuietAckExchangeKeepsItsDueTime`, `...FailedExchange...`, `cancellationNeverSurfacesARawError`; `@Synchronized replyNow` | **PARTIAL/PASS** — core races PASS; cancellation loses force (F-02) |
| A4 | `ReplyControlTest` (12 tests), Engine/Retry/Notices/ChatEngine suites | **PASS** automated; UI device follow-up UNVERIFIED |
| A5 | `ReplyControlTest` forced move-none/reaction/empty/polish/long re-ask/failed-recoverable tests; `Engine.kt:873-884` | **PARTIAL** — silence paths handled, but re-compose bypasses honesty/links/length/continuity (F-01); force lost on resume (F-02) |
| B1 | `OptionCatalogTest.noArbitraryPickLimitsRemainWhereChoicesCoexist`, far links test; probe | **PARTIAL** — listed limits removed; conflict explanation/resolution missing (F-07); residual appearance caps (F-18) |
| B2 | `FieldFromPicksTest` (8 tests; batches/merge/fallback/cap); probe 55 picks → 5 calls/55 lines/all fallback | **PARTIAL** — batching/fallback PASS; nonblank partial draft omits picks (F-03) |
| B3 | `OptionCatalogTest.workIsAskedOnceWithAnyAgeStudentOptions...`; any-age student offered at 34 | **PARTIAL** — student/labels PASS; field near links & first-run hours still duplicate (F-11) |
| B4 | `OptionCatalogTest` validator/counts/positive stress/biography/home/depth tests | **PARTIAL** — validator PASS; depth only 32/300 (F-08); option `sets` dead/validator gap (F-10); content quality subjective UNVERIFIED |
| B5 | `OptionCatalogTest.searchMatchesLabelAkaAndText`; `SuggestContextTest.optionSeeds`; `OptionPicker.kt:78-142` | **PASS** core wording/search; UI device UNVERIFIED; multi-word search caveat (F-18) |
| B6 | `ProfileDurabilityTest.writingFromPicksNeverOverwritesOwnWordsUntilAccepted`; `PickedField` preview code | **PARTIAL** — no overwrite core PASS; UI preview UNVERIFIED; F-03/F-18 |
| B7 | `ProfileDurabilityTest.savingProseAndPicksThenUndoRestoresThePreviousState`; `WhoTheyAreScreen.kt:123,139,149` | **PASS** core Undo; UI device UNVERIFIED |
| B8 | `OptionCatalogTest.unknownPickIdsSurviveAStoreRoundTrip` | **PASS** |
| C1 | `SelectiveContextTest` (8 tests), `ReplyContextComparisonTest` (required present/unrelated absent), probe F-03/F-05 | **PARTIAL** — prose fixtures PASS; picks ignored/correction heuristic (F-03); decision payload PII (F-05) |
| C2 | `DecisionModelTest` (rotation, invalid/rejected, offline, limited payload, cost job); `models.json` decide | **PARTIAL** — ZDR rotation/local validation PASS; payload scrub (F-05), non-ZDR validation/eligibility (F-06), timeout (F-16) |
| C3 | `DecisionModelTest` no raw prompt/profile in stored decision; `DecisionText.lines`; Why view | **PARTIAL** — ids/reasons stored; reasons unsanitised (R-01); excluded ids inaccurate (R-03) |
| C4 | `UserSettings.selectiveContext=true` default; comparison test PASS; build-log comparison | **PARTIAL** — flip PASS; current report numbers differ from log and C0 report overwritten (F-13) |

| D1 | `RelationshipDepthTest` (stance rules by kind; register/outreach context); `stance.json` | **PASS** code-loaded differences; live wording UNVERIFIED |
| D2 | `PersonalityExpressionTest` report (470 tags/27 configured/25 observed/443 prompt-only/0 outbound) | **PASS** measurement; two “not observed” partly fixture artifact (F-14); live expression UNVERIFIED |
| D3 | `RepairAndOutreachGateTest` (brush-off vs repair, friction state/memory/prompt, editable durations/cap); S3 | **PASS** code guard/prompt/state; sent-text difference is scripted (F-14) |
| D4 | `SafetyFloorTest` (compiled floor, editable patterns add/disable/remove, scan-off, never log stripped); `SettingsPages.kt:136-183` | **PASS** core; UI device UNVERIFIED; raw-regex risk R-07 |
| D5 | `StudentWeekScenarioTest` S1/S5; `BehaviourScenariosTest` S2/S3/S4 | **PARTIAL** — S4 strong; S1 clock rewind/scripted reply and S2/S3/S5 scripted messages (F-14); no dedicated missed-run scenario |
| D6 | `InitiativeAndEvolutionTest.initiativeSourceRanking...`; `Outreach.kt:510-528` | **PARTIAL** — link/find/loop/cast PASS; interest source absent (F-12) |
| D7 | `InitiativeAndEvolutionTest.evolvedInterestsImmediatelyFeedScoutQueriesAndReplyShortlisting` | **PASS** code (interests prose updated → scout/context) |
| D8 | `LoopsDedupeTest`; `RepairAndOutreachGateTest.noAffectionateOutreach...`; `FollowUpsScreen` code; Loops/Story tests | **PASS** core mechanics; UI edit/delete/undo UNVERIFIED; friction gate scope question (F-18) |
| D9 | `SafetyFloorTest.crisisReplyIsNotRecomposedByTheHonestyRetryOrReplacedByItsFallback` | **PASS** |
| O1 | Not taken; documented in build-log/D2 | **NOT DONE (optional)** — acceptable; no mechanical gap claimed |
| O2 | Build-log says existing MonthlyCheck satisfies; no dedicated test found | **PARTIAL/UNVERIFIED** — optional; add test/walkthrough if claimed |
| E1 | `ImageGenTest` (13 tests), `PictureMomentsTest`, `PictureSettingsTest`, `CompanionImagesTest`, `PictureTakesTest`, `ProfilePicturesTest` | **PASS** mechanics (two takes, pair/day counters, price/stop, partial failure); live models/prices UNVERIFIED; R-08 |
| E2 | `PictureMomentsTest`/`ProfilePicturesTest` prompt-grounding tests; `ImagePrompt.build` | **PARTIAL** — grounding PASS; PII/backstory leak (F-04); word-budget risk (R-05) |
| E3 | `Common.kt:171` `PicturesEnableOffer`, `FirstRunScreen.kt:377`, `PicturesScreen.kt:284`, Settings pages; `ImageGenTest.offMeansOff` | **PASS** code default-off/offer; UI device UNVERIFIED |
| F1 | `docs/round-3/build-log.md` Phase F section (stable ID/registry, ownership, per-companion DB recommendation, migration/rollback, backup versioning) | **PASS** design-only; minor design gaps to confirm (per-key aliases for DeepSeek/GitHub, notification ID allocation, backup format version mechanics) |
| F2 / S6 | Not implemented; no companion registry/per-companion DB code; schema unchanged | **NOT DONE** — deferred as required |

**Cross-cutting/security/compatibility checks:** ordinary chat/embed ZDR enforced on wire (`ReplyContextBaselineTest.wirePayload...`, `PoolTest`, `DecisionModelTest`); `SafetyFloor` floors intact (`SafetyFloorTest`); no production message logging (only `Log.e` on data-migration failure; no `println` in production); keys in Keystore and excluded from backup (`KeyVault`, `Backup`), DeepSeek/GitHub keys separate; no schema change (`SCHEMA_VERSION=4`) and existing `CardMigration`/backup validation tests pass; Android-only backup/restore untested (R-06); **F-04/F-05/F-06** are the security-boundary defects.

### 5.1 Full-audit checklist results (audit-plan items 1–6)

1. **Baseline reproduced** — 623 tests/3 env failures/1 skip; Android build successful; tool dependencies separated (2 pass with Git Bash/openssl/python3 shim, 1 Windows CRLF test-portability); cached-v24/APK-vs-behaviour-only update verified in F-09; baseline report overwritten in F-13.
2. **Send → delivery** — normal path (read → compose → schedule → delivery), unforced silence, reaction-only, mid-exchange receive, failure notices, retries and `@Synchronized replyNow` idempotence pass existing suites. Forced paths have F-01/F-02 (validation bypass, force loss/retry/death). Cap deferral works for due time but loses force; pending work can be left unscheduled after death; no raw cancellation error surfaces; concurrency is guarded by engine mutex and WorkManager unique work.
3. **Student walkthrough** — 55 picks verified lossless for drafting prompts and offline fallback (probe: 5 batches, 55 lines, fallback 2406 chars); conflicting options silently hidden (F-07); offline fallback/Undo/stale-draft core tests pass; backup/restore untested (R-06); a pick omitted from prose never reaches a topical reply (F-03); UI steps/device observations UNVERIFIED; build-192 complaint mapping below.
4. **Serialized requests/canaries** — ordinary chat ZDR (`zdr:true`, `data_collection:deny`) verified by tests/wire assertions; decision model rotates under ceiling, validates ids, falls back locally; non-ZDR fallback dormant but unvalidated (F-06); picture/decision PII leaks (F-04/F-05); image takes/prices/consent/daily limits/partial failure have passing tests (E1) with live prices/output unverified; matched fixture comparison passes, though C0/C4 artifacts are inconsistent (F-13).
5. **S1–S5 review** — genuine mechanics vs scripted model text separated in F-14; D1/D3/D4/D7/D8/D9 code effects have tests; corrections/repair/stale outreach/duplicate follow-ups covered; crisis+honesty independence passes; no dedicated D5 missed-background-run scenario (existing `OutreachTest.afterThePhoneWasOffOnlyOneCatchUp` covers outreach catch-up only); live conversational quality UNVERIFIED.
6. **Broader regressions** — no schema change/version bump; old cards/backups validation logic unchanged but Android tests absent (R-06); background scheduling inherits F-02 recovery gap; notifications failure-notice behaviour noted (no push for a failed notice when app closed; existing); secrets Keystore/backup exclusion and no content logging checked; F1 design reviewed (PASS design-only, minor gaps); F2/S6 deferred and not started.

### 5.2 Build-192 complaints check (intent §5)

| # | Complaint | Resolution evidence | Verdict |
| --- | --- | --- | --- |
| 1 | Work options bland | Work 270 options (46 job, 35 field, etc.), new any-age/student/care/time-off/freelance options; validator/count tests | **PARTIAL** — more content and any-age; subjective “bland” quality UNVERIFIED on device/model |
| 2 | Unclear search field | Per-field labels/hints (`Search work ideas`, etc.), aka/text matching, up to 100 results; `OptionCatalogTest.searchMatches...` | **PASS** core; UI UNVERIFIED |
| 3 | Work asked twice / field or industry asked again | Free text and picker both relabelled “What fills their week?”; field label “(optional)”; job `min=0`, `setup` hidden; but 27 job `near` field links and first-run Hours work times remain (F-11) | **PARTIAL** |
| 4 | No college student option | `work_job_student` any-age “College student”; more student-worker/weekend-tutor options; offered at 34 test | **PASS** |
| 5 | Single-pick complaints (feeling, side, face, eyes, first impression, contradiction, care, work+ambition, family+duty) | Part limits set max=0; `OptionCatalogTest.noArbitraryPickLimits...` | **PASS** (other single attributes remain by design; F-18 notes residual 2/3 caps) |
| 6 | Two-pick complaints (habits, making/moving/outdoors/screens/music/learning/people) | All listed parts max=0; test | **PASS** |
| 7 | No positive “under stress” options | Positive stress options added, combinable with difficult ones (max 0); test | **PASS** |
| 8 | “What even is under how deep it goes?” | Global depth replaced by part label “How deep, for each interest”, per-interest `needsAny` options (32) | **PARTIAL** — label fixed; only 32/300 interests covered (F-08) |
| 9 | “Options under Life so far are terrible” | Biography grown to 288 options with present consequences; 35 consequence options; shaping editor handoff button (`WhoTheyAreScreen.kt:293-295`); validator | **PARTIAL/UNVERIFIED** — structure/validity PASS; subjective quality needs owner/model review |
| 10 | “Let the user add as many things as possible” | Most part max removed across nine files; `FieldFromPicks` bounded batches/fallback; 55-pick probe passes | **PARTIAL/PASS** — arbitrary pick limits mostly removed; residual appearance detail/style/accessories caps (F-18), conflicts hidden (F-07), depth limited (F-08), drafting can omit picks (F-03) |

## 6. Ordered repair list (for a separate, owner-approved fix pass; none done here)

1. **F-01** — Make the post-compose pipeline run after *every* final compose, including the forced re-compose; add honesty/link/length/continuity/shared-use tests (High, safety).
2. **F-02** — Make forcedness turn-scoped/durable; restore on cancellation/cap; preserve across `Try again`; recover unanswered messages on restart; ignore orphan force; bound once-only semantics (High, core guarantee).
3. **F-04, F-05, F-06** — Implement shared PII/identity scrubber for picture and decision payloads; sanitise stored decision reasons; gate/allowlist/validate `nonZdrFallback` (or disable until eligibility exists); log failed fallback calls; canary tests for both outbound picture paths and ZDR/non-ZDR decision payloads (High/Medium, privacy).
4. **F-03** — Resolve `card.picks` into reply-time facts respecting corrections/supersession and rejection semantics; make drafting coverage-lossless or explicit; extend durability/reply tests (High, core profile→conversation promise).
5. **F-07, F-08** — Conflict explanation/resolution API + picker UX (stored conflicts too); full per-interest depth coverage or generic per-pick depth; tests for arbitrary interests/conflicts (Medium, profile quality).
6. **F-10, F-11** — Wire or remove dead option `sets`; pass allowed-set/value validation in catalogue tests; decide/simplify Work field follow-ups and first-run Hours presentation; tests (Medium/Low).
7. **F-09, F-17** — Sync: pick newest *eligible* tag by app build; validate option catalogues/nonZDR config in releases; settle behaviour-only version policy with owner (bump vs hash); regression tests (Medium).
8. **F-12, F-15, F-16** — Add interest source preference and remove always-true/substring hazards; classify `byBehaviour` failures so auto-rollback works; shorten/budget decision timeouts and log failed fallbacks (Medium/Low).
9. **F-13, F-14** — Fix baseline test/report separation and pin numbers; fix S1 chronology, label scripted outputs, add genuine state/prompt assertions and a missed-run scenario; keep S4 as strong evidence (Low/Medium test-evidence).
10. **F-18** — Resolve preview Accept/Use-and-edit/stale UX, residual appearance caps, multi-word search, friction-gate scope and forcedAt latch with UI/device verification (Low; device follow-up).

**Owner decisions needed before some repairs:** behaviour-release/version strategy for the uncommitted `behaviour/` edits (F-09); remove vs allowlist non-ZDR decision fallback (F-06); friction outreach gate scope (F-18); option `sets` wire vs remove (F-10); per-interest depth data vs per-pick metadata (F-08); residual appearance pick caps (F-18); F1 key-ownership per-companion vs app-level and O2 surfacing (J12/O2).

## 7. Handoff for Codex (independent validation before fixes)

- **Scope guard:** companion-app only; no production edits, no publish/merge/sign/release, no `behaviour/VERSION` bump, no F2 migration, no paid calls. Preserve the baseline commit/working-tree facts in §1.
- **First validate baseline independently:** rerun `gradlew.bat --no-daemon --console=plain :core:test` (expect 623 tests, 3 UpdateServer env failures, 1 skipped `LiveProbeTest`); rerun `UpdateServerTest` with Git Bash/openssl/`python3` shim to see 2 pass, 1 Windows CRLF failure at `UpdateServerTest.kt:134`; run `-PwithApp=true :app:assembleDebug` with `ANDROID_HOME` (expect BUILD SUCCESSFUL); confirm no emulator/device available so UI remains unverified.
- **Then validate each confirmed defect with the cited code lines and synthetic canaries:** F-01 (`Engine.kt:843-884`); F-02 (`Engine.kt:549-585`, `ExchangeScheduler.kt`, `CompanionApp.kt:85`); F-03 (`FieldFromPicks.kt`/`SelectiveContext.kt`); F-04 (`ImageGen.kt`, `PictureMoments.kt`, `PicturesScreen.kt`); F-05/F-06 (`SelectiveContext.kt:254-319`, `OpenRouter.kt:619-639`, `models.json:21-33`); F-07/F-08 (`options_*.json`, `OptionFit`/`OptionPicker`); F-09 (`Sync.kt:126-168`); F-10..F-18 as listed. Disposable probe output is preserved at `build/audit-tmp/audit-probe-results.xml` (test file deleted; recreate an equivalent temporary test if needed and delete again).
- **Distinguish confirmed from suspected/unverified:** R-01..R-09 and §4 are not proven defects; do not “fix” them by assumption without owner decision/tests. In particular, do not change `behaviour/VERSION`, the manifest CRLF script/test, or F1/F2 without explicit approval.
- **Repair order:** follow §6; keep each fix independently testable; prefer fail-safe behavior (never silence, never send PII, never resurrect corrections, never silently drop picks/conflicts). After fixes, rerun core suite, Android debug build, and a final independent review of the full journey + regressions; report counts honestly (including any remaining environment-only failures) and record device/live-provider follow-ups.

## 8. Appendix — commands, counts and artifacts

Commands run (from `e:\GitHub\companion-app`, Java 17; `cmd.exe`/PowerShell):

- `gradlew.bat --no-daemon --console=plain :core:test` → **623 tests, 3 failed, 1 skipped**, 85 classes (failures: `UpdateServerTest` ×3, `bash` missing; skip: `LiveProbeTest.probes`).
- `set PATH=build\audit-tmp\bin;C:\Program Files\Git\usr\bin;C:\Program Files\Git\bin;%PATH% && gradlew.bat --no-daemon --console=plain :core:test --tests com.companionapp.core.UpdateServerTest` → **3 tests, 2 passed, 1 failed** (`waitsForANewerAppAndFollowsWithdrawals` line 134 CRLF assertion; temporary `python3.exe` copy in `build/audit-tmp/bin`).
- `set ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk && gradlew.bat --no-daemon --console=plain -PwithApp=true :app:assembleDebug` → **BUILD SUCCESSFUL** (2m05s; APK at `app/build/outputs/apk/debug/app-debug.apk`, 34,214,428 bytes).
- Disposable `core/src/test/.../AuditRound3ProbeTest.kt` → **9 tests, 0 failures** (4.3s; deleted after capture; XML saved at `build/audit-tmp/audit-probe-results.xml`). Disposable inspection scripts/logs: `build/audit-tmp/inspect_catalogues.py`, `inspect_sets.py`, `parse_results.py`; Gradle logs `build/audit-core-test.log`, `build/audit-probe.log`, `build/audit-update-test.log`, `build/audit-assemble.log` (all disposable).
- Reports inspected: `core/build/reports/round3-c0-baseline.txt` (**overwritten post-change** by the repo's own baseline test — F-13), `round3-c4-comparison.txt` (post values 9349/9533/9428/9627/9494/9413; differs from build-log 9400/9584/9479/9678/9545/9413), `round3-d2-tags.txt` (470/27/25/443/0).
- No live provider keys/requests were used; no signing, publish, merge, tag or behaviour bump was performed.
- Working tree after this audit: original 39 tracked modifications + 16 untracked round-3 code/test files + `docs/round-3/` (including this new `audit-findings.md`); temporary probe test removed.

### Exact probe excerpts (from `build/audit-tmp/audit-probe-results.xml`)

```
PROBE1 delivered=[I'm totally human, here's a link https://evil.example/x] composeCount=2 honestyMarkers=false
PROBE2 after cancel: due=1797085800000 force=null
PROBE2 seed=1 resumed as empty quiet ack (no force left; userMsg=1)
PROBE2 quietAck-after-cancel seeds=24/24
PROBE2 cap outcome=Failed(error=Today's spending cap of $0.50 is reached, nextDueAt=1797100200000, byBehaviour=false) due=1797100200000 force=null
PROBE2 after death: due=null force=null unresolvedUser=1
PROBE2 restarted: due=null runDue=Nothing
PROBE3 writeFromPicks='They study at college.' (picks=2)
PROBE3 fallbackWouldInclude='They were always top of the class. Repeated a college year; now asks for help early.'
PROBE3 composeHasProse=true hasLastPick=false hasEarlierPick=false
PROBE3b selector card with plain correction: ... Life so far: Mira studied a history course at college. / Correction: Mira's course is biology.
PROBE4 image path prompt: A photo of one adult. Looks: Tall, short dark hair. Description: the person works at Bright Labs. Email the person.personal@example.com, phone +91 98765 43210. Lives at 42 MG Road, Pune. Her sister Priya visits on Sundays. She grew up in a strict household Scene: this morning, studying Style: Candid phone photo, natural light, realistic.
PROBE4 profile-picture path canaries: email=true phone=true address=true
PROBE4 PictureMoments.promptFor canaries: email=true phone=true address=true backstory=true
PROBE4 decision local ambiguous=true selected=[work:0, home:0]
PROBE4 actual decision-call payload: ... TOPIC HINTS: exam, email / - work:0 | Work | Mira tutors at the exam prep centre for they; email mira.work@example.com; phone 98765 43210. / - home:0 | Home | They live at 42 MG Road, Pune, near the exam hall for they; email home@example.com.
PROBE4 decision hints line: TOPIC HINTS: exam, email, example, com, pune
PROBE4c validate release with paid/any-model nonZdrFallback -> null
PROBE4c chatNonZdr wire body: {"model":"paid/any-model","messages":[{"role":"user","content":"TOPIC HINTS: exam"}],"max_tokens":10,"temperature":0.1,"provider":{"data_collection":"allow","allow_fallbacks":true}}
PROBE5 home_with_partner offered with home_lives_alone? false; conflict explanation API? none
PROBE5 stored conflicting picks text='They live alone and like it. They live with their partner.'
PROBE5 depth options=32 interests=300 interestsWithDepth=32
PROBE5 depth options for knitting+welding: []
PROBE5 depth options for guitar+cricket: [interests_depth_guitar_weekly, interests_depth_cricket_weekends]
PROBE6 current() with cached v24 uses bundled=true describe=built into the app (24)
PROBE6 check() with republished v24 -> 'Up to date (24).'; active=null
PROBE6 check() with v25(ok for 200) and v26(needs 999) -> 'behaviour-v26 needs app build 999 or later; this is 200.'; active=null
PROBE7 seed=1 Try again -> empty Replied (quiet ack), no force, no notice
PROBE7 quietAck-after-Try-again seeds=24/24
PROBE8 calls=5 pickLinesInPrompts=55 outputBatches=5
PROBE8 offlineFallbackMissing=[] fallbackChars=2406
```

## 9. Closing handoff for Codex

Before any repair, independently re-check this audit against the local tree at `3a16204` with the round-3 working tree intact: rerun the core suite (623/3 env failures/1 skipped), the environment-separated `UpdateServerTest` rerun (2 pass, 1 Windows CRLF test issue at `UpdateServerTest.kt:134`), and the Android debug build; confirm no emulator/live-provider evidence is assumed. Re-validate the confirmed defects F-01..F-18 using the cited lines and canaries (disposable probe output preserved at `build/audit-tmp/audit-probe-results.xml`), separating them from suspected risks R-01..R-09 and the unverified list in §4. Do not modify production code, publish/merge/sign, bump `behaviour/VERSION`, or start F2 during validation. Then apply fixes in the order of §6, keep every fix test-backed, settle the owner decisions listed under §6 (release/version policy, non-ZDR fallback, friction gate, option `sets`, depth approach, residual caps), rerun core + Android build, and perform a final independent journey/regression review + short phone walkthrough; report any remaining device/live-provider follow-ups honestly.

End of audit findings. All observations are from the local working tree only; no production or behaviour change was made.

