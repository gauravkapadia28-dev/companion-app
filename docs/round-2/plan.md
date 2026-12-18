# Feedback round 2: plan

18 Dec 2026. Written by Claude (Opus) from Gaurav's seven feedback items and the code on `claude/round-1-cline`
at 036fef6 (PR 27, unmerged; behaviour version 23, build 149). Everything in this round is built on top of that
branch, so if PR 27 changes after his on-device test, those changes are merged into the round 2 branches first.

Not to be confused with the older `docs/plan-round-2.md` (15 Dec, items 2 to 13 of the earlier v2 brief, all
merged). This folder, `docs/round-2/`, is the feedback round that follows round 1 in `docs/round-1/`.

Files in this folder:

- `plan.md` (this file): answers, the plan, and the build order.
- `mimo-prompt.md`: the prompt for MiMo V2.6 Pro to expand this plan into `docs/round-2/deepseek-spec.md`.
- `deepseek-prompt.md`: the prompt for DeepSeek V4.1 Flash (Cline) to build from that spec.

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

Yes, with care. Backup (`app/.../Backup.kt`) is a full swap, not a merge:

- **Back up** writes the whole database (chat, memories, summaries, its life, feelings, history, settings, cost log)
  and every photo into one zip. Keys are never in it.
- **Restore** checks the zip, then replaces the whole database and the photos folder, and restarts the app. Nothing
  of the companion that was there survives unless it was backed up first.

So the safe routine is: back up companion A, restore companion B's backup, use B, back up B, restore A's.

What is lost or overwritten, and the risks:

1. **Anything since the last backup.** Restoring B throws away everything A did since A's last backup. There is no
   "back up first?" prompt today.
2. **Settings travel with each companion** (they live in the database), so each one keeps its own models, cap,
   quiet hours and pacing. The OpenRouter and DeepSeek keys stay on the phone and are shared.
3. **The daily cap is per backup.** The cost log is in the database, so on a day you switch, the cap only sees
   what the restored companion spent. Two companions on one day can together spend up to twice the cap. The
   OpenRouter key's own limit, if set, still holds.
4. **Companion 2 sharing.** The snapshot sent to Companion 2 always carries the same id,
   `companionapp.character` (`core/.../IntimacyBridge.kt:100`). Pressing Update after a switch overwrites A's
   copy in Companion 2 with B. This is the biggest trap.
5. **Character card import is not a switch.** Settings' "load a character card" (`Backup.importCard`) only
   replaces the card. B's name and personality would sit on top of A's memories, life and chat, which mixes the
   two. Use full backups to switch.
6. **Timers.** Restore restarts the app and the app reschedules from the restored database, so B's planned
   messages take over. A message A was about to send is dropped with A's database; nothing of A is sent as B.
7. **Older backups.** A backup from an older build is moved to the current card shape on start
   (`engine.migrateData()`), so it works, but it can't be restored into an older build afterwards.
8. **Behaviour version.** The record of which behaviour release is active is in the database, so a restore can
   briefly point at an older release; the check at start-up moves it forward again.

No change is planned for this round. If he wants switching as a real feature later, the small version is a
"Companions" list that keeps one backup zip per companion in the app's own storage, backs the current one up
before every switch, and gives each one its own Companion 2 id.

### Item 5: the models the app routes between

**Zero retention is enforced in code, not trusted.** Every chat and embedding call sends
`provider: {zdr: true, data_collection: "deny"}` (`OpenRouter.kt:81-87` for chat and `:142-145` for embeddings), and the comment there says a
behaviour release can't turn it off. If no zero-retention endpoint is serving a model, the call fails and the
router moves to the fallback; it never falls back to a provider that keeps data. That part I verified in the code.

**Which models the app actually calls** (`behaviour/settings/models.json`, version 23):

