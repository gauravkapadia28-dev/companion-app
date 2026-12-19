# Round 3 build log

Baseline commit: `3a162042` (tag build-192), behaviour `24`, MIN_APP_BUILD 191.
Working tree at start: only `docs/round-3/` untracked (no user code changes).

## Environment and baseline checks

- Java: Temurin 17.0.21.1 (matches CI).
- `./gradlew --no-daemon --console=plain :core:test` at baseline: **561 tests, 3 failed, 1 skipped**.
  The 3 failures are `UpdateServerTest` (`takesASignedReleaseAndRefusesTampering`,
  `waitsForANewerAppAndFollowsWithdrawals`, `refusesOddBundlesAndPlainHttp`) and fail at
  `UpdateServerTest.kt:34` with `java.io.IOException` because `bash`, `python3` and `openssl` are
  not on PATH in this Windows environment. Environmental, not related to any change; recorded as a
  baseline gap. All other 558 tests pass.
- `./gradlew -PwithApp=true :app:assembleDebug` requires the Android SDK; checked separately
  after core steps (recorded below).

## Spec vs live code — material differences recorded

None material found so far: the line references in the spec match the live code at `3a16204`
(e.g. `Engine.kt` quiet-ack at line 667, `FieldFromPicks.kt` `MAX_PICKS = 12`, etc.).
Details are recorded per step as they are verified.

## Judgement-call defaults followed (J9–J13)

- J9: compiled pressure floor `SafetyFloor.PRESSURE_PATTERNS` stays non-removable; behaviour/user
  patterns editable (D4 step).
- J10: part `min` becomes advisory guidance in the UI, not a hard gate; dead `min: 1` on `job` is
  removed (B1/B3).
- J11: picture enablement first-run offer after appearance + Pictures page card (E3).
- J12: keys stay app-level BYOK (F1 design).
- J13: `autoApplySmall` stays default on; flagged in the handoff/walkthrough (D/F1 notes).

## Step log

### C0 — Baseline capture (test-only)

- Files: `core/src/test/.../ReplyContextHarness.kt`, `ReplyContextBaselineTest.kt`.
- Note on order: C0's harness was added after Phase A's reply-control edits (A does not alter compose
  payload content; the fixture payloads are unchanged by it). The numbers below are the pre-selective-context
  baseline with the full `cardText()` injected.
- Test: `./gradlew --no-daemon --console=plain :core:test --tests "com.companionapp.core.ReplyContextBaselineTest"` — PASS.
- Baseline recorded (`build/reports/round3-c0-baseline.txt`; estimates use the pool ceilings
  $0.15/M input and $0.60/M output, labelled estimates and not provider prices):

```
fixture | calls (read+compose) | prompt chars | payload bytes | est input tokens | est cost USD
greeting | 1+1 | 9987 | 10019 | 2498 | 0.000885
exam_followup | 1+1 | 9995 | 10027 | 2500 | 0.000885
sibling_question | 1+1 | 9991 | 10023 | 2498 | 0.000885
correction | 1+1 | 10089 | 10121 | 2523 | 0.000888
photo_request | 1+1 | 10053 | 10085 | 2514 | 0.000887
sensitive | 1+1 | 10000 | 10032 | 2501 | 0.000885
wire exam_followup | requests 2 | payload bytes 10792 (zdr:true, data_collection:deny on both)
```
- Simulated latency is recorded by the fake client as 5 ms per call; no real provider was contacted.

### Phase A — Reply control

- A1: `Engine.kt` quiet-ack condition now `retryUpTo == null && !forced && ...`; forced turns never quiet-ack.
- A2: `Engine.kt` `replying()` in-flight flag; `ChatScreen.kt` status line shows simulated waiting
  (`reply around HH:mm`) separately from generator progress (`getting their reply…`), immediate local
  acknowledgement on tap, progress indicator while in flight, latch against double tap, no permanent button.
- A3: quiet-ack and failure exits re-read `dueAt()` so a message received mid-exchange stays scheduled;
  `replyNow()` is `@Synchronized` and idempotent; chip tap latched in UI.
- A4: new `ReplyControlTest.kt` with fake clock + fake router covering forced quiet-ack, move none,
  reaction-only (incl. friction-suppressed emoji), empty bubbles, polish-stripped-all, empty length re-ask,
  recoverable error with Try again, double tap/idempotence, mid-exchange receive on quiet-ack and failure,
  and no raw cancellation errors. Narrow-screen reply-model row remains a device follow-up.
