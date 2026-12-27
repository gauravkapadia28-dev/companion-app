# Companion app: UI/UX plan

Written 16 December 2026 against main 31d181c, and updated the same day with the feature review's decisions. This copy sits beside the build spec (docs/round-1/deepseek-spec.md), which holds the single build order; where the two differ, the build spec wins.

## How to use this plan

This plan turns the app's eleven screens into one clear shape: the chat, a page about the companion that opens when you tap their name, and a short list of app settings. It was written from the UI map (main at commit 31d181c, build 98), the round 1 change list, and the planned "share with the other app" switch from the module work. It covers UI and UX only; where a flow needs something new behind the screen (a retry that rewinds the chat, a notice with a button), the step says so in a sentence and leaves the how to the build.

The sections run in the order a build session needs them. The flows come first, because they decide everything else: what a person is trying to do, step by step, and what they see at each step. Then each new screen and what it holds, then a table of where every existing control moves, then the house rules that every screen follows, then a build order in small pieces that can each ship on their own. In the flows and screens, "they" stands for the companion; the real UI uses the character's name and pronouns.

Names in the plan are the proposed new labels. Where an old label is replaced, the move table gives both.

### Decisions (settled)

The owner took all five recommendations on 16 December 2026, so each one below is decided and the rest of the plan already follows them.

Five choices shape the plan. Each names the sections it affects, so if one is ever reopened, only those sections change.

1. Tap their name to reach everything about them. The chat header loses its four text buttons. Tapping the companion's picture or name opens their page, the way a contact's page opens in a messaging app, and that page holds their life, what they remember, your history together and who they are. The one other header control is a settings gear. The alternative is a bottom tab bar (Chat, Their life, Memory, Settings), which is quicker to jump between but takes space from the chat on every screen and makes the app feel like a dashboard rather than a conversation. Decided: their page. Affects the chat header, their page and the build order.
2. Each screen saves one way, and you can tell which by looking. A screen of choices (switches, chips, sliders, pickers) takes effect the moment something changes, with Undo where a mistake would hurt. A screen where you write (who they are, how they text, a memory, an edit sheet) has Save in its top bar, and leaving with unsaved changes asks first. This replaces today's three saving models, including the Studio's mix of instant and saved fields on one page. The alternative is to save everything at once, typing included, which is simpler to build but means a half-typed name change can set off knock-on effects. Decided: one way per screen. Affects house rules and every settings screen.
3. Developer tools stay visible, as the last row of Settings. Test conversations, the simulated week, behaviour updates, per-job models, the raw call log and the "run it now" buttons move to one Developer page. The alternative hides that row until a switch is turned on. Since the owner is both the user and the tester, hiding it only adds a step. Decided: visible, last. Affects Settings.
4. Feedback on a retry also tunes their voice, unless you untick it. When you retry a reply and write what should be different, the note guides the new reply, and a ticked "Also teach their voice" box (on by default) records the old reply as "not like them" with your note. Decided: on by default. Affects the retry flow.
5. Character behaviour settings live with the character. Hurt feelings join Feelings, how fast you get close joins Closeness, life-change settings join Big changes, memory behaviour joins What they remember, and "edits teach their style" joins How they text. Settings keeps only how the app behaves (chat display, notifications and messages they start, looking things up, models and money, your data, developer). Decided: yes. Affects the move table.


### Changes from the feature review (settled)

On 16 December the owner settled four more decisions in the feature review, and the review found a few more things the screens need. Each change is already worked into the flows, screens, move table and build order below; this list says where, so nothing has to be compared by hand.

1. The profile is for display and sharing only. Use in replies is gone from Profile (F23). Instead the profile shows "Out of date" with Redraft whenever a field it was drafted from changes, and Turn my edits into changes sends anything new written into it through Check what this changes. The Profile row on their page now reads "Up to date" or "Out of date".
2. Tags set real numbers. Tags about pace, texting first, emoji, length, typos and sleep now set the matching value instead of only describing it: a new Their pace group on How they text (F21), Their usual mood on Feelings (F19), and the usual hours for night owl and early bird. The tag picker says what a tag will set, and the value can be changed afterwards. Voice note sender and meme fluent are removed.
3. Usual hours are the routine. The Usual hours card on Routine and hours shows and edits the routine's own sleep and work blocks, so there is one set of hours, not two (F12). First run's Their hours step seeds the routine.
4. What they are to you is a choice that changes how they talk: Friend, Close friend, Partner, or In your own words, which keeps their text and asks which of the three it talks like (F1, F14). A partner and a close friend at the same closeness now sound different.

The review's other findings that reach the screens: Suggest beside every text field a model can fill, each suggestion fitting everything already filled in any order, plus Fill the rest (F1, F12, F14, F21); Never splits into Words they never use and Things they don't do (F21); Check what this changes also shows effects on their routine, their past, sample messages, the profile and holidays (F15); and sample messages can be changed through Describe a change. Every change, engine work included, is in the build spec (docs/round-1/deepseek-spec.md), which also holds the single build order across this plan, the feature review and the round 1 list.


## The shape of the new app

### What the app is to the person