| Model | Jobs | On his list? |
|---|---|---|
| `z-ai/glm-5.3-flash` | reply (compose) and 20 other jobs | No |
| `tencent/hy4-flash` | read, capture, continuity | No |
| `deepseek/deepseek-v4.1-flash-1214` | vision, picture reading, image prompt, profile draft, and the fallback for most jobs; second model in the reply cycle | Yes (the "41" row) |
| `deepseek/deepseek-v4-pro-0813` | evolution, consistency; a reply trial model | No |
| `z-ai/glm-5.3` | shaping, shaping seed, impact, replay review, sim review | No |
| `qwen/qwen3-embedding-8b`, fallback `nvidia/nemotron-3.5-embed-1b` | memory search | No |

Outside OpenRouter, the optional DeepSeek key is used only for DeepSeek's Search and Fetch API (web searches for
the companion's interests). Those requests carry search terms, not chat text, and are not covered by zero
retention.

**Unrestricted.** All the chat models above are open-weight models. OpenRouter's pages for them show no
moderation layer, so nothing between the app and the model filters requests. What I can't verify from here is how
each model behaves on its own: open-weight models still refuse some things from their own training, and the
GLM and Hy4 models may avoid some political topics. "Unrestricted" in his sense holds for the route, not as a
guarantee of the model's behaviour.

**His list, checked.** Treat it as a rough guide, as he said.

- The `deepseek-v4.1-flash-1214` "41" is a different scale, not a worse model. OpenRouter's page for 1214 shows an
  Artificial Analysis Intelligence Index of 41.0 (max reasoning). The other rows (86 to 91) are on another scale.
  On the Artificial Analysis scale the September V4.1 Flash scores about 39, so 1214 is level with or slightly above
  its siblings. GLM 5.3 Flash, the app's main reply model, shows 28.0 on the same scale.
- `z-ai/glm-5.3:free` marked as zero retention looks wrong. Free variants usually log prompts; I'd leave it out
  unless OpenRouter's ZDR list shows it.
- The list leaves out the models the app relies on most (GLM 5.3 Flash, Hy4 Flash, V4 Pro, GLM 5.3, the embedding
  models), so it can't confirm or rule them out.
- I couldn't check provider by provider which endpoints are zero retention. OpenRouter's list of ZDR endpoints
  needs a management key, and this environment can't reach openrouter.ai. The model pages I could read show
  prices and providers but not retention. Step B9 adds a small script he can run on his own computer that asks
  OpenRouter, with his key, which providers actually serve each model under zero retention.

**How many options near V4 Flash.** Counting his list's zero-retention rows only, with V4 Flash's 86.11 as a guide
rather than a cutoff: **10 models across 44 provider listings** (12 more listings across 5 models are non-ZDR, last
resort only).

- Above 86.11 on his scale: Inkling 2 Small (1 listing), V4.1 Flash 1017 (13), V4.1 Flash (3), V4 Flash 0731 (4),
  MiniMax M3.1 Flash (3), V4 Flash Vision Exp (1), Nemotron 3.5 Super VL (1).
- At it: V4 Flash itself (1).
- Close below: GLM 5.3 free (1, doubtful, see above).
- On another scale: V4.1 Flash 1214 (16 ZDR listings in his list; OpenRouter shows about 50 providers in total).

Cheapest zero-retention rows in his list are all DeepSeek V4.1 Flash versions: 1214 from $0.016 in / $0.065 out per
million tokens, 1017 from $0.02 in / $0.115 out. That is at or below GLM 5.3 Flash's cheapest listing on
OpenRouter today ($0.042 / $0.184). Whether to move the reply model and the other everyday jobs from GLM 5.3 Flash
to a V4.1 Flash version is his call; it is listed under decisions, and nothing in this plan changes the models.

### Item 6: Muse Image 2 and FLUX 3.1 Image

Both are on OpenRouter (checked on their OpenRouter pages on 18 Dec 2026):

