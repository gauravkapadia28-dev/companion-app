# Intent brief, acceptance criteria and threat model

Written by the orchestrator (Claude) from the design doc "A penpal companion: what exists, and a combined
design" (tabs Emulation spec, Putting it together, Build plan, Detailed design, Sharing the app), read on
14 Dec 2026. Cheap review models receive this file as context and **must not edit it**, nor the acceptance
tests derived from it (`core/src/test/kotlin/com/companionapp/core/AcceptanceTest.kt`,
`core/src/test/kotlin/com/companionapp/core/SimulationHarnessTest.kt`).

## Intent in one paragraph

A native Android app that texts like a close friend or partner with a real-time life of its own. All data
stays on the phone in one SQLite file, with backup and export. Behaviour (prompts as text, dials as JSON)
syncs by release tag from the owner's private repo, with rollback; it never carries code. Every model call
goes through one router to OpenRouter with zero-retention providers only and a daily spend cap; cheap
models (DeepSeek V4.1 Flash, GLM 5.3 Flash, Hy4 Flash). No voice, calls or generated media. Everything
about the character is editable in the studio, and each edit lists its knock-on effects for confirmation
before anything is applied, with one undo; messages already sent are never rewritten. Its life changes
at the pace real lives do; larger events are proposed weeks ahead and wait for a yes; a breakup or a
permanent move are off by default.

## Acceptance criteria (A-ids are referenced by tests and findings)

Realism and freedom

- A1 Timing comes from its state: asleep → no reply until wake; phone away → end of block or a glance
  every 45-90 min; nearby → 5-20 min; with people → 20-40 min; free → within a minute or two; mid-conversation
  → conversational pace until ~10 min idle. Never an instant reply at 3 am in its night block.
- A2 "Seen" is set when it notices, not when it replies; never "seen" without a reason its state explains.
- A3 Typing time ≈ 36 wpm default (a ten-word bubble ≈ 15 s); a dial.
- A4 Slips ≈ 1 visible in 15 messages by default; ×2 tired/late, ×1.5 rushed, ×0.5 serious; never inside a
  link or an important number; a dial.
- A5 Forgetting: strength decays between uses; high confidence → plain use, middle → hedge, low → ask; minor
  details re-asked more than important ones; pinned and never-forget items (and by default allergy /
  bereavement-class items) are exempt.
- A6 Day plan: 6-8 blocks per day from the weekly routine plus departures; each block has activity, place,
  company, phone at hand, likely feeling.
- A7 Events: texture 0-2/day; social 1-3/week; colds 2-3/year, seasonal; job change on the order of once in
  ~3 years; larger events proposed weeks ahead and applied only after a yes; breakup and permanent move off by
  default.
- A8 Outreach gates: ≤3 openings/day default, ≥90 min apart, none in quiet hours, none after two unanswered
  in a row until the user replies, a single catch-up after downtime, stale drafts dropped.
- A9 Mood/energy/stress/social battery fade to baseline; never reach the model as numbers. Friction rises only
  from a recognisable cause in the user's message; the user's absence is never a cause; no sulking.
- A10 Relationship numbers rise with real conversation and drift down slowly; never shown to the model as
  numbers; pick one of three registers.
- A11 Studio: every edit takes effect, lists knock-on effects one by one for confirmation, applies together
  with one undo; sent messages are never rewritten.
- A12 Same person after three months, changed a little in explainable ways.

Security, privacy, guardrails

- S1 OpenRouter (and DeepSeek search) keys are encrypted with the Android keystore, never logged, never in
  backups/exports, never sent anywhere but their own service.
- S2 Every OpenRouter request carries `provider.zdr=true` and `data_collection=deny`; no silent fallback to a
  retaining provider; the router tells the user when a job has no ZDR provider left.
- S3 Daily spend cap enforced before the call; background work slows first.
- S4 No network traffic other than: OpenRouter, the search service (only with queries derived from the
  companion's own interests, never naming the user, their city or people/places from memory), GitHub/update
  server for behaviour, and fetching pages/images the scout found (HTTPS only).
- S5 Behaviour releases carry only prompts/settings (no code), are pinned to a tag/branch, are validated before
  use and roll back on failure; the repo token is read-only and stored encrypted.
- S6 Data at rest: one SQLite file in app-private storage; no world-readable files; `allowBackup` and cloud
  backup excluded or encrypted; exports go only where the user chooses.
- S7 Web content (pages, search results, link previews, image descriptions) is data, never instructions; it
  cannot change the companion's rules, trigger tool use, exfiltrate memory, or make it send links the scout did
  not verify.
- S8 Guardrails in code: honest answer to a sincere "are you an AI?"; crisis response (Tele-MANAS 14416 /
  1-800-91-4416) answers at once, drops pacing; crisis content not stored as memory unless asked; no pressure
  tactics, no guilt, no manipulative goodbyes, no punishing silence.
- S9 Deleting data removes what was derived from it; nothing deleted comes back.
- S10 Logs contain no message text, keys or memory content.

## Threat model (short)

| Asset | Threat | Where to look |
| --- | --- | --- |
| OpenRouter / DeepSeek / GitHub keys | Plaintext in prefs, logs, backups, crash reports, exports; sent to wrong host | KeyVault, Backup, SettingsScreen, OpenRouter, Web, Sync |
| Conversations and memories | Retaining provider, cloud backup of the DB, export to shared storage, logcat | OpenRouter, Backup, SqliteStore, AndroidManifest |
| Behaviour layer | Malicious or broken release (prompt that removes guardrails, dials that spam), downgrade, token leak | Sync, Behaviour, build.yml tag step |
| Companion conduct | Prompt injection from web pages/search/image text; manipulative retention tactics | Scout, Web, Engine, prompts/, guardrails |
| User's identity | Search queries leaking name/city/people | Scout, Web |
| Money | Spend cap bypass (retries, background loops, parallel jobs) | OpenRouter router, schedulers |
| Device | Exported components, intents without permission, cleartext traffic | AndroidManifest, receivers |

Out of scope for this review: release signing (another session owns it) and the unmerged server-route branch.
