# Round 5 · integration checkpoint

## Resume here

**Wave 4 / B17 offline candidate verified · 31 Dec 2026** · All code waves (**B08.2** `68d95bb`, **B08.1+B06+B11.2/3** `fce8339`, **B15.3** `49263b9`, **B16.2/3** `e33e799`, **Wave 3A B07+B08.3–4+B09+B10** `35bb9d3`, **Wave 3B B12+B13+B14** `3493e7e`) are committed locally on `work/round-5-integration`.
- **Full offline `:core:test`**: **1,454 passed, 0 failed, 1 skipped** (1,455 total: 1,450/1,455 in sandbox run; aligned 2 stale cost-error assertions in `DecisionTimeoutTest` and `ExperienceJourneyTest` with `SpendLedger.FAILED`, passed offline; `UpdateServerTest` 3/3 passed offline outside sandbox where Git Bash `msys-2.0` can execute `make_update_key.sh`).
- **Offline Android builds**: `:app:assembleDebug` (`app-debug.apk`, 43.5 MB) and `:app:assembleRelease` (`app-release-unsigned.apk`, 28.6 MB) both **`BUILD SUCCESSFUL`** (after clearing a stale `app/build/kotlin/compileReleaseKotlin` cache).
- **Offline `:app:lintRelease`**: 0 real code errors; 13 pre-existing Compose BOM 2024.12.01 `ProduceStateDoesNotAssignValue` false positives (each lambda assigns `value = ...`) and 25 warnings (report at `app/build/reports/lint-results-release.html`).
- **Remaining B17 checks (emulator/hardware-only)**: S00–S17 UI walkthrough and installed guide destinations on emulator, owner journeys A & B on clean/upgraded installs, benchmark measurements, physical phone notification/reboot/battery checks, and deferred TalkBack.

**Wave 3B verified & committed · 31 Dec 2026** · Fixed **B12.1**, **B12.4**, **B12.5**, and **B13.3/B14.4** (committed at `3493e7e`). Verified offline: 127/127 core tests passed across 8 suites (0 failures, 0 skips) and `:app:compileDebugKotlin` succeeded with 0 errors.

**Wave 3A verified & committed · 31 Dec 2026** · Fixed **B07** (`People.kt`, `LifeScreen.kt`, `HomesScreen.kt`, `ClosenessScreen.kt`), **B08.3–4** (`VisitsScreen.kt`, `WeekEditor.kt`, `LifeScreen.kt`, `ScreenForms.kt`), **B09** (`TagEffects.kt`, `TagText.kt`, `HowTheyTextScreen.kt`, `Engine.kt`, `Evolution.kt`), and **B10** (`Recall.kt`) (committed at `35bb9d3`). Verified offline: 101/101 core tests passed across 10 suites (0 failures, 0 skips) and `:app:compileDebugKotlin` succeeded with 0 errors.

**Batch 2B verified & committed · 31 Dec 2026** · Fixed **B16.2** explicit 3-way import identity decision (`Evolution.ImportMode` / `previewImportDiff`, `DataScreen.kt` Update / Start fresh / Cancel with backup offer, `Backup.kt` full fresh-start isolation and duplicate-ID checks) and **B16.3** restore/archive integrity (`RestoreRecovery.kt` durable `markRestored` + `peekRestored`/`clearRestored`, `CompanionApp.kt` clearing only after startup boundary finalization, `Engine.unresolvedWork()` pending-work expansion, `Backup.kt` `ZipFile` EOCD/Central Directory verification and `storeClosed` catch guard) (committed at `e33e799`). Verified offline: 68/68 core tests passed across 7 suites (0 failures, 0 skips) and `:app:compileDebugKotlin` succeeded with 0 errors.

