# Round 3 review handoff

Local working-tree changes only: no signing changes, no push/merge/publish/release, no behaviour bump
(`behaviour/VERSION` unchanged, behaviour 24), no paid provider calls, no F2/S6 implementation.
Baseline commit: `3a16204`. Progress log: `docs/round-3/build-log.md`.

## Completed steps

- **C0**: `ReplyContextHarness.kt`, `ReplyContextBaselineTest.kt`; six fixtures recorded
  (`core/build/reports/round3-c0-baseline.txt`).
- **A1–A5**: forced turns never quiet-ack; `replyNow()` synchronized/idempotent; `replying()` in-flight flag;
  ChatScreen status separates simulated waiting from generating, with progress, double-tap latch and no permanent
  button; quiet-ack/failure exits keep a mid-exchange message's due time; forced silence gets one bounded
  re-compose asking for words, else `Couldn't get a reply` with Try again. `ReplyControlTest` (12 tests).
- **B1–B8**: `max = 0` unlimited, arbitrary pick limits removed across all nine catalogues, `min` advisory only;
  Work redesigned (any-age college/student-worker/weekend tutor/postgrad/care/looking-for-work/between-jobs/
  time-off/volunteer/freelance; `setup` hidden; job `min=0`); 8 positive stress options; 32 per-interest
  `needsAny` depth options; 35 biography consequence options; home additions; `FieldFromPicks` batching
  (12 per request, deterministic merge, per-batch offline fallback); `OptionCatalog.hiddenParts/searchLabel/
  searchHint`, `OptionFit.matches`; picker search up to 100 results, selected block, advisory min, work note;
  `PickedField` preview Accept / Use and edit / Discard; WhoTheyAre immediate Undo; shaping handoff button;
  unknown pick ids survive round-trip.
- **C1–C4**: `SelectiveContext.kt` deterministic shortlist (greeting/photo/sensitive modes, topics, people,
  loops, recency, corrections supersede card sentences); `decide` job (ZDR hardcoded, pool rotation per query,
  price ceiling); `OpenRouterClient.chatNonZdr` + blank-by-default `JobConfig.nonZdrFallback` with cost logged
  `decide_non_zdr`; decision payload limited to topic hints + up to 8 shortlisted profile items; local validation,
  unknown ids ignored, corrections authoritative, malformed/offline fallback; Why view context reasons; C0-vs-post
  comparison (prompt chars drop ~550–600, call counts unchanged: 1 read + 1 compose, all ZDR). **Default flipped to
  `selectiveContext = true`** (reversible through the setting).
- **D1–D9**: relationship-kind stance rules (`StanceRule.relationshipKinds`, `StanceFacts.relationshipKind`, 7 new
  rules); D2 measurement report (`core/build/reports/round3-d2-tags.txt`: 470 tags, 27 mechanical / 25 observed
  changing real settings, 443 prompt-only / 0 changed outbound); D3 `RepairCheck.isBrushOff` (brush-off never a
  full repair, prompt line); D4 editable guilt-trip scan settings + Settings > Chat UI, compiled floor read-only;
  D5 S1–S5 multi-week scenario tests (`StudentWeekScenarioTest`, `BehaviourScenariosTest`); D6
  `Outreach.sourcePreference` (link/find 0.16, due loop 0.14, cast 0.12); D7 evolved interests feed scout queries
  and context; D8 friction-aware outreach gate, duplicate-ask suppression, distinct loop records kept, loops
  visible/editable/deletable with Undo in `FollowUpsScreen`; D9 crisis skips AI-honesty retry (`!decision.crisis`).