| Model id | Released | Price | Provider | Reference images |
|---|---|---|---|---|
| `meta/muse-image-2` | 16 Dec 2026 | $0.01 per image | Meta only | Yes, for keeping a subject consistent across a series |
| `black-forest-labs/flux-3-1-image` | 3 Dec 2026 | from $0.0075 per image (flat by mode and resolution; `quality` low or high) | Black Forest Labs only | Yes, up to 10 |

Neither page states a retention policy, so both are treated as not zero retention, which he said is fine. Both are
called through OpenRouter's Images API (`POST /api/v1/images`), which returns base64 bytes and a `usage.cost`
figure. That figure is what the $0.05 hard stop reads.

---

## 2. Ground rules for this round

The round 1 ground rules (`docs/round-1/deepseek-spec.md`, section 0) carry over, with these additions:

1. **No release, no signing, no behaviour version.** Nobody but the owner raises `behaviour/VERSION` (part C).
   Pushing a `claude/**` branch runs CI, which builds and publishes a test build; that is expected. It will not
   tag a behaviour release while VERSION stays at 23 (already tagged).
2. **Zero retention stays the rule** for every chat and embedding call. The only exception is the image job (A4),
   built by Claude, with a test proving chat and embeddings still force zero retention.
3. **Companion 2 sees nothing new.** Companion 2 rejects unknown fields, so `IntimacyBridge.Snapshot` stays exactly
   as it is. Appearance and picks are not shared until Companion 2 adds them first.
4. **The free-text fields stay the source of truth.** Option picks help write them and keep them consistent; the
   prompts still read the text. Nothing removes or rewrites what the user typed without their tap.
5. **Option lists are written once, offline, and shipped in `behaviour/options/`.** The app never asks a model for
   the whole list. At run time a model only sees a small sample.
6. **Old behaviour releases must still load** on the new app: new files and prompts are optional with built-in
   defaults (A3).
7. **No minors, ever.** Image generation runs only for a companion whose age reads as 18 or over, and no option or
   prompt describes anyone as young-looking, childlike or a teenager.

---

## 3. The plan, item by item

### Item 1: key check (step A1)

Add `OpenRouterClient.keyInfo()`: `GET /api/v1/key` with the key, returning `limit`, `limit_remaining`, `usage`
and `is_free_tier`. Add `Router.checkKey(model)` that returns one of:

- `BadKey` (401): "OpenRouter didn't accept this key." Stay on the screen.
- `NoCredit` (402, or `limit_remaining` at or below zero): "The key works, but the account has no credit left."
  Offer Continue.
- `KeyOk(modelOk, provider, problem)`: the key works. Then run a one-word check of the reply model through the
  normal job path (`call("check", ...)` using the compose job's settings: reasoning off, its fallback, the
  mandatory-reasoning memory, 64 output tokens). A model failure is reported as "Key works. GLM 5.3 Flash didn't
  answer just now (reason). You can carry on." and the screen moves on by itself either way.
- `Offline`: no network. "Couldn't reach OpenRouter. Check your connection." Offer Continue.

Use it on the first-run key step, Settings > Keys, and keep `ping` (fixed to send `{enabled: false}` and the same
token allowance) for the Testing screen. Tests with the fake client: the request carries `reasoning.enabled=false`;
an empty reply moves to the fallback; 401 stays on the screen; a model failure after a good key still moves on.

### Items 2, 3 and 7: hundreds of options that fit together

**What exists today.** Work, personality, values, interests, life so far, home, family and friends are free-text
fields on `CharacterCard`. Suggest (`SuggestContext.kt`, prompt `field_suggest_system.txt`) asks GLM 5.3 Flash for
three options at temperature 0.7, so the ideas are few and similar. Personality tags are the one fixed list: 270
tags in 8 groups in `behaviour/settings/tags.json`, each with `near` and `far` lists that already keep picks
consistent. That near/far design is what the new lists copy.

