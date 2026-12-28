# Round 5 · integration checkpoint

## Resume here

**Branch** `work/round-5-integration`. **Writer** Local Codex. **Tested code** `7525b124cb1f10417aa0ee03817c84cbedc5e689dbad358538351da336650f3e`, containing both source tips. Debug and unsigned release builds, release lint, 1,339 core passes with one live test skipped, 34 Python passes and [12/12 API 37 steps](b05-integration-verify.json). The source PRs should stay separate from main. Owner decision, 28 Dec 2026: keep the build and checkpoints local. The owner handles GitHub. Do not check remote credentials, fetch, push or request publication. Independent fictional Crew 1 cases may run in parallel under the resource plan.

**Claude Code Web** The read-only review of `fa30f25` is complete. Both search findings are fixed and checked on API 37. No repeat review needed. See [build evidence](build-log.md). The 12-step report above describes the earlier combined build.

**Next local task** B05 underline, scrolled return, combined filters, shifted Bio text and deletion passed on API 37 at 1840d5f. See [device evidence](build-log.md). Cross-field move and deletion with identical siblings passed in-session on API 37. See the field and route audit in the build log. Android search opens custom fields and saved entries by ID. Offline debug and core checks passed including duplicate labels and Unfiled. At 3fd1289 the debug APK installed on API 37. Chat Help → Change who they are → Who they are → Search profile → Back twice returned to Chat. Editor Help → first question → system Back returned to Who they are. API 37 passed seeded custom and saved destinations and cold-start Unfiled filtering. See [first parallel checks](first-pass.md) for the limits and B06/B16 test designs. At ac7619a, API 37 passed editor moves to a same-name field and Unfiled with Save, Apply and cold restart. See the build log for the conflict control and Crew cost. At 27fd36e, API 37 passed deletion, stale passage return, retained note and restarts before and after Apply. At df1254b both editor lists passed custom detail creation, interrupted input and duplicate field selection on API 37. At 0341fab API 37 passed first-run field creation and editor rename, move and removal with contents preview. At 0b6b933 API 37 passed Bio selection, restart, Interests field creation and reuse from Family. At e2545b1 API 37 passed repeated Bio passage selection and recovery, duplicate person and entry links, combined person-filter return and unlinking. At 639f32d the editor uses active join IDs. API 37 verified split attribution, unavailable entry removal, assignment after split and deletion without keeping the note. See the build log for intermediate builds and limits. Next check story links and creation. At 5466e1b, API 37 Chat Help opened Routine and hours and How they text separately. Back preserved the unsent draft each time and it survived cold restart. Other guide contexts and the full inventory remain open. See the field route audit and parallel Crew results in the build log. At 639f32d API 37 required reconfirming the Bio selection after revision and retained the second occurrence after Apply. Keep the same-name card import concern tracked for B16. Check B06–B16 against the existing code before adding features. Owner priority (28 Dec 2026) is a personal build they are happy with first, then Companion 2, then consider wider release for either. Keep B17, real-phone and performance checks open. Defer TalkBack to wider release review.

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
| B04.3 · S01, S14 | In creation and editing, open Interests → Add a detail. Enter text and tags without confirming. Rotate, then force-stop and restart separately. Require the same dialog, values and focus. Paste 241 characters and require the whole text with a notice. Check Back, resume, cancel and no duplicate save. | Creation and saved-editor restart, tag focus and cancellation verified. Creation also passed rotation and 241 typed characters. Clipboard paste and editing an existing item remain separate checks. |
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