- A5: forced turns that would end in silence (`move: none`, reaction-only, empty after polish/re-ask) get one
  bounded re-compose asking for words; if still silent they produce a `Couldn't get a reply` notice with Try
  again. Unforced quiet/reaction/move-none outcomes unchanged.
- Checks: `./gradlew --no-daemon --console=plain :core:test --tests "com.companionapp.core.ReplyControlTest" --tests "com.companionapp.core.EngineTest" --tests "com.companionapp.core.RetryTest" --tests "com.companionapp.core.RetryNewMessageTest" --tests "com.companionapp.core.NoticesTest" --tests "com.companionapp.core.ChatEngineTest"` — PASS (70 tests).


### Phase B — Detailed, durable profiles

- B1: `OptionPart.max = 0` means no limit; removed the arbitrary single/two-pick limits in all nine catalogues
  where choices coexist (work, personality incl. stress, values incl. ambition/duty, every interest part,
  every biography part; family siblings/extended/obligations/tension; appearance face/eyes; friends kinds,
  keeping best friend singular; home inside/pets). `min` is advisory only (J10); Work `job` min cleared.
- B2: `FieldFromPicks.kt` replaces `MAX_PICKS = 12` with bounded batches (12 picks per request, grouped by
  part order), deterministic merge, per-batch plain fallback when a batch fails/caps/blanks. Every pick,
  including one in the last section, reaches drafting and the fallback.
- B3: Work redesigned: part `job` -> "What fills their week?" (min 0, unlimited), `field` marked optional,
  hours part hidden from the profile picker (`OptionCatalog.hiddenParts("work")`) as hours live in Life;
  student age caps removed (`work_job_student` now "College student" any age; intern/apprentice/fresh
  graduate no ageMax); added any-age college/student-worker/weekend-tutor/postgrad/care/looking-for-work/
  between-jobs/time-off/volunteer/freelance options. Screens relabelled "What fills their week? (in their
  own words)" with an in-their-own-words note and picker search "Search work ideas".
- B4: Catalogue quality: 8 positive stress responses added and combinable with difficult ones; global
  interest `depth` replaced by 32 per-interest depth options attached via `needsAny`; biography gained 35
  concrete experiences with present consequences across all 8 parts and a shaping-editor handoff button on
  Who they are; home gained distinct options (pets conflicts linked). Validator passes all nine files.
- B5: OptionPicker: per-field search wording/hints, search matches label/aka/text (`OptionFit.matches`),
  up to 100 results, selected items shown together and removable, work-specific note, advisory min text.
- B6: AI drafts are previews (`PickedField`: Accept / Use and edit / Discard) and never overwrite own words;
  stale profile marking retained. Core tests confirm drafts do not mutate cards; preview UI is a device follow-up.
- B7: Who they are save now offers immediate Undo (via the recorded History change id) on every save path;
  quick choices keep their existing save-at-once Undo. Core Undo behaviour tested.
- B8: Unknown pick ids survive store round-trip unchanged and remain recoverable (test added).
- Checks: `./gradlew --no-daemon --console=plain :core:test --tests "com.companionapp.core.OptionCatalogTest" --tests "com.companionapp.core.FieldFromPicksTest" --tests "com.companionapp.core.ProfileDurabilityTest" --tests "com.companionapp.core.SuggestContextTest" --tests "com.companionapp.core.WhoTheyAreSaveTest" --tests "com.companionapp.core.FieldHistoryTest" --tests "com.companionapp.core.EvolutionUndoTest" --tests "com.companionapp.core.FirstRunTest" --tests "com.companionapp.core.AppearanceFieldTest" --tests "com.companionapp.core.ProfileTest"` — PASS (77 tests, after two test-side fixes).

### Phase C — Selective context with the decision model

- C1: new `SelectiveContext.kt` + `UserSettings.selectiveContext` (initially default off): stable
  identity/voice/relationship/boundary kept; specific profile facts shortlisted locally by read topics/query,
  person names, open loops (pending commitments), recency and user-confirmed corrections. Greetings, photo
  requests and sensitive moments use minimal/photo-specific context; corrections supersede conflicting older
  card sentences before ranking. Full card retained for profile editing (`cardTextFor`, `suggestContext`)
  and the try-a-message preview.
