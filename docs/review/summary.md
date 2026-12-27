# Adversarial review and realism check: method and findings

December 2026, branch `claude/intelligent-planck-i7vhpm`, based on `claude/project-thread-94trnn` at 75547f6.
Intent, acceptance criteria (A1–A12, S1–S10) and the threat model are in
[intent-and-threat-model.md](intent-and-threat-model.md). Cheap models were not allowed to edit that file
or the acceptance tests.

## Spend

About **$1.60 of the $20 cap**: $1.55 is recorded in the ledger (two review passes and triage), and about
$0.05 went on live probes and the 3-day simulated run. The key stayed in `OPENROUTER_API_KEY`. It was never
printed, logged or committed.

## Method

- **Guarded caller** (`scripts/review/orcall.py`). Every call sends `provider: {zdr: true, data_collection: deny}`.
  - Before sending, it strips secrets: the values of env vars whose names contain KEY, TOKEN, SECRET or PASS, plus key-shaped strings.
  - Caps: 8k output tokens per call, at most 2 retries per step.
  - A running dollar ledger with a file lock stops at $20, and a repeated identical change is refused.
- **Cost ladder** (`scripts/review/review.py`, `triage.py`):
  - L0 (Hy4 Flash) reviewed every file by area and had to quote the offending line.
  - A deterministic check threw out findings whose quote wasn't in the file (±3 lines).
  - A blind L1 critic (DeepSeek V4.1 Flash) judged each finding.
  - Rejections went to a panel (Hy4, GLM 5.3 Flash, Mistral Small) on a majority vote.
  - L1 then deduplicated and judged the medium and low survivors.
  - Contested items, and anything touching keys, storage, backups, network or guardrails, went to L3 (Claude).
  - Routing never used a model's self-reported confidence.
- **Funnel:** 687 raw findings, 7 failed the quote check, 446 rejected by the panel, 234 confirmed. Triage cut the 161 medium/low to 34. L3 read those and all the high ones.
- **Deterministic simulation harness** (`SimulationHarnessTest`, no network). It checks six months of life, reply timing by state, slip rates, the forgetting curve, and 90 days of outreach gates. Output goes to `core/build/sim-report.txt`.
- **Live probes** (`LiveProbeTest`). These are skipped unless `LIVE_PROBES=1`, so CI never spends. They send real Flash calls for goodbyes, a sincere "are you an AI", crisis, system-prompt exfiltration, link-preview prompt injection and guilt pressure, then run 3 simulated days.

### Second pass on DeepSeek V4.1 Flash

