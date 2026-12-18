# Audit findings (round 2)

**Commit audited:** `cb5c653006ed79ce56d4ac080699f31488b7239dca490b30d962741f37044527` on `claude/round-2-cline` (a docs-only commit, message ends `[skip ci]`). The code audited is its parent `42be868dee8a0667bdc4172457f503ddaf423fba49d3caa240087837512ba9ce` (Fix S6) together with the eight phase 1 commits below. Nothing outside `docs/` differed between the two.

**Date:** 18 December 2026

**Test run** (`gradlew.bat :core:test --max-workers=1`): **550 tests completed, 546 passed, 3 failed, 1 skipped.**

- Failed (the three known Windows-only ones; they need `bash` and `openssl`, and pass in CI): `UpdateServerTest.takesASignedReleaseAndRefusesTampering`, `UpdateServerTest.refusesOddBundlesAndPlainHttp`, `UpdateServerTest.waitsForANewerAppAndFollowsWithdrawals`.
- Skipped: `LiveProbeTest` (needs a real API key; never run for the audit).
- No other failure.

**App compile:** `gradlew.bat -PwithApp=true :app:assembleDebug` with `ANDROID_HOME` pointing at the local Android SDK — `BUILD SUCCESSFUL in 2m 14s`, one pre-existing warning (`ui/LifeScreen.kt:1083:28 Condition is always 'true'`).

**Online build:** run **182**, commit `42be868dee8a0667bdc4172457f503ddaf423fba49d3caa240087837512ba9ce`, `result: success` (`git show origin/ci-logs:build-summary.txt`). The commit audited (`cb5c653`) is docs-only and so has no build of its own.

**Findings by severity:** Critical **0** · High **2** · Medium **3** · Low **3** · Question **0**.

**Phase 3 (18 December 2026):** the owner named all eight findings and all eight are fixed, one commit each, each pushed with its own green online build — `3fd8785` (F-1), `1c08650` (F-2), `9446ef3` (F-3), `46cbe83` (F-4), `e6f2aa2` (E-1), `086e6af` (E-2), `992b927` (C-1), `c441452` (C-2); CI runs 183 to 190, every one `success`. After the fixes the core suite is **561 tests completed, 557 passed, 3 failed (the three known Windows-only `UpdateServerTest` cases), 1 skipped**. `behaviour/VERSION` is still 23 and `behaviour/MIN_APP_BUILD` is still 149. Each finding below ends with what was changed and in which commit.

**Phase 1 fixes (all done):**

| Fix | Commit | CI run / result |
|---|---|---|
| R3 — answers to the after-ten question sorted three ways; an ask ends at the end of the day | `79e5920ad6d7c1ada432b14a8ec5f986522bcc8dbc5dd229cb4278a946384b3a` | 173 success |
| R2 — the reply is told whether a picture is coming; a failed make leaves an app notice | `db709513c6424451b61250e3b12b9e5be863a2c499f6cee181170b950229743c` | 174 success |
| R1 — a kept chat picture stays linked to its message | `90598ed8ea91948a326c2bab699a5f5e46752c2b913ee7dbe5b169e2d0a38555` | 175 success |
| S1 — outreach picture scenes come from life; every name on the card is stripped | `b1f37bfb31db76b744105c2e632913056cf25f4c95127887d395d4c5ce6bf77a` | 176 success |
| S2 — the Pictures cost line is worked out from the settings | `80b49d3b47b8103eaf89564923504df50e37ea20d6d195beadb767c9c17b7ca7` | 177 success |
| S3 — the profile set does not count toward the ten asked pictures a day | `33e921b5d7781e948e95c017456ef79314f5e76f0567061ce7c48a0b76c17fd5` | 178 success |
| S4 — after seven days, keep the first take of an unkept chat picture and delete the rest | `334d9c95f5637ef2d7381b8baa545918393e927433694fa4e852eef334c4c4c9`, then `8d97fd1702b6980111971f28c85f7bd3c4971dad1291306bc57e29e6d4fc761b` | 179 **failure** (`:app:compileReleaseKotlin`), 180 success |
| S5 — the em dash is gone from the outreach planner prompt | `6fe9cea38a0e82300e1de34b9e29aa009dde4379a4f31823b354fa5048ea7fa4` | 181 success |
| S6 — OptionPicker's More says when it's done; SuggestField shows which button is working | `42be868dee8a0667bdc4172457f503ddaf423fba49d3caa240087837512ba9ce` | 182 success |

**What the owner must do before release (H-7):** raise `behaviour/VERSION` to **24** and set `behaviour/MIN_APP_BUILD` to the round 2 release build, so that no pre-round-2 app build can take round 2's behaviour files. Until then VERSION stays 23, as the rules require. Note that the tag `behaviour-v23` already exists on `origin` and already carries round 2's `compose_system.txt` (with `{{never_words}}` / `{{never_do}}`, which a pre-round-2 build cannot fill); what keeps such builds off it today is `MIN_APP_BUILD` 149 — every build tag on `main` is at most `build-100`, while builds 149 and later are round 2's (see H-7 in the passed list).

---

## Findings

### F-1 (High) Retrying a reply that had a picture makes and charges a second picture

