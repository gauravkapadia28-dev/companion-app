# Feedback round 2: plan

18 Dec 2026. Written by Claude (Opus) from the owner's seven feedback items and the code on `claude/round-1-cline`
at 036fef6 (PR 27, unmerged; behaviour version 23, build 149). Everything in this round is built on top of that
branch, so if PR 27 changes after his on-device test, those changes are merged into the round 2 branches first.

Not to be confused with the older `docs/plan-round-2.md` (15 Dec, items 2 to 13 of the earlier v2 brief, all
merged). This folder, `docs/round-2/`, is the feedback round that follows round 1 in `docs/round-1/`.

Files in this folder:

- `plan.md` (this file): answers, the plan, and the build order.
- `mimo-prompt.md`: the prompt for MiMo V2.6 Pro to expand this plan into `docs/round-2/deepseek-spec.md`.
- `deepseek-prompt.md`: the prompt for DeepSeek V4.1 Flash (Cline) to build from that spec.
- `companion2-prompt.md`: a paste-in prompt for the builder of Companion 2, so a new name becomes a new companion.

The pattern is the one that worked in round 1. Claude writes the risky steps first (part A) and pushes them; MiMo
expands part B into a step-by-step spec; DeepSeek builds part B in Cline; Claude reviews at each review point; the
owner raises the behaviour version at the very end (part C).

---

## 1. Answers to the questions in the feedback

### Item 1: why the first-run key check always fails

The check asks the reply model for one word but gives it only 16 tokens and leaves reasoning switched on.

- `app/src/main/java/com/companionapp/ui/FirstRunScreen.kt:156-159` takes the reply model
  (`jobConfig("compose").model`, which is `z-ai/glm-5.3-flash` in `behaviour/settings/models.json`) and calls
  `app.router.ping(model)`.
- `core/src/main/kotlin/com/companionapp/core/OpenRouter.kt:420-430` is `ping`. Line 428 is
  `client.chat(model, messages, 16, 0.0, behaviour().models.provider, null)`: 16 output tokens and `reasoning = null`.
- With `reasoning` left out of the request, the model reasons at its default level. The code says so itself at
  `OpenRouter.kt:373-374` ("Leaving the switch out turns it fully on, which can use the whole token budget and
  leave an empty reply"). The reasoning uses up the 16 tokens, the answer comes back empty, and
  `OpenRouter.kt:120-122` turns an empty answer into an error ("returned an empty reply (finish: length)").
- `ping` also skips everything the normal call path does: it never sends the job's `reasoning: {enabled: false}`,
  never tries the fallback model, and ignores the "this model insists on reasoning" memory
  (`KEY_REASONING_MANDATORY`). So one model's quirk fails the whole check.
- The same call is used by Settings > Keys (`ModelPages.kt:282`, which shows "Saved, but the check failed") and the
  Testing screen (`TestingScreen.kt:269`), so they fail the same way.

The key itself is almost certainly fine, which is why "Continue anyway" always worked. The fix is step A1 below:
check the key with OpenRouter's key endpoint (`GET https://openrouter.ai/api/v1/key`, free, no model involved),
then check the reply model through the normal job path, and treat a model problem as "key is fine, this model
didn't answer" instead of "key didn't go through".

What I couldn't confirm: I can't run the app or reach openrouter.ai from here, so I haven't seen the error text on
his phone. If it ever says something other than "empty reply", step A1 still fixes it, because a model failure no
longer blocks the screen.

### Item 4: can export plus import switch between several companions?

Yes. Each companion can have its own backup file, and restoring a file brings that companion back. You aren't
missing anything. The one catch is that a restore replaces everything, so back up the companion you're leaving
right before you restore the other one, or whatever happened since its last backup is gone. Backup
(`app/.../Backup.kt`) is a full swap, not a merge:

- **Back up** writes the whole database (chat, memories, summaries, its life, feelings, history, settings, cost log)
  and every photo into one zip. Keys are never in it.
- **Restore** checks the zip, then replaces the whole database and the photos folder, and restarts the app. Nothing
  of the companion that was there survives unless it was backed up first.

So the routine is: back up A, restore B's backup, use B, back up B, restore A's.

What is lost or overwritten, and the risks:

1. **Anything since the last backup.** Restoring B throws away everything A did since A's last backup. There is no
   "back up first?" prompt today. A one-tap "Back up this one first" on the restore screen would remove this risk;
   it isn't in this round unless he asks for it.
2. **Settings travel with each companion** (they live in the database), so each one keeps its own models, cap,
   quiet hours and pacing. The OpenRouter and DeepSeek keys stay on the phone and are shared.
3. **The daily cap is per backup.** The cost log is in the database, so on a day you switch, the cap only sees
   what the restored companion spent. Two companions on one day can together spend up to twice the cap. The
   OpenRouter key's own limit, if set, still holds.
4. **Companion 2 sharing.** The snapshot sent to Companion 2 always carries the same id,
   `companionapp.character` (`core/.../IntimacyBridge.kt:100`), so today Update after a switch overwrites A's copy
   in Companion 2 with B. **Settled 18 Dec:** he fixes this on Companion 2's side: a snapshot whose name is new
   becomes a new companion, and a matching name updates the existing one. The paste-in prompt for that app's
   builder is `docs/round-2/companion2-prompt.md`. This app's snapshot does not change.
5. **Character card import is not a switch.** Settings' "load a character card" (`Backup.importCard`) only
   replaces the card. B's name and personality would sit on top of A's memories, life and chat, which mixes the
   two. Use full backups to switch.
6. **Timers.** Restore restarts the app and the app reschedules from the restored database, so B's planned
   messages take over. A message A was about to send is dropped with A's database; nothing of A is sent as B.
7. **Older backups.** A backup from an older build is moved to the current card shape on start
   (`engine.migrateData()`), so it works, but it can't be restored into an older build afterwards.
8. **Behaviour version.** The record of which behaviour release is active is in the database, so a restore can
   briefly point at an older release; the check at start-up moves it forward again.

### Item 5: the models the app routes between

**Zero retention is enforced in code, not trusted.** Every chat and embedding call sends
`provider: {zdr: true, data_collection: "deny"}` (`OpenRouter.kt:81-87` for chat and `:142-145` for embeddings), and
a behaviour release can't turn it off (`SafetyFloor.provider`). If no zero-retention endpoint serves a model, the call
fails and the router moves on; it never falls back to a provider that keeps data.

**Are today's routes unrestricted versions?** Yes in the sense his list uses ("open_weight": the model's published
weights, served without a moderation layer), but they are not as smart as V4 Flash, so they are being replaced.