- **E1–E3**: E1 verified existing complete flow (two takes one per model; one pair = one occasion/two billable
  images; 2–4 a day allowance; listed price before each call; $0.05 hard stop/unknown cost; failed second take
  leaves first usable; up to 10 references and changeable main; incoming image reading and links unchanged) and
  added scene-relevance fixtures. E2 grounds prompts in the generated description (`card.profileText`) via
  `ImagePrompt.build(..., description)` (30-word description cap inside the 120-word sanitiser cap; same age
  gate/refuse list/name replacement; no chat/user identity/memories). E3 keeps pictures off by default and adds
  `PicturesEnableOffer` at the end of first run after appearance is set, on Settings > Pictures while off, and on
  the Pictures page while off, with cost and the $0.05 hard stop in plain words and an explicit enable button.
- **O2**: already satisfied by existing studio MonthlyCheck ("Worth a look" when `worrying()`, no auto-action);
  verified, no change.
- **O1**: optional and not taken. D2 found no high-confidence mechanical gap that can be closed without changing
  tag semantics; 443 prompt-only tags remain prompt-only. Documented rather than mass-mechanised.
- **F1**: design-only content recorded in `build-log.md` (stable `companion_id` + registry/active pointer;
  ownership of stores/files/settings/keys/notifications/work/spend; per-companion DB files recommended; migration
  as companion 1; versioned backups; no schema change). **F2 and S6 deferred and not started.**


## Changed behaviour (summary for review)

- **Reply control**: a turn you force never ends in silence; double taps cannot queue a second exchange; status
  clearly separates "waiting until around HH:mm" from "getting their reply…".
- **Profiles**: every catalogue allows all relevant picks (no arbitrary cap); `min` is advisory; Work asks what
  fills their week and college options are any-age; search is broader; AI drafts are previews, never overwrites;
  saves offer immediate Undo; unknown pick ids remain intact.
- **Context**: selective context is now the default. The decision model is only called on ambiguous local
  shortlists; it stays ZDR and never decides facts (corrections win); payload has no raw chat/memories/images/keys/
  user name. `UserSettings(selectiveContext = false)` restores the full-card path.
- **Depth**: partner/close confidant/friend differ in code-chosen stance at the same stage; a brush-off cannot
  count as a full repair; guilt-trip scan is user-editable while compiled floors stay permanent; initiative now
  prefers real finds/links and due loops over cast small talk; affectionate outreach is blocked while friction is
  active; duplicate asks are suppressed between loops/storylines; crisis never triggers the AI-honesty retry.
- **Pictures**: still default off and explicit-only; prompts now include the generated description in sanitised
  form; clearer enablement offer with costs and hard stop. Pair counting is unchanged (confirmed, not changed).

## Test commands and results

All commands run from `e:\GitHub\companion-app` with `.\gradlew.bat --no-daemon --console=plain`.

- C0/C: `:core:test --tests "com.companionapp.core.SelectiveContextTest" --tests "com.companionapp.core.DecisionModelTest"
  --tests "com.companionapp.core.ReplyContextComparisonTest" --tests "com.companionapp.core.ReplyContextBaselineTest"`
  — PASS (15 tests).
- A: `:core:test --tests "com.companionapp.core.ReplyControlTest" --tests "com.companionapp.core.EngineTest"
  --tests "com.companionapp.core.RetryTest" --tests "com.companionapp.core.RetryNewMessageTest"
  --tests "com.companionapp.core.NoticesTest" --tests "com.companionapp.core.ChatEngineTest"` — PASS (70 tests).
- B: `:core:test --tests "com.companionapp.core.OptionCatalogTest" --tests "com.companionapp.core.FieldFromPicksTest"
  --tests "com.companionapp.core.ProfileDurabilityTest" --tests "com.companionapp.core.SuggestContextTest"
  --tests "com.companionapp.core.WhoTheyAreSaveTest" --tests "com.companionapp.core.FieldHistoryTest"
  --tests "com.companionapp.core.EvolutionUndoTest" --tests "com.companionapp.core.FirstRunTest"
  --tests "com.companionapp.core.AppearanceFieldTest" --tests "com.companionapp.core.ProfileTest"` — PASS (77 tests).