- C2: new `decide` job in `behaviour/settings/models.json` (maxTokens 200, temp 0.1, reasoning off) with
  pool rotation per query for job `decide` (ZDR hardcoded on wire, pool price ceiling applied). Decision
  model returns allowed ids only; `SelectiveContext.parseDecision`/`applyDecision` validate locally, ignore
  unknown ids, never rewrite facts, keep corrections authoritative, and fall back to local selection on
  malformed/timeout/failure. A decision call happens only when the local shortlist has a tied top score.
  Optional `JobConfig.nonZdrFallback` (blank by default; no route enabled without live eligibility check) +
  `OpenRouterClient.chatNonZdr` provide the free non-ZDR fallback with the same limited payload: topic hints
  + up to 8 shortlisted profile items only (no raw chat, memories, images, keys or user name). Cost logged
  as `decide_non_zdr`.
- C3: `ExchangeDecision` records context mode, plain reasons and kept/left-out ids (no raw prompts or
  profile prose); `DecisionText.lines` feeds them to the existing Why view.
- C4: Acceptance met and recorded: `ReplyContextComparisonTest` (identical C0 fixtures: required facts present,
  unrelated absent, call counts 1 read + 1 compose unchanged, all calls ZDR) PASS; `DecisionModelTest`
  (rotation, rejected ids, malformed/offline fallback, limited non-ZDR payload) PASS; Why reasons verified in
  `SelectiveContextTest`/`DecisionModelTest`. Default flipped to `selectiveContext = true`; reversible via
  the setting (`UserSettings(selectiveContext = false)` restores the full-card path; test asserts it).
  C0 vs post comparison (prompt chars, read+compose):
  greeting 9987 -> 9400; exam_followup 9995 -> 9584; sibling_question 9991 -> 9479; correction 10089 -> 9678;
  photo_request 10053 -> 9545; sensitive 10000 -> 9413.
- Checks: `./gradlew --no-daemon --console=plain :core:test --tests "com.companionapp.core.SelectiveContextTest" --tests "com.companionapp.core.DecisionModelTest" --tests "com.companionapp.core.ReplyContextComparisonTest" --tests "com.companionapp.core.ReplyContextBaselineTest"` — PASS (15 tests).
- Full-suite follow-up after the flip: 3 existing tests updated/corrected for the new default —
  `EvolutionTest` preview now deliberately uses the full card; `ShapingTest` keeps shaping effect lines when
  the user's message matches them; `GroundworkTest` golden template pins full-card context. Re-run of those
  three classes PASS.



### Phase D — Depth, expression and multi-week behaviour

- D1: `StanceRule.relationshipKinds` + `StanceFacts.relationshipKind`; 7 new rules in `behaviour/settings/stance.json`
  so partner, close confidant and friend differ in code-chosen stance at the same stage. `RelationshipDepthTest`
  asserts the same read state picks different stances and reaches the prompt differently across kinds.
- D2: measurement only (`PersonalityExpressionTest`, report `core/build/reports/round3-d2-tags.txt`): 470 tags;
  27 mechanical configured, 25 observed changing real settings, 2 configured but not observed changing defaults
  (`phone always dying`, `typo tolerant`); 443 prompt-only and **0** prompt-only changed anything outbound beyond
  the tag phrase line. Honest conclusion: prompt-only expression is not code-verifiable without a paid model;
  no self-report is claimed. O1 (targeted mechanical `sets`) left optional and not taken: the report shows no
  high-confidence behaviour gap that can be closed mechanically without changing tag semantics.
- D3: `RepairCheck.isBrushOff` guards `LifeEngine.applyFriction`; a brush-off can never count as a full repair,
  and the compose prompt says "brushed past what hurt". `RepairAndOutreachGateTest` shows full repair and
  brush-off differ in sent messages and stored friction; S3 covers the arc.
- D4: `SafetyFloor.editablePressure/effectivePressure`; `UserSettings.pressureScanEnabled`,
  `pressureUserPatterns`, `pressureDisabledPatterns`; Settings > Chat exposes the guilt-trip scan with the
  compiled safety floor shown read-only. `SafetyFloorTest` verifies editable patterns and permanent floors.
- D5: multi-week scenarios with seeded clocks and hand-written fixtures only (no paid calls):
  `StudentWeekScenarioTest` S1 (student week, busy glance vs free pickup, exam fact kept, unrelated look kept
  out, unforced silence) and S5 (initiative prefers the real find link, mentions a cast member, strips an
  unapproved link, drops a stale draft as already covered); `BehaviourScenariosTest` S2 (lowercase-joking
  partner vs formal planning confidant: sent messages, prompts and code-chosen stances differ over the same
  week), S3 (hurt -> brush-off -> softened -> made up -> afterglow; friction blocks affectionate outreach;
  user-edited durations and max cap honoured), S4 (minor detail re-asked without assertion, big fact mostly
  sure but slips on some days, correction sticks and is exempt from forgetting, tombstone keeps deletion).
