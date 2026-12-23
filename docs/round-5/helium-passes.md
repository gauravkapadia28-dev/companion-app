# Companion · Helium build prompts for AI Studio

[Review plan and owner tasks](prototype-review.md) · [Stage 2 PRD](prd.md)

Start one PWA project. Supply the PRD as a file or paste the named sections for the current pass, including the principles and navigation map. Relative links here are for the person preparing the prompt. Helium needs the actual text. Keep the owner tasks and independent checks outside the build.

Start with the standing brief and Pass 1. Then send one pass at a time in the same project. Save a working snapshot and a short handoff after each pass. If the session changes, supply the latest source, brief, handoff and next pass. Keep the last working snapshot if a pass breaks an earlier journey.

Use this handoff between passes.

~~~text
Build ID / last completed pass / saved copy
Working paths and sample starting states
Decisions to preserve and where shared data lives
Checks passed / failed / still need a real phone
Known omissions and next pass
~~~

## Standing brief

> Build Companion as a mobile-first PWA for a hands-on design review. Follow the supplied Stage 2 PRD for wording, destinations and behaviour. Work only on the current pass. Preserve working interactions and the visual language across passes. Use one evolving app. Keep all prototype work separate from the Android code.
>
> Design for one hand on a real phone. Start at 390 CSS pixels wide. Use a single column, readable text, quiet surfaces, a clear primary action and compact summaries that expand in place. Keep Skip at top right during creation. Chat is home once active. Avoid a dashboard, device frame, onboarding carousel, progress quota or permanent review toolbar. Give character creation a fresh design.
>
> Aim for touch areas at least 48 CSS pixels across. Respect safe areas, text enlargement and reduced motion. Label icons, provide visible focus and a tap alternative to gestures. Keep the current line, helper and actions clear of one another and the keyboard. Back closes the top sheet first, then retraces the visit. Restore the exact field, selection, scroll position and open group where possible.
>
> Use local, fictional data. No live models, real keys, file uploads, analytics, notifications or external services. Mark simulated actions and results where they occur. Accept free writing. For unsupported requests, explain the demo's limits and keep the input. Never fabricate an analysis of arbitrary text. Keep review controls behind a small accessible Prototype link. Confirm before replacing local work.
>
> Make edits, navigation, persistence and visible consequences real. Keep unfinished work, accepted draft details and the active profile distinct. Share each fact across screens. Use the same editors during and after setup. Do not turn the PRD sections into 18 navigation tabs. For deferred actions show an honest scope note and a working return. Keep import and restore as entry points only. Leave switching, inactive companions, production storage design and real background processing out.
>
> At the end of each pass, run its checks and replay earlier paths. Report the build ID, changes, checks actually run, remaining manual checks and known gaps. If a check fails, fix it within this pass and rerun it. Never report a preview as an installed-phone test.

## Pass 1 · First launch to Chat