- D: targeted D suite (see `build-log.md`) — PASS (87 tests); `StudentWeekScenarioTest` + `BehaviourScenariosTest`
  — PASS (5 tests); `AcceptanceTest` + `SimulationHarnessTest` — PASS.
- E: `:core:test --tests "com.companionapp.core.PictureMomentsTest" --tests "com.companionapp.core.ProfilePicturesTest"
  --tests "com.companionapp.core.ImageGenTest" --tests "com.companionapp.core.PictureSettingsTest"
  --tests "com.companionapp.core.CompanionImagesTest" --tests "com.companionapp.core.PictureTakesTest"` — PASS.
- Full suite: `:core:test` — **623 tests completed, 3 failed, 1 skipped**. The 3 failures are the unchanged
  environmental `UpdateServerTest` cases (`takesASignedReleaseAndRefusesTampering`, `refusesOddBundlesAndPlainHttp`,
  `waitsForANewerAppAndFollowsWithdrawals`) because `bash`/`python3`/`openssl` are not on PATH on this Windows
  machine. Baseline was 561 tests with the same 3 environmental failures. **Cannot claim the full suite as passing.**
- Android: with `ANDROID_HOME` pointed at `%LOCALAPPDATA%\Android\Sdk`,
  `-PwithApp=true :app:assembleDebug` — **BUILD SUCCESSFUL**; APK at `app/build/outputs/apk/debug/app-debug.apk`.
  `ANDROID_HOME` is not set by default in this shell; `local.properties` is absent. This is a compile/package
  check only — no emulator or device run was performed.
- Reports: `core/build/reports/round3-c0-baseline.txt`, `round3-c4-comparison.txt`, `round3-d2-tags.txt`.


## Remaining issues, assumptions and untested work

- **Environmental test failures**: the three `UpdateServerTest` cases remain failed on this Windows machine
  (missing `bash`/`python3`/`openssl`); not caused by Round 3 and cannot be claimed as passing here.
- **Device-only follow-ups** (not observed on a device/emulator this round): narrow-screen reply-model row and
  ChatScreen status/progress/latch feel; small-phone picker search and selected block; AI draft preview
  Accept/Use-and-edit/Discard; WhoTheyAre save + immediate Undo; first-run pictures offer and Settings/Pictures
  enablement cards; FollowUpsScreen edit/delete/Undo; MonthlyCheck wording.
- **Live provider behaviour untested** (no paid calls): real Muse Image 2 / Flux 3.1 image output and prices;
  OpenRouter decision pool/non-ZDR fallback; real model responses to the new prompts. `JobConfig.nonZdrFallback`
  stays blank by default.
- **D2 honest gap**: 443 tags remain prompt-only with no measured outbound effect beyond prompt text; O1 not
  taken. No self-report is claimed as a behavioural change.
- **Assumptions**: "generated description" means `CharacterCard.profileText`; the picture description is capped
  at 30 words so looks+description+scene+style fit the 120-word sanitiser limit, and the existing age gate/refuse
  list/name replacement still apply (a profile description containing a refuse-list word will refuse the picture
  as before). One picture pair is one occasion and two billable images (existing behaviour confirmed, not changed).
  J11 placement: first-run offer after appearance + Pictures screens card; default remains off. J12 recommendation
  for F1: app-level BYOK keys. J13: `autoApplySmall` stays default on — flagged for the owner.
- **Deferred/not implemented**: F2 per-companion migration and S6 cross-companion scenarios; per-cast state
  machines (rejected); mass tag mechanisation; full loops detail beyond the D8 subset; backup schema changes.

## Rollback instructions

- **Selective context (C)**: set `UserSettings.selectiveContext = false` in Settings > Chat (or construct
  `UserSettings(selectiveContext = false)` in tests) to restore the full-card path without reverting code.
  Removing the feature: revert `SelectiveContext.kt`, `Router.callDecision`, `OpenRouterClient.chatNonZdr`,
  `JobConfig.nonZdrFallback`, the `decide` job in `models.json`, and the `selectiveContext`/decision fields.