- D6: `Outreach.sourcePreference` ranks link/find highest (0.16), then due loop (0.14), then cast (0.12);
  verified in `InitiativeAndEvolutionTest` and S5.
- D7: `Evolution` interest changes feed scout queries and Phase C shortlisting; `InitiativeAndEvolutionTest`
  verifies an evolved interest reaches discovery and selective context. Shaping effect lines in replies are
  covered by the updated `ShapingTest`.
- D8: friction-aware gate returns "things are still sore between you" and blocks affectionate/initiating
  outreach (S3, `RepairAndOutreachGateTest`); `Loops.dueFollowUp` suppresses duplicate asks while
  `Loops.syncStories` keeps distinct story and chat records (`LoopsDedupeTest`, `StoryLoopsTest`, `LoopsTest`);
  loops remain visible, editable, deletable and undoable in the studio via `LifeScreen.kt` `FollowUpsScreen`
  and `EditLoopSheet` (`loops.update` / `loops.delete` with Undo).
- D9: crisis exchanges skip the AI-honesty retry (`!decision.crisis` guard); `SafetyFloorTest` verifies a crisis
  reply is not recomposed by the honesty retry or replaced by the honesty fallback.
- D8(d)/D2/O2 notes: O2 is already satisfied by the existing studio MonthlyCheck ("Worth a look" when
  `worrying()` is true, no auto-action); no change needed.
- Checks: `./gradlew --no-daemon --console=plain :core:test --tests "com.companionapp.core.RelationshipDepthTest"
  --tests "com.companionapp.core.PersonalityExpressionTest" --tests "com.companionapp.core.RepairAndOutreachGateTest"
  --tests "com.companionapp.core.SafetyFloorTest" --tests "com.companionapp.core.InitiativeAndEvolutionTest"
  --tests "com.companionapp.core.LoopsDedupeTest" --tests "com.companionapp.core.StanceTest" --tests "com.companionapp.core.RegisterTest"
  --tests "com.companionapp.core.OutreachTest" --tests "com.companionapp.core.StoryLoopsTest" --tests "com.companionapp.core.VoiceChecksTest"
  --tests "com.companionapp.core.LoopsTest"` — PASS (87 tests).
  `--tests "com.companionapp.core.StudentWeekScenarioTest" --tests "com.companionapp.core.BehaviourScenariosTest"` — PASS (5 tests).
  `--tests "com.companionapp.core.AcceptanceTest" --tests "com.companionapp.core.SimulationHarnessTest"` — PASS.
  Full `:core:test` — 623 tests, 3 failed, 1 skipped; the 3 failures are the environmental `UpdateServerTest`
  cases that need `bash`/`python3`/`openssl` on PATH (unchanged from baseline, cannot be claimed as passing on this machine).


### Phase E — Pictures: complete experience, grounding and enablement

- E1: verified the existing complete flow with tests (no behaviour change to pair counting, confirmed as asked):
  every picture makes two takes, one per model (`ImageGenTest.everyPictureComesAsTwoTakesOneFromEachModel`);
  one `ImageMaker.make()` (a pair) counts once towards the 2–4 a day allowance and two billable image calls
  (`theAllowanceIsTwoToFourAndAskedPicturesDontUseIt`, `theProfileSetMovesNeitherDailyCounter`); listed price
  before each call, $0.05 hard stop with visible notice, unknown cost treated as over, failed second take leaves
  the first usable (`ImageGenTest`); profile set keeps up to 10 references and a changeable main picture
  (`CompanionImagesTest`, `ProfilePicturesTest`, `PictureSettingsTest`); incoming image reading and web links
  remain separate existing flows. Added `PictureMomentsTest.theSceneComesFromTheirLifeAndTimeOfDayNeverChat`
  as the contextual-relevance fixture (scene is time of day + live activity, never chat text).