**The new option catalogues.** One JSON file per field in `behaviour/options/`, each split into parts. Every part
gets 30 to 40 options (the request was 20 to 30 more per part, and there is no list today, so 30 is the floor).

| File | Parts | Target |
|---|---|---|
| `work.json` | what they do; field or industry; where they work; hours and schedule; how far along they are; how they feel about it; how they get there; something on the side | 8 parts, 250 to 300 |
| `personality.json` | first impression; at their best; under stress; small habits; contradictions; how they show care | 6 parts, about 200 |
| `tags.json` (existing) | the 8 existing groups | 25 to 30 more per group, about 470 in all |
| `values.json` | what matters most; what they won't put up with; money; work and ambition; family and duty; faith or outlook | 6 parts, about 200 |
| `interests.json` | 10 kinds (making, moving, outdoors, screens, music, words, food, collecting, learning, people), plus how deep it goes | 11 parts, about 330 |
| `biography.json` | where they grew up; schooling path; first job; a turning point; a move; a loss or setback; something they're proud of; a past relationship (non-explicit) | 8 parts, about 260 |
| `home.json` | kind of place; who they live with; neighbourhood; how long there; what it's like inside; pets | 6 parts, about 200 |
| `family.json` | parents; siblings; how close they are; family role; extended family; obligations; a family tension | 7 parts, about 230 |
| `friends.json` | circle size; the best friend; kinds of friends; how they keep in touch; the group's dynamic; a friendship that changed | 6 parts, about 200 |
| `appearance.json` (new, item 7) | height; build; skin tone; face shape; eyes; eyebrows; hair colour; hair length; hair texture; hairstyle; facial hair; distinguishing marks (freckles, glasses, a non-graphic scar, tattoos, piercings); everyday style; colours they wear; accessories; how they carry themselves | 16 parts, about 400 |

Roughly 2,700 options in all, about 700 KB of JSON. Because the companion lives in his city by default, every list
includes options that fit life in an Indian metro alongside others, without making any of them the default, and
without tying skin tone, heritage or looks to the city.

**One option:**

```json
{"id": "work.hours.night_shift", "part": "hours", "label": "night shifts",
 "aka": ["works nights", "graveyard shift"], "text": "works night shifts",
 "near": ["work.role.er_nurse", "work.role.security_guard"],
 "far": ["work.hours.nine_to_five", "home.with.young_kids_alone"],
 "when": {"ageMin": 18, "ageMax": 70},
 "sets": {"sleepShift": 6}}
```

- `id`: `<file>.<part>.<slug>`, unique across all files.
- `text`: the phrase used when writing the field from picks without a model.
- `near`: options that sit well with it (shown first when it is picked).
- `far`: options that contradict it, in any file, and tag ids. Far is symmetric: the validator adds the reverse.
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
- `suggestContext` carries Appearance, so every other suggestion knows how they look.
- The Pictures screen's "Build from descriptions" starts from the appearance text, then adds what the photo
  descriptions agree on.
- An `AppearanceSheet` (core) turns picks and text into the stable trait line every image prompt starts with.
- Card export puts appearance into the description and picks into `extensions.companionapp`; Companion 2's
  snapshot does not change.

### Item 6: generated pictures (steps A4, B6, B7, B8)

**Jobs** in `models.json`:

```json
"image_gen": {"model": "meta/muse-image-2", "fallback": "black-forest-labs/flux-3-1-image",
              "resolution": "1K", "quality": "low", "maxUsdPerImage": 0.05,
              "perDayMin": 2, "perDayMax": 4, "zeroRetention": false}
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

### Item 5: route check (step B9)

`scripts/check_routes.py` for his own computer: reads `behaviour/settings/models.json`, and for each model asks
OpenRouter's public endpoints list for its providers and prices, then sends a one-token request with `zdr: true` to
see whether a zero-retention endpoint answers and which provider served it. It prints a table and writes
`docs/round-2/route-check.md`. It uses his key from an environment variable, never a file, and spends a fraction of
a cent.

---

## 4. Build order

Strict order. Each step leaves the app working and `:core:test` passing. Steps marked **risky** touch the data
model, storage, keys, cost limits or the behaviour loader, and Claude writes them first, as in round 1.

### Part A: Claude first (risky)

- **A1. Key check** (item 1). **Risky: keys.** As in section 3.
- **A2. Card fields.** **Risky: data model.** Add `appearance` and `picks` to `CharacterCard` with empty defaults;
  include them in `decodeCard`, card history, `SuggestFields`, `suggestContext`, card export/import, the profile
  hash. Prove with tests that an old card decodes unchanged, the blank-companion guard still holds, and the
  Companion 2 snapshot JSON is byte-for-byte the same.
- **A3. Option catalogue core.** **Risky: behaviour loader.** `OptionCatalog` (load `behaviour/options/*.json`,
  optional, empty if missing), `OptionFit` (the filter and ranking above), `OptionValidator` plus a test that runs
  it over the repo's catalogues, a small seed catalogue (about 5 options per part) so the UI has something to show,
  and optional prompts: a prompt not in the release falls back to the app's bundled copy, so older behaviour
  releases still load. Add `appearance` to `tags.json`'s allowed `sets` keys only if needed.
- **A4. Image core.** **Risky: privacy exception, cost limits, storage.** `ImageClient`, the `image_gen` job, the
  price gate and hard stop, the daily allowance counter, the sanitiser and age gate, the `AppearanceSheet`,
  `GeneratedImage` records (deleted with the character, included in backup), cost log entries. Tests: chat and
  embeddings still send `zdr: true`; an image costing $0.051 trips the stop and the next request makes no call; a
  missing cost counts as over; age 17 or blank refuses; the sanitiser removes names and banned words.

Then Claude writes the review notes and hands over. Review point 0.

### Part B: DeepSeek in Cline (MiMo expands each into a step in `deepseek-spec.md`)

- **B1. Picker component.** `OptionPicker` (parts as sections, chips, near first, "More", search, Clear, picked
  count, "Write it from my picks"). Uses `OptionFit` only; no rules of its own.
- **B2. Catalogues.** Write every file in the table in section 3, one part at a time, to the validator's rules.
  Expand `tags.json` by 25 to 30 per group with near and far. This is the long step.
- **B3. Picker on the screens.** First run (Basics: work; Personality: personality, tags, values, interests; Their
  story: life so far, home, family, friends) and Who they are, each field with its picker under the text box.
- **B4. Suggest, improved.** Six options, seeded, varied, "More ideas", no repeats in a session.

Review point 1.

- **B5. How they look.** The first-run step, the Who they are section, profile draft, Pictures' "Build from
  descriptions".
- **B6. Pictures settings.** Settings > Pictures: on/off (off by default), model and fallback, resolution, pictures
  a day (2 to 4), the per-image limit (fixed at $0.05 here, editable lower only), today's count and cost, the
  stop notice with Turn back on.
- **B7. The profile set.** "Make their pictures" in Pictures, with cost shown before tapping.
- **B8. Pictures in the chat.** Outreach planning of picture moments, the picture bubble, requests from the user.

Review point 2.

- **B9. Route check script** (item 5).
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
| Release by accident | No VERSION change until C1. CI on a `claude/**` push builds a test APK but can't tag a behaviour release while VERSION stays at 23 |

---

## 6. Decisions for Gaurav

1. **Should Claude write part A first** (my pick, as in round 1), or should DeepSeek build everything from the
   spec?
2. **Reply model.** Keep GLM 5.3 Flash for replies and everyday jobs, or move them to DeepSeek V4.1 Flash (1214 or
   1017), which scores higher on the same index and is cheaper in his list? Not part of this plan unless he says so.
3. **Picture models.** Muse Image 2 first with FLUX 3.1 as fallback (my pick, for face consistency from reference
   images), or the other way round?