**Batch 2A verified & committed · 31 Dec 2026** · Fixed **B15.3 durable picture save recovery across process death** (`Images.kt` atomic `.tmp` + rename and `picture_staging/`, `PictureMoments.kt` `KEY_UNSAVED`/`UnsavedState`/`hasUnavailableChat()` durable staging & recovery without regeneration, `Engine.kt`/`CompanionApp.kt` hooks, `ChatScreen.kt` `UNAVAILABLE` copy hiding local Save button, `Data.kt`/`data-inventory.md` registration) (committed at `49263b9`). Verified offline: 26/26 core tests passed (`DataInventoryTest` 14, `PictureRequestTest` 10, `PictureTakesTest` 2; 0 failures, 0 skips) and `:app:compileDebugKotlin` succeeded with 0 errors.

**Batch 1 verified & committed · 31 Dec 2026** · Fixed **B08.1** post-keep temporary outfit retention (`PicturePrompt.clearAfterRun`, `PicturesScreen.kt` `finally` reset), **B06** disclosure/redaction/key guards (`GrowthScreens.kt`, `OpenRouter.kt`, `Web.kt`, `ModelPool.kt`, `TestingScreen.kt`, `SpendLedger.kt`, `ProviderRoles.kt`), and **B11.2/B11.3** Helper privacy & `HelperReviews` wiring (`Helper.kt`, `ProfileEditSession.kt`, `WhoTheyAreScreen.kt`) (committed at `fce8339`). Verified offline: 122/122 core tests passed across 13 suites (0 failures, 0 skips) and `:app:compileDebugKotlin` succeeded with 0 errors.

**Direct development takeover & B08.2 repair · 31 Dec 2026** · The owner adopted [the proposed personal build amendment](proposed-personal-build-amendment.md) and transferred direct write/test/verify ownership on `work/round-5-integration` (no Crew 2 / DeepSeek Flash dispatch; Helium subagents authorized for development). **B08.2 local interest search is repaired in core** (committed at `68d95bb`): `ProfileSearch.kt` indexes and opens `Kind.INTEREST` via `Interests.of(card)` without altering tags, filters, or `Interests.searchSignal`. All 53 offline core tests passed across 5 suites and offline `:app:compileDebugKotlin` succeeded with 0 errors. B08.2 device/UI checks remain open.

