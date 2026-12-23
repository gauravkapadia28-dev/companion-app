# Companion · Interactive prototype review

[Stage 2 PRD](prd.md) · [Helium build prompts](helium-passes.md) · [Planning tracker](tracker.md#prototype-handoff)

**Decision before Stage 3** · Can someone start a conversation with almost no setup, then add a whole life without losing control of what Mina knows? Use one mobile-first PWA for both journeys. Review it on the owner's phone when both work end to end.

The proposed build uses Helium in AI Studio over seven passes. Helium builds the prototype. The prototype itself runs locally with fictional data and labelled simulations. The review concerns how the app feels, what people can find and whether they can tell what changed. Model quality, Android performance and reliable background delivery need separate tests.

## Build order

Use the [pass instructions](helium-passes.md) with the PRD through pass 67. Keep a working copy after each pass. The builder checks each increment. The owner gets one coherent build and can try it without an account or keys.

| Pass | What becomes usable | Check before continuing |
| --- | --- | --- |
| 1 | First visit → Character → Chat, local saves and installable shell | Reopen an unnamed draft offline. Activate once with a name and reopen in Chat. |
| 2 | Mina's page, skipped topics, editing and simulated connection | Complete the quick start. Cancel connection and recover the unsent message. |
| 3 | Career / Student Life → Routines → Today → Chat | Change a shift by hand. The saved day changes everywhere. Cancel leaves it alone. |
| 4 | Bio → helper → source → review → corrected hours | Complete the deeper setup twice with different days. Reopening preserves the decision. |
| 5 | Guided creation, optional depth, linked people and custom details | Restart inside a side trip. Get back to the same open group and find a custom detail offline. |
| 6 | A reply's source and a change while away | Trace one memory back to a message. Move a muted plan without losing a separate reminder. |
| 7 | Phone, accessibility, offline and interruption checks | Replay both core paths independently on the same installed build. Prepare the review copy. |

**Depth budget.** Every creation topic should be possible to open, write in, skip and revisit. Spend most of the interaction work on the two core journeys. Passes 5 and 6 sample the harder connections across the rest of the PRD. If time tightens, cut extra examples first and list untested interactions. Never substitute a prefilled final screen for an edit in either journey.

## Prepare the phone

1. Use a stable HTTPS build URL and record the visible build ID. Open once online, install on the target phone and launch from its icon. Confirm the installed copy has the expected version. Make the browser URL available as a fallback. Report browser-only checks separately.
2. In the review controls, confirm **Reset to empty**. Close and reopen in airplane mode. Check First visit, typing, local saving and reopening. Reconnect. Keep review controls closed during ordinary use. All names, messages, pictures and provider checks are samples.
3. Have the Bio below ready to paste. Keep the expected results out of view. If reviewing alone, read one task at a time and write down surprises before opening the checks. A second person can take notes but should avoid pointing to controls.

## Owner tasks · about 25 minutes

### A · Starting with a name · 5 minutes

> You only know her name is Mina. Get to a conversation without connecting a service. Start writing something. Close the app and come back. Now tell the app how you know Mina and get back to what you were writing.

Try sending once. Back out of anything you aren't ready to do. What do you think Mina received? Where would you go to change the relationship again?

### B · Starting with a story · 10 minutes

Reset to empty. Start again with these words, leaving the name field empty at first.

> Mina studies accounting. On Fridays she works at the bookshop until 9 pm.

Get help putting the story in the right places. Use the sample connection if asked. Find out why it proposed those details. **Before accepting**, correct the shift to Thursday, still ending at nine. Keep the course and the job. Pause partway through, close the app and pick up where you left off.

Start chatting as soon as you're ready. Reopen the app. Find the schedule, then ask Mina “Are you working at the shop on Friday?” Compare her answer with what you can find about her week. Which words are still yours? Which details will she use?

### C · Exploring on your own · 5 minutes

Choose something about Mina that the app hasn't asked for. Save it in your own words. Leave halfway through another edit, go back and find the first detail again. Try changing your mind about the second edit. If you want an example, give Mina a keepsake from a trip with Leela.

On the separate **Conversation** sample, try finding out why Mina mentioned the 8:10 bus. Get back to her reply. If there's time, move the muted interview and see what she might still remind you about.

### D · Debrief · 5 minutes

- Where did you first pause or take a wrong turn? What did you expect to see there?
- What felt like work you had already done? What could stay tucked away until you ask?
- Which change were you least sure had taken effect? What would have convinced you?
- If we changed one thing before designing how the app works underneath, what would it be?

## Checks for the reviewer

Run these separately from the unprompted tasks. Record **unaided**, **needed a hint**, **blocked** or **untested** for each task. Record actual state separately. Someone can complete the taps and still misunderstand the result.

| Check | Evidence to look for |
| --- | --- |
| A · Entry | Skip and Create someone both lead to Character. No mandatory questionnaire, default relationship, greeting or permission prompt. A blank visit leaves no draft. A saved name alone doesn't activate Chat. |
| A · Return | Launch opens Chat after activation. Name → Edit details → Relationship reopens the skipped topic. Save and Cancel lead back to the same conversation without replaying setup. Text survives. A cancelled connection sends nothing. |
| B · Review | Pasting has no side effect. A requested suggestion shows its source and destination. Back returns to the same row. An unfinished review survives relaunch. Help alone can't answer a Chat message. |
| B · Result | Original Bio still says Friday. One course, one bookshop, one Thursday shift ending at 9 pm. Friday has no shop shift. Today on both days and a **new** reply agree. The reply makes no claim that all Friday is free. |
| B · Control | Reset. Keep Friday this time. Expect Friday in all three places. Then change it to Wednesday after activation, cancel, check Friday, save the change and check again. Old messages stay as sent. This catches a scripted Thursday success. |
| C · Return and trust | Verify the custom words after reopening offline. Check that the bus link opens the exact source, Back returns through the memory and explanation, and moving the interview keeps it muted without cancelling practice. |

Repeat the [late suggestion case](prd.md#while-help-is-running-and-on-return) with a job already entered. Hold the response, edit Friday to Thursday manually, release it and accept the remaining group. Repeat with a manual edit **after** the result appears. Both must produce the same single shift. Simulate a failed save once. Check the last successful state after restart and Retry with newer text on a separate run.

## Record decisions and close the review

**Owner feedback received** · “The prototype was much nicer than the earlier actual build.” Keep the prototype as the reference for the new character editor. The build ID, installed mode, specific visual differences and outcomes for A and B have not been recorded here. No need to repeat completed steps if evidence is available.

The owner requested **Suggest** beside every character text field, context-aware written and AI choices, memory in edits, whole-screen help and an in-app guide. See [S13](prd.md#s13--helper-and-suggestions). Check the following additions separately from the original prototype results.

- At phone width with the keyboard open, find Suggest on Name, Bio and a custom field. Try written options offline. Check the AI action is explicit and a filled field is preserved.
- Draft Career / Student Life as a screen. Edit one proposed answer and accept the rest. Check which activities and hours changed. Repeat with a remembered commitment and inspect what would be shared.
- From an unsent message, ask where to edit hours. Follow the guide link and return to the same draft. Confirm the helper never spoke as Mina.

Keep one row per observation. Record the build, phone, browser or installed mode and starting sample once above the table. Capture a screenshot only when it clarifies a problem. Keep the owner's phrasing separate from the proposed solution.

| Task / step | Outcome and what happened | Expected or owner quote | Cause | Decision and PRD section | Retest |
| --- | --- | --- | --- | --- | --- |
| | | | | | |

- **Prototype defect** · The build disagrees with a clear PRD rule. Repair the smallest affected pass and rerun the failed step and both core journeys. A lost draft, unexpected send, duplicate job or contradictory schedule invalidates the affected test.
- **Design issue** · The build follows the PRD but the owner struggles or wants something different. Record keep, change or defer with the reason. Revise the relevant PRD section and walkthrough once agreed. Replay changed interactions on the phone.
- **Simulation limit** · Mark what couldn't be judged. Carry questions about selection, generation and background work to Stage 3, and device reliability or performance to Stage 4.

Mark the [interactive review](tracker.md#four-stages-and-prototype-review) complete only after the owner has tried both paths, the results and scope gaps are recorded, and agreed changes are reflected in the PRD. Keep unresolved flow decisions visible before starting Stage 3. The Android implementation and reuse decision remain open.