- **Reply control (A)**: revert the guarded forced/quiet-ack and re-compose changes in `Engine.kt` and the
  ChatScreen status/latch changes; tests are additive.
- **Profiles (B)**: revert `options_*.json`, `OptionCatalog.kt`, `FieldFromPicks.kt` and the picker/WhoTheyAre
  UI. Saved cards keep all pick ids (known or unknown), so reverting the catalogues does not corrupt data.
- **Depth (D)**: revert `stance.json`/`Stance.kt` rules (D1); `RepairCheck` guard in `LifeEngine.kt` (D3);
  `SafetyFloor`/`UserSettings` scan fields + Settings UI (D4; defaults keep the old compiled behaviour);
  `Outreach.sourcePreference` (D6); scout/context evolution wiring (D7); friction gate and `Loops.dueFollowUp`
  dedupe (D8); `!decision.crisis` guard (D9). Scenario tests are additive.
- **Pictures (E2/E3)**: omit the `description` argument (defaults blank) to return to looks+scene prompts, or
  revert `ImagePrompt`/`PictureMoments`/`ProfilePictures`/`PicturesScreen` changes; remove `PicturesEnableOffer`
  from `Common.kt` and the three call sites. Pictures stay off by default either way.
- **F1**: design-only, nothing to roll back. **No schema/data migration was added.**

## One short phone walkthrough (after review)

1. Install `app/build/outputs/apk/debug/app-debug.apk` (built locally; not signed for release).
2. First run: finish profile, set appearance, and confirm the "Make pictures of their day?" offer appears after
   appearance is set; leave it off (or turn on deliberately and watch cost/stop behaviour).
3. Chat: send a message, tap "Get reply now" and watch the status move from waiting to generating to delivery;
   double-tap to confirm no duplicate exchange; check Why view shows context reasons.
4. Who they are: build the student profile with 20+ picks including one in the last section, save, and immediately
   Undo a prose edit; confirm nothing is dropped and picks survive reopen.
5. Run a few days of chat (or use the seeded debug/test flows if available) and check timing, friction/repair,
   outreach, follow-ups (visible/editable), MonthlyCheck, and picture enablement cards. Record anything needing a
   device or a live provider.

## Final audit matrix

| Area | Automated evidence | Status / gap |
| --- | --- | --- |
| C0/C | `ReplyContextBaselineTest`, `SelectiveContextTest`, `DecisionModelTest`, `ReplyContextComparisonTest` PASS; comparison report | Automated PASS; live provider untested |
| A | `ReplyControlTest`, Engine/Retry/Notices/ChatEngine PASS | Automated PASS; narrow-screen UI device follow-up |
| B | `OptionCatalogTest`, `FieldFromPicksTest`, `ProfileDurabilityTest`, Save/History/FirstRun/Profile tests PASS | Automated PASS; picker/save UI device follow-up |
| D | Relationship/Personality/Repair/Safety/Initiative/Loops + S1–S5 + Acceptance/Simulation PASS | Automated PASS; multi-day feel owner walkthrough; D2 prompt-only gap documented |
| E | Picture/ProfilePictures/ImageGen/Settings/CompanionImages/Takes PASS | Automated PASS; real image models/prices untested; device camera/picker flow untested |
| F1 | Design-only in `build-log.md` | No code expected; F2/S6 deferred |
| Whole suite | 623 tests, 3 environmental failures, 1 skipped; baseline had same 3 | Not fully green due environment; not claimed |
| Android build | `-PwithApp=true :app:assembleDebug` SUCCESS with `ANDROID_HOME` set | Compile/package only; no emulator/device run |
| Changes | Working tree only; no signing/push/publish/release/behaviour bump | Confirmed by local diff; `behaviour/VERSION` unchanged |