Supply [Navigation](prd.md#navigation-map), [First visit](prd.md#first-visit), all of [S01](prd.md#s01--character-creation) and [Chat at a glance](prd.md#chat-at-a-glance).

> Build the smallest complete path from First visit through Character to Chat. Create someone and Skip both work locally. Keep the keyboard closed until a field is tapped. Start with Name and Bio, optional picture from a sample and collapsed details. Count Bio words and support 2,000 without silent truncation. Don't infer anything from a name. Save unfinished changes locally. A blank visit leaves no draft. Back offers Continue setup when there's work. Confirm Start over.
>
> Start chatting requires a nonblank name and a successful save. Focus the existing field if missing. Open once without a greeting. Let me type and recover an unsent message. Reopen unfinished creation where I left it and an active companion in Chat. Back from Chat must never replay creation.
>
> Add the manifest, icons, standalone launch, scoped service worker and versioned offline assets now. Keep sample state separate from the asset cache. Include build ID, Reset to empty and Fail next save in Prototype. A failed save keeps the visible work for Retry. Restart restores the last successful save.
>
> Check empty → Back, unnamed Bio → reopen, spaces as name, failed activation → Retry and name-only activation → reopen. Check offline reload after one online load. Record anything the preview host prevents testing.

## Pass 2 · Return to a skipped topic

Supply [Connect API keys](prd.md#connect-api-keys), S01–S12 first views and the [Relationship](prd.md#s02--relationship) walkthrough.

> Tap the name or picture in Chat to open their page. Keep app permissions in Settings. Build Edit details with Character and all twelve topics. Implement the PRD's first question for each with free entry, collapsed detail, Skip, Next or Done and Start chatting where appropriate. Follow the guided order through Behaviour, then show the six optional topics in any order. Direct edits return to their caller. A missing-name detour from Friends must return to Friends.
>
> Make Relationship usable first. Start blank, respect the 50-word answer and 100-word meeting limits. After activation keep writing private until Save, let Cancel preserve the active answer and make interrupted edits reachable from their page. Preserve the conversation and composer throughout.
>
> Simulate independent Chat and In-app help assignments using the PRD's provider choices with fixed sample credentials only. Show the intended sharing scope. Support Skip, Cancel and Done. Route an attempted send to the missing role and return without sending. Require another explicit Send. Provide a labelled sample reply, with no automatic permission changes.
>
> Check the full name-only path through editing Relationship, reopening and cancelling a connection. Assign help alone. Verify Chat still needs its own assignment. Assign Chat and send once.

## Pass 3 · One schedule in three places

Supply [Career / Student Life](prd.md#s10--career--student-life), [Routines](prd.md#s12--routines), S15 and [Today](prd.md#today).

> Let me enter accounting and a bookshop job independently. Hours opens that job's routine. A weekly shift can have a day and end time with no known start. Show the same shift from Routines and Their life → Today. Use a labelled sample week starting Monday 11 January 2027, initially Friday 15 January. Browsing Thursday must not change Chat's date. Keep other days quiet unless I add something.
>
> For a question such as “Are you working at the shop on Friday?”, derive the simulated reply from the active shift. Support other weekdays and natural variations of that question. Say only what's known. Never imply that no shop shift means no other commitments. A pending edit must not affect a new reply. Preserve earlier messages after a save.
>
> Enter Friday until 9 pm, activate, then move it to Thursday. Try Cancel, then Save. Check both dates after reopening through Routines and Today, ask about both in Chat and confirm there is one job and one shift.

## Pass 4 · Ask for help and correct it

Supply [A Bio and individual answers](prd.md#a-bio-and-individual-answers) and [Helper and suggestions](prd.md#s13--helper-and-suggestions).

> Support this exact sample starting from empty creation. “Mina studies accounting. On Fridays she works at the bookshop until 9 pm.” Pasting or opening help does nothing by itself. Offer Organise my Bio and the floating helper. Preserve selected text and instructions through the simulated In-app help connection. Show what would be shared, excluding chat and memories. Wait for an explicit request.
>
> Present accounting and the bookshop in Career / Student Life and the linked hours in Routines. Make each suggestion editable, dismissible and traceable to the highlighted original with an exact return. Allow group acceptance, partial acceptance and reopening later without rerunning. Let me correct Friday to Thursday inside review before accepting. Keep the original wording and show why the saved shift differs. A repeat request must respect the correction.
>
> Add Hold and Release for the next helper result in Prototype, so testing doesn't depend on typing speed. Keep the editor usable while waiting. Respect newer edits both when showing and applying results. Reuse an existing bookshop. Leave stale hours out with a reason. Close, Cancel request and Retry must have distinct effects.
>
> Check from empty and with an existing Friday shift. In the second run, edit the actual shift while the result is held. Reopen the unfinished review and finish it. Verify one accounting course, one bookshop and only the chosen hours everywhere, including after restart. Check a cancelled result arriving late.

## Pass 5 · Depth without extra setup

Supply the [profile jumps](prd.md#jumps-within-a-profile), S02–S09 and S11 first views and relevant walkthroughs, plus [custom fields and search](prd.md#s14--evolving-storage).

> Complete the guided and direct routes. Keep the first view small. From Relationship open the film club meeting in Life Story, then Leela in Friends. Link that same Leela from Residence. From Character carry the appearance sketch to Physical Features, allow numeric height with units and two marks in different places. From Behaviour let me keep “quiet texter” alone or approve the change in How they text. Let a family visit or a regular interest open its routine. Never prefill these examples into a new profile.
>
> Make Add a detail and Search profile available throughout editing. Support Unfiled or a named field, tags and links. In Keepsakes offer optional, clearly invented ideas and keep anything I wrote while waiting. Search offline for “blue tin” after adding “Mina keeps the train tickets from her trips with Leela in a blue tin.” from a Bio passage. Return from the source to the entry and filtered results.
>
> Restart in Friends during creation, Back twice and count one meeting. Check Skip on a side trip versus a guided visit. Verify a custom answer after reopening offline and a later manual texting preference after removing the tag. Recheck first launch for clutter.

## Pass 6 · A conversation with history

Supply [Chat](prd.md#s15--context-and-long-chats), [What they remember](prd.md#what-they-remember) through its sources, and [Things to follow up](prd.md#things-to-follow-up) through the rules for returning online.

> Add a separate, resettable Conversation sample in Prototype. Keep the owner's previous session intact when loading or leaving the sample. Start on Wednesday 20 January 2027 at 8:55 pm with Chat unassigned. Include the 8:10 bus reply, two similar memories and dated sources. Make Why they said this → exact memory → source → Back work through every level. Include a quote and sample photo in an unsent reply. Preserve both and the text through a cancelled connection and restart.
>
> Include a muted interview for Monday 18 January and a separate Wednesday practice reminder at nine. Move the interview to Thursday 21 January, reopen and show that it's still muted. Assign sample Chat, enable background work and texting first, set quiet hours from ten and prepare the reminder. Simulate time away with an explicit advance to nine. Show the prepared reminder once. Replay that time to check for duplicates. Show no interview check-in. Never schedule real work or alerts.
>
> Verify that Back returns to the original reply, the reminder remains independent, and resetting the sample leaves no messages, connections, test clock overrides or pending results in a fresh start.

## Pass 7 · Prepare the review build

Supply the [two handoff paths](tracker.md#prototype-handoff) and the latest handoff. Keep this pass for checks and repairs.

> Test at 360, 390 and 430 CSS pixels wide, including a short viewport, enlarged text, reduced motion and keyboard open. Check for covered actions, clipped words, stray horizontal scroll, unintended focus changes and lag on an empty profile. Use at most 500 words in a Bio stress test. Put a correction at the end and check it remains reachable. Test system Back, reload, close and relaunch separately.
>
> Prepare an HTTPS-ready build. Verify the manifest, icons, scope, offline launch after first load, saved edits through an asset update, and reset without old data returning. Check that simulated requests stay local. If the embedded preview can't exercise installation, provide a standalone build for the phone check. Leave any unperformed device checks explicitly open.
>
> Rerun both core journeys from empty, reverse their order and repeat with changed inputs. Fix regressions without redesigning unrelated screens. Deliver the runnable build, build ID, launch and reset instructions, supported sample prompts, check results and known omissions. Leave the review copy on a clean First visit.