**Conversation handoff · 31 Dec 2026** · The owner requested a context backup only. This conversation added no product decisions, acceptance evidence or Crew 2 authorizations. For the latest recorded B08.2 attempts at `1a6a00a`, see the end of the [morning build log](build-log.md#morning-handoff--31-dec-2026).

Crew execution active

Local Codex alone writes on `work/round-5-integration`. Owner handles GitHub. No remote checks, fetch or push. PRs 29 and 30 stay pinned.

**Crew 2 · GPT-6.2 Astra.** On 31 Dec the owner confirmed the supervisor change was intentional and requested continued work until morning without another permission request. Use the existing 06:00 IST checkpoint for the morning handoff. Follow [the supervisor procedure](crew2.md) and the standing B17 scope and budget. Keep a single local writer and preserve the ban on unattended paid retries.

**Current assignment** · B07.1, shared people, meetings and places. The offline story ID regression passed. Reuse OutingLinksTest for guest correction after reopen, SplitRecoveryTest for interrupted separation and BondReopenTest for bond history. Verify nested visit Cancel, Save and return on the disposable device. RunThree was last left on saved How they text for fictional Mina.

**Verification follow-up · 31 Dec 2026 IST** · The owner replied “Approved.” to the one-time dependency download into this checkout. The ignored `.round5/gradle-user` cache now supports the core check. `b07-residence-structured-reopen` and its correction were rejected for inconsistent fixture assertions. Keep B07.4 open and reuse HomesTest for the existing dated coverage. B07 device acceptance remains open.

**Next device and picture checks** · Neither B07.1 nested-visit worker assignment produced a runnable device check. The final correction failed Python syntax before controls. No device result is recorded. B08.1 review identified that a post-keep stop can retain the temporary outfit in the next preview. Reproduce that outcome with a fictional offline control before routing a repair.

**B08.2 local search blocker** · `InterestLocalSearchReopenTest` is applied locally and remains outside the commit. It compiles and reproduces missing local results for a saved interest excluded from web. Both repair assignments ended after their supervised corrections failed review. Keep existing search and outbound exclusion behavior, repair the local result and then rerun both the baseline regression and B05SearchTest offline. No device or fake-web acceptance is recorded.

**Owner authorization through B17** · “I authorize all remaining Round 5 Crew 2 DeepSeek Flash work through B17, including implementation, tests, corrections, fresh assignments and reviews, using reviewed private source excerpts and fictional fixtures within the existing $3 cumulative budget. Preserve all existing safeguards.”

**Morning handoff · 31 Dec 2026, 06:12 IST** · At 5aaa88c, 264 selected offline core tests passed across 25 suites. Reuse the [morning evidence](build-log.md#morning-handoff--31-dec-2026). B07.1 still needs device evidence. B08.2 still has the failing interest-search regression applied locally. Its fresh repair produced an unchanged edit. B08.3 and B15.3 have rejected fixture proposals and offline correction drafts. B10.1 produced invalid patch JSON. No paid retries ran overnight. Keep the standing B17 scope for the next supervised run.

**Owner continuation · 31 Dec 2026 IST** · “Consider approvals granted. Continue work, including after the limits reset.” “Stay within E:\GitHub\companion-app.” Continue under the standing B17 scope, cumulative spending cap and local supervision safeguards.

**Local resume exception · 31 Dec 2026 IST** · Responding to the unattended-work restriction, the owner directed “Then fix it. Budget cap already exists.” and “Just keep going, don't stop. Schedule the next continue at 6 am IST”. One local resume attempt at 06:00 IST on 31 Dec only, including fresh Crew 2 dispatches under the existing cumulative $3 limit. Skip if another writer is active. No unattended paid retries, replays, remote paid calls or ChatGPT takeover. All remaining safeguards apply. This exception expires with that run.

**Owner authorization through B06** · “I authorize all remaining B06 Crew 2 DeepSeek Flash dispatches, including B06.2 corrections, B06.4 and B06.5, implementation, tests, supervised corrections and fresh assignments, using reviewed private source excerpts and fictional fixtures within the existing $3 cumulative budget. Continue until B07, preserving all existing privacy and operational safeguards.”

B06 offline checks and debug assembly passed. Keep on-device wrapping, Back timing and selection across restart open. No live calls from the app. Do not replay worker jobs.

**Standing dispatch decision** · Owner approved fresh supervised crew work after a failed correction without a repeat approval request for equivalent work. Close the failed job, preserve passing siblings, and give a fresh assignment the actual failure and revised acceptance context. Use independent slots together. Only workers refine outputs. Keep one correction per job, no automatic retries, no replay and all existing budget, privacy and verification gates. Escalate genuine blockers.

**Dispatch scope · 30 Dec 2026** · Owner requested essential checks only. No routine peer audits, repeated device walks or field-by-field checks. Use one representative change and negative control per shared path. Keep scope, privacy, hash and budget gates, executable controls and explicit acceptance requirements. Request a separate audit only for a named unresolved risk that the existing checks cannot settle or a required review.

### Standing execution protocol

**Standing owner approval · 30 Dec 2026**
> I authorize all Crew 2 DeepSeek Flash dispatches for Round 5, including implementation, tests, corrections and independent reviews, using relevant private repository source excerpts and fictional test data, within the existing $2 pilot budget. Use parallel workers whenever permitted. This approval persists across sessions until revoked. Preserve all existing privacy, spending, branch and orchestration restrictions. Do not export credentials, personal data, real app data or raw device logs. No full access or ChatGPT takeover is authorized.

**Owner pricing decision · 30 Dec 2026** · Owner instruction “Add +$1 to the budget.” raises the approved cumulative pilot from $2 to $3 including prior spend and holds. Crew 2 Flash may run at any hour. Use as many independent implementations as available work and budget allow. Preserve all other safeguards.

**B05.1 closed** · Reuse the shared route evidence. Retire superseded numeric automation. Do not replay the blocked scripts. Track incomplete rapid synthetic input separately under B04.3.

1. Deliver one complete personal version. Keep interim builds and reviews internal. Continue through the agreed scope without routine owner sign-offs. Ask only for a genuine decision, missing authorization or blocker. Keep release-only checks tracked separately.
2. Delegate executable tests and isolated fixes first when eligible. Codex coordinates only under AGENTS.md. Explicit, scoped owner approval is required before any other ChatGPT action, including manual checks, audits or repair. Failed delegation never grants approval. No prose-only round when a code deliverable is possible.
3. Review serially. Give a failed proposal one focused supervised correction using the actual failing assertion. Stop on transport failures and diagnose before spending again. No automatic retries.
4. Group work by screen or journey. Reuse current evidence. Follow the [risk-based checks](build-process.md#work-by-journey) and combine builds and tests. Verify distinct routes and every high-risk outcome.
5. Keep one short evidence entry per integrated batch. Update this checkpoint at a pause, blocker or change of assignment. Keep unsupported items unchecked.

## Earlier integration evidence

**Branch** `work/round-5-integration`. **Writer** Local Codex. **Tested code** `7525b124cb1f10417aa0ee03817c84cbedc5e689dbad358538351da336650f3e`, containing both source tips. Debug and unsigned release builds, release lint, 1,339 core passes with one live test skipped, 34 Python passes and [12/12 API 37 steps](b05-integration-verify.json). The source PRs should stay separate from main. Owner decision, 28 Dec 2026: keep the build and checkpoints local. The owner handles GitHub. Do not check remote credentials, fetch, push or request publication. Independent fictional Crew 1 cases may run in parallel under the resource plan.

**Claude Code Web** The read-only review of `fa30f25` is complete. Both search findings are fixed and checked on API 37. No repeat review needed. See [build evidence](build-log.md). The 12-step report above describes the earlier combined build.

**Next local task** After owner continuation, start B07.1. Reuse the [field inventory](editor-inventory.md). Keep nested story creation and return in B07. Event list suggestions passed duplicate replacement and delayed reply checks. Creation and saved Bio passed offline suggestion review. Saved story links passed on API 37 at 4393a20. All 38 installed guide destinations and Help selection passed at 514f6ab. See [device and search evidence](build-log.md) for individual builds, joined people and remaining checks. At 45f7e90 the [22-step suite](b05-editor-verify.json) passed. Later focused checks covered search position and Settings attachment removal. Combined search and twin persistence passed on API 37. B05.4 passed the offline HTTP check at 1f243bd. Keep the same-name card import concern tracked for B16. Check B06–B16 against the existing code before adding features. Owner priority (28 Dec 2026) is a personal build they are happy with first, then Companion 2, then consider wider release for either. Keep B17, real-phone and performance checks open. Defer TalkBack to wider release review.

## Frozen inputs and evidence

- Common base `e833cbe`. [PR 30](https://github.com/gauravkapadia28-dev/companion-app/pull/30) at `ae2ebce` supplies the baseline. Code `1ee12c8` has a passing offline debug and isolated release build, 986 core tests passed, one live test skipped, all eight [device steps](b05-verify.json) passed and separate name-only activation verified. Later changes at this tip were evidence only. Recheck after integration.
- [PR 29](https://github.com/gauravkapadia28-dev/companion-app/pull/29) at `826aab3` supplies candidate implementations for B06–B16 and competing B04/B05 code. Use [its plan at the source revision](https://github.com/gauravkapadia28-dev/companion-app/blob/826aab31841d769c9551d5ea7ef9e2cd6fbdcea55ff4ab2daa7274674a1b5379/docs/PLAN.md) as an inventory, including its review findings. Cards 1.4, 5.2, 7.2 and 7.3 are explicitly unfinished. Do not assume that search, Helper screens, data handling or release readiness are complete.
- PR 29 at `826aab3` passed a separate offline Android debug build with SDK 35. No local release or device result for that branch. Neither source build proves combined compatibility.
- Preserve the [PRD](prd.md), [technical checks](technical-planning.md), prior [evidence](build-log.md) and owner decisions. Reconcile competing requirements explicitly. PR 29 places superseded notices on several planning documents. Keep a single live handoff. Do not silently substitute its staffing, provider or release decisions.

## Integration gates

1. **Reconcile shared state first.** Use one combined candidate on the integration branch. Review all changed paths, including auto-merges. Keep tests from both tips. Add fixtures from both formats and the common base. Exercise upgrade twice, rollback of failed conversion, legacy unknown fields, same-name person switch, restore, discard and late saves. Require one authoritative draft per journey. No automatic network activity.
2. **Reconnect Android callers.** Keep Editor B's creation and editing flow, offline search, guide and draft recovery. Bring across PR 29's additional screens, routes, provider controls, stable record IDs and privacy checks. Verify actual callers and destinations. Compile the real debug and release variants. Run the full core suite and repeat B05 on a fresh disposable emulator. Then complete B04.3 Settings, nested field, quote, unsent words and photo interruption tests.
3. **Verify existing work before writing features.** Map each [queue](build-queue.md) item to code, tests and gaps. Check roles, fake provider boundaries, reservations and settlement (B06), linked records and behavior (B07–B09), corrections, Forget, late results and Helper acceptance (B10–B11), Retry, delivery and picture consent (B12–B15), then restore, sharing, switching and deletion (B16). Reproduce the outstanding PR 29 review findings. Mark only verified outcomes complete.
4. **Review and release decision.** Fresh independent review on the published combined SHA. Check B17, real-device limitations and outstanding product choices. No release, merge to main, PR closure or branch deletion until explicitly authorized. An integration PR should supersede overlapping source PRs only after their changes are accounted for.

## Integration decisions

- Keep PR 30's Character, shared fields, picker, offline passage search and quick guide. PR 29 supplies the topic-based profile session, extended help, role controls and combined chat composer. Both search APIs are available. PR 29's separate user-named detail management UI remains unfinished.
- Route search inside the same profile editing session. Preserve its saveable query, filters, passage and list position during a field visit. An unfinished detail belongs to the active creation or private editing draft, outside the published card.
- Accept either source's topic encoding. Use the neutral bond path for a new card and keep explicit choices. Upgrade old quoted-message and photo pointers into the chat draft inside a store transaction. Keep the debug registration and adapt its credential guard to all roles.
- Retain PR 29's removal of obsolete v1 sharing, its read-model token allowance of 450 and its restriction of signed publication to a manual main-only workflow. The integration branch does not trigger that workflow. No release, behaviour version bump or CI dispatch. Treat [PR 29's plan](../PLAN.md) as historical.

## Conflict map

A dry run at the pinned tips found 23 shared paths and 17 textual conflicts. Recompute if either source changes. Never resolve whole files by branch preference alone.

| Area | Conflicting files | What must survive |
|---|---|---|
| Debug tools | B041Fixtures.kt, B041Harness.kt, SharedEditor.kt, MainActivity.kt | PR 30 measurement path and release isolation. PR 29 also deletes app/src/debug/AndroidManifest.xml without a textual conflict. Keep the debug registration. |
| Creation and editing | FirstRun.kt, Entry.kt, FirstRunDialogs.kt, FirstRunScreen.kt, WhoTheyAreScreen.kt | Map screen/topic/returnTo/field and topicId/trail. Preserve unknown inputs and focus, and test the new topic data and validation from both branches. |
| Chat and identity | ChatScreen.kt, Root.kt, LinkState.kt | Reconcile ChatDraft with ReplyDraft and PhotoDraft. Protect person and installation scope, quoted revision and scroll anchor. Check atomic send, cancellation, Retry, deletion and stale writes. |
| Search and routes | Guide.kt, ProfileSearch.kt, SettingsScreen.kt | Preserve stable passage return and both guide destination sets. Check duplicate names, moved/deleted records, provider role settings and offline Help. |
| Process | build-process.md, claude-handoff.md | Keep the current handoff and branch policy. Preserve historical evidence without creating two active plans. |

Review model defaults, removed modules, deleted tests and CI changes separately. Do not accidentally change signing, publication triggers, keys, provider consent or app data permissions through conflict resolution. Do not change companion-2.

## Outstanding acceptance

Claude Code Web reviewed PR 30 statically at `4fb3029` through `ae2ebce`. Local [device checks](build-log.md#integration-baseline--27-december-2026--ae2ebce-and-826aab3) reproduced the assumed bond, lost unfinished dialog and incorrect Back destination. All three reproductions passed on the combined APK. The [new report](b05-integration-verify.json) lists the exact checks. The table includes broader acceptance still to verify.

| Gate | Regression check | Integration decision |
|---|---|---|
| B04.2 · S02 | Start with only Mina. After restart require zero messages, no remaining draft, empty Bio and unspecified bond. Repeat with Bio. Inspect the local prompt, then select close friend explicitly and verify it survives. | B04.2 verified for new activation. Preserve explicit choices on older cards. No retroactive guesses about a previously stored bond. |
| B04.3 · S01, S14 | Interests → Add a detail | Rotation, restart, tag focus and cancellation verified across both hosts. Creation passed exact 241-character clipboard paste with a notice. See build log for existing-item checks and partial rapid synthetic typing. |
| B05 · S14 | Search for sea, open the Bio passage, go to the field, verify focus, then Back twice to passage and results with the query. Repeat with scrolled results, tag and person filters, duplicate labels, moved and deleted items. Check Their week and relationship focus. | Retain saved-editor history as well as creation history. The scripted one-result case cannot establish scroll restoration. Include voice notes, samples and never lists in the inventory. |
| B04.3 · S15 | With text, quote and photo selected, visit Settings, restart and return. Verify the sent photo references the quoted message. Remove the file before sending and require reattach or remove. Switch person and confirm draft isolation. | API 37 passed Settings and Back, force-stop from Settings, restart, no-key refusal and missing-photo reattachment with the quote preserved. [S15 evidence](build-log.md#b043--s15--27-december-2026--f218c50-plus-chatdrafttest). Quoted image send and person isolation passed in core. Device send and person switch remain open. |
| B05 · access and fields | Check spoken labels for both remove buttons, non-colour identification of a passage, Back retaining unfinished changes, gender, Character picture, user-named fields and Unfiled. | Record missing features separately from unverified behavior. |

B04.1's editor decision stands. B's creation toggle P95 was 150 ms against 100 ms with no selections. Full-list layout follows first draw. TalkBack and a physical phone remain unchecked. No standalone performance repair cycle. Recheck creation pictures, gender, named custom fields, paste undo, draft retry, tag and person search, exact return after moves, Settings and Help against both implementations.

## Branch hygiene

Keep main, ci-logs, both PR source branches and this integration branch. On 27 December, 12 other remote tips were ancestors of main. Recheck with `git branch -r --merged origin/main` after fetching and verify open PRs and workflow references before suggesting any removal. Keep unmerged research and audit branches pending review. Do not close PR 5 on ancestry alone. Temporary build worktrees can be removed once their results are recorded and they are clean.

<details>
<summary>Remote branches already contained in main at e833cbe</summary>

~~~
claude/gallant-hopper-4ggsyg
claude/intelligent-planck-i7vhpm
claude/optimistic-edison-fzk9sd
claude/project-thread-35j0fr
claude/project-thread-94trnn
claude/project-thread-fdptrv
claude/project-thread-uin8f0
claude/round-1-cline
claude/round-2-cline
claude/wizardly-archimedes-m5ol6x
import-sync-module
vibe/intimacy-bridge-ac03ed
~~~

</details>
