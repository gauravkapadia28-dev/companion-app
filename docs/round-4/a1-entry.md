# A1 · Open without a key, resume without fear

**Outcome** · Reach a usable chat after choosing Create, entering a name and pressing Start chatting. All mandatory work to this point is local. Existing chat is home. Never create a placeholder just to reach restore.

**Start here** · UI Root, FirstRunScreen, DataScreen, TheirPageScreen, ChatScreen, ModelPages. Core FirstRun, Data.CardExport, CardMigration, Engine. Android Backup, CompanionApp and worker entry points. Search by symbol. The current root tests key OR character absence. FirstRun.resumeStep can skip welcome. Finish launches draftLife. Address all three.

| On entry | Route and actions |
|---|---|
| No character, no draft, with or without a key | Welcome. Create someone · Import character card (.json) · Restore backup (.zip). Each gets a one-line explanation. |
| Draft only | Continue setting up [name] first, with the same three actions below. Resume last topic, position and unsaved text. Confirm discarding only after a replacement is viable. |
| Existing character including restored without a key | Chat. Show an inline Connect to send action when needed. Never rerun creation. Move unfinished phone setup into the existing settings row. |
| Interrupted restore | Recover last consistent database and photos before routing, scheduling or opening a draft. |

**Create** · The only required field is a trimmed name. Offer pronouns, what they call you and relationship with a visible Close friend default. Start chatting saves once. Add details opens topics in any order with the same primary action. No numbered wizard. Preserve legacy draft values. Route old steps 0–1 to welcome, 2 to Basics, 3 Looks, 4 Personality, 5 Life so far, 6 Routine, 7 How they text, 8 to saved chat or draft as appropriate. Back returns to topics, then welcome with draft intact.

**The way back** · Show once under the chat header, “Tap Mira’s name to add or change details.” Dismiss on tap or close. Their page always shows Edit details. Each row has a real value or “Add later”, opens the shared editor directly and returns to the same scroll position. Never mark intentionally empty answers as overdue.

| Topic | After setup |
|---|---|
| Basics, Their week, Looks, Personality and tags, Values, Interests, Life so far, Home, Family, Friends | Their page → Who they are → same topic. Keep free text, picks and history together. |
| A particular past event, people, travel | Their past, People, Places and trips respectively. Distinguish general background from events with consequences. |
| Hours, voice and boundaries | Routine and hours, How they text. Reuse controls with a draft target before save. |
| Profile description, photos | Profile and Pictures. Show Edit source details beside an outdated description. |
| Key, phone setup, restore | Settings → Models and spending → Keys, Messages they start → Phone setup, Your data respectively. |

**First paid use** · Keep the outgoing text as a local unsent draft until a usable key exists. Connecting returns to the composer with Send available. Never auto-send, auto-greet or charge on navigation. On a failed check show Retry, Replace and Back. Preserve existing explicitly allowed offline saves without marking the key verified. Local saves seed only local life. Once connected, explain background life and outreach beside their existing controls. New or restored installations require an explicit enable before background generation. Preserve active users' existing permissions. Ask Android permissions when enabling the associated feature. Guard generation in engine and workers too. No delayed duplicate on reconnect.

**Import** · Use the existing bounded file reader. Separate decode from save. Show name, sections found, unsupported fields and missing name. Native extension uses migration with voice, examples, picks and schedules preserved. Generic V2 maps name, personality, description to Life so far and examples. Explain omitted fields. Never execute embedded prompt instructions. Open a draft. With an existing person, keep Settings' intentional “Replace details for [name], keep chat and life” behind explicit preview. For a different person offer Back up now and explain the existing separate reset path. Never infer a reset from a file or create a second live store.

**Restore** · Preserve ZIP validation and staging. Before committing show replacement scope, missing photos if detectable, device keys excluded, Cancel and Restore and restart. Pause workers, recover atomically across database and photos, fence old callbacks, clear link grant on successful restore. Keep the prior grant and data on cancellation. New device needs its own key. Do not log archive contents.

**Prove** · Test the routing table including old saved steps, no network, cancelled picker, malformed/oversize files, native and generic cards, invalid ZIP, storage failure mid-replacement, process recreation, failed key check and double Send. Verify chat text, card, photo and worker counts before and after. A failed import must leave the original draft byte-for-byte intact.

## Implementation decisions at the boundaries

### A1.1 · Decide the route once, using the stored state