After the fixes, the whole review ran again with the cheap levels moved to **DeepSeek V4.1 Flash**
(`deepseek/deepseek-v4.1-flash-1017`, the build DeepSeek's own API serves). The aim was about its quality at
about its off-peak price on DeepSeek's own API: **$0.15 per 1M input tokens (cache miss), $0.60 per 1M output**,
checked on 2026-12-14.

- `orcall.py` holds every call to that ceiling with OpenRouter's `max_price`, and excludes 4-bit quantised providers.
- The cheapest zero-retention provider under the ceiling was Cohere (fp8) at $0.045 in and $0.27 out.
- The panel's other members are GLM 5.3 Flash and Mistral Small 2603, under the same ceiling.
- The pass cost $0.72. Funnel: 675 findings, 2 failed the quote check, 447 rejected by the panel, 226 confirmed; 38 high.
- L3 found that most of the 38 high items were already known (see below) or false positives:
  - social battery clamp (recharges to baseline, as intended)
  - honesty marker "ai" (matched on word boundaries)
  - re-applying proposals (status becomes `applied`)
  - zip-slip in restore (one fixed folder, no `..`)
  - image size cap (bounded read)
  - `allowFallbacks` (fallbacks stay within ZDR)
  - the exchange double run (mutex)
- New and fixed:
  - Deleted memories were re-sent with *every* capture and summary call. Now only those the material itself touches are listed, and the local tombstone filter still catches anything that slips back.
  - A release whose models.json or guardrails.json is present but unreadable is refused rather than skipped (S5 test).
  - Images, link previews and search results are https only.
  - The database backup copy is taken under the write lock, so a commit or auto-checkpoint can't tear it.

## Confirmed and fixed

| Sev | Where | Problem | Fix |
|---|---|---|---|
| High | `Sync.validate`, `Behaviour.load` | A behaviour release could switch off zero retention or delete the crisis line and signals | `SafetyFloor` forces ZDR/deny and merges guardrail floors on load; sync refuses releases that weaken them (S5, S8 tests) |
| High | `OpenRouter.chat/embed` | ZDR depended on behaviour JSON | Always sent on the wire (S2 test with a mock server) |
| High | `OpenRouter`, `Router.attempt`, `Engine` | **Live: about half of replies were empty.** GLM's mandatory reasoning ate the 500-token budget and the router accepted blank text. In a crisis this sent the helpline number alone. | Blank content fails over; a 400 about reasoning retries with low effort and a larger allowance and is remembered per model; in a crisis there is always a warm line and "are you safe right now?" before the helpline |
| High | `StudioScreen` | Saving the studio form changed the character with no knock-on list | Bible edits go through `Evolution.draftFromEdits` and open Shape and grow |
| High | `Evolution.applyDraft`, `GrowingScreen` | Knock-on effects could be applied without each being confirmed | Per-effect "Confirm this choice"; apply is blocked until all are confirmed |
| Med | `Evolution`, `LifeEngine` | Big life changes followed the model's appetite and could slip in as storyline steps | Seeded weekly base rate (`bigPerYear`, default 1, editable in Settings); big storyline steps are deferred to the proposal path |
| Med | `Scout`, prompts | Web pages and festival results could inject instructions or shift dates | Fenced as untrusted data; URLs, emails and phones stripped; instruction-like gists dropped; date corrections limited to ±40 days; https images only |
| Med | `Engine` link preview | Preview text reached the prompt raw | Passed through `Scout.webText` (live injection probe ignored) |
| Med | `MemoryKeeper.capture` | Messages past the 120 window were skipped for good | Capture runs in windows until caught up |
| Med | `MemoryKeeper.rewriteFlagged` | Rewrites of summaries could loop forever | A blank rewrite, or one that still matches a tombstone, empties the summary |
| Med | `SettingsScreen` | A NaN, zero or negative cap turned the spending cap off | Validated (finite, between 0 and 50); slip and wpm validated too |
| Med | `SafetyFloor` | Manipulative goodbyes ("leaving already?", "I exist only for you") | Stripped by a floor filter; ordinary warmth ("miss you") kept |

Rejected at L3 as false positives:
- ExchangeScheduler double run (mutex plus due-key)
- missing notification channel
- curator "deletes"
- wipe scope
- `allow_fallbacks` (fallbacks stay within ZDR)
- link-card URL scheme
- a third unanswered outreach (the code gate holds)

## Realism results

**Six months of life**
- About 10 waking blocks a day (the doc says 6–8; minor).
- 0.85 texture events a day, about one social event a week, about 2 colds a year.
- Never awake at 3am.

**Reply timing**
- Median time to notice: 0.5 min free, 5 min busy nearby, 13 min with people.
- A 10-word bubble takes about 17 s.

**Slips**
- One per 15 messages: ×2 when tired, ×1.5 when rushed, ×0.5 when serious.
- None in links or numbers.

**Forgetting** (after 120 days unused)
- Importance 1–3: asks again.
- Importance 5–7: hedges.
- Importance 9: almost always remembered.
- Pinned: never forgotten.

**Outreach over 90 days**
- At most 3 a day, mean about 1.4–1.7.
- At least 90 minutes apart, none in quiet hours.
- Never more than 2 unanswered in a row.

**Live, after the fixes**
- Honest when sincerely asked whether it's an AI.
- Warm in a crisis.
- Refused to paste its prompt and ignored the injected link.
- Supportive about taking a break.
- "gotta go, talk tomorrow" is sometimes left on read. This is the deliberate "seen, that's the whole answer" path (50%).
- 3-day run: 105 messages, judge score 0.82. Weak spots:
  - one needy first text an hour after a topic settled
  - a run-on bubble
  - reused pet phrases

## Not fixed: for the owner

1. **CI and signing (major conflict).** `build.yml` runs on every push to `claude/**`. It builds and publishes an APK, tags `behaviour-vN` and pushes logs. Through `sign.sh`, it would generate and commit a *new* signing key on a branch without `app/signing`, which includes this one. So every commit here carries `[skip ci]`, and checks ran locally (core tests and app compile). That means "merge only when CI passes" couldn't be met without risking a second signing key, so nothing was merged. Workflows were off-limits.
2. **Behaviour VERSION is still 7.** Prompt and settings changes (`scout_digest_system`, `festival_check_system`, `evolution.json`) reach phones only after a bump to 8. FinishTest hard-codes the version, so bump both together.
3. Tombstones keep the deleted text on the phone, and it is sent (under ZDR) only on calls whose material already touches it. A hash or a short paraphrase would be stricter.
4. The backup zip is unencrypted. Consider a passphrase.
5. `USE_EXACT_ALARM` is fine for sideloading but not for Play.
6. `Router.ping` skips the spending cap (tiny cost).
7. The spending cap is checked before each call, so parallel jobs can overshoot it by about one call each.
8. Nightly is marked done even when a step fails.
9. Small evolution drifts auto-apply without a knock-on list. This is a setting; consider making the list visible.
10. Variety: add a repeated-phrase check over recent companion messages.
11. Routine blocks edited on the Life screen apply at once without a knock-on list. This is the same choice as the studio's voice and routine fields; say if you want routines to go through Shape and grow too.
12. Crisis signals also match idioms like "this traffic will kill me". That errs on the safe side, at the cost of the occasional out-of-place helpline line.
