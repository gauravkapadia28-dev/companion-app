# First parallel checks · 3fd1289

The [checkpoint](handoff.md) controls integration. These are local test designs for the initial assignments. Only the B05 cases below have new execution evidence. No paid workers or provider requests were used.

## B05.2 · Search destinations

On a disposable API 37 emulator, activate Mina with only a name. Stop the debug app. In the fictional character record seed fields a and b labelled Meadow and c labelled Meadow View. Put entries one and two in a, both Meadow Finch tagged bird, with notes Amber and Slate respectively. Verify the fixture bytes before launch. This setup bypasses creation and editing.

1. From Chat tap Mina → Edit details → Search profile. Search for Meadow. Open Meadow (1 of 2), then (2 of 2). Expect Meadow Finch with Amber then Slate, each with bird.
2. Open the two empty field results. Expect Meadow for b and Meadow View for c. After each of the four visits use system Back and compare the query and tapped row's centre with their previous values.
3. Stop the app, seed only two as Unfiled, cold start and repeat the search. Filter to Unfiled. Only Slate should open. Remove the filter and verify the first entry still opens Amber.

The first two steps passed. See the [build log](build-log.md) for cold-start evidence. The Android search passages have no move control. The separate B05SearchTest.movedTwinKeepsItsOwnNoteAndLinksAcrossCardReloads uses ProfileDetails.move from a to b and then Unfiled, serializes each card, checks both linked records and filters, deletes two and rejects its stale reference. This covers the core codec. The later ac7619a build log covers editor moves across process death.

## B06.5 · Comparison privacy

GrowthScreens.kt lines 58–72 uses Engine.preview for the current model, optional changed card and trial models. Engine.kt lines 1830–39 includes the card, history and recalled memories. The screen promises nothing is sent. Treat comparison as unsafe for personal data pending a fake transport capture.

Seed distinct Bio, Chat, pinned recall and plan markers. Edit the sample to SAMPLE382. In OpenRouterAuditTest capture decoded requests for two approved models with a shared fake key. Require only the edited sample as user context, no private markers in diagnostics and zero requests on cancel or budget refusal. Compare Chat, learning, plans and selection before and after. Selecting separately must issue no new request. Preserve EvolutionTest's edited-character preview as a separate control.

## B16.2 · Card identity

Compare DataScreen.kt lines 198–216 with Evolution.importCard. Name changes currently imply a new person even on explicit update. Same-name imports without a link can skip a decision. Repeat with and without a grant, two Minas sharing act_1, an original private note and one pending message. Use UndoKeepsNewerTest and SharingForgottenTest fixtures.

| Decision | After reopening |
| --- | --- |
| Cancel | No writes, same note, history, grant state and pending work |
| Update, including rename | Same identity, unrelated history and activity associations retained |
| Fresh, including same name | Old note and history isolated, grant retired, old worker rejected |

Check the Android prompt separately from direct core import. Do not treat a link reset alone as a fresh start.

## B16.3 · Interrupted replacement

Pair the database and photo markers A/A and B/B. Extend AD3RecoveryTest and RestoreRecoveryTest with a fake worker and an outstanding grant.

| Interruption | Expected on two further starts |
| --- | --- |
| Truncated input or before commit.record | A/A intact |
| After commit.record | B/B, pending work held, old grant and background permission invalidated |
| After consumeRestored but before initialize completes | Same as committed, one generation increment, zero automatic calls or late A publications |

CompanionApp.runStartupRecovery consumes the marker before initialization. Check a second kill here against uninterrupted startup. Trace switching independently before applying these expectations to it.