Use a single readiness result for Root, resume and a restored navigation stack. Resolve it in this order. A remembered route cannot overrule a later recovery result.

1. A restore marker is present. Finish recovery before creating an engine, loading the live SQLite file, running migrations, or letting a worker touch the store. Show only recovery progress and a safe retry on failure.
2. A stored card exists but cannot be decoded. This is a recovery screen with Retry and Restore. Preserve the original bytes, prevent Create from overwriting them and keep background work suspended. Engine.character() can return a blank fallback here. A blank name on that object is not proof of an empty install.
3. Valid saved person. Open chat. An unfinished edit belongs to that person and can be resumed by tapping Edit details. An orphan creation draft never takes precedence over a committed person. Validate saved routes against the current person and installation generation. Drop stale editor routes after reset or restore.
4. Otherwise read the creation draft. Recognize an old blank key step separately from a real draft with typed text. A corrupt draft must remain recoverable while a new import is previewed. Only discard it on explicit replacement.

Keep the creation draft and any saved-key state independent. A key check in flight cannot advance setup after Back. Blank, whitespace and cancelled names never commit. For **Start chatting**, freeze the latest revision, disable repeat taps and commit card, data-version marker and draft retirement in one store transaction. FirstRun.finish currently takes a Unit callback while saveCharacter returns Boolean. A refused save must roll back just like an exception. Reset navigation only after success. On recreation after commit, find the saved card instead of repeating finish or charging for a greeting.

### A1.2 · Separate four permission decisions

| Action | When allowed | If unavailable |
|---|---|---|
| Browse, type, open existing messages, decode a file | Local at all times except active replacement or recovery | Preserve input. Never send a provider probe. |
| Check key | User presses Check or Save and check | No profile or chat content. Preserve last working key until replacement succeeds. |
| Paid foreground work | Explicit Send, Suggest, Write or picture request with usable service and existing spend controls | Explain which key or limit is missing. Resume the screen, never replay the action. |
| Work without the app open | Existing opted-in installation, or explicit opt-in after creation or restore, with matching installation generation | Suppress provider work, including old queued jobs. Continue local deletion timers and other housekeeping. |

CompanionApp.onCreate currently recovers exchanges, schedules memory, outreach and a behaviour check. Distinguish an already accepted outbound user message from an unsent composer draft. On a normal restart continue a paid turn only under its original permission. Following a restore, surface unresolved work as **Review pending message** with Retry or Discard. A key on this phone is not permission to replay work from another database. Keep unrelated local migrations running after recovery.

### A1.3 · Treat restore as one operation across two destinations

Current Backup.restore stages data and swaps photos before the database. Its exception rollback cannot run if the process dies between renames. Use an installation-local recovery record outside the archive. Record the staged and prior generations, transaction ID and phase before changing live files. Derive all locations from app-owned paths. Never take paths from archive metadata. Validate the exact staged bytes once. If the picker grants a different file on a later read, require a new preview.

| Last durable event | Restart decision |
|---|---|
| Preview only | Live data untouched. A cancelled preview removes its stage only. |
| Replacement prepared, installation interrupted before commit | Restore the previous database and photo set as a pair. A first install has an explicit empty prior generation. |
| Both new destinations validated and commit recorded | Finish the new generation, invalidate old grants and saved routes, then clean up. Do not roll back because cleanup failed. |
| Neither complete pair verifiable | Stop writes. Preserve both generations and offer Retry or another backup. Never create an empty database over either copy. |

Keep the recoverable prior database until the pair is committed. Check free space before quiescing the app. Use the existing job drain, close the store and respect SQLite sidecars. Serialize user edits, imports, share callbacks and queued writes with replacement. Restart tests must terminate after each irreversible step, not just throw within a catchable block. Failure before commit restores the original data and original schedules once. A restored chat with no photos must not display dangling thumbnails as if current.

## Mistral worksheet · A1

Read only FirstRun.resumeStep and finish, Root's initial route, CompanionApp.onCreate and Backup.restore. Produce two tables. **Entry** has rows for empty, draft step 2, draft step 6, valid person, unreadable person and successful restore, each with and without a stored key. Columns are stored input, route, permitted next action, forbidden side effect and test location. **Recovery** has one injection point before and after each photo and DB swap and each durable phase above. State expected old or new chat marker, photo marker, grant and scheduler result. Use synthetic markers OLD and NEW. List current code gaps separately. Do not infer permission from key presence.
