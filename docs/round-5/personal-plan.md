# Companion · development plan

Build a complete personal version before showing it to the user. Use fictional data, simulated conversations, fake providers, offline builds and Android emulators. Development requires no personal phone, selected API budget, live trial or user feedback. Each assignment includes its own failure tests and fixes. Later audits are independent checks.

The [existing inventory](personal-audit/Audit.md) at 3fd1289 maps 49 requirements to implementation and evidence. Reuse the [PRD](prd.md), [technical checks](technical-planning.md) and [handoff](handoff.md). Personal development comes first, then Companion 2. Wider release and TalkBack remain deferred.

## Import decision

Treat a different version as an update to the same companion when the user wants continuity. If they want an independent version with its own history, use the fresh-start path. Keep one active companion. No version browser, parallel profiles or automatic merging.

When importing over an existing companion, ask what to do before changing data, regardless of name or Companion 2 connection. Show the current and incoming names and the consequences of each choice.

| Choice | Expected result |
|---|---|
| Update this companion | Preview replaced and removed profile details. Keep identity, Chat, memories, photos and life history. Preserve valid associations only. Recheck changed plans, permissions and pending actions. A card update never rewinds history like a backup restore. |
| Start fresh | Explain that this replaces the current companion. Offer backup before explicit replacement confirmation. Create a new identity with only permitted card content. No inherited private history, grants, pending work or associations. Leave sharing off. |
| Cancel or Back | Leave the current companion, data and permissions untouched. |

DataScreen currently offers to retain Chat and life, and its conditional identity question concerns sharing. Verify local data isolation separately. Reuse existing replacement and recovery mechanisms. If a safe switch cannot complete, preserve the original and explain why.

## Customisable conversation

Use existing controls in How they text, Closeness and Messages they start. Fill missing controls there. Avoid a single naturalness score or a fixed personality for everyone. Make the following checks part of B09 and repeat them through B12–B14.

| User choice | Simulated check |
|---|---|
| Voice and conversational style | Replay the same news with concise, direct settings and a more expressive style. Check length, phrasing, preferred names and excluded words against each configuration. |
| Warmth and relationship pace | Vary warmth while holding trust and familiarity fixed. Check a close friend and a new acquaintance separately. Never invent shared history or override a boundary. |
| Initiative | With the same eligible event and clock, compare texting first off, allowed, quiet hours and daily limit reached. Check spontaneous contact separately from an agreed reminder. |

Change one setting at a time, save, reopen and inspect the effective instructions, selected evidence and resulting app actions. Replay scripted compliant and conflicting replies. Check overrides, reset and unsent messages after edits. Review paired transcripts for relevance, repetition and consistency. Scripted replies verify app behaviour and cannot establish how a live model will sound.

## Execution checklist

Use the [queue](build-queue.md) as the single detailed checklist. The [assignment catalogue](assignments.md) covers every open row. Numbers count boxes from one within each section, including completed boxes, and match the [audit notes](personal-audit/Audit.md#evidence-by-section) for B06–17. Follow the [parallel work plan](team-plan.md) for dependencies and handoffs. Start each row with the existing test or a failing reproduction, change only demonstrated gaps, then rerun affected checks.

| Done | Assignment and queue coverage | Evidence required to move on |
|---|---|---|
| [ ] | 1a. B05.2 first, then remaining B05 routes | On API 37 open duplicate-label custom and saved hits by ID, check Back and scroll, move one identical sibling, restart and verify both destinations, links and Unfiled. Complete field and Help route coverage. |
| [ ] | 1b. B04.1 and B04.3 | Reconcile editor comparison evidence. Interrupt nested edits and Settings with an unsent quote, text and photo. Verify a single recoverable draft and the exact return target. |
| [ ] | 2. Early identity and recovery checks, B16 1–3 | Run the experiments below first. Establish identity, replacement and recovery rules for current data. Resolve unsafe behaviour before dependent changes. Keep B16 open. |
| [ ] | 3. Provider boundaries, B06 1–5 | Capture final fake requests for every role including shared keys. Seed private markers outside the sample and require zero leaks. Test interrupted replacement, redacted history, unavailable models, two attempts racing for one allowance and late billing exactly once. |
| [ ] | 4. Editor, B07 1–4 and B08 1–4 | With stable IDs, merge and split two Leelas across restart, cancel nested edits, distinguish correction from change. Check dated stays, separate outfits, interest exclusions, overlapping jobs and one-off shift changes through Android controls. |
| [ ] | 5. Voice and memory, B09 1–4 and B10 1–4 | Compare identical prompts across relationships and settings. Require scoped exceptions, preserved overrides and one effect per apology replay. Trace evidence, forget one fact, reject stale drafts and embeddings, check final payload and conflict-aware undo. |
| [ ] | 6. Helper, B11 1–4 | Connect editor actions and review state to current drafts. Compare preview to final request. Interrupt partial acceptance, recover one accepted edit, retain pending rows and invalidate only affected suggestions. Verify installed guidance. |
| [ ] | 7. Conversation and daily life, B12 1–5, B13 1–3, B14 1–4 | Return from a quote 500 messages back with photo draft intact. Exercise receipts, provider switch, interrupted Retry and atomic local save. Compare all six Today/Chat/Diary orders. Replay duplicate wakes, expiry, denied alerts, reboot and interrupted delivery. |
| [ ] | 8. Pictures and discovery, B15 1–4 | Compare bytes and context with preview. Kill the process during save, recover the original and retry locally with zero calls. Test two takes, late cost, cap refusal, withdrawn sharing, excluded lookup and offline results. |
| [ ] | 9a. Final data coverage, B16 1–5 | After B11–B15, reconcile every stored field with transfer, deletion and pending-work rules. Repeat replacement and recovery checks with completed features. Round-trip legacy and current formats, revoke during work, delete and reopen. Verify signed update rejection and rollback offline without profile regression. |
| [ ] | 9b. Android simulation, B17 1–3 | Walk S00–S17, installed guide, Back and invalid routes. Fix missing controls and inconsistent labels. Run offline regression, builds, lint, [performance and device checks](technical-planning.md#what-must-still-be-verified) and [both owner journeys](prototype-review.md#owner-tasks--about-25-minutes) on emulators where applicable. Repeat affected paths and assemble the [review packet](build-process.md). |

Record revision, fictional fixture, device/API, expected and observed result, and outstanding failures in the [build log](build-log.md). Keep phone-only criteria open until observed. Record hardware-only observations separately without making them development dependencies.

### First safety experiments

* Import unrelated Minas with overlapping person IDs, first without a link, then with one. Compare old and new links, private notes, photos and Chat against separate fixture inventories. Cancel must preserve the original. New person must inherit zero old associations. Check the explicit same-person path against format rules.
* Give generations A and B distinct database and photo markers. Truncate B and require rejection with A intact. Interrupt restore and switch separately before and after commit. Cold start must yield complete A before commit or complete B after it, never mixed. Old grants, routes and workers must fail after replacement. Pending work must wait for review.
* Repeat with a renamed update and an independent version of the same card. Interrupt each path during replacement. Verify the selected identity and history after restart, including when IDs overlap.

## Development exit

Run both journeys from clean and upgraded fictional installations. Cover offline use, denied permissions, interrupted saves, restarts and stale responses. Fix reproducible defects and rerun affected paths before presenting the finished build. Keep hardware-only B17 evidence open under the checkpoint. No feedback round or later audit substitutes for these checks.