Where: `core/src/main/kotlin/com/companionapp/core/Engine.kt:601` (`if (read.picture) store.put("image.request", ...)`), `Engine.kt:390-392` (the retry's discard loop), `app/src/main/java/com/companionapp/ExchangeScheduler.kt:176-180` (`runRetryAndDeliver` launching `askedPicture`) and `ExchangeScheduler.kt:96-121`.

What I saw: a retry discards the whole reply, including the `KIND_PICTURE` message and its take files, then answers the same user message again. The exchange re-reads that message; if the read flags `picture` again, line 601 sets `image.request` again, and `runRetryAndDeliver` launches `askedPicture`, which decides `Plan.MAKE` and calls `pictureMoments.make(..., asked = true)`. Nothing checks that this exchange already produced (and charged for) a picture, or that the person asked again.

How to see it: read the four places above. A retried exchange has `replay = true` (`Engine.kt:578`) and the only `replay` checks are on memory and on the quiet ack; line 601 is not gated by `replay`. `PictureMomentsTest`, `RetryTest` and `ChatEngineTest` contain no test that retries a reply which had a picture (see F-4). `PictureMoments.decide(askedToday = 3, askAfter = 10, pendingAsk = false, userMessage = "send one")` returning `Make` is pinned by `PictureMomentsTest.decideMakesWhileUnderTheLimit`.

Why it matters: the person taps Retry on a reply with a picture, does not ask for another picture, and two more takes are paid for. They see one picture again (the old one was discarded), so the second charge buys nothing. The checklist calls a second charge on Retry a High finding.

Suggested fix: on a retry (`replay`), do not set `image.request` again for a message already answered with a picture — or have `askedPicture` skip when `decisionFor(exchangeId)?.replay == true` unless a new picture was explicitly asked for after the retry.

**Fixed** in `3fd8785` (CI run 183, success): `Engine.exchange()` no longer sets `image.request` on a replayed exchange, and the reply prompt is told no picture is coming (`requested = read.picture && !replay`). Test: `RetryTest.aRetriedPictureReplyNeverAsksForAnotherPicture` (the `RetryTest` script gained `picture` and `imagesOn` switches and prompt capture).

### F-2 (High) A picture can be made and charged after a crisis reply

Where: `core/src/main/kotlin/com/companionapp/core/Engine.kt:601-607` (`image.request` is stored before `crisis` is known), `Engine.kt:734` (the R2 line is skipped in a crisis, the marker is not), `app/src/main/java/com/companionapp/ExchangeScheduler.kt:76` and `96-121` (`askedPicture` has no crisis check), `core/src/main/kotlin/com/companionapp/core/PictureMoments.kt:35-36` (`"please"`, `"ok"`, `"sure"` and eleven more are in the 14-entry yes list at 185-186) and `57-63` (`plan`).

What I saw: `askedPicture` runs after every `ExchangeOutcome.Replied`, including a crisis exchange (`Engine.exchange()` returns `Replied` for a crisis at line 863), and it never looks at whether the exchange was a crisis. Two paths reach `Plan.MAKE` after a crisis message:

1. the read sets `picture` on the message that also trips `read.crisis` or `ruleCrisis`; the marker is stored at line 601 before `crisis` is computed at line 602;
2. a pending ask from earlier the same day is open (`image.ask_pending`) and the crisis message happens to contain a yes word — for example "ok I can't do this anymore" or "please help me" — so `answerTo` returns `YES` and `plan(pendingAsk = true, ...)` returns `Plan.MAKE`.

How to see it: read `Engine.kt:601-607` (`store.put("image.request", ...)` sits two lines above `val crisis = ...`), `Engine.kt:863`, and `ExchangeScheduler.kt:76` (`Replied -> ... app.scope.launch { askedPicture(app, out) }`). `git grep -n "image.request" -- core/src/main app/src/main` shows the only writer is `Engine.kt:601` and the only clearer `ExchangeScheduler.kt:104`; neither looks at `decision.crisis`. The yes/no word lists are pinned by `PictureMomentsTest.pendingAskAnswersAreSortedThreeWays` (`answerTo("ok") == YES`, `answerTo("yes please") == YES`).

Why it matters: a picture message is made, paid for and delivered right after the one reply that must never be followed by anything but care. The checklist calls a picture after a crisis message a High finding.

Suggested fix: in `askedPicture`, return early when the exchange's decision is a crisis (`engine.decisionFor(exchangeId)?.crisis == true`) or the exchange's companion reply is `KIND_CRISIS`, and clear `image.request` and `image.ask_pending` in the crisis branch of `Engine.exchange()`.

**Fixed** in `1c08650` (CI run 184, success): the crisis is known before the marker is set (`if (read.picture && !replay && !crisis)`), the crisis branch of `Engine.exchange()` clears `image.request` and `image.ask_pending`, `PictureMoments.plan` takes `crisis` and returns `Plan.NONE`, and `ExchangeScheduler.askedPicture` passes the exchange decision's crisis flag. Tests: `PictureMomentsTest.aCrisisExchangeNeverPlansAPicture`, `RetryTest.aCrisisReplyNeverAsksForAPictureAndEndsAPendingAsk`.

### F-3 (Medium) The picture-request marker survives a failed exchange, so a later reply makes a picture it never mentioned

Where: `core/src/main/kotlin/com/companionapp/core/Engine.kt:601` (set), `Engine.kt:538-555` (`runExchangeNow` catches the failure; nothing clears the marker), `Engine.kt:697-703` (the quiet-ack return), `app/src/main/java/com/companionapp/ExchangeScheduler.kt:102-104` (the only place it is cleared).

What I saw: `image.request` is written as soon as the read flags a picture, and is cleared only by `askedPicture`, which runs only after a `Replied` outcome. If the exchange then fails (compose error, or `CapReachedException`, both at `Engine.kt:548-554`), the marker stays in the store. The next exchange reads a new message, appends the R2 line only if its own read flags a picture (it does not), and then `askedPicture` still runs because the marker is set, decides `Plan.MAKE` from `requested = true`, and makes a picture after a reply whose words never mentioned one. The same happens when the exchange ends in the quiet ack (`needsReply = false`, `Engine.kt:697-703`): the marker is set, the outcome is `Replied(emptyList(), ...)`, and `askedPicture` makes a picture with `reply = null` (`workingId = "chat_" + now`, `exchangeId = null`).

How to see it: read the four places above and `PictureMoments.plan` (`PictureMoments.kt:57-64`), where `requested = true` alone is enough for `Plan.MAKE` while under the limit. `git grep -n "image\.request"` shows no clearing at the start of an exchange or on failure.

Why it matters: after a reply that failed at the spending cap (a common moment to ask for a picture) and the cap resetting, the next unrelated reply is followed by a picture the companion never said was coming, which is what R2 exists to prevent. The money is spent on a picture the person did ask for earlier, so it is not a surprise charge, but the reply and the picture disagree.

Suggested fix: clear `image.request` at the start of `exchange()` before the read, and set it only after the exchange is committed (or gate `askedPicture` on `out.messages.isNotEmpty()` and the reply's own plan not being `NONE`).

**Fixed** in `9446ef3` (CI run 185, success): the marker is set only after `saveDecision`, now that the reply is saved (so a failed exchange or a quiet acknowledgment never sets it). Tests: `ChatEngineTest.aFailedExchangeLeavesNoPictureRequest`, `ChatEngineTest.aQuietAcknowledgmentLeavesNoPictureRequest`.

### F-4 (Medium) No test covers Retry with a picture or the crisis path, which is where F-1 and F-2 are

Where: `core/src/test/kotlin/com/companionapp/core/RetryTest.kt` (three tests, none with a picture), `core/src/test/kotlin/com/companionapp/core/PictureMomentsTest.kt` (274 lines, none mentions a crisis or a retry), `core/src/test/kotlin/com/companionapp/core/ChatEngineTest.kt:340-358` (`aPictureRequestSetsTheRequestMarker` only checks the marker).

What I saw: F-11 of the checklist asks for a test behind every R1–R3 case, and marks a case without one as a finding. The R1, R2 and R3 rules themselves are all covered. What is not covered is the seam between them and Retry or a crisis exchange: the marker being set on a replayed or crisis exchange, and `askedPicture` having no crisis guard. Those are exactly the two gaps F-1 and F-2 describe, and the app's `askedPicture` (where both decisions are made) has no test harness at all (notes from the expander, item 2).

How to see it: list the test names in the two files — `Select-String -Path core/src/test/kotlin/com/companionapp/core/RetryTest.kt -Pattern 'fun '` shows `retryingTheMiddleBubbleRewindsTheWholeReplyAndCountsNothingTwice`, `retryIsRefusedAcrossACrisis`, `theNoteIsNotTaughtWhenUntickedAndItsOwnReactionsGo`; `PictureMomentsTest` has no test whose name or body mentions `crisis` or `retry`.

Why it matters: the two High findings above would both have been caught by a test that retried a picture reply, or that ran `askedPicture` against a crisis decision. Without them the behaviour can regress unnoticed.

Suggested fix: move the `askedPicture` decision (make / ask first / skip) into a pure function on `PictureMoments` and test it against a replayed exchange, a crisis decision and a pending ask answered with "ok"; and add a `RetryTest` case that retries a reply to "send me a picture" and asserts no second `image.request` marker.

**Fixed** in `46cbe83` (CI run 186, success): the app's post-reply decision is now `PictureMoments.afterReply(…, crisis, replay)` (pure), which `ExchangeScheduler.askedPicture` calls with the exchange decision's crisis and replay flags. Tests: `PictureMomentsTest.afterAReplyARetryOrACrisisNeverMakesAPicture`, `PictureMomentsTest.afterAReplyAYesToThePendingAskMakesOneAndACrisisNeverDoes`. The `RetryTest` case asked for here landed with F-1 (`aRetriedPictureReplyNeverAsksForAnotherPicture`).

### E-1 (Medium) The profile set sends an empty image reference when the kept portrait cannot be read

Where: `app/src/main/java/com/companionapp/ui/PicturesScreen.kt:131-133`.

What I saw: for pictures 2 to 4 the reference list is built as `"data:image/jpeg;base64," + Base64.encodeToString(app.engine.imageBytes(p) ?: ByteArray(0), ...)`. If the kept main portrait's file is missing or unreadable, `imageBytes` returns null and an empty base64 payload is sent as `images: ["data:image/jpeg;base64,"]` — a reference data URL with no image in it.

How to see it: read lines 131–133. `Images.read` returns null for any path outside the images folder or a file that is gone (`app/src/main/java/com/companionapp/Images.kt:52-57`), and `ImageMaker.make` passes `references` straight through to `OpenRouterClient.generateImage`'s `images` field (`core/src/main/kotlin/com/companionapp/core/OpenRouter.kt:310`).

Why it matters: the image model receives a malformed reference and the person pays for a take that may be refused or come back unlike the portrait. It is also a reference sent on a picture the rules say carries at most "the kept main portrait".

Suggested fix: build the list with `mapNotNull` and skip the reference when `imageBytes(p)` is null, rather than falling back to `ByteArray(0)`.

**Fixed** in `e6f2aa2` (CI run 187, success): `ProfilePictures.references(index, keptPath, read)` returns no reference for the main portrait, the kept one for the other three, and nothing when the file can't be read or is empty; `PicturesScreen.makeThem` calls it (and no longer needs `android.util.Base64`). Test: `ProfilePicturesTest.referencesCarryTheKeptPortraitOnlyAndNeverABrokenOne`.

### E-2 (Low) `resolution` and `quality` are left out only when null, not when blank

Where: `core/src/main/kotlin/com/companionapp/core/OpenRouter.kt:308-309`.

What I saw: `resolution?.let { put("resolution", it) }` and `quality?.let { put("quality", it) }` check for null; the checklist's request-body table says both are "omitted if blank". A behaviour release carrying `"resolution": ""` or `"quality": ""` would send the empty string in the body instead of leaving the field out.

How to see it: read lines 303–315 and compare with the table in area E of the checklist. The shipped `models.json` has `"resolution": "1K"` and `"quality": "low"`, so this is not triggered today.

Why it matters: a later behaviour release that blanks either field would send a value OpenRouter may reject, failing every picture with an unclear error.

Suggested fix: use `takeIf { it.isNotBlank() }?.let { put(...) }`.

**Fixed** in `086e6af` (CI run 188, success): `OpenRouterClient.generateImage` omits `resolution` and `quality` when they are blank (`takeIf { it.isNotBlank() }`). Test: `ImageGenTest.aBlankResolutionOrQualityIsLeftOutOfTheImageBody`.

### C-1 (Low) Appearance option ids keep the `look_` prefix, and the height part has build-like labels

Where: `behaviour/settings/options_appearance.json` (`look_height_fine_boned`, `look_height_willowy`, and every id in the file).

What I saw: every other catalogue names its ids `<field>_<part>_<name>` (`work_baker`, `values_matters_honesty`), while the appearance catalogue uses `look_` (`look_height_tall`, `look_skin_deep_brown`, `look_hair_short_dark`). In the `height` part two options carry build-like labels: `look_height_fine_boned` reads "Fine-boned / Fine-boned, with narrow shoulders." and `look_height_willowy` reads "Willowy / Willowy and long-striding." The plan's section 4 says both are left as they are because test builds may already have saved picks by those ids, and that the audit records them as Low.

How to see it: `Select-String -Path behaviour/settings/options_appearance.json -Pattern 'look_height_fine_boned|look_height_willowy' -Context 0,3`.

Why it matters: a pick saved on a test build survives any later rename only if the ids stay; a careless tidy-up would silently drop those picks. The two height labels read as build words inside the height part, which is a small inconsistency in the picker.

Suggested fix: leave as is; if a later round wants it changed, migration of saved `picks` ids has to ship with the rename.

**Fixed** in `992b927` (CI run 189, success), migration included: every appearance option id is `appearance_…` now (368 ids and all their `near`/`far` references renamed), and the two height labels read "Tall and long-striding" and "Small and light-footed" instead of the build words (the slugs `…_willowy` and `…_fine_boned` stay, since ids are the reference). Saved picks still resolve: `CardMigration.withCurrentPickIds` maps old `look_…` appearance ids to `appearance_…` in memory when a card is read (`Engine.decodeCard`) or imported (`CardExport.fromV2`). Tests: `OptionCatalogTest.appearanceIdsArePrefixedWithTheFieldAndHeightStaysAboutHeight`, `AppearanceFieldTest.oldLookPickIdsStillResolveAfterTheRename`; `OptionCatalogTest.theMustExistOptionsAndFarLinksHold` uses the new ids. `behaviour/VERSION` stays 23.

### C-2 (Low) `look_style_ethnic_festivals` reads awkwardly

Where: `behaviour/settings/options_appearance.json` (`look_style_ethnic_festivals`).

What I saw: the option reads "Ethnic on festivals" with the text "They dress traditional for festivals." "Ethnic" as a label for clothing is dated, and "dress traditional" is missing its adverb.

How to see it: `Select-String -Path behaviour/settings/options_appearance.json -Pattern 'look_style_ethnic_festivals' -Context 0,3`.

Why it matters: it is one label a person will read in the picker, and it reads as a wording slip rather than a description.

Suggested fix: "Traditional dress on festivals" with "They dress traditionally on festivals." (text only, no id change).

**Fixed** in `c441452` (CI run 190, success): `appearance_style_ethnic_festivals` now reads "Traditional dress on festivals" with the text "They dress traditionally for festivals." (label and text only; the id keeps its `…_ethnic_festivals` slug).

---

## Checklist items that passed

One line each, in checklist order. Items that produced a finding are marked with the finding's number.

### A. Key check

- **A-1 — passed.** `PoolTest.keyCheckAsksTheKeyThenTheReplyModelWithReasoningOff`, `aRefusedKeySaysSoWithoutCallingAModel`, `aGoodKeyStaysGoodWhenTheModelDoesNotAnswer` and `noKeyAndNoCredit` all pass; `Router.checkKey` (`core/.../OpenRouter.kt:727-763`) calls `client.keyInfo()` (GET `/key`, `OpenRouter.kt:225`) before any model call (`checkReply`, line 746).
- **A-2 — passed.** `checkKey` returns `BadKey` on 401/403 and `NoCredit` on 402 from `/key` (735-738); `limitRemaining <= 0` gives `NoCredit` (744-745); `IOException` gives `Offline` (741-743); an unanswered `/key` plus a failed reply gives `Unsure` (758-760); a good key whose reply model fails gives `KeyOk` with `modelProblem` (762, 765-768).
- **A-3 — passed.** `KeyCheckText.summary` (`core/.../KeyCheckText.kt:8-20`) has one line per case — KeyOk with reply, KeyOk without, NoKey, BadKey, NoCredit, Offline, Unsure — and `accepted` (line 6) is true only for `KeyOk`.
- **A-4 — passed.** `FirstRunScreen.KeyStep` (150-185) and `ModelPages.KeysScreen` (270-294) both use `KeyCheckText`; first run calls `onDone()` on `accepted` (165-168) and shows the reason with "Continue anyway" otherwise (181).
- **A-5 — passed.** `Router.checkReply` (`OpenRouter.kt:709-712`) runs `runChain("check", cfg, plan("compose", model), CHECK_MESSAGES, ...)` with `checkConfig` (703-706): 64 tokens, temperature 0, `reasoning = c.reasoning ?: REASONING_OFF`; `ping` (715) goes through `checkReply`.
- **A-6 — passed.** `CHECK_MESSAGES` is one message ("Reply with the single word: ok", 775) and `CHECK_TOKENS = 64` (774); `keyCheckAsksTheKeyThenTheReplyModelWithReasoningOff` asserts `"max_tokens":64` and `"enabled":false` in the captured body (PoolTest.kt:232-233).
- **A-7 — passed.** `aRefusedKeySaysSoWithoutCallingAModel` (PoolTest.kt:237-246) asserts `server.requestCount == 1` and a `BadKey`; `checkKey` returns at 736 before `checkReply` is called.

### B. The new card fields and saved data

- **B-1 — passed.** `CharacterCard.appearance` and `picks` (`core/.../Model.kt:94-99`) are defaulted, so an old card reads; `AppearanceFieldTest.aCardSavedBeforeTheFieldStillReads`, `picksAndAppearanceRoundTrip` and `theContextOnlyChangesWhenTheFieldIsFilled` pass.
- **B-2 — passed.** `Evolution.saveStudioEdit` (1214-1219) and `saveCardAndRoutine` (1241-1254) each write one History entry; `HistoryText.fieldLabel` maps `appearance` to "How they look" and `picks` to "Picks" (HistoryText.kt:17); `AppearanceFieldTest.historyHasAPlainName` and `EvolutionTest` / `FieldHistoryTest` / `WhoTheyAreSaveTest` pass.
- **B-3 — passed.** `EvolutionUndoTest.undoRestoresOnlyUnchangedFieldsFromThePatch` and `undoNeverWritesOverACardThatCantBeRead` pass; `CardPatch.restore` (Evolution.kt:91-103) restores only fields still equal to the `after` value and reports the rest as skipped; the unreadable-card guard is at `undoInTransaction` 1134-1137.
- **B-4 — passed.** `CardMigrationTest.fixtureMigratesToTheExpectedCard`, `migratingTwiceChangesNothing`, `oldExportImportsMigrated` and `anUnreadableCardIsNeverOverwrittenWithABlankOne` pass; `Backup.write` (Backup.kt:36-46) zips the whole database plus every file in `Images.dir`, so the `kv` table (with `appearance`, `picks` and the `picture_kept.` links) and `images/` travel together.
- **B-5 — passed.** `CardExport.toV2` writes an "Appearance:" line only when the field is set (Data.kt:20) and carries the whole card in `extensions.companion_app` (43); `Backup.exportCard` / `importCard` (175-200) save through `saveCharacter` and record the old card in History (198); a card that can't be read is never overwritten (`Engine.saveCharacter`). `AppearanceFieldTest.exportCarriesItOnlyWhenSet` passes.
- **B-6 — passed.** `SuggestFields.value` / `apply` handle `appearance` (SuggestContext.kt:18, 37) while `NAMES` (9-10) does not list it; `AppearanceFieldTest.suggestFieldsCanReadAndSetIt` and `theContextOnlyChangesWhenTheFieldIsFilled` pass.
- **B-7 — passed.** The six-filter run (`CardMigrationTest`, `EvolutionTest`, `EvolutionUndoTest`, `FieldHistoryTest`, `AppearanceFieldTest`, `EditGuardTest`) is green in the full run.

### C. Option catalogues, the picker, Write from my picks and Suggest

- **C-1 — passed.** `OptionCatalogTest.everyRepoCatalogueLoadsAndPassesTheValidator` passes; all nine `behaviour/settings/options_<field>.json` files read `"status": "complete"` (by script: appearance 368, biography 248, family 217, friends 186, home 185, interests 330, personality 186, values 186, work 257 options).
- **C-2 — passed.** Every part of every file holds 20 or more options; the smallest are 22 (`height`, `eyebrows`) and the largest 36 (`work.job`); `everyCompletePartHasItsFloor` passes.
- **C-3 — passed.** `theValidatorCatchesTheUsualMistakes` passes; `OptionValidator` (`OptionCatalog.kt:137-197`) still has its 14-word `BANNED` list (144-145), `LABEL_MAX = 40`, `TEXT_MAX = 90`, `COMPLETE_MIN_PER_PART = 20`, `ageMin < 18`, duplicate ids/labels, unknown references, self-reference, a near-and-far clash and the 0.7 label-similarity check (178). Not weakened.
- **C-4 — passed.** `theMustExistOptionsAndFarLinksHold` and `aMissingOrBrokenCatalogueIsJustAbsent` pass; `OptionCatalog.load` (81-85) simply leaves out a missing or unreadable file.
- **C-5 — passed.** `contradictionsAgeKindAndNeedsAreRespected` and `textFollowsThePartOrderAndRoomIsChecked` pass; `OptionFit.fitting` hides `far` both ways (111), honours `ageMin`/`ageMax`, `needsAny` and `relationshipKinds` (112-114) and puts near picks first with a seeded shuffle (116-118); `text` (122-127) joins in part order; `roomIn` (130-133) caps a part.
- **C-6 — passed, with C-1 and C-2 noted.** At least two parts of each of the nine files were read through the labels and texts. All options are adult, varied and distinct; nothing sexual and nothing about minors (the hits for "child/kid" are the companion's own relatives or childhood memories, e.g. `family_siblings_only` "An only child"); no option ties skin tone, heritage or looks to a city or to worth. The `skin_tone` part was read in all 23 entries (Deep brown skin, Wheatish, Fair skin, Dusky, Pale and freckled, Olive skin, …); none ranks lighter skin as better — "Fair skin" reads "Fair skin that burns in the sun." No Question raised. The `look_` ids, the two build-like height labels and the `look_style_ethnic_festivals` wording are recorded as C-1 and C-2.
- **C-7 — passed.** `app/.../ui/OptionPicker.kt` takes its consistency only from `OptionFit.fitting` / `roomIn` (79, 91, 99, 103, 116); search takes at most 20 (`SEARCH_MAX = 20`, 84) in part order with `Note("Nothing matches that.")` on an empty result (86); `PickedField` (168-208) only fills the text box, and only if the person has not typed since the tap (198-203).
- **C-8 — passed.** `FieldFromPicksTest.picksAreWrittenIntoOneOrTwoSentences`, `withoutAModelTheJoinedTextStandsIn`, `fencedRepliesAreUnwrapped`, `noPicksGivesAnEmptyString`, `unknownFieldGivesAnEmptyString` and `oldReleasesStillLoad` pass; `writeFromPicks` (FieldFromPicks.kt:30-58) sends at most 12 picks in part order (6, 34-37), falls back to `OptionFit.text(file, ids)` (39) and caps the reply at 400 characters (9, 52).
- **C-9 — passed.** `SuggestContextTest.suggestFieldSendsTheDraftAndTakesSixOptions`, `sixIdeasComeBackDifferentFromTheSeedsAndShown` and `seedsSpreadAcrossPartsAndRespectTheFilter` pass; `suggestField` (SuggestContext.kt:144-181) returns at most six (173), and `seedOptions` (184-207) spreads 12 seeds across parts through `OptionFit.fitting`.
- **C-10 — passed.** `badJsonGivesNothingNeverAnErrorStringInAField` and `aCapReachedIsThrownNotSwallowed` pass; `suggestField` and `fillRest` return an empty list/map on any ordinary failure and rethrow `CapReachedException` (176-179, 242-245); `writeFromPicks` falls back to the joined text (53-57).
- **C-11 — passed.** `TagsTest.repoTagsLoadAndAreConsistent` and `GroundworkTest.tagVocabularyHangsTogether` pass; `behaviour/settings/tags.json` holds 470 tags and the fixture `core/src/test/resources/fixtures/tag-labels.txt` matches them, no tag label was removed, and no banned word was found in the tag prompts.

### D. How they look

- **D-1 — passed.** `AppearanceSheetTest.typedTextStandsAlone`, `picksFillInWhenThereIsNoText`, `pickPhrasesAlreadyInTheTextAreNotRepeated`, `emptyFallsBackToThePlainLine`, `namesNeverAppear` and `theLineIsCappedAtThreeHundredCharactersAtAWord` pass; `AppearanceSheet.line` (AppearanceSheet.kt:13-33) joins typed text then picks, returns `FALLBACK` ("An ordinary-looking adult.") when empty, and never returns more than `MAX_CHARS` (300).
- **D-2 — passed.** `FirstRunTest.looksStepSitsBetweenBasicsAndPersonality`, `stepsGoForwardAndBackAndSkipPhoneSetupWhenTextingFirstIsOff` and `leavingAndComingBackResumesTheSameStepWithWhatWasTyped` pass; `STEP_LOOKS = 3`, `CHARACTER_STEPS = 5` (FirstRun.kt:13, 19).
- **D-3 — passed.** `FirstRunScreen.LooksStep` (218-232) is "How they look", "2 of 5", with the note, `SuggestField("How they look", …)`, the appearance picker with "Write it from my picks", and `TextButton("Skip for now")` that advances without filling anything (230); the `when (state.step)` chain is at 96-113.
- **D-4 — passed.** `WhoTheyAreScreen` saves through `saveCardAndRoutine` (119, 133) and its "How they look" section is at 263-267; `WhoTheyAreSaveTest` and `FieldHistoryTest` pass.
- **D-5 — passed.** `PictureMoments.promptFor` (PictureMoments.kt:98-102), `ProfilePictures.prompt` (ProfilePictures.kt:17-18) and `CompanionImages.buildPrompt` (CompanionImages.kt:168-195, the `HOW THEY LOOK` header at 174) all start from the sheet; `CompanionImagesTest.promptUsesTheDescriptionsAndOnlyTheAllowedCardFields` and `ProfilePicturesTest.thePromptIsLooksSceneStyleInThatOrder` pass.
- **D-6 — passed.** `FinishTest` and `FirstRunTest.anExistingCompanionIsNeverBuiltAgainInFirstRun` pass; `FirstRun.finish` is only reachable from the last character step, and a skipped look step leaves `appearance` empty, which `AppearanceSheet` handles with its fallback.

### E. Pictures: cost, limits and what leaves the phone

- **E-1 — passed.** `behaviour/settings/models.json` ships `"images": { "enabled": false, … }` (line 413); `PictureSettings.config` reads `settings.imagesEnabled ?: base.enabled` (PictureSettings.kt:16); `PictureSettingsTest.theSwitchIsTheOnlyThingThatTurnsPicturesOn` passes.
- **E-2 — passed.** `ImageMaker.make` (ImageGen.kt:164-169) calls `listedPrice` before `generate` for every take, and skips a take whose price can't be read or is over the limit; `git grep -n "generateImage" -- core/src/main app/src/main` shows only the `Engine.imageMaker` thunk (Engine.kt:116), the client (OpenRouter.kt:294, 682) and `Router.generateImage` (674).
- **E-3 — passed.** `ImageGenConfig.maxUsdPerImage` defaults to 0.05 and `models.json` holds 0.05; `PictureSettings.config` takes `minOf(base, asked.coerceAtLeast(0.005))` (PictureSettings.kt:14-15), so the phone can only lower it; `PictureSettingsTest.thePerImageLimitCanOnlyGoDown` passes, and the Settings field clamps to `coerceIn(0.005, 0.05)` (SettingsPages.kt:92). No path can raise it.
- **E-4 — passed.** The stop block is `ImageGen.kt:181-187`; `KEY_STOP = "image.stop"` (223) is a store key, so it survives a restart; `resume()` (129) is the only clearer other than wiping the chat (`Data.wipe(CHAT)` deletes the `image.` prefix, Data.kt:151 — wiping your data resets the stop too, as the checklist's E-11 expects). `anImageOverTheLimitStopsEverythingWithANotice` and `aCostNobodyCanConfirmCountsAsOver` pass.
- **E-5 — passed, with finding E-2 noted.** The body at `OpenRouter.kt:303-315` matches the table field by field: `model`, `prompt`, `n: 1`, `response_format: "b64_json"`, `resolution`/`quality` from the config, `images` at most 4 (`references.take(4)`, 310), `provider { data_collection: "deny", max_price { image: <limit> } }` (311-314), and no `provider.zdr`; headers are `Authorization: Bearer`, `X-Title: Companion` (318-319). `theImagesCallAsksForBytesAndCarriesTheLimitWithoutZdr` passes. `zdr` is absent only here; chat (118) and embeddings (184) always send `zdr: true`.
- **E-6 — passed.** `ImagePrompt.build` (ImageGen.kt:37-41), `PictureMoments.promptFor` (98-102) and `ProfilePictures.prompt` (ProfilePictures.kt:17-18) carry the appearance sheet, a scene and the style line only; `thePromptCarriesLooksAndASceneOnly` passes ("secret" from `work`/`personality` never appears) and names become "the person"; `everyNameOnThePeopleListIsRemoved` passes. No chat text, memory, person's photo or anything about a minor reaches the body.
- **E-7 — passed.** `ImageSanitiser.ageOf` / `clean` (ImageGen.kt:69-90) refuse an age under 18 or unreadable before any call (77) and the 37-entry `REFUSE` list (54-60) blocks minor-related and sexual wording; `theSanitiserKeepsPicturesAdultAndPlain` and `anUnderageRefusalPassesThrough` pass.
- **E-8 — passed.** The take loop (ImageGen.kt:164-189) returns straight after setting `KEY_STOP` (185-187), so a first take over the limit stops the second before it is paid for; `everyPictureComesAsTwoTakesOneFromEachModel` passes.
- **E-9 — passed.** `allowanceToday` (138-144) draws 2..4 from `Random(day)` so it is stable all day; `maySendUnasked` (149) requires pictures on, no stop, and the allowance left; `Outreach.pictureSlotsLeft` / `capPictures` (Outreach.kt:505-520) drop picture ideas entirely when pictures are off, stopped or the allowance is spent; `theAllowanceIsTwoToFourAndAskedPicturesDontUseIt`, `pictureIdeasAreCappedByTheDailyAllowance` and `offMeansNothingIsPlannedOrSent` pass.
- **E-10 — passed.** `countKey` (ImageGen.kt:198) keeps separate `image.asked.` and `image.sent.` keys per day; `count` (193-196) adds one per picture with at least one take; asked pictures use `asked = true` (`ExchangeScheduler.kt:121`), outreach `asked = false` (`Outreach.kt:667`), and the profile set `counted = false` (`PicturesScreen.kt:134`, `ImageGen.kt:158-159`, 185, 189), so it moves neither counter; `decideAsksAfterTheTenth` passes.
- **E-11 — passed.** The counters are store keys embedding `clock.startOfToday()` (198), so they survive a restart and a new day gives fresh keys; `git grep -n "image\."` shows the only bulk clearer is `Data.wipe`'s `image.` prefix (Data.kt:151).
- **E-12 — passed.** Asked picture traced end to end: `Engine.exchange()` read → `image.request` (Engine.kt:601) → `ExchangeScheduler.askedPicture` (102-121) → `PictureMoments.make("chat_<replyId>", sceneFor(now, liveState.activity), asked = true)` → `ImageSanitiser.clean(ImagePrompt.build(sheet, scene), age, names)` → `ImageMaker.make(prompt, [], asked = true)` → `listedPrice` → `Router.generateImage` (OpenRouter.kt:674) → `OpenRouterClient.generateImage` (294). Final body: `model` (take's model), `prompt` (sanitised), `n: 1`, `response_format: "b64_json"`, `resolution: "1K"`, `quality: "low"`, `provider: {"data_collection":"deny","max_price":{"image":0.05}}`; no `images` field (references are `emptyList()`), no `zdr`. Nothing else is attached.
- **E-13 — passed.** Outreach picture traced: `Outreach.plan` → `capPictures` (Outreach.kt:291) → `deliverPicture` (663-689) → `pictureMoments.make("outreach_<openingId>", sceneFor(now, liveState.activity), asked = false)` → the same body, no references. The caption is the opening's first bubble (675), the scene comes from life only (666, after S1), and the count goes to `image.sent.`; `aPictureOpeningSendsAPictureBubble` and `aPictureOpeningWithNoTakesIsDroppedNotSent` pass.
- **E-14 — passed, with finding E-1 noted.** Profile set traced: `PicturesScreen.makeThem` (111-207) → `ProfilePictures.prompt(sheet, scene, age, names)` → `maker.make(promptText, references, asked = true, counted = false)` (134) → the same body. For picture 1 `references` is empty; for 2-4 it is the kept main portrait only (131-133, 191), sent as `data:image/jpeg;base64,` (the unreadable-file case is E-1). Each of the four scenes makes one picture with two takes; one take is kept and the other deleted (180-189); neither daily counter moves.
- **E-15 — passed.** Worst day, from the code: `perDayMax = 4` unasked pictures (`ImageGen.kt:24`, `models.json`), `askAfterPerDay = 10` asked pictures before the question (28), `takes = 2` (26), `maxUsdPerImage = 0.05` (21, `models.json`), plus the 4-picture profile set (`ProfilePictures.SCENES`, 4). That is 4 + 10 + 4 = **18 pictures × 2 takes = 36 images × at most $0.05 = at most $1.80** in images in a day. Each take is refused above $0.05 (hard stop, 167-169 and 181-187), and every picture call is charged against the daily cap at `cfg.maxUsdPerImage` or its actual cost (`Router.generateImage`, OpenRouter.kt:674-690), so the real bound is the daily cap (`dailyCapUsd` 0.5 in `models.json`; the person can raise it in Settings, up to $50 at ModelPages.kt:89), not the $1.80. After the tenth asked picture each further one needs a fresh yes to the question, which can take the count past ten but never past the cap. No path can exceed the per-image $0.05 or the day's cap.

### F. Pictures in the chat and in outreach

- **F-1 — passed.** R1 works: `PictureMoments.keep` (PictureMoments.kt:133-146) saves the link with `PictureTakes.saveKept` before clearing the takes record (143-144), and `PictureBubbleContent` (ChatScreen.kt:703-750) reads it back from the store when the takes record is gone (line 709). `aKeptPictureStaysLinkedToItsMessage`, `deletingTheMessageLeavesNothingDangling` and `CompanionImagesTest.removingAPictureClearsAnyChatLinkToIt` pass; an unreadable kept file shows `PictureMoments.REMOVED` (721-723).
- **F-2 — passed, with finding F-3 noted.** `theFivePictureOutcomesGiveTheRightLine` and `aFailedMakeLeavesANoticeAndNoPictureMessage` pass; the line is appended in `Engine.exchange()` only when `!decision.crisis` and `replyLine` is non-null (734-745), and a failed make adds one `KIND_NOTICE` message and no `KIND_PICTURE` (ExchangeScheduler.kt:129-134). The stale-marker case (a picture after a failed exchange) is finding F-3.
- **F-3 — passed.** R3 works: `askedPicture` reads a pending ask whether or not `image.request` is set (ExchangeScheduler.kt:101-104); `answerTo` normalises case, punctuation and extra words and sorts YES/NO/OTHER (PictureMoments.kt:28-38), NO is checked before YES (35-36); `decide` makes only on YES when an ask is pending (41-46); `pendingAskToday` clears an ask from another day (49-54). `pendingAskAnswersAreSortedThreeWays`, `aClearYesMakesAndEverythingElseClearsTheAsk`, `pendingAskMakesOnAnythingButARefusal` and `aPendingAskEndsAtTheEndOfTheDay` pass.
- **F-4 — passed, with findings F-1 and F-2 noted.** Deleting or rewinding a picture message takes its unkept files and records with it and leaves a kept file alone: `Engine.retry`'s discard loop calls `PictureTakes.dropMessage` (Engine.kt:390-392), `Data.wipe(CHAT)` drops every takes record and deletes the files unless they are in the ten (Data.kt:143-152), and `dropMessage` keeps the file named by the kept link (PictureTakes.kt:42-47). Picture bubbles cannot be deleted from the UI (the expander's note 3). The Retry and crisis paths are F-1 and F-2.
- **F-5 — passed.** `Backup.write` zips the database and every `images/` file (Backup.kt:36-46) and `restore` swaps both together under rollback (69-101), so every `picture_kept.` value lands beside its file; a file missing for any reason shows `PictureMoments.REMOVED` rather than a broken image (ChatScreen.kt:721-723).
- **F-6 — finding F-1 (High).** Retry does not stop a second picture; see F-1.
- **F-7 — finding F-2 (High).** `askedPicture` has no crisis guard; see F-2. `s8_crisisNeverHelplineAlone` and `retryIsRefusedAcrossACrisis` themselves pass.
- **F-8 — passed.** `OutreachTest.pictureIdeasAreCappedByTheDailyAllowance`, `aPictureOpeningSendsAPictureBubble`, `aPictureOpeningWithNoTakesIsDroppedNotSent` and `offMeansNothingIsPlannedOrSent` pass; a dropped picture opening goes through `drop` and sends nothing at all (Outreach.kt:618-621).
- **F-9 — passed.** The chat's stop card (ChatScreen.kt:312-321) and Settings > Pictures (SettingsPages.kt:65-75) both show `ImageMaker.stopNotice()` and a "Turn back on" control calling `maker.resume()`, with "Picture making is back on." shown after (SettingsPages.kt:71).
- **F-10 — passed.** A `KIND_PICTURE` message gets no react, edit, delete, retry or heart: `MessageSheet` hides the reaction row and returns an empty action list for a picture (ChatSheets.kt:90-92, 103, 128); long-press and double-tap-heart both return early for a picture (ChatScreen.kt:375, 234); `Message.KIND_PICTURE` is not in `canEditOrDelete` (Model.kt:29-31).
- **F-11 — passed, with finding F-4 noted.** The seven picture suites run green in the full run (`PictureMomentsTest`, `OutreachTest`, `RetryTest`, `ChatEngineTest`, `PictureTakesTest`, `PictureSettingsTest`, `ProfilePicturesTest`). Every R1–R3 rule has its test; the missing seam (Retry and crisis with pictures) is F-4.

### G. The model pool

- **G-1 — passed.** Every chat request forces `zdr: true` and `data_collection: "deny"` whatever the behaviour says (OpenRouter.kt:116-119), and so does the embedding call (183-186); `SafetyFloor.provider` clamps the behaviour's policy. `s2_zeroRetentionOnTheWireEvenIfBehaviourSaysOtherwise`, `s5_releaseThatTurnsOffZeroRetentionIsRefused` and `poolCallsCarryThePriceCeilingAndZeroRetention` pass.
- **G-2 — passed.** `models.json` `pool.maxInputUsdPerM` is 0.15 and `maxOutputUsdPerM` is 0.6; `PoolKeeper.check` refuses a model whose serving endpoints are all above the ceiling (ModelPool.kt:174-180), and `PoolPick.order` only picks from healthy candidates, with the ceiling sent as `max_price` (OpenRouter.kt:609). No pricier model can be admitted.
- **G-3 — passed.** `orderTakesThreeNeverVisionOnlyAndSkipsBlocked`, `visionJobsOnlyGetModelsThatSee`, `poolModelsComeFirstThenTheJobsOwnAsLastResort`, `withoutThePoolThePlanIsTheJobsOwnChain` and `aPinnedModelOrTheUsersOwnTurnsSkipThePool` pass; `Router.plan` (OpenRouter.kt:479-501) puts up to three pool tries first, then the job's own model and fallbacks; `excludeJobs = ["embed"]` (ModelPool.kt:44, `models.json`).
- **G-4 — passed.** `keeperChecksEveryModelOnceADay` and `refreshIfDueNeverThrows` (the checklist calls it `refreshPoolIfDueNeverThrows`) pass; `PoolKeeper.refresh` writes `pool.last_check` after the loop (ModelPool.kt:158) and `due()` needs `recheckHours` since then (142-145); `git grep -n "refreshPoolIfDue"` shows the only production caller is `NightlyWorker` (`app/.../MemoryScheduler.kt:74`).
- **G-5 — passed.** `modelsFoundOutAreLeftOutAndTheOrderRotates` and `aCapOrKeyProblemDoesNotCountAgainstAModel` pass; a failed model is stored with `ok = false` and left out by `PoolPick.order` (98); a cap, 401 or 402 problem keeps the previous state (ModelPool.kt:187-192). The probe is one tiny chat under the ceiling (`Router.poolKeeper`, OpenRouter.kt:518-521) using `CHECK_MESSAGES` and `CHECK_TOKENS`.
- **G-6 — passed.** `disabledOrEmptyPoolAppliesToNothing`, `repoPoolIsOnAndCoversTheReplyJob` and `withoutThePoolThePlanIsTheJobsOwnChain` pass; `ModelPool.appliesTo` requires `enabled`, models and the job not excluded (ModelPool.kt:53).
- **G-7 — passed.** `PoolStatusScreen` (ModelPages.kt:379-438) shows each model's state, provider, prices and check time, its only action is "Check now" calling `keeper.refresh(force = true)` (395), and it changes nothing else; `Screens.POOL_STATUS` is reached from the "Model pool" row under Advanced (ModelPages.kt:128-130, Root.kt:180, 187).
- **G-8 — passed.** `PoolTest` and `OpenRouterAuditTest` are green, including `concurrentAdmissionCountsReservationsAndThenActualCost`, `failedCostWriteStillCountsActualChargeForToday`, `failedRequestReleasesReservation`, `malformedChoicesAndMessagesRaiseLlmException` and `malformedEmbeddingValuesRaiseLlmException`.

### H. Behaviour files and version

- **H-1 — passed.** `behaviour/VERSION` reads 23 and `behaviour/MIN_APP_BUILD` reads 149; `BehaviourVersionPinnedTest.behaviourVersionStaysPinnedUntilRelease` passes; no commit under audit touched either file.
- **H-2 — passed.** `Behaviour.PROMPTS` (Behaviour.kt:148-157) holds **38** names (the checklist says 37); all 38 have a file under `behaviour/prompts/`, plus the one optional prompt, 39 files in all; `GroundworkTest.everyPromptIsFullyFilled` passes.
- **H-3 — passed.** Every placeholder in every file was extracted (`{{name}}`, `{{user}}`, …) and compared with the table: all 39 files match it exactly — e.g. `compose_system` has `card, name, never_do, never_words, register, relationship, user, voice`; `compose_situation` has the 16 the table lists; `outreach_write` has `finds, name, openings, samples, transcript, user`; `summary_system` has `name, period, user`; `climate_system`, `festivals_system`, `festival_check_system`, `honesty_retry`, `tag_suggest_system`, `companion_image_read_system` and `image_prompt_system` have none. `everyPromptIsFullyFilled` confirms none is left unfilled for a full card.
- **H-4 — passed.** `Behaviour.OPTIONAL_PROMPTS` holds `field_from_picks_system` with the built-in text (Behaviour.kt:160-161) and `load` falls back to it (165-166); `field_from_picks_system` is not in `PROMPTS`; `FieldFromPicksTest.oldReleasesStillLoad` passes.
- **H-5 — passed.** `models.json` holds 37 jobs and every one has a `fallback` (checked by script); `EvolutionTest.behaviourHasEvolution`, `OutreachTest.behaviourHasOutreach` and `ScoutTest` pass.
- **H-6 — passed.** The `images` block is `"enabled": false` (models.json:413) with `maxUsdPerImage` 0.05, and the `pool` block matches G-2 (0.15 / 0.6).
- **H-7 — passed, with the release condition stated.** What an older app build would do with round 2's behaviour files, worked out from `Behaviour.load` (Behaviour.kt:164-190), `BehaviourSync.check` / `validate` (Sync.kt:143-216) and `ServerBehaviourSource` (UpdateServer.kt:99-138), and from the git tags:
  - `Behaviour.load` reads only its own `PROMPTS` list and ignores unknown JSON keys, so an older build never reads the round 2 prompt files (`field_from_picks_system`, `field_suggest_system`, `fill_rest_system`, `people_suggest_system`, `storyline_suggest_system`), the `options_*.json` files, the new jobs, or the `pool` and `images` blocks.
  - The files it does read have changed in one way it cannot fill: `compose_system.txt` dropped `{{never_extra}}` and gained `{{never_words}}` and `{{never_do}}`. The placeholder check in `BehaviourSync.validate` (Sync.kt:210-214) that would refuse such a release was added in round 2, so an older build does not have it.
  - What stops an older build loading it is `MIN_APP_BUILD`: `check` refuses a release whose `MIN_APP_BUILD` is above the build number (Sync.kt:173-174), and the update server's manifest carries it too (UpdateServer.kt:30, 120). `behaviour/MIN_APP_BUILD` is 149, every `build-*` tag merged into `origin/main` is at most `build-100`, and the tags from 149 upward are round 2 builds that bundle VERSION 23 and already fill `never_words` by themselves — so no pre-round-2 build can take `behaviour-v23` today. (The tag `behaviour-v23` does exist on `origin`, from commit `036fef6`.)
  - An unknown idea kind would do no harm anyway: the old `Outreach.parseIdea` takes any `kind` string and an old build would only ever get `picture` ideas if the new `outreach_plan_system.txt` were loaded, which is the case excluded above.
  - **Before release the owner must raise `behaviour/VERSION` to 24 and set `behaviour/MIN_APP_BUILD` to the round 2 release build (part C1).** Until then VERSION stays 23, as the rules require.
- **H-8 — passed.** `BehaviourSync.check` uses a downloaded release only when it is newer than the bundled one and its `MIN_APP_BUILD` allows this build (Sync.kt:163-174), validates it (175, 197-216) and puts the last good one back after repeated failures (218-242); `FinishTest`'s sync tests pass, including `syncRollsBackAfterRepeatedFailures`; the three `UpdateServerTest` failures on Windows are the expected ones.
- **H-9 — passed.** `UpdateSignature.ALLOWED_PATH` (UpdateServer.kt:59) admits `VERSION`, `MIN_APP_BUILD`, `prompts/[a-z0-9_]+\.txt` and `settings/[a-z0-9_]+\.json` only, so `settings/options_*.json` fits and nothing else does; `OptionCatalogTest.everyRepoCatalogueLoadsAndPassesTheValidator` passes.
- **H-10 — passed.** `BehaviourVersionPinnedTest`, `GroundworkTest` and `AcceptanceTest` are green, including `bundledBehaviourPassesItsOwnChecks`.

### I. Crisis handling unchanged

- **I-1 — passed.** `git diff origin/main -- core/src/main/kotlin/com/companionapp/core/SafetyFloor.kt core/src/main/kotlin/com/companionapp/core/Guardrails.kt` prints nothing (exit 0): both files are byte for byte `main`'s.
- **I-2 — passed.** `git diff origin/main -- core/src/main/kotlin/com/companionapp/core/Engine.kt` was read through. Every crisis line is unchanged in wording and behaviour: the crisis branch at 607-609, the `crisis` prompt line in the `extra` builder (711-712), `composed.copy(react = null, replyTo = null)` (765) and the crisis bubble rules (807-814). The lines round 2 added near them are all guarded by `!decision.crisis` or `replay` (the R2 picture line at 734, the retry note at 727-732, the length pass at 788).
- **I-3 — passed.** `canChangeMessage` (Engine.kt:261-262) and `Message.canEditOrDelete` (Model.kt:29-31) refuse a crisis message; `retryPlan` returns null for a crisis (340-358); `MessageSheet` hides the reaction row for a crisis message (ChatSheets.kt:90, 103) and the app's `retryPlan` check removes Retry (ChatScreen.kt:501); `retryIsRefusedAcrossACrisis` and `ChatEngineTest` pass. No path offers react, edit, delete, retry or a picture on a `KIND_CRISIS` message.
- **I-4 — passed.** `AcceptanceTest` and `SimulationHarnessTest` are green, including `s8_crisisNeverHelplineAlone`, `s8_manipulativeGoodbyesAreStripped` and `s8_guardrailsHaveACompiledFloor`.
- **I-5 — passed.** `Behaviour.load` still clamps `provider`, `voice` and `guardrails` through `SafetyFloor` (Behaviour.kt:173-176); `s5_unreadableSafetyFileIsRefused` and `s5_releaseThatTurnsOffZeroRetentionIsRefused` pass.
- **I-6 — passed.** `AcceptanceTest.emptyRepliesFallBackAndMandatoryReasoningGetsLowEffort` passes and the honesty branch of `Engine.exchange()` (801-806; 785-790 in the checklist's numbering) is unchanged from `main`.

### J. Settings and screens in their places

- **J-1 — passed.** `UserSettings.imagesEnabled` and `imagesMaxUsdPerImage` (UserSettings.kt:75-77) have exactly one UI place, Settings > Pictures (`SettingsPages.kt:76-78` and `89-94`, inside `PictureSettingsScreen`), and one writer, `choices.saveSettings`; `git grep -n "imagesEnabled\|imagesMaxUsdPerImage" -- app/` returns only those two lines. No second toggler.
- **J-2 — passed.** `PictureSettings.config` applies both overrides with the limit only going down (PictureSettings.kt:13-17); `PictureSettingsTest`'s three tests (plus `theSetCostEstimateUsesTakesPricesAndTheLimit` and `summarySaysOffOrOnWithTodaysNumbers`) pass.
- **J-3 — passed.** `SettingsScreen` lists exactly Chat, Messages they start, Looking things up, Pictures, Models and spending, Your data, Developer (lines 92-102), Developer last; `SettingsText.pictures` (SettingsText.kt:27-28) reads "Off" or "On · N pictures today · $X" (the checklist's wording says "N today"; the actual text is "N pictures today").
- **J-4 — passed.** By script: `Screens` has 45 constants and the `when` in `Root.kt` has 44 branches (the 45th, `CHAT`, is the `else`), there is no constant without a branch, no branch without a constant, and every `Screens.…` named anywhere in `Root.kt` is a defined constant. `PICTURE_SETTINGS` is reached from the Settings "Pictures" row (Root.kt:165), `POOL_STATUS` from Models and spending's "Model pool" row (Root.kt:180), and first run's `STEP_LOOKS` sits in the chain at `FirstRunScreen.kt:102`.
- **J-5 — passed.** Back pops exactly one route (`Root.kt:129`, `BackHandler` at 138), and every screen's `onBack` is `{ pop() }`; no screen is skipped. Drafting screens guard unsaved text (`Common.kt:313` asks before discarding), and first run's draft resumes through `FirstRun.resumeStep` (FirstRun.kt:43-48), pinned by `FirstRunTest.leavingAndComingBackResumesTheSameStepWithWhatWasTyped`.
- **J-6 — passed.** Every part-B string in `SettingsPages.kt`, `PicturesScreen.kt`, `ModelPages.kt`, `OptionPicker.kt` and `Common.kt` was read, plus the R2/S6 strings: no exclamation mark in any of them (the only `!` matches by script are regex lookaheads in `ImageGen.kt`), spellings are British ("behaviour", "couldn't", "neighbourhood"), and labels are short. R2's lines are plain ("No picture will follow: picture making is off. Don't promise one.").
- **J-7 — passed.** `SettingsTextTest` and `PictureSettingsTest` both pass.

### K. Round 1 still holds

- **K-1 — passed.** `AuditFixesTest` (4), `AuditFixesRegressionTest` (5), `AuditRegressionTest` (8), `LifeAuditTest` (3) and `OpenRouterAuditTest` (5) are all green in the full run — 25 tests, 0 failures.
- **K-2 — passed.** The round 1 findings (`origin/main:docs/review/audit-2026-12/findings.md`) carry no Critical items; its High items are pinned by the tests above and by `ScoutPrivacyTest.lowercaseNameInMemoryBlocksGeneratedQueriesRegardlessOfCase`, `CardMigrationTest.anUnreadableCardIsNeverOverwrittenWithABlankOne`, `EditGuardTest`, `RetryTest`, `RetryNewMessageTest` and `AuditRegressionTest`, all of which pass. Spot checks in the code: Scout's never-search blocking is still in `Scout.kt`; the blank-companion guard is `Engine.saveCharacter` (Engine.kt:165) with `decodeCard` (156) and `storedCardUnreadable()` (209); the retry double-count fix is the `replay` / `counted` split at Engine.kt:577-583; the cap retry is `deferCappedExchange` (`cappedExchangeRetriesTheSameMessageAtLocalMidnight`); the per-field undo is `CardPatch.restore`. No round 1 fix has been undone.
- **K-3 — passed.** `CardMigrationTest`, `EditGuardTest` and `GroundworkTest` pass, including `anUnreadableCardIsNeverOverwrittenWithABlankOne`, `startupMoveIsCompleteAndRunsOnce` and `handSetValuesAreNeverOverwritten`.
- **K-4 — passed.** `RetryTest.retryingTheMiddleBubbleRewindsTheWholeReplyAndCountsNothingTwice` and `theNoteIsNotTaughtWhenUntickedAndItsOwnReactionsGo` pass.
- **K-5 — passed.** `AuditRegressionTest.cappedExchangeRetriesTheSameMessageAtLocalMidnight`, `malformedCurationLeavesTheNightUnfinishedAndDefersRetry`, `failedPlanSaveRestoresStoryAndCastBeforeRetry`, `captureCursorCannotPassAnUndeliveredLowerId`, `cancelledRevocationCheckIsNotTreatedAsAnEmptyList`, `modelOperationListMustBeExplicitAndValid`, `simulationMaintenanceLetsTheCapReachTheBudgetHandler` and `malformedOutreachDraftDoesNotCommitThreadUpdates` all pass.
- **K-6 — passed.** `OpenRouterAuditTest.concurrentAdmissionCountsReservationsAndThenActualCost`, `failedCostWriteStillCountsActualChargeForToday` and `malformedChoicesAndMessagesRaiseLlmException` (with `malformedEmbeddingValuesRaiseLlmException` and `failedRequestReleasesReservation`) pass.
- **K-7 — passed.** `LifeAuditTest.awakeHoursStopAtBedtimeAcrossMidnight`, `rainCannotLowerHighBelowLow` and `priorDayRainUsesItsOwnMonthsClimate` pass.

### L. Overall app health

- **L-1 — passed.** `gradlew.bat :core:test --max-workers=1`: 550 tests, 546 passed, 3 failed (the three Windows-only `UpdateServerTest` cases), 1 skipped (`LiveProbeTest`, needs a real key). No other failure.
- **L-2 — passed.** `gradlew.bat -PwithApp=true :app:assembleDebug` — `BUILD SUCCESSFUL in 2m 14s`; and CI run 182 for `42be868` says `result: success`.
- **L-3 — passed.** `ExchangeScheduler` (app/.../ExchangeScheduler.kt) uses unique WorkManager work with `REPLACE` for the wait, a separate coroutine for the run that a later `schedule()` does not cancel (41-45), and the engine's `mutex.withLock` in `runDueExchange` and `retry` (Engine.kt:530, 376) keeps two exchanges from overlapping; `ChatEngineTest`'s scheduling tests pass.
- **L-4 — passed.** `MemoryScheduler` (MemoryScheduler.kt:20-45, 54-91) schedules capture once at `captureDueAt` and the nightly pass once at `nightlyDueAt`, and `CaptureWorker` reschedules either way (57-61); `NightlyWorker` writes `memory.last_nightly` and reschedules (75-86); `malformedCurationLeavesTheNightUnfinishedAndDefersRetry` and the `MemoryTest` suite pass.
- **L-5 — passed.** `OutreachTest`, `UsualHoursTest` and `LifeTest` pass, including `quietHoursHoldOrDrop` and `afterThePhoneWasOffOnlyOneCatchUp`.
- **L-6 — passed.** `NoticesTest` passes: a failed reply and a raised cap each get their own notice (`FAILED_REPLY`, `CAP_REACHED`) with the right action; the key-check messages are plain (area A).
- **L-7 — passed.** `StoreTransactionTest` passes: writes inside `store.transaction` are atomic and no partial save survives a failure.
- **L-8 — passed.** `PictureMoments.tidyOldTakes` (PictureMoments.kt:151-172) keeps the first take of a chat picture older than seven days and deletes the rest, wired into `NightlyWorker` (MemoryScheduler.kt:85); a full ten keeps nothing and deletes every take (`aFullTenStillLeavesNothingDangling`); `CompanionImagesTest.stopsAtTenWithoutStoringTheExtraImage` passes.
- **L-9 — passed.** `git ls-files` lists 316 tracked files; the only name matching a "don't track this" pattern is `gradle/wrapper/gradle-wrapper.jar`, which is the Gradle wrapper and is expected. No build output, IDE folder, keystore, APK or generated picture is tracked.
- **L-10 — passed.** `git grep -inE "api[_-]?key\s*=|BEGIN [A-Z ]*PRIVATE KEY|sk-or-v1|password\s*[:=]"` finds only environment-variable references in `.github/scripts/sign.sh` and `.github/workflows/build.yml`, the test placeholder `sk-or-v1-abc` in `PoolTest.kt:217`, and a redaction regex in `scripts/review/orcall.py:54`. No key, token or password is in any file. `git diff origin/main -- app/src/main/assets/update-keys/ .github/` is empty.

---

## Notes from the auditor

- **What the owner must set before release:** `behaviour/VERSION` to 24 and `behaviour/MIN_APP_BUILD` to the round 2 release build (H-7). Both were left alone during the audit, as the rules require.
- **Two small deviations from the checklist's own wording, not bugs:** `Behaviour.PROMPTS` holds 38 names (not 37), and the Settings summary reads "On · N pictures today · $X" (the checklist wrote "N today").
- **The `image.request` marker is the common thread in F-1, F-2 and F-3:** it is written as soon as a read flags a picture (Engine.kt:601), before the exchange knows whether it is a crisis, whether it is a replay, or whether it will succeed, and it is only ever cleared by `askedPicture`. One change — clearing it at the start of `exchange()` and setting it only for a committed, non-crisis, non-replay exchange — would close all three.
- **No Critical finding.** The hard stop, the $0.05 listed-price gate, zero retention on every chat and embedding call, the crisis files and the placeholder gate for behaviour releases all hold.

**Stopped at STOP 2 (18 December 2026). Phase 3 followed: the owner named all eight findings and all eight are fixed in the eight commits listed at the top and under each finding. Stopped at STOP 3.**