- E2: `ImagePrompt.build(appearance, scene, description = "", style)` now accepts the generated profile
  description (`card.profileText`) between looks and scene, capped at `ImagePrompt.MAX_DESCRIPTION_WORDS = 30`
  words so scene and style stay inside the sanitiser's 120-word cap; `PictureMoments.promptFor` and
  `PicturesScreen` (via `ProfilePictures.prompt`'s new optional description) pass `profileText`. The same
  `ImageSanitiser` applies age gate, refuse list, name replacement (companion, user and cast) and 120-word cap —
  no chat dump, no user identity, no memories. Tests: `PictureMomentsTest.thePromptIsGroundedInTheGeneratedDescriptionWithinTheLimits`,
  `ProfilePicturesTest.theGeneratedDescriptionGroundsTheProfilePrompt`, plus existing `thePromptCarriesLooksAndASceneOnly`
  and `namesAreReplacedWithThePerson` still pass.
- E3: pictures stay off by default (`images.enabled: false`, `PictureSettings.config` only enables via the
  explicit switch). Added shared `PicturesEnableOffer` card in `Common.kt` ("Make pictures of their day?",
  cost about $0.02 a picture, 2–4 a day, two takes keep one, hard stop above $0.05 stated plainly, explicit
  "Turn on pictures" button). Shown once at the end of first run after appearance is set (`HowTheyTextStep`,
  dismissible with "Not now") and while off on Settings > Pictures (`PictureSettingsScreen`) and the Pictures
  page (`PicturesScreen`). Enabling is always an explicit tap; no silent paid generation.
- Checks: `./gradlew --no-daemon --console=plain :core:test --tests "com.companionapp.core.PictureMomentsTest"
  --tests "com.companionapp.core.ProfilePicturesTest" --tests "com.companionapp.core.ImageGenTest"
  --tests "com.companionapp.core.PictureSettingsTest" --tests "com.companionapp.core.CompanionImagesTest"
  --tests "com.companionapp.core.PictureTakesTest"` — PASS. Android debug build verified with
  `ANDROID_HOME` set: `./gradlew --no-daemon --console=plain -PwithApp=true :app:assembleDebug` — BUILD SUCCESSFUL
  (`app/build/outputs/apk/debug/app-debug.apk`). No live provider calls were made.

### Phase F — F1 design-only (no code, no schema change this round)

- Stable `companion_id` (UUID created at first run) stored in a small app-level registry with an active pointer.
- Ownership model: each companion owns its store (messages, cost log, kv, life, memories, summaries, tombstones),
  image directory, settings, notification IDs and scheduled work names; OpenRouter key stays app-level BYOK
  unless the owner decides per-companion keys (J12).
- Recommended architecture: separate per-companion database files plus the registry (leak-proof by construction,
  independent backup/restore per companion, natural scheduler keying, simple idempotent migration of the existing
  single companion as companion 1, in-flight switch safety). Rejected alternative: shared tables with owner IDs
  (every query would need owner filtering).
- Migration/rollback: existing single DB migrates intact to companion 1; rollback restores the original single DB;
  old single-DB backups restore into companion 1; backup format gains a version field.
- F2 migration and S6 cross-companion leak scenarios are deferred and were not started.


### Final audit matrix (summary; full handoff in `docs/round-3/review-handoff.md`)

- C0/C: automated PASS (`ReplyContextBaselineTest`, `SelectiveContextTest`, `DecisionModelTest`,
  `ReplyContextComparisonTest`); live provider untested. C0 baseline: 561 tests, 3 environmental failures.
- A: automated PASS (`ReplyControlTest`, Engine/Retry/Notices/ChatEngine); narrow-screen device UI untested.
- B: automated PASS (`OptionCatalogTest`, `FieldFromPicksTest`, `ProfileDurabilityTest`, Save/History/FirstRun/Profile);
  picker/save UI device follow-up.
- D: automated PASS (Relationship/Personality/Repair/Safety/Initiative/Loops + S1–S5 + Acceptance/Simulation);
  multi-day feel owner walkthrough; D2 prompt-only gap documented.
- E: automated PASS (Picture/ProfilePictures/ImageGen/Settings/CompanionImages/Takes); real image models/prices
  and device picker flow untested.
- F1: design-only, no code; F2/S6 deferred.
- Whole suite: 623 tests, 3 failed, 1 skipped; the 3 failures are the environmental `UpdateServerTest` cases;
  not fully green and not claimed.
- Android: `ANDROID_HOME` set, `-PwithApp=true :app:assembleDebug` BUILD SUCCESSFUL
  (`app/build/outputs/apk/debug/app-debug.apk`); compile/package only, no emulator/device run.
- Scope: local working tree only; no signing/push/publish/release; `behaviour/VERSION` unchanged (behaviour 24);
  no paid calls; no schema migration added.