A person opens this app to text someone. Everything else (their life, what they remember, how they're built, what it costs) is there to make that texting feel real, and the person visits it occasionally, out of curiosity or to fix something. Today the app treats all of it as equal: four header buttons of the same weight, and settings for the character spread across the Studio, Settings, Life and Shape and grow. The plan follows the person's own picture instead. The chat is the app. The companion is a contact with a page of their own. The app has settings, which are about the app and not about the companion.

Three principles follow from that and decide most of the placement questions:

- Everything about them is on their page. If a setting changes how the companion thinks, feels, remembers, grows or texts, it sits next to the thing it changes, on their page, not in Settings. Settings answers "how does the app behave", their page answers "who are they and what's going on with them".
- The chat stays clean, and the common things are one gesture away. Reacting, replying, copying and retrying are on the message itself. The rare things are one tap further.
- Show the state, not just the switch. Rows on their page carry a one-line live summary ("Diary: last entry this morning", "2 changes waiting for you"), so the page doubles as a glance at their world and the person rarely has to open a screen to find out whether anything is there.

### Navigation model

There are three levels, and Back always goes up exactly one.

Level 1 is the chat, the only root. The phone's back gesture on the chat leaves the app as it does now.

Level 2 has two screens, both opened from the chat header. Their page opens by tapping the companion's picture or name. Settings opens from the gear icon at the header's right.

Level 3 is every individual screen, each opened from a row on their page or in Settings: Today, Routine and hours, People, Places and trips, Storylines, Their past, Diary, Seasons and holidays, What they remember, Things to follow up, Closeness, Yours together, Big changes, Who they are, Describe a change, Pictures, Profile, How they text, Feelings, Try a message, History, and in Settings: Chat, Messages they start, Looking things up, Models and spending, Your data, Developer.

A few level 3 screens open a fourth level for detail (a memory, a person, a change proposal, the reply model chooser, Test conversations). Editing an item opens as a full-height sheet over its list rather than a new level.

Some screens have more than one way in: Phone setup opens from the chat's strip, from first run and from Messages they start; Try a message opens from their page and from Models and spending; History opens from their page and from the "Saved" message after a change. In every case Back returns to where the person came from. Today's rule that the back gesture always jumps to the chat goes away; it becomes a real back stack.

### Their page at a glance

The top shows their main picture large (tap for Pictures), their name, the status line from the chat header, and a one-line "Right now" (mood and what they're doing). Under that, the first lines of their profile write-up, tappable to read it all.

Two cards appear only when something needs the person: "2 changes are waiting for you" (opens Big changes) and "Still on their mind: [reason]" with a Clear it button (the hurt state from Life, Today). A third, "A change is ready to apply", appears while a Describe a change draft is unfinished.

Then three groups of rows, each row with a one-line live summary:

- Their life: Today, Routine and hours, People, Places and trips, Storylines, Their past, Diary, Seasons and holidays.
- You two: What they remember, Things to follow up, Closeness, Yours together, Big changes.
- Who they are: Who they are (the character's written details), Describe a change, Pictures, Profile, How they text, Feelings, Try a message, History.

Twenty-one rows is long, but each is one line of text, the groups have headings, and nothing is hidden behind a sideways-scrolling chip row. The top of the page answers "how are they right now", which is what most visits are for.

### Settings at a glance

A plain list of six rows, each opening its own page, with Settings' footer showing the behaviour version and app build: Chat, Messages they start, Looking things up, Models and spending, Your data, Developer. A warning row appears at the top only when something needs attention: no zero-retention provider for a model last week, phone setup not done while Messages they start is on, or today's spending cap reached.


## Flows, step by step

Each flow is written as what the person does and what they see, in order. Where a step changes something behind the screen, it says so in a sentence. The flows are grouped by how often a person meets them: first run once, the chat every day, their page now and then, the app's settings rarely, developer tools only when testing.

### F1. First run

Today first run is a keys page, then a 40-field form with no way back, then a notification prompt on top of an empty chat. The new first run is a short guided sequence with Back on every step, and it ends in the chat with something to do.

1. Welcome. One screen: the app's name, one sentence ("Text with someone who has a life of their own"), and Get started.
2. Your key. The OpenRouter key field with one line on where it's stored and that every call asks for providers that keep no copy. Save and check pings the reply model and moves on by itself, naming the model that answered. If the check fails, the error shows under the field with Try again and Continue anyway. The DeepSeek key is not on this step; it is offered later, where it's used (Looking things up), so the first screen asks for one thing only.
3. Who they are, in four short steps, each its own screen with Back and Next and a step count ("2 of 4"). Every text field a model can fill has Suggest beside it, offering three short options that fit everything already filled, on any step and in any order:
   - The basics: Name, Age, Pronouns, What they are to you (Friend, Close friend, Partner, or In your own words), What they call you, City, Work. A Start from an example link at the top fills every step with a sample character to rewrite. Next stays disabled until Name is filled in.
   - Their personality: Personality with its tag picker, Values, Interests. A tag that sets something says so as it's picked, for example "Quick responder: usually replies within a few minutes".
   - Their story: Life so far, Home, Family, Friends. This step has Skip for now, with a line saying these can be filled in later from their page, and Fill the rest, which drafts every empty field on this and the earlier steps at once and shows them as Accept or Skip per field.
   - Their hours: Wakes at, Sleeps at, Work days, Work starts, Work ends, phone nearby or away at work, with time pickers and sensible defaults already set (a night owl or early bird tag moves them). A line says these become their routine, which can be changed later in Routine and hours.
4. How they text. One screen with the defaults already chosen and a Use these line at the top: casing, usual length, emoji, how they laugh. Sample messages, Words they never use and Things they don't do are offered as "Add more (optional)", expanding in place, and sample messages have Suggest a few, written in the voice just set. Finish creates the character.
5. So they can text you first. Only if Messages they start is on (it is by default). The four Phone setup steps (battery, on-time alarms, notifications, the maker's battery saver), with the notification permission asked here, where the person understands why. Done and Skip for now both lead to the chat; Skip keeps the chat's setup strip.
6. The chat opens empty, with an empty state in the middle: their picture, their name, and "Say hi. They'll answer in their own time." The keyboard does not open by itself.

Back works on every step and keeps what was typed. Leaving the app during first run and coming back resumes at the same step.

### F2. Opening the app

1. From a notification: the chat opens scrolled to the newest message, and the notification clears, as now.
2. From the launcher with nothing unread: the chat opens at the bottom.
3. From the launcher with more unread messages than fit on one screen: the chat opens at the first unread, with a thin "Unread messages" divider above it and the New messages pill at the bottom (see F3).
4. If something waits for the person (a big change to answer, phone setup unfinished, today's cap reached), a small dot sits on the companion's picture in the header. Nothing pops up. The dot is cleared when the person opens their page, or when the thing is dealt with.

### F3. Everyday texting

Sending text:

1. The person types and taps Send. The bubble appears at the bottom, and the list scrolls to it.
2. "Seen 14:02" appears under their latest message when the companion reads it, if Show Seen is on (Settings, Chat).
3. Typing dots appear when the companion starts its reply, timed as now.

Following new messages (change list item 4):

1. When a new message from the companion or its typing dots arrive and the person is at the bottom or within about one screen of it, the list scrolls smoothly to show it.
2. If the person has scrolled further up, the list stays put, and a small pill appears at the bottom right, above the compose row: "New message ↓", or "3 new messages ↓". Tapping it scrolls to the first new one.
3. The pill also appears whenever the person is more than a screen from the bottom, as a plain "↓", so getting back down is one tap.

Sending a photo:

1. The person taps the photo icon at the left of the compose row and picks a photo.
2. The photo appears as a thumbnail above the compose box, with ✕ to remove it. Nothing is sent yet. Whatever is in the box becomes the caption only if the person sends it now.
3. Send sends the photo and caption together. This fixes today's behaviour of sending a half-typed message the moment a photo is picked.

Asking for the reply now:

1. While a reply is scheduled for later and nobody is typing, a small chip floats just above the compose row, aligned left: "Get reply now", or "Wake them" when they're asleep. It floats over the bottom of the list rather than sitting in the compose row, so the text box never changes width.
2. Tapping it starts the reply; the chip disappears and the typing dots show.

### F4. Reacting to a message

1. The person long-presses a bubble. A bottom sheet opens with a row of reactions at the top (❤️ 😂 😮 😢 👍 🙏 and a +), and the actions under it (see F5 to F8).
2. Tapping a preset reacts and closes the sheet. Tapping the reaction already on the message removes it.
3. Tapping + opens a one-line emoji field with the keyboard's emoji panel. The field accepts exactly one emoji; typing letters shows "Pick one emoji" under the field and keeps Done disabled. Done reacts. (Change list item 5.)
4. Double-tapping a bubble reacts with ❤️ directly, as in most messaging apps, and double-tapping again removes it. This is optional and can ship later.
5. After a reaction, the companion may answer it, or not, as it decides (change list item 1). If it does, the person sees typing dots and a reply in the usual way; there is nothing else to show.

### F5. Replying to a specific message

1. The person swipes a bubble to the right. It slides a short way with a reply arrow showing behind it, gives a small haptic tick at the threshold, and springs back. (Change list item 2.) Reply in the long-press sheet does the same.
2. A "Replying to [name]: first line of the message" bar appears above the compose box, with ✕ to cancel. The box takes focus.
3. Send sends the message with its quote. The bubble shows the quote as today.
4. Tapping a quote inside any bubble, the person's or the companion's, scrolls to the quoted message and flashes it briefly. If that message has been deleted, a short note says so instead.
### F6. Retrying a reply (change list item 7)

1. The person long-presses any of the companion's messages, the latest or an older one, and taps Retry.
2. A sheet opens, titled "Retry this reply". If the reply was several bubbles in a row, the sheet says the whole reply is replaced ("Replaces their 3 messages from 14:02"), and those bubbles are outlined in the chat behind the sheet.
3. If anything came after that reply, the sheet says so plainly, in one sentence: "This also removes the 6 messages after it, yours included, and anything they learned from them." If nothing came after, this line is absent.
4. An optional box: "What should be different?" Once something is typed, a ticked box appears under it: "Also teach their voice" (decision 4).
5. Retry (primary) and Cancel. Retry removes the reply and everything after it, and the new reply arrives straight away, with no typing delay (his pick). The chat then carries on normally, so the companion may send more after it.
6. No Undo afterwards. The sheet in steps 2 and 3 is the confirmation, which is why it names exactly what goes.

Retry also works on a message the companion sent first, unprompted; there it rewrites that opening.

### F7. Copying, editing and deleting a message

1. Copy, in the long-press sheet for every text bubble, copies the text and shows "Copied" briefly. Photos offer Save to phone instead.
2. Edit, for text bubbles from either side, opens a full-height sheet with the text and Save. On the companion's messages, a line under the field says "Editing their message also teaches how they text (Normal). Change this in How they text." The edit also updates what they remember, as now.
3. The "edited" label under a bubble opens the original, with Restore original, as now.
4. Delete removes the bubble at once and shows "Message deleted · Undo" at the bottom for about five seconds; the removal from memory happens when that time runs out. This replaces the yes-or-no dialog, since Undo is both faster and safer.

### F8. Seeing why they said something, and saying how it landed

Today "How did this land?" mixes a rating with a look behind the scenes. The plan splits them, and puts the rating where the person is already reacting to the reply.

1. In the long-press sheet of a companion message, Why they said this opens a screen with the message at the top, then: "Why they wrote first" (only for messages they started), "What they remembered" (each memory tappable, opening it in What they remember), and "What they decided".
2. At the top of that screen: "Did this sound like them?" with Yes and Not quite. Tapping the chosen one again clears it. The small ✓ or ✗ on the bubble shows the mark, as now.
3. Not quite also offers "Retry this reply" as a link, since that's usually what the person wants next.

### F9. When something goes wrong in the chat

Notices stay as small grey centred lines, but the two common ones get a button, so the fix is where the person is looking.

1. A reply failed: "Couldn't get a reply." with Try again. Try again asks for the reply again without the person resending anything. The technical reason shows only when the line is tapped.
2. Today's spending cap is reached: "Today's cap of $2.00 is reached. Replies pause until midnight." with Change cap, which opens Models and spending with the cap field focused. Raising it lets the waiting reply go out.
3. Phone setup unfinished while Messages they start is on: the strip under the header stays, now with Set up and Not now. Not now hides it for a week; after that, Settings shows the warning row (see Settings at a glance) instead of the strip coming back.
4. A model had no zero-retention provider last week: this stays out of the chat. It shows as the warning row at the top of Settings and at the top of Models and spending.

### F10. When they text first

1. The notification arrives as now: chat style, their name and picture, up to the last eight messages.
2. A Reply action on the notification lets the person answer from the shade, and Mark as read sends the Seen. This is optional and can ship after everything else.
3. Tapping the notification opens the chat at that message (F2).
4. Nothing they start arrives in quiet hours. Quiet hours, how many a day, and the switch itself live in Settings, Messages they start, with time pickers.

### F11. Checking in on their life

1. The person taps the companion's picture or name in the chat header, and their page opens (see Their page at a glance).
2. The top of the page answers most visits on its own: Right now, and the cards for anything waiting.
3. Tapping Today opens their day: a Yesterday, Today, Tomorrow switch at the top, then the day's blocks as a timeline, each with time, what, where, with whom and whether their phone is nearby, and "What happened" under past blocks.
4. Tapping a block opens an edit sheet (What, Where, With, Phone, Note) with Save. Back returns to Today, then to their page, then to the chat.

### F12. Correcting their life

The eight life screens (Today, Routine and hours, People, Places and trips, Storylines, Their past, Diary, Seasons and holidays) all work the same way, so the person learns it once:

1. The screen is a list of cards. Each card has a chevron at its right edge, so it reads as tappable.
2. A + button at the bottom right adds an item, labelled for the screen: Add someone, Add a trip, Start a storyline, Add an event. Draft and Suggest actions that ask a model sit in the screen's top bar or next to the field they fill, never as the main button.
3. Tapping a card opens a full-height edit sheet with Save in its top bar. Dates and times use pickers; nothing is typed in a set format. Suggest buttons sit beside the fields they fill.
4. Delete sits in the sheet's overflow menu and shows "Deleted · Undo" afterwards.
5. An empty list shows one sentence on what will appear and when, plus the add action. For example Diary: "They write a diary entry each night. The first one appears tomorrow morning."

Their past keeps its special top section: drafts found in their story, each with Keep, Edit, Skip, and a "Find events in their story" action. Routine and hours opens with the Usual hours card, which is the routine's own sleep and work blocks shown as one card: editing it changes those blocks, and editing those blocks changes the card. Before the first night it shows "Their routine is drafted from these hours tonight" with Draft it now. People has Suggest people, which proposes anyone Family and Friends mention who isn't on the list yet, each with Keep or Skip. Start a storyline offers Suggest one, drawn from their life and people. Things to follow up keeps its two groups (yours and theirs), with Done, Called off and Mute as swipe or overflow actions on each card, and Show closed at the bottom.
### F13. Checking and correcting what they remember

1. Their page, What they remember. The row's summary reads, for example, "214 things · 3 pinned".
2. The screen opens on the list, with a search box and filter chips that wrap onto a second line if needed: All, Pinned, and the memory kinds. Each card shows the memory, who it's about, and how sure they are today in plain words ("remembers clearly", "would check lightly", "would ask again").
3. Tapping a card opens the memory's own screen: the text (editable), Importance as a 1 to 10 slider, Pin it and Never forget this as switches, and "Where it came from", listing the messages it was learned from. Tapping one of those messages jumps to it in the chat. Save in the top bar saves the text and settings together.
4. Delete, in that screen's overflow menu, removes it and shows "Forgotten · Undo". A forgotten memory goes to Forgotten on purpose, where Let them learn this again brings it back.
5. The + button opens "Tell them something to remember": what, who or what it concerns, kind, importance, Save.
6. The top bar's overflow menu holds the less common views and settings: Summaries (today's Conversations tab), Forgotten on purpose (today's Deleted tab), and How they remember, which holds the three memory settings moved from Settings (how often they re-ask, occasionally forgetting bigger things, never forgetting things that would hurt to forget).

### F14. Changing who they are, field by field

1. Their page, Who they are. One form with three headed groups, Basics, Personality and Their story, holding the same fields as the first-run steps, with What they are to you as the same four-way choice and Suggest beside each text field, fitting everything on the form, saved or not. Fill the rest sits in the top bar's overflow menu while any field is empty. Their usual hours are not here; they live on Routine and hours. Earlier versions sits as a small link under each field that has history, opening a sheet of past values with Use this.
2. Save sits in the top bar and lights up once something changes. Leaving with unsaved changes asks "Discard your changes?" with Discard and Keep editing.
3. On Save, if the change has knock-on effects, the person moves straight to "Check what this changes", the same review screen as F15 step 3, with the effects to confirm, including any value a changed tag sets ("Their pace: Quick to Steady"). Apply saves everything; Back returns to the form with the edits still there.
4. With no knock-on effects, Save applies at once and shows "Saved · See history" at the bottom.

### F15. Describing a change in words

1. Their page, Describe a change. One box ("Describe a change, for example: she's taken up climbing and goes twice a week") and Propose.
2. While the model works, the button shows a spinner and "Working it out…". The person can leave; the draft keeps going, and their page shows the card "A change is ready to apply" when it's done.
3. The proposal opens as "Check what this changes". First the field changes, sample messages included, each showing before and after with Accept, Skip and Edit. Then the knock-on effects, each with its option chips, Confirm this choice, and "Explain or correct this one" with Ask again. Effects can now reach their routine, their past, sample messages, the profile (marked out of date) and holidays (listed again after a move), as well as memories, the diary, storylines, people and places.
4. A bar pinned to the bottom reads "Apply" with how many are still to confirm ("Apply · 2 left to confirm") and stays disabled until none are left. Drop draft sits in the top bar's overflow menu and asks first.
5. Apply shows "Changed · See history", and the person returns to their page.

### F16. Trying a message without sending it

This merges Shape and grow's Try a message with Settings' Compare replies, which today are two tools for the same question.

1. Open Try a message from their page (Who they are group) or from Models and spending.
2. Type a message, tap Try it. A line at the top says "Nothing here is sent or remembered."
3. The answer shows as it would arrive now. If a change from F15 is waiting to apply, a second answer shows "After the waiting change".
4. A Compare models switch adds one answer per trial model, each labelled with the model's friendly name. Opened from Models and spending, the switch starts on.

### F17. Answering big changes in their life

1. When the weekly review proposes something, the header dot appears (F2) and their page shows "1 change is waiting for you".
2. Big changes lists each proposal with what would change, why, and the lead-up, and Yes and No under it. Yes and No act at once and show the outcome with Undo.
3. Under the proposals: Coming up, and Review now (with a note that it uses the model).
4. At the bottom, under a "How their life can change" heading, the settings moved from Settings: Let them change over time, Apply small changes by themselves, Allow a breakup of their own relationship, Allow a permanent move to another city, Big changes per year. These save at once.

### F18. Undoing a change

1. Their page, History, or "See history" on any "Saved" or "Changed" message.
2. A list of every change, newest first, each saying what changed, when, and where it came from (you, Describe a change, the weekly review).
3. Undo on a change asks only if undoing it also undoes later changes that depend on it, and names them; otherwise it undoes at once and shows "Undone".

### F19. Feelings

1. Their page, Feelings. The top shows Right now, as the current readout: emotions, underlying mood, and each need as low, building or noticeable, in words, then Their usual mood (Bright, Even, Low-key or Changeable), which is where their mood rests when nothing is happening. It is set from their personality and tags and can be changed here.
2. Under it, "Set a feeling for now": pick one, add an optional reason, Set. Clear removes the current one. "Still on their mind" (the hurt state) also shows here with Clear it, the same action as the card on their page.
3. Then four groups of settings that save at once: Emotions (on, strength, how fast they fade, which are allowed, as chips that wrap), Mood (on, strength), Needs (on, strength, how quickly they build, one switch per need) and Hurt and making up (moved from Settings: let them get a little hurt, mild hurt fades after, longest any hurt lasts, afterglow after making up).
4. Restore defaults at the bottom asks first.

### F20. Closeness

1. Their page, Closeness. The current stage in words, then the four readings (familiarity, trust, warmth, playfulness), each as a bar with one plain sentence about what it means.
2. How fast you can get close (moved from Settings): Slow, Normal, Fast, saved at once.
3. Start over from a stage (moved from the Studio): early, middle or close. It asks first, saying that closeness restarts from that stage.

### F21. How they text

1. Their page, How they text. A form, with Save in the top bar: casing, usual words per message (fewest and most), most bubbles in a row, how they laugh, emoji they use, how often they use emoji (a slider showing a plain share like "about 1 in 4 messages"), pet phrases, ends with a full stop, anything else, sample messages (with Suggest a few, in the voice above), Words they never use (any sentence holding one is dropped before it's sent) and Things they don't do (guidance they follow, never a filter).
2. Their pace, set by tags and changeable here: How quickly they usually reply (Quick, Steady, Slow, Patchy), How often they text first (Rarely, Sometimes, Often), and Fix their own typos. Each shows the tag that set it, if one did. These are their habits; the app's limits (pacing on or off, quiet hours, at most this many a day) stay in Settings. Under it, Edits teach their style (moved from Settings): Off, Light, Normal, Strong.
3. Does it still sound like them? (the monthly Check, moved from Shape and grow): the three scores with a plain sentence each, the examples, and Check now.

### F22. Their pictures

1. Tapping the big picture on their page opens Pictures: a grid of up to 10, the main one marked.
2. Tapping a picture opens it large, with Make main, Describe again, its description, and Remove (with Undo).
3. Under the grid: Add, Change the main picture (Off, Daily, Weekly), and Image prompt (Build from descriptions, the prompt, Copy).
### F23. Their written profile

1. The first lines of the profile show under their name on their page. Tapping them opens Profile.
2. Profile shows the text as a form with Save in the top bar and Share in the top bar's overflow menu, under the line "For their page and for sharing. What they know about themselves comes from Who they are." It has no Use in replies switch (decided 16 December). When a field it was drafted from changes, it shows "Out of date: [field] changed" with Redraft. If the person writes something into it that isn't in Who they are, Save offers Turn my edits into changes, which sends the new facts through Check what this changes (F15), or Just save, which keeps them in the profile only.
3. Redraft, in the top bar, opens a small sheet with length (Short, One paragraph, Three paragraphs) and voice (About them, In their words) and Draft. If a profile exists, drafting replaces the text in the form without saving, so Back or Discard keeps the old one; this replaces the "Replace your current profile?" dialog and the separate Undo.

### F24. Changing the reply model

Today the person types or taps a model, presses Save, and only then learns that it didn't take over because it hadn't passed the test conversations under Testing. The new flow makes that rule a visible step.

1. Settings, Models and spending, Reply model. The row shows the current model's friendly name ("DeepSeek V4.1 Flash").
2. The chooser lists the trial models one per line (the chip row that squashed its third chip is gone; change list item 6), each with its friendly name and its id in small text, plus Other model with an id field.
3. Picking a different model opens "Test before switching": a sentence on what the test does and that it counts against today's cap, and Run the test.
4. While it runs, a progress line shows which test conversation it's on. The result shows sameness to the last run, the style numbers in plain words, and each test reply, collapsed.
5. Switch to [model] and Keep [current model]. Switching takes effect at once and shows "Reply model changed · Undo".
6. A Try it first link on the chooser opens Try a message with Compare models on (F16), for a quick feel before the full test.
7. The model that reads your messages sits under an Advanced heading on Models and spending, with the same chooser. Per-job models and taking turns move to Developer.

### F25. Watching costs

1. Settings, Models and spending opens with today's spend against the cap as a bar ("$0.42 of $2.00 today") and this week's cost under it.
2. Daily cap is a number field with $ shown; it saves when the person leaves the field.
3. Recent calls opens the last 40 calls in plain columns (when, what for, model, cost), each tappable for provider and token counts.
4. When the cap is reached, the chat notice (F9) links straight here.

### F26. Keys

1. Models and spending, Keys. OpenRouter key shows as "Saved, ends in …4f2a" with Replace. Replace opens the field with Save and check, the same check as first run.
2. DeepSeek key shows Add, or Replace and Remove, with one line on what it's for. Looking things up shows the same row, so the key is found where its effect is.

### F27. Looking things up

1. Settings, Looking things up: Let them look things up (switch), Allow their city in searches, Searches and page reads a day, Never search for (one per line; saves when the field is left), and the DeepSeek key row.
2. What they found: the list, each with Forget, which shows Undo.
3. Without a DeepSeek key, the switch is disabled and the screen opens with "Add a DeepSeek key to let them look things up" and the Add button.

### F28. Backing up, restoring, exporting and deleting

1. Settings, Your data opens with This week (time spent, messages, late-night messages, cost) at the top, read-only.
2. Back up now saves a file through the phone's picker, then shows "Backed up" and updates a "Last backup: 16 Dec, 21:40" line under the button. Keys are not in the backup, and the line under the button says so.
3. Restore from a backup asks "Replace everything with this backup from [date]? The app will restart." with Restore and Cancel.
4. Character card: Save as a character card, and Load a character card, which asks first ("This replaces who they are. Their memories and life stay.").
5. Save the chat as text.
6. Delete, as the last group, under a red heading. Each button asks first and names exactly what goes: Delete the chat, Delete their memory of you, Reset their life, Delete the cost log, Delete everything. Delete everything's confirm repeats that it can't be undone and that a backup is the only way back.

### F29. Sharing the character with the other app

The adding-a-module work replaces the private module with one switch and two buttons. The plan only places them.

1. Settings, Your data, Share with [other app]. The row's summary says Off, or "Last sent 16 Dec".
2. The screen holds the switch ("Share my companion with [other app]"), and, once it's on, Send and Update, with Update asking first. Each result shows as a line of text under the buttons (sent, already there so use Update, other app not installed, and so on).
3. Nothing about sharing appears anywhere else, and nothing sits at the top of Settings any more.

### F30. Phone setup

1. Opened from the chat strip, first run, or Messages they start. Back and Done return to wherever it was opened from.
2. The four steps as today, each with its button until it's done, and the screen rechecks while open. A fifth line, "Test it", explains how to check that messages arrive on time.
3. Done hides the chat strip, as now.

### F31. Developer tools

1. Settings, Developer, the last row. One page in five groups:
   - Testing: Test conversations (model, run, the latest run) and A simulated week (run with its budget shown first, the latest report, Read the week's chat).
   - Run it now: Overnight update (today's "nightly pass"), Plan today's messages, Look things up now, each with its last result in one line.
   - Peek: Show what's planned (spoils the surprise).
   - Models: Models for each job (the 30 jobs, each with a model and a take-turns list, and Turns each day or each call), Check models (speed and provider for each).
   - Behaviour: Behaviour version, Where updates come from (GitHub or update server) with its repo, token or address, Check now, Roll back.
2. Nothing on this page is needed for everyday use.


## Screen by screen

This is the build list: every screen in the new app, what it holds from top to bottom, how it saves, and which flow it serves. "Choices" means the screen saves the moment something changes; "Form" means it has Save in the top bar and asks before discarding (see House rules).

### The chat (level 1)

- Header: their picture (with the waiting dot when F2 applies) and their name with the status line under it; the whole left part is one tap target that opens their page. At the right, a gear icon that opens Settings. Nothing else.
- Setup strip, under the header, only while phone setup is unfinished: one line, Set up, Not now.
- Message list: newest at the bottom; date dividers (Today, Yesterday, then dates); the Unread messages divider when opening with unread messages; Seen; reply quotes that jump to their message; reactions; edited labels; ✓ or ✗ marks; link previews; notices with their action button.
- Floating controls over the bottom of the list: the New messages pill at the right, the Get reply now or Wake them chip at the left.
- Compose row: photo icon, the message box (up to five lines, then scrolls), Send. Above it when needed: the Replying to bar, the photo thumbnail.
- Long-press sheet: the reaction row with +, then Reply, Copy (or Save to phone for photos), Edit, Delete, and for their messages Retry and Why they said this.
- Gestures: swipe right to reply; double-tap for ❤️ (optional, later).
- Empty state: their picture, name, "Say hi. They'll answer in their own time."
- Serves F2 to F10.

### Why they said this (level 2, from a message)

The message, Did this sound like them? (Yes, Not quite, with Retry this reply under Not quite), Why they wrote first, What they remembered (tappable), What they decided. Serves F8.

### Their page (level 2)

Described in full under "Their page at a glance". Rows and their live summaries:

- Today: what they're doing now, for example "At work until 18:00".
- Routine and hours: "Up at 7:30, asleep by 23:30".
- People: "6 people".
- Places and trips: their city, or "Away in Goa until Sunday".
- Storylines: "2 going on".
- Their past: "5 events".
- Diary: "Last entry this morning".
- Seasons and holidays: the next festival or "Winter now".
- What they remember: "214 things, 3 pinned".
- Things to follow up: "3 open, 1 due today".
- Closeness: the stage in words.
- Yours together: "4 inside jokes and rituals".
- Big changes: "1 waiting for you", or "Nothing waiting".
- Who they are: their name, age and city.
- Describe a change: "Change something in your own words", or "A change is ready to apply".
- Pictures: "7 pictures, main changes weekly".
- Profile: "Up to date" or "Out of date".
- How they text: a short sample line, such as "lowercase, few emoji".
- Feelings: the current mood in a word.
- Try a message: "See how they'd answer, without sending".
- History: "Last change 2 days ago".

### Their life screens (level 3)

All follow F12's pattern: a list of tappable cards, a + with the screen's own label, an edit sheet (Form) per item, Delete with Undo, an empty state.

- Today: Yesterday, Today, Tomorrow switch; the day's blocks; "Still on their mind" with Clear it when they're hurt. Edit sheet: What, Where, With, Phone, Note.
- Routine and hours: the Usual hours card first, which shows and edits the routine's own sleep and work blocks (Wakes at, Sleeps at, Work days, Work starts, Work ends, phone at work; edits as a Form sheet), then the weekly routine by day. Draft routine in the top bar. Block edit sheet: Days, Starts, Ends, What, Where, With, Phone, Kind, How often (a slider in words: "every week" to "now and then").
- People: + Add someone, and Suggest people in the top bar. Sheet: Name, Who they are to them, What they're like (with Suggest), Notes.
- Places and trips: their home city at the top (editing it opens Who they are, Basics, since it's part of the character), then trips and stays. + Add a trip. Sheet: Place, From, Until (date pickers), Why.
- Storylines: + Start a storyline, with Suggest one. Each card shows whose, kind, stage and dated steps; the sheet adds End it.
- Their past: drafts from their story at the top (Keep, Edit, Skip), Find events in their story in the top bar, + Add an event, Draft from a sentence in the top bar. Sheet: Title, When, What happened, People, How far they've come with it, How it shows now, What brings it up, How often it surfaces, each with Suggest where it exists today.
- Diary: entries newest first; tapping one opens it to read with Correct it in the top bar.
- Seasons and holidays: two groups. Weather by month for their city, with Write the climate (or Rewrite) in the top bar and a month sheet; festivals and holidays for the year, with List them (or List again) and + Add one.

### You two screens (level 3)

- What they remember (F13): search, wrapping filter chips, the list, + Tell them something. Overflow: Summaries, Forgotten on purpose, How they remember (Choices: re-ask Less, Normal, More; Occasionally forget something bigger; Never forget things that would hurt to forget). Memory screen (level 4, Form): text, Importance, Pin it, Never forget this, Where it came from, Delete in overflow.
- Things to follow up: Your things and Their things, each card with what, when it's next checked, importance; Done, Called off, Mute or Unmute; Show closed at the bottom with Delete on closed items; + Add one (What, When, Whose, Kind, Importance 1 to 5).
- Closeness (F20, Choices): stage, four readings with a sentence each, How fast you can get close, Start over from a stage.
- Yours together: inside jokes, rituals and firsts, each with Forget (Undo).
- Big changes (F17): waiting proposals with Yes and No, Coming up, Review now, then How their life can change (Choices).

### Who they are screens (level 3)

- Who they are (F14, Form): Basics (with What they are to you as a four-way choice), Personality (with the tag picker: chosen tags as removable chips, Find a tag, suggestions, Suggest tags, Add as my own, Show clashing tags too, Suggest more), Their story; Suggest beside each text field and Fill the rest in the overflow menu; a tag that sets a value says what it sets. Earlier versions under fields. Start from an example sits in the overflow menu and asks first, since it replaces everything.
- Describe a change (F15) and Check what this changes (level 4).
- Pictures (F22, Choices for rotation, actions for the rest).
- Profile (F23, Form, display only, with the Out of date mark).
- How they text (F21, Form, with Their pace and the two Never fields).
- Feelings (F19, Choices, with Their usual mood and the Set a feeling actions).
- Try a message (F16).
- History (F18).

### Settings (level 2) and its pages (level 3)

- Settings: the warning row when needed, then Chat, Messages they start, Looking things up, Models and spending, Your data, Developer; the footer shows behaviour version and app build.
- Chat (Choices): Show Seen, Pace replies like a person, Typing speed, Typing slips (one in this many, with Off).
- Messages they start (Choices): Let them text you first now and then, Quiet hours from and until (time pickers), At most this many a day, Phone setup (with its state, "Done" or "2 steps left"), Notification settings (opens the phone's own page for the app). How often they like to text first is theirs, set on How they text; this page sets the app's limits.
- Looking things up (F27, Choices).
- Models and spending (F24 to F26): the warning line when needed, today's spend bar, this week's cost, Daily cap, Recent calls, Reply model, Try models on a message, Keys, and under Advanced, The model that reads your messages.
- Your data (F28, F29): This week, Backup and restore, Character card, Save the chat as text, Share with [other app], Delete.
- Developer (F31).

### First run (F1)

Welcome, Your key, The basics, Their personality, Their story, Their hours, How they text, So they can text you first. Each with Back, Next and a step count; the last step leads to the chat.


## Where every existing control moves

Every control in the UI map appears here once, in the map's order, with its new home. "Stays" means it keeps its place and only its look may change. Controls that are new in this plan (Copy, Retry, the emoji +, the New messages pill and so on) are in the flows, not here.

| Today | Control | New place |
|---|---|---|
| Set up | OpenRouter key, Save and check, Continue anyway | First run, Your key; later Models and spending, Keys |
| Set up | DeepSeek key | Models and spending, Keys, and Looking things up |
| Studio, first time | Start from an example | First run, The basics; later Who they are, overflow |
| Chat header | Picture, name, status line | Stays; now one tap target that opens their page |
| Chat header | Life, Memory, Studio buttons | Removed; their page rows replace them |
| Chat header | Settings button | Gear icon at the header's right |
| Chat | Phone setup strip | Stays, gains Not now |
| Chat | Seen, reply quotes, reactions, edited, ✓ ✗, link previews | Stays; quotes now jump to the message |
| Chat | Notices | Stays; reply failed and cap reached gain a button (F9) |
| Long-press dialog | Six reaction emoji | Long-press sheet, reaction row, plus + |
| Long-press dialog | Reply | Long-press sheet and swipe right |
| Long-press dialog | Edit, Delete | Long-press sheet; Delete now uses Undo |
| Long-press dialog | How did this land?: why it wrote first, what it remembered, what it decided | Why they said this |
| Long-press dialog | How did this land?: Just right, Not like them, Clear | Why they said this: Yes, Not quite (tap again to clear) |
| Compose | Photo | Photo icon; photo waits as a thumbnail until Send |
| Compose | Get reply, Wake them | Floating chip above the compose row |
| Studio | Name, Age, Pronouns, What they are to you, Your name as they call you, City, Work | Who they are, Basics |
| Studio | Personality and its tag picker, Values, Interests | Who they are, Personality |
| Studio | Life so far, Home, Family, Friends | Who they are, Their story |
| Studio | Earlier versions | Stays under each field, opens as a sheet |
| Studio | Profile note under the top bar | Their page, under their name |
| Studio | Profile: length, voice, Draft, Undo, field, Use in replies, Share | Profile (Redraft sheet replaces Undo and the replace dialog; Use in replies removed) |
| Studio | Pictures: Make main, Remove, description, Describe again, Add | Pictures |
| Studio | Picture rotation, Build image prompt, Image prompt, Copy | Pictures |
| Studio | Feelings readout and all feelings settings, Set or clear an emotion, Restore defaults | Feelings |
| Studio | How close you are (early, middle, close) | Closeness, Start over from a stage |
| Studio | How they text, Sample messages, Never | How they text |
| Studio | Their usual hours | Routine and hours, Usual hours card |
| Studio | Shape and grow button | Removed; its parts are rows on their page |
| Studio | Save | Who they are, Profile and How they text each have their own Save |
| Shape and grow | Shape (Describe a change, Propose, review, Apply, Drop) | Describe a change, then Check what this changes |
| Shape and grow | Try a message | Try a message (merged with Compare replies) |
| Shape and grow | Waiting for you, Coming up, Review now | Big changes |
| Shape and grow | Closeness readings | Closeness |
| Shape and grow | Yours together | Yours together |
| Shape and grow | Check (does it still sound like itself), Check now | How they text, Does it still sound like them? |
| Shape and grow | Changes, Undo | History |
| Life | Today, with Clear it | Today; Clear it also on their page and in Feelings |
| Life | Routine | Routine and hours |
| Life | People | People |
| Life | Shaped them | Their past |
| Life | Going on | Storylines |
| Life | Loops | Things to follow up (in You two) |
| Life | Places | Places and trips |
| Life | Diary | Diary |
| Life | Calendar | Seasons and holidays |
| Memory | What it knows, search, memory dialog | What they remember, memory screen |
| Memory | Conversations | What they remember, overflow, Summaries |
| Memory | Deleted, Let it learn this again | What they remember, overflow, Forgotten on purpose |
| Memory | Add | What they remember, + Tell them something |
| Phone setup | All four steps, Check | Stays; Back returns to wherever it was opened from |
| Settings top | You and your data | Settings, Your data |
| Settings top | Testing | Settings, Developer |
| Settings top | Private module switch and Open the private module | Replaced by Share with [other app], in Your data |
| Settings top | Zero-retention warning | Warning row at the top of Settings and of Models and spending |
| Reply model | Trial model chips and Reply model field | Models and spending, Reply model chooser (one per line) |
| Reply model | Model that reads your messages | Models and spending, Advanced |
| Reply model | Show the model for every job, Turns each day or call, per-job Model and Take turns | Developer, Models for each job |
| Reply model | Check these models | Developer, Check models |
| Compare replies | Message, Compare | Try a message, with Compare models on |
| Feel | Edits teach its style | How they text |
| Feel | Show Seen, Pace replies like a person, Typing slips, Typing speed | Settings, Chat |
| Feel | Let it get a little hurt, Mild hurt fades after, Longest any hurt lasts, Afterglow | Feelings, Hurt and making up |
| Memory (Settings) | Re-ask, Occasionally forget something bigger, Never forget things that would hurt | What they remember, How they remember |
| Memory (Settings) | Last nightly pass, Run the nightly pass now | Developer, Run it now, Overnight update |
| Texting first | Let it text you first, Quiet hours, At most a day, Phone setup | Settings, Messages they start |
| Texting first | Last plan and delivery check, Plan today's now | Developer, Run it now |
| Texting first | Show what's planned | Developer, Peek |
| Web | Let it look things up, city in searches, searches a day, Never search for | Settings, Looking things up |
| Web | DeepSeek key | Models and spending, Keys, also shown in Looking things up |
| Web | Last look, Look now | Developer, Run it now |
| Web | What it found, Forget | Settings, Looking things up |
| Change over time | Let it change over time, Apply small drifts, Allow a breakup, Allow a move, Big changes per year | Big changes, How their life can change |
| Change over time | How fast you can get close | Closeness |
| Spending | Today's spend, Daily cap | Models and spending |
| Spending | Last 40 calls | Models and spending, Recent calls |
| OpenRouter key | Replace key | Models and spending, Keys |
| Behaviour updates | Source, repo, token, server, Check now, Roll back | Developer, Behaviour |
| About | Behaviour version, app build | Settings footer |
| Settings | Save | Removed; Settings pages save at once |
| You and your data | This week | Your data, top |
| You and your data | Backup, Restore | Your data |
| You and your data | Save as card, Load a card, Save the chat as text | Your data |
| You and your data | Delete the chat, its memory, its life, the cost log, everything | Your data, Delete |
| Testing | Test conversations, Switch the reply model to … | Developer, Testing; switching lives only in the Reply model chooser (F24) |
| Testing | A simulated week, Read the week's chat | Developer, Testing |
| Private module screens | Gate, variants, private chat | Removed by the module work; nothing replaces them here |
| Notifications | Chat-style notification | Stays; Reply and Mark as read actions optional (F10) |


## House rules

These apply to every screen, so a build session doesn't have to decide them again. Where a flow says something different, the flow wins for that step.

### Moving around

- The chat is the only root. Every other screen has a Back arrow in its top bar, and the arrow and the phone's back gesture always do the same thing: go to the screen the person came from.
- A screen opened from two places returns to whichever one opened it.
- Sheets (edit sheets, the long-press sheet, Retry, choosers) close on Back, on a swipe down, and on a tap outside, except a sheet with unsaved typing, which asks first.
- The phone's back gesture on the chat leaves the app.
- Deep links from notifications land in the chat; a back gesture from there leaves the app rather than walking through earlier screens.

### Saving

- Each screen saves one way, and the person can tell which by looking. A Choices screen (switches, chips, sliders, pickers, and the occasional single text field) has no Save button and takes effect the moment something changes; a text field on such a screen saves when the person leaves it and shows a small "Saved" under it. A Form screen has Save in its top bar, which lights up once something changes.
- Leaving a Form with unsaved changes asks "Discard your changes?" with Discard and Keep editing. Nothing else asks before leaving.
- After Save, a short message at the bottom of the screen confirms it ("Saved"), never at the top of a long page. When the change is undoable, the message carries Undo or See history.
- Edits about who they are can set off knock-on effects. Those always go through Check what this changes before they apply, whichever screen they start from.

### Confirming and undoing

- Undo is the default for anything that can be put back: deleting a message, a memory, a life item, a picture, a found web result; Yes or No on a big change; switching the reply model. The action happens at once and a bottom message offers Undo for about five seconds. Where the change also reaches memory or the model, it is committed when the Undo time runs out.
- A question first is only for things that can't be put back or that cost money: Retry (it removes later messages), Restore from a backup, Load a character card, Start over from a stage, Start from an example on an existing character, Drop draft, Restore feelings defaults, every Delete in Your data, Update in Share with [other app], and anything that runs paid model calls in bulk (the simulated week, the model test). Short model calls the person asked for directly (Propose, Suggest, Draft, Try it) need no question.
- A question names exactly what will happen, in a full sentence, and its main button says the action ("Delete the chat", not "OK").

### Waiting and errors

- A button that calls a model shows a small spinner and a present-tense label while it works ("Working it out…", "Drafting…"), and the screen stays usable. If the person leaves, the work carries on and the result is there when they come back.
- An error shows next to the thing that failed, in one plain sentence, with Try again. The technical detail sits behind a tap.
- Anything that spends from the daily cap in bulk says so before it starts.

### Empty states

Every list that can be empty says, in one sentence, what will appear there and when, and offers the one action that fills it if there is one. A few examples to set the tone:

- Diary: "They write a diary entry each night. The first one appears tomorrow morning."
- What they remember: "Nothing yet. They'll start remembering things about you as you talk."
- Big changes: "Nothing waiting. The weekly review may suggest changes in their life."
- Storylines: "Nothing going on in their life right now." with Start a storyline.
- Recent calls: "No model calls yet today."

### Lists, rows and touch

- Every tappable card or row has a visible cue: a chevron for rows that open a screen, a card outline with a chevron for items that open an edit sheet. Nothing is tappable without looking like it.
- Rows that open a screen carry a one-line live summary under their label.
- Chips always wrap onto more lines; no chip row ever scrolls sideways or squeezes. Choices with more than five options become a list with radio buttons instead of chips.
- Tabs are used only where there are two or three views of the same thing (Today's Yesterday, Today, Tomorrow). Anything longer is rows on a page.
- Dates and times always use the phone's pickers and its 12 or 24-hour clock. Numbers with a unit show the unit ($, hours, a day).
- Touch targets are at least 48dp. Header actions are icons with content descriptions; text buttons in headers are gone.

### Wording

- Speak about the companion by name or with their pronouns, never "it". Speak to the person as "you".
- Plain words over system words. The renames used in this plan:
  - Shape and grow and Growing are retired; their parts are named for what they are.
  - Loops becomes Things to follow up; Going on becomes Storylines; Shaped them becomes Their past; Calendar becomes Seasons and holidays; Places becomes Places and trips.
  - The nightly pass becomes the overnight update; Texting first becomes Messages they start; Web becomes Looking things up; Feel is split into Chat and Feelings.
  - How did this land? becomes Why they said this, with "Did this sound like them?".
  - Zero-retention providers becomes "providers that don't keep a copy"; chara_card_v2 becomes "character card"; half-life and similar terms become plain durations ("fades after about 6 hours").
  - Model ids show under a friendly name, never alone.
- Labels for buttons are verbs that say what happens ("Back up now", "Run the test"), and switches state what's on ("Let them text you first").
- Developer words (behaviour layer, tokens, providers, job names) appear only on Developer, Recent calls and the model chooser's small text.

### Look

- Keep the phone's dynamic colour and light or dark mode, as now.
- Their page and the chat use the companion's main picture; the rest of the app stays neutral.
- No new illustrations are needed; empty states use text, and the chat's empty state uses their picture.


## Build order

Sixteen UI pieces, each small enough for one pull request and each leaving the app working. The order puts the everyday chat first, then the new shape built around the existing screens, then those screens rebuilt one group at a time, so old screens stay reachable until their replacement ships. Each piece ends with what "done" looks like.

Two things to know before starting. The round 1 changes wait until the module work is merged, so this plan starts after that too, and Settings' sharing row (piece 13) uses whatever switch and screen that work ships. This plan was written from main at 31d181c, so check for screens that changed since (the module work merged after it).

1. Foundations. A real back stack in place of the single screen state, with Back and the back gesture returning to the previous screen; a shared bottom-message host for Saved and Undo; shared components for a row with a live summary and chevron, a wrapping chip group, and a Choices or Form screen scaffold. Done when every existing screen's Back goes where it came from, and nothing else looks different.
2. Quick chat fixes. The reply-model chip row wraps (change list item 6), the list follows new messages with the New messages pill (item 4), Get reply floats above the compose row, and a picked photo waits as a thumbnail until Send. Done when none of the four problems from the map can be reproduced.
3. The long-press sheet and swipe to reply. Bottom sheet with the reaction row and + for any single emoji (item 5), Reply, Copy, Edit, Delete with Undo; swipe right to reply with a haptic tick (item 2); tapping a quote jumps to its message. Done when every action from the old dialog is in the sheet and the old dialog is gone, with How did this land? kept as a sheet action until piece 6.
4. Retry. Retry on any of their messages, the sheet from F6 with the count of what goes, the optional note and Also teach their voice, and the new reply arriving straight away (item 7). Needs the engine to rewind the chat, memory and open loops to that point. Done when retrying an older reply removes everything after it and the chat carries on normally.
5. Reactions that can prompt a reply (item 1). Engine work with no new UI beyond the usual typing dots. Done when a reaction sometimes, not always, leads to a reply. The relevance-based quoting from item 3 can ride along here, since it is also engine work in the same area.
6. Why they said this. The rating and the behind-the-scenes view as one screen, replacing How did this land?, with Not quite linking to Retry. Done when the old dialog is gone.
7. Notices with actions. Try again on a failed reply, Change cap on the cap notice. Done when both work from the chat without visiting Settings.
8. Their page, first version. Tapping their picture or name opens their page with its top section and all 21 rows, each row opening today's screen at the right tab (Life on Routine, Shape and grow on Closeness, and so on). The header loses its four text buttons and gains the gear. Done when every old screen is reachable from their page or Settings and the header holds only their name and the gear. This is the piece where the app first looks different.
9. Their life screens. Life's nine tabs become the eight life screens plus Things to follow up, on the list and edit sheet pattern from F12, with date and time pickers, chevrons, Undo and empty states. The Studio's usual hours move into Routine and hours as the routine's own blocks, and People and Storylines gain Suggest (these need change plan pieces E2 and E5). Two pull requests is fine: Today, Routine and hours and People first, the rest second. Done when the Life screen is gone.
10. What they remember. Search, wrapping filters, the memory screen with Where it came from jumping into the chat, Undo on delete, the overflow with Summaries, Forgotten on purpose and How they remember (moved from Settings). Done when the Memory screen's tabs and Settings' Memory section are gone.
11. Who they are, split. Who they are as a Form (with the relationship choice, Suggest and Fill the rest), Profile (display only, with Out of date and Turn my edits into changes), Pictures, How they text (with Their pace, the two Never fields and Edits teach their style), Feelings (with Their usual mood, and Hurt and making up from Settings), Closeness (with the stage from the Studio and the speed from Settings). Done when the Studio screen is gone, apart from first run, which keeps using it until piece 14. Needs change plan pieces E1 to E4.
12. Shaping and history. Describe a change with Check what this changes (with the wider knock-on effects and sample messages from change plan piece E6), which Who they are's Save also uses; Try a message merged with Compare replies; Big changes with the life-change settings from Settings; Yours together; History; the monthly check moved into How they text. Done when the Shape and grow screen is gone.
13. Settings rebuilt. The six-row list with the warning row and footer; Chat, Messages they start, Looking things up, Models and spending (with the model chooser, Test before switching, spend bar, Recent calls and Keys), Your data (with Share with the other app from the module work), and Developer. Done when the old Settings, You and your data and Testing screens are gone and no page has a Save button.
14. First run. Welcome, Your key, the four character steps (with Suggest, Fill the rest and the hours seeding the routine), How they text and So they can text you first, with the notification permission asked in the last step instead of on first opening the chat. Done when a fresh install reaches a working chat without seeing the old Set up or Studio screens.
15. Polish. Date dividers and the Unread messages divider, the waiting dot on the header picture, live summaries checked on every row, the wording pass against House rules, and every empty state. Done when a read-through of every screen finds no old label from the renames list.
16. Optional extras. Reply and Mark as read on the notification, double-tap for a heart. Each can ship alone, any time after piece 3.

Pieces 2 to 7 touch only the chat and can run in any order after piece 1. Pieces 9 to 12 each depend on piece 8 and not on each other. Piece 13 can start any time after piece 1, but its Your data row waits on the module work. Piece 14 goes last among the big ones, because it reuses the screens from pieces 11 and 13. The engine pieces E1 to E8 from the feature review, and the single build order that interleaves them with these sixteen, are in the change plan.