- GLM 5.3 Flash, GLM 5.3, Hy4 Flash and V4 Pro 0813 are all open-weight models, served on OpenRouter by many
  providers. OpenRouter adds no moderation layer for them (its Hy4 Flash listing says so outright; the others show
  none). The providers serve the maker's own weights, some at lower precision (fp8, fp4); I found no retrained
  "uncensored" version of these models on OpenRouter.
- What stays is each model's own training. Open-weight models from Chinese labs (GLM, Hy4 and DeepSeek alike) can
  avoid some political topics and refuse some requests on their own. No route removes that; only a different model
  would.
- The real problem is quality. On the Artificial Analysis Intelligence Index (one scale for all of them, read on
  18 Dec 2026 from OpenRouter's model pages and Artificial Analysis):

| Model | Index | Used today for |
|---|---|---|
| DeepSeek V4.1 Flash 1214 | 40.6 | vision, picture reading, image prompt, profile draft; fallback for most jobs |
| DeepSeek V4.1 Flash 1017 | 32.0 | not used |
| Inkling 2 Small | 30.7 | not used |
| MiniMax M3.1 Flash | 29.1 | not used |
| GLM 5.3 Flash | 27.7 | replies and 20 other jobs |
| Tencent Hy4 Flash | 24.3 | read, capture, continuity |
| DeepSeek V4 Pro 0813 | 23.1 | evolution, consistency |

So the replies and most background jobs run on models well below DeepSeek's Flash line. (GLM 5.3 itself has no
index there; it is also dropped.)

**His list against that scale.** His CSV's quality column is another scale, and the two disagree: it puts 1017 above
1214, where Artificial Analysis puts 1214 well ahead. DeepSeek's own API now serves its `deepseek-v4-flash` name
with 1214, so 1214 is "V4 Flash" today. His "41" for 1214 looks like the Artificial Analysis number pasted into a
column of the other scale, so 1214 isn't the weak one.

**Price yardstick.** DeepSeek's own off-peak price for V4 Flash (read 18 Dec 2026 on DeepSeek's pricing page) is
$0.15 per million input tokens (cache miss) and $0.60 per million output. That is the ceiling the pool below uses.

**Settled 18 Dec: a rotating pool.** Any model that is about as smart as V4 Flash or better, zero retention,
open-weight and near that price can serve, and the app rotates through them by availability and price, checking
the list by itself every day (step A5, section 3). His list's useful entries go into the pool:

| Pool model | Tier | Why it's in | Zero-retention listings in his list, cheapest |
|---|---|---|---|
| `deepseek/deepseek-v4.1-flash-1214` | main | highest index, cheapest; reads pictures | 16, from $0.016 / $0.065 |
| `deepseek/deepseek-v4.1-flash` | main | Flash line, his scale 88.9 | 3, from $0.05 / $0.48 |
| `deepseek/deepseek-v4.1-flash-1017` | main | Flash line, top of his scale | 13, from $0.02 / $0.115 |
| `deepseek/deepseek-v4-flash-0731` | main | Flash line | 4, from $0.046 / $0.144 |
| `deepseek/deepseek-v4-flash` | main | the yardstick itself | 1, $0.072 / $0.144 |
| `minimax/minimax-m3.1-flash` | close | near on his scale, a little below on the index; a different voice | 3, from $0.063 / $0.25 |
| `thinkingmachines/inkling-2-small` | close | near on both scales | 1, $0.075 / $0.25 |
| `deepseek/deepseek-v4-flash-vision-exp` | pictures only | reads pictures | 1, $0.085 / $0.25 |
| `nvidia/nemotron-3.5-super-vl` | pictures only | reads pictures | 1, $0.10 / $0.40 |

Left out, with the reason:

- GLM 5.3 Flash, GLM 5.3, Hy4 Flash, V4 Pro 0813: below the bar on the index (V4 Pro also costs $0.66 / $1.98 off
  peak at DeepSeek).
- `z-ai/glm-5.3:free`: free variants usually keep prompts, so its zero-retention mark is doubtful.
- GLM 5.4, Step 5, MiniMax M4: smart enough (index 40 to 47) but $1.00 to $1.40 in and $2.70 to $4.40 out, seven to
  twenty times the ceiling.
- Every non-zero-retention listing: the code refuses them outright, so "last resort" never comes up.
- Abliterated and "uncensored" models: OpenRouter lists no abliterated model (checked 18 Dec 2026). Its two models
  sold as uncensored, Venice: Uncensored (`cognitivecomputations/dolphin-mistral-24b-venice-edition`, $0.20 / $0.90,
  Venice only) and Cydonia 24B V4.1 (`thedrummer/cydonia-24b-v4.1`, $0.30 / $0.50, Parasail only), are 2025 fine-tunes
  of Mistral Small 24B, well below V4 Flash, each over the ceiling on at least one side, with no zero-retention mark
  on their pages. If one ever qualifies, adding it is one line in the pool, and the nightly check would test its
  zero retention and price before using it.

The prices in this table are a snapshot. The app checks them itself every day (A5); nobody has to recheck them.

The embedding models (`qwen/qwen3-embedding-8b`, fallback `nvidia/nemotron-3.5-embed-1b`) are not chat models and
stay as they are.

Outside OpenRouter, the optional DeepSeek key is used only for DeepSeek's Search and Fetch API (web searches for
the companion's interests). Those requests carry search terms, not chat text, and are not covered by zero
retention.

### Item 6: Muse Image 2 and FLUX 3.1 Image

Both are on OpenRouter (checked on their OpenRouter pages on 18 Dec 2026):

| Model id | Released | Price | Provider | Reference images |
|---|---|---|---|---|
| `meta/muse-image-2` | 16 Dec 2026 | $0.01 per image | Meta only | Yes, for keeping a subject consistent across a series |
| `black-forest-labs/flux-3-1-image` | 3 Dec 2026 | from $0.0075 per image (flat by mode and resolution; `quality` low or high) | Black Forest Labs only | Yes, up to 10 |

Neither page states a retention policy, so both are treated as not zero retention, which he said is fine. Both are
called through OpenRouter's Images API (`POST /api/v1/images`), which returns base64 bytes and a `usage.cost`
figure. That figure is what the $0.05 hard stop reads.

**Settled 18 Dec: "give two options each time".** Read as: every picture is made twice, once by each model, from the
same grounded prompt, and he sees both takes and keeps one. That holds for the profile set, for pictures he asks
for, and for pictures it sends on its own (the bubble shows both takes; tapping one keeps it and removes the other).
So a picture costs about $0.02 (two images), the daily allowance of 2 to 4 counts pictures, not images, and the
$0.05 hard stop applies to each image on its own. If one model fails or is over the limit, the other's take is
shown alone.

---

## 2. Ground rules for this round

The round 1 ground rules (`docs/round-1/deepseek-spec.md`, section 0) carry over, with these additions:

1. **No release, no signing, no behaviour version.** Nobody but the owner raises `behaviour/VERSION` (part C).
   Pushing a `claude/**` branch runs CI, and CI on a passing build signs and publishes a test build as a GitHub
   release (`build-N`). So part A was pushed with `[skip ci]` and has not been built by CI yet; it runs only on his
   word. It will not tag a behaviour release while VERSION stays at 23 (already tagged).
2. **Zero retention stays the rule** for every chat and embedding call, pool calls included. The only exception is
   the image job (A4), built by Claude, with tests proving pool calls still send `zdr: true` and image calls carry
   only looks and a scene.
3. **Companion 2 sees nothing new.** Companion 2 rejects unknown fields, so `IntimacyBridge.Snapshot` stays exactly
   as it is. Appearance and picks are not shared until Companion 2 adds them first.
4. **The free-text fields stay the source of truth.** Option picks help write them and keep them consistent; the
   prompts still read the text. Nothing removes or rewrites what the user typed without their tap.
5. **Option lists are written once, offline, and shipped as `behaviour/settings/options_<field>.json`.** That is the
   only place a behaviour release can carry them (the update server takes json files under `settings/` and txt files
   under `prompts/` only, up to 2 MB and 200 files in all). The app never asks a model for the whole list. At run
   time a model only sees a small sample. Each file says `"status": "seed"` while it is being filled in and
   `"complete"` once it has its full size; the validator checks counts only on complete files.
6. **Old behaviour releases must still load** on the new app: new files and prompts are optional with built-in
   defaults (A3).
7. **No minors, ever.** Image generation runs only for a companion whose age reads as 18 or over, and no option or
   prompt describes anyone as young-looking, childlike or a teenager.

---

## 3. The plan, item by item

### Item 1: key check (step A1, built)

`OpenRouterClient.keyInfo()` reads `GET /api/v1/key` (free, no model involved) for the key's label, limit, limit
remaining, usage and free-tier flag. `Router.checkKey()` then returns one of:

- `NoKey`: nothing saved.
- `BadKey` (401 or 403): "OpenRouter didn't accept this key. Check that all of it was copied." No model is called.
- `NoCredit` (402, or the key's own limit used up): "The key works, but the account has no credit left."
- `Offline`: OpenRouter couldn't be reached.
- `Unsure`: OpenRouter answered with an error and no model confirmed the key either.
- `KeyOk(info, reply, modelProblem)`: the key works. A one-word check of the reply job then runs through the normal
  path (pool or the job's own models, reasoning off, 64 tokens, the mandatory-reasoning memory, logged as "check").
  If no model answers, the key still counts as good and the screen says so: "Key saved, and OpenRouter accepted
  it. The reply model didn't answer just now (reason), so chats will try the other models."

`KeyCheckText` turns each result into the line on screen. First run's Your key step moves on by itself on
`KeyOk`; anything else shows the reason with Continue anyway. Settings > Keys uses the same check. `ping` stays for
the Testing screen, now built on the same call path, so it no longer fails on reasoning models either. Tests: the
key request comes first; the chat request carries `"max_tokens":64` and `"enabled":false`; a 401 makes one request
and no model call; two failing models after a good key still give `KeyOk` with the problem; no key, and a used-up
key limit.

### Items 2, 3 and 7: hundreds of options that fit together

**What exists today.** Work, personality, values, interests, life so far, home, family and friends are free-text
fields on `CharacterCard`. Suggest (`SuggestContext.kt`, prompt `field_suggest_system.txt`) asks GLM 5.3 Flash for
three options at temperature 0.7, so the ideas are few and similar. Personality tags are the one fixed list: 270
tags in 8 groups in `behaviour/settings/tags.json`, each with `near` and `far` lists that already keep picks
consistent. That near/far design is what the new lists copy.

**The new option catalogues.** One JSON file per field, `behaviour/settings/options_<field>.json`, each split into parts. Every part
gets 30 to 40 options (the request was 20 to 30 more per part, and there is no list today, so 30 is the floor).

| File | Parts | Target |
|---|---|---|
| `options_work.json` | what they do; field or industry; where they work; hours and schedule; how far along they are; how they feel about it; how they get there; something on the side | 8 parts, 250 to 300 |
| `options_personality.json` | first impression; at their best; under stress; small habits; contradictions; how they show care | 6 parts, about 200 |
| `tags.json` (existing) | the 8 existing groups | 25 to 30 more per group, about 470 in all |
| `options_values.json` | what matters most; what they won't put up with; money; work and ambition; family and duty; faith or outlook | 6 parts, about 200 |
| `options_interests.json` | 10 kinds (making, moving, outdoors, screens, music, words, food, collecting, learning, people), plus how deep it goes | 11 parts, about 330 |
| `options_biography.json` | where they grew up; schooling path; first job; a turning point; a move; a loss or setback; something they're proud of; a past relationship (non-explicit) | 8 parts, about 260 |
| `options_home.json` | kind of place; who they live with; neighbourhood; how long there; what it's like inside; pets | 6 parts, about 200 |
| `options_family.json` | parents; siblings; how close they are; family role; extended family; obligations; a family tension | 7 parts, about 230 |
| `options_friends.json` | circle size; the best friend; kinds of friends; how they keep in touch; the group's dynamic; a friendship that changed | 6 parts, about 200 |
| `options_appearance.json` (new, item 7) | height; build; skin tone; face shape; eyes; eyebrows; hair colour; hair length; hair texture; hairstyle; facial hair; distinguishing marks (freckles, glasses, a non-graphic scar, tattoos, piercings); everyday style; colours they wear; accessories; how they carry themselves | 16 parts, about 400 |

Roughly 2,700 options in all, about 700 KB of JSON, well inside the update server's 2 MB. Because the companion lives in his city by default, every list
includes options that fit life in an Indian metro alongside others, without making any of them the default, and
without tying skin tone, heritage or looks to the city.

**One option:**

```json
{"id": "work_hours_night_shift", "part": "hours", "label": "night shifts",
 "text": "works night shifts", "aka": ["works nights", "graveyard shift"],
 "near": ["work_role_er_nurse", "work_role_security_guard"],
 "far": ["work_hours_nine_to_five", "home_with_young_kids_alone"],
 "when": {"ageMin": 18, "ageMax": 70},
 "sets": {"sleepShift": 6}}
```

- `id`: `<field>_<part>_<slug>`, lowercase letters, digits and underscores, unique across all files.
- `text`: the phrase used when writing the field from picks without a model.
- `near`: options that sit well with it (shown first when it is picked).
- `far`: options that contradict it, in any file. The filter reads far both ways round, so it only needs writing once.
- `when`: optional `ageMin`, `ageMax`, `needsAny` (at least one of these must be picked), `relationshipKinds`.
- `sets`: only the keys tags may already set (`replyPace`, `textsFirst`, `usualMood`, `sleepShift`, `phoneAway`,
  and so on), so a work pick like night shifts can move the routine through the same path tags use.
- Parts declare `max` (how many picks; 1 for most, more for interests and distinguishing marks).

**Keeping picks consistent with each other and with the card** (core, `OptionFit`, step A3):

1. Hide an option if any picked option or tag lists it as far, or it lists one of them.
2. Hide it if the card's age is outside `ageMin`/`ageMax` (a blank or unreadable age filters nothing).
3. Hide it if `needsAny` isn't met.
4. Rank the rest: near to existing picks first, then a seeded shuffle that spreads across parts, so "More" shows
   new options each time and two screens never show the same first eight.
5. Free text the user typed is checked by the existing consistency path (the impact check on save), not by the
   picker.

**Storing picks.** `CharacterCard.picks: Map<String, List<String>>` (part to option ids), default empty, so old
cards read unchanged. Picks are a helper, not the source: if the user edits the text by hand, the text wins and the
picks stay only as hints for the filter.

**Writing the field from picks.** "Write it from my picks" sends the picked options' `text` and the card context to
a new `field_from_picks` prompt, which writes one or two sentences in the field's usual style. Without a key or
under the cap, the app joins the `text` phrases itself.

**Suggest, improved** (B4). Suggest gives six options instead of three, at temperature 0.9, with a seed list of 12
catalogue options sampled across parts (all of them passing the filter), an instruction to vary them and to avoid
anything already shown in this session, and a "More ideas" button.

**How the catalogues get written** (B2, DeepSeek in Cline, offline). One part at a time: generate about 45, with the
part's existing labels in the prompt and an instruction to vary across age, city and small-town life, income,
temperament and culture; run the validator; drop near-duplicates; keep the best 30 to 40; then link near and far
across parts and files; run the validator again. The validator (written by Claude in A3, so the lists have to pass
a check DeepSeek didn't write) fails on:

- duplicate ids or labels; references to ids that don't exist;
- two labels in a part that are too alike (same words after normalising, or word overlap of 0.7 or more);
- a part with fewer options than its minimum;
- labels over 40 characters or `text` over 90;
- banned words: anything sexual, anything that makes someone sound young or childlike, real people, brands, slurs,
  diagnoses presented as personality;
- `sets` keys outside the allowed list.

### Item 7: physical description in profile generation

`CharacterCard.appearance: String` (free text, like the others) plus picks from `appearance.json`.

- First run gets a fifth character step, "How they look", after The basics: the appearance picker, the text box
  with Suggest, and "Write it from my picks". It can be skipped.
- Who they are gets a How they look section; the profile draft includes appearance.
- `suggestContext` carries a "How they look" line when it is filled (built in A2), so every other suggestion knows how
  they look.
- The Pictures screen's "Build from descriptions" starts from the appearance text, then adds what the photo
  descriptions agree on.
- An `AppearanceSheet` (core) turns picks and text into the stable trait line every image prompt starts with.
- Card export puts an Appearance line into the description (built in A2); picks stay in the app. Companion 2's
  snapshot does not change.

### Item 6: generated pictures (steps A4, B6, B7, B8)

**Settings** in `models.json`:

```json
"images": {"enabled": false, "models": ["meta/muse-image-2", "black-forest-labs/flux-3-1-image"],
           "resolution": "1K", "quality": "low", "maxUsdPerImage": 0.05,
           "perDayMin": 2, "perDayMax": 4, "takes": 2, "askAfterPerDay": 10, "priceHours": 24}
```

**Client.** `ImageClient.generate(model, prompt, references, resolution, quality)` posts to `/api/v1/images` with
`response_format: b64_json`, the provider block (no `zdr` for this job only), and up to 4 reference images. It
returns the bytes, the provider, `usage.cost` and the generation id.

**The $0.05 hard stop.**

1. Before a call: the listed price of the model (read from OpenRouter's model list, kept for a day) must be at or
   under `maxUsdPerImage`. If the list can't be read, the last known price is used, and if there is none, no call.
2. After a call: `usage.cost` must be at or under `maxUsdPerImage`. If it is missing, the cost is read once from
   the generation record; if it still can't be read, it counts as over.
3. Over the limit: picture making stops until the user turns it back on. A notice shows in the chat's top bar and
   at the top of Settings > Pictures: "Picture making stopped: the last picture cost $0.07, over your $0.05
   limit." The picture is kept, the cost is logged, and nothing retries.
4. Every image counts toward the daily cap like any other call, and the cost log shows each image with its model
   and cost.

**What gets generated.**

- **The profile set**: in Pictures, "Make their pictures" generates a main portrait from the appearance sheet, then
  three more (a different setting, a candid, a full-length) with the main one as the reference image, so the face
  stays the same. Each costs about $0.01, so the set is about $0.04. They join the existing 10-picture set and can
  be made main, removed and described like photos.
- **Pictures in the chat**: the outreach planner may plan up to the day's allowance (a random 2 to 4 per day,
  decided each morning) of "a picture from my day" or "a selfie" moments, tied to what its life plan says it is
  doing. They arrive as a picture bubble with a short caption, through the normal outreach timing.
- **On request**: when he asks for a picture, the read step marks it and the reply may include one even past the
  allowance. Each extra still passes the cost gate. After 10 in a day it asks first.

**Two takes per picture (settled 18 Dec).** Every picture is made twice, once by Muse Image 2 and once by FLUX 3.1
Image, from the same grounded prompt, and he keeps one. The takes are made one after the other, not at the same
time, so a first take that comes in over the limit stops the second before it is paid for. If one model is down,
listed above the limit, or refused, the other take is shown alone. The daily allowance of 2 to 4 counts pictures,
not images, so a day costs about $0.04 to $0.08.

**As built in A4.** `models.json` has an `images` block (models in take order, resolution 1K, quality low,
`maxUsdPerImage` 0.05, 2 to 4 a day, 2 takes, ask after 10 asked-for pictures a day, listed price trusted for 24
hours). It ships with `enabled: false` and stays off until the picture screens in part B are built and reviewed.
`OpenRouterClient.generateImage` posts to `/api/v1/images` with `response_format: b64_json`, `n: 1`, up to four
reference images, and a provider block with `data_collection: deny` and `max_price.image` at the limit, but no
`zdr` (the one job without it, as he accepted). `Router.generateImage` counts each image against the daily cap and
logs it as `image_gen`, at its reported cost or, when OpenRouter doesn't say, at the limit. `ImageMaker` does the
rest: the listed price check before each take (from the model's endpoint list, kept for a day, last known price if
the list can't be read, no call if no price was ever seen), the cost check after it (the generation record if the
reply has no cost, and over if neither says), the hard stop with its notice and Turn back on, the takes in order,
and the daily counts. `ImageSanitiser` refuses when the age doesn't read as 18 or over and when a prompt asks for
anything on its refuse list, replaces names with "the person", strips weapon and gore words, and caps the prompt at
120 words. `ImagePrompt.build` puts looks, scene and style in that order. Which key in OpenRouter's endpoint list
carries an image model's per-image price (`image_output` or `image`) is read live; the first CI run on the phone's
real key should confirm it, and the price check fails safe (no call) if neither is there.

**Grounding and keeping requests from being refused.** The prompt is always built from three parts, in this order:
the appearance sheet (stable traits), a scene (from its life plan: place, activity, time of day, weather from the
month), and a style line (phone photo, natural light). Chat text is never copied into a prompt. A sanitiser runs on
every prompt:

- it refuses outright if the companion's age doesn't read as 18 or over;
- it removes names (the companion's, the user's, its people's), brands, real places by name and real people;
- it removes or replaces words for nudity, sexual content, minors, gore and weapons with plain safe wording, and
  refuses if the scene still asks for them;
- it caps length at about 120 words;
- if the provider refuses anyway, it retries once with a plainer scene ("at home, relaxed, phone photo") and then
  gives up for the day without telling the companion to mention it.

**Privacy.** Image prompts carry looks and a scene only, never chat content, the user's name or memories, so not
having zero retention here exposes nothing from the conversation. The generated files live in the app's images
folder, so backups include them and deleting the companion deletes them.

### Item 5: the model pool (step A5)

**What he asked for.** Any model about as smart as DeepSeek V4 Flash or better, zero retention, unrestricted, and
near Flash's off-peak price, used in rotation by availability and price, with the checking done by the app so
nobody has to recheck it.

**The pool in `models.json`.** A new `pool` block lists the candidates (the table in section 1, item 5) with a
quality score on the Artificial Analysis scale and a tier: main, close (used half as often), or vision (only for the
two jobs that read pictures). It also holds the price ceiling, $0.15 per million input tokens and $0.60 per million
output (DeepSeek's own off-peak Flash price), how many pool models one call tries (3), and how often the app
rechecks (every 24 hours). Embeddings are left out. The block is ignored by older app builds, which route by each
job's own model as before.

**How a call is routed.** For each job, unless he has pinned a model or set his own turn-taking list in Settings
(those still win), the router takes up to three pool models in a weighted rotating order: higher score and lower
price come up more often, close-tier models half as often, and the order moves on each day (or each call, if his
turn-taking setting says so). Those calls carry OpenRouter's `max_price` set to the ceiling, so a provider above it
is never used, and `zdr: true` as always. If none of the three answers, the job's own model and fallback are tried
without the ceiling, so a reply never stops over price alone. Every job's own model is now DeepSeek V4.1 Flash 1214
with 1017 as fallback (the picture-reading jobs fall back to the V4 Flash vision model), so even the last resort is
at the bar.

**How the pool keeps itself current.** Once a night, after the behaviour check, the app checks every pool model:
OpenRouter's endpoint list for it (is it still listed, is any provider up, does any charge under the ceiling), then
one tiny zero-retention call under the ceiling, which proves a zero-retention provider serves it at an acceptable
price right now. A model that fails is left out until its next check. Real calls feed the same picture between
checks: a pool model refused for price or for having no zero-retention provider is skipped for a day and comes back
by itself after that. A key, credit or spending-cap problem never counts against a model. This replaces the
round 1 idea of a script to run by hand (old step B9); B9 is now the screen that shows the pool's state.

**What the check costs.** It runs in the app on the phone, on his OpenRouter key, and uses nothing of Claude Duet's.
The endpoint lists are free. Each tiny call is about 20 tokens in and a word out, so nine models cost roughly a
hundredth of a cent a night at the ceiling price, a few cents a year. The worst case, a model that insists on
reasoning and uses its whole allowance, is under a cent a night. A weekly check would save almost nothing and
leave a model that stopped working in rotation for up to six days, so it stays nightly (`recheckHours` 24, which a
behaviour release can change without a new app).

**What still needs a person.** Adding a new model to the candidate list is a behaviour change (a line in
`models.json`), because a model's quality can't be measured from a price list. The scores in the file are a snapshot
from 18 Dec; the two older V4 Flash snapshots carry an estimated 30, since the index doesn't list them separately.

---

## 4. Build order

Strict order. Each step leaves the app working and `:core:test` passing. Steps marked **risky** touch the data
model, storage, keys, cost limits or the behaviour loader, and Claude writes them first, as in round 1.

### Part A: Claude first (risky), built on this branch

All five are written, with tests, and pushed with `[skip ci]`. They were compiled here with the Kotlin compiler as
far as this machine allows (no new errors in the core code); the full test run and the app build wait for CI, which
runs only on his word because it signs and publishes a test build.

- **A1. Key check** (item 1). **Risky: keys.** As in section 3. Core: `OpenRouter.kt` (`keyInfo`, `KeyCheck`,
  `Router.checkKey`, `checkReply`), `KeyCheckText.kt`. App: first run's Your key step and Settings > Keys. Tests in
  `PoolTest.kt`.
- **A2. Card fields.** **Risky: data model.** `CharacterCard.appearance` and `picks` with empty defaults. Appearance
  is readable and settable through `SuggestFields` but is not in its list of names, so a card without it keeps the
  same empty-field list and the same profile hash, and no profile reads as out of date. `suggestContext` adds a
  "How they look" line only when it is filled; the compose prompt adds "How you look"; card export adds an
  Appearance line; card history names the field "How they look". Evolution can't change it, and the Companion 2
  snapshot is unchanged. Tests in `AppearanceFieldTest.kt`.
- **A3. Option catalogue core.** **Risky: behaviour loader.** `OptionCatalog.kt`: `OptionFile`, `OptionItem`,
  `OptionPart`, loading from `settings/options_<field>.json` (a missing, broken or misnamed file is simply absent,
  so older releases still load), `OptionFit` (far both ways, age window, needs, relationship kind, near first,
  seeded shuffle, the text from picks, room left in a part), `OptionValidator` (ids, parts, references, label and
  text length, banned words, under-18 age rules, alike labels, counts on complete files). Seed files
  `options_work.json` (11 options) and `options_appearance.json` (19). Tests in `OptionCatalogTest.kt`, including
  the validator over every repo file and a check that the update server carries the files. The prompt for "Write
  it from my picks" is left to B1, with a built-in default so older releases load.
- **A4. Image core.** **Risky: privacy exception, cost limits.** As in section 3: `ImageGen.kt` (`ImageGenConfig`,
  `ImagePrompt`, `ImageSanitiser`, `ImageMaker`), `OpenRouterClient.generateImage` and `generationCost`,
  `Router.generateImage`, the `images` block (off). Tests in `ImageGenTest.kt`: two takes in order, an image at
  $0.07 stops the next take and everything after with the notice, an unconfirmed cost counts as over, a listed
  price over the limit or never seen means no call, the last known price is used offline, the allowance stays 2 to
  4 and asked-for pictures don't use it, the sanitiser cases, the request body (`b64_json`, `max_price.image`, no
  `zdr`), and the daily cap counting an image at the limit when its cost is unknown. Not built yet: storing the
  generated files and records (`CompanionImages`, part B7) and the appearance sheet from picks (B5).
- **A5. The model pool** (item 5). **Risky: routing and cost.** As in section 3: `ModelPool.kt` (`ModelPool`,
  `PoolPick`, `PoolKeeper`), `Router.plan` with pool tries under `max_price`, the day-long marks for over-price and
  no-zero-retention, `refreshPoolIfDue` from the nightly work, and `models.json` with the pool on and every job's
  own model moved to V4.1 Flash 1214 with 1017 behind it. Tests in `PoolTest.kt`. Existing tests run with the pool
  off (`repoBehaviour()` switches it off unless asked), so they keep testing each job's own chain.

Then Claude writes the review notes and hands over. Review point 0.

### Part B: DeepSeek in Cline (MiMo expands each into a step in `deepseek-spec.md`)

- **B1. Picker component.** `OptionPicker` (parts as sections, chips, near first, "More", search, Clear, picked
  count, "Write it from my picks"). Uses `OptionFit` only; no rules of its own.
- **B2. Catalogues.** Write every file in the table in section 3 (as `behaviour/settings/options_<field>.json`, status
  seed until full, then complete), one part at a time, to the validator's rules.
  Expand `tags.json` by 25 to 30 per group with near and far. This is the long step.
- **B3. Picker on the screens.** First run (Basics: work; Personality: personality, tags, values, interests; Their
  story: life so far, home, family, friends) and Who they are, each field with its picker under the text box.
- **B4. Suggest, improved.** Six options, seeded, varied, "More ideas", no repeats in a session.

Review point 1.

- **B5. How they look.** The first-run step, the Who they are section, profile draft, Pictures' "Build from
  descriptions".
- **B6. Pictures settings.** Settings > Pictures: on/off (off by default; turning it on is what finally uses the
  `images` block), the two models in take order, resolution, pictures a day (2 to 4), the per-image limit (fixed
  at $0.05 here, editable lower only), today's count and cost, the stop notice with Turn back on
  (`ImageMaker.resume`).
- **B7. The profile set.** "Make their pictures" in Pictures, with cost shown before tapping.
- **B7 also stores pictures:** each kept take joins the 10-picture set through `CompanionImages`, and the unkept
  take's file is deleted. Generated pictures live in the images folder, so backups carry them.
- **B8. Pictures in the chat.** Outreach planning of picture moments, the picture bubble showing both takes side by
  side (tap one to keep it), requests from the user.

Review point 2.

- **B9. Pool status** (item 5). Settings > Models gets a "Model pool" page: each pool model with its state from the
  last check (up, or why it is out), the provider and price it was served at, when it was checked, and a "Check now"
  button that runs `poolKeeper.refresh(force = true)`. No setting changes routing here; pinning a model stays where
  it is.
- **B10. Full test pass and review notes.** Every new screen reached from first run and Settings; every new
  string; `:core:test`; CI build.

Review point 3, then Claude reviews the whole round and an audit plan follows, as in round 1.

### Part C: the owner

- **C1. Raise the behaviour version** to 24, with `MIN_APP_BUILD` set to the round 2 build, only on his word. CI
  tags `behaviour-v24` at once and that can't be undone, so it waits until the review and audit are done.

---

## 5. What could break, and what guards it

| Risk | Guard |
|---|---|
| Old cards or backups lose data | A2 defaults and decode tests; the blank-companion guard stays protected |
| Companion 2 rejects the snapshot | Snapshot unchanged; byte-for-byte test |
| An older behaviour release crashes the new app | Optional files and prompts (A3) |
| Catalogue slop: near-duplicates, contradictions, unsafe words | Validator written before the lists, run in tests |
| A pick contradicts typed text | Text wins; the impact check on save catches it |
| Image costs creep | Price gate before, cost check after, hard stop, daily allowance, daily cap |
| Requests refused or account flagged | Sanitiser, age gate, one plain retry, then stop for the day |
| Chat leaks into image prompts | Prompts built only from appearance and life plan; test |
| Release by accident | No VERSION change until C1. Part A pushed with `[skip ci]`; CI, which signs and publishes a test build, runs only on his word, and can't tag a behaviour release while VERSION stays at 23 |
| The pool picks a weaker or dearer model | Only listed candidates; price ceiling sent as `max_price` on every pool call; the nightly check and the day-long marks leave out a model that fails |
| No pool model answers | The job's own model and fallback (V4.1 Flash 1214 and 1017) without the ceiling, so replies never stop over price |
| The pool's daily check costs money | One tiny call per model a day, about a hundredth of a cent each, counted in the daily cap |
| An older app build gets the new `models.json` | It ignores `pool` and `images` (unknown keys) and uses each job's own model, now V4.1 Flash |
| Picture costs before the first take | Listed price check (no call if unknown or over), `max_price.image` on the call, takes made one after another |

---

## 6. Decisions

Settled on 18 Dec:

1. **Claude writes part A first**, as in round 1. Done on this branch (A1 to A5).
2. **Models:** a rotating pool of models about as smart as V4 Flash or better, zero retention, open-weight, near
   Flash's off-peak price, checked by the app itself (A5). GLM 5.3 Flash and the other weaker routes are gone.
3. **Pictures:** two takes each time, one from each model; he keeps one. The $0.05 per-image hard stop stays.
4. **Companion 2:** he changes Companion 2 so a new name makes a new companion; the prompt is in
   `docs/round-2/companion2-prompt.md`.

Still open:

1. **The first CI run.** Part A needs CI to run the full tests and build the app. That run also signs and
   publishes a test build he can install. It waits for his word.
