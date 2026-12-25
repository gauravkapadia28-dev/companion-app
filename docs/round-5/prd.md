# Companion · Working PRD

**Prototype feedback · [Helper and suggestions](#s13--helper-and-suggestions)** · [Navigation map](#navigation-map) · [Planning tracker](tracker.md) · [Technical planning](technical-planning.md)

Companion should work for someone who knows only a name and for someone who has imagined an entire life. The person creating the character decides how deep to go. The app uses what they have already written to make the next question more useful.

## Principles for every section

- **Start small.** Almost every field is optional. Keep details collapsed and Skip at the top right throughout setup. Let people return and edit later.
- **Make anything describable.** Users can write their own answer, add a field of their own or describe how an answer varies. An example never limits what they can enter.
- **Suggest only what fits.** Use relevant earlier answers, whichever order they arrived in. Offer a more specific field once the simpler related field has appeared. Opening a topic is enough. Leave unrelated branches closed. Users can always ask for a detail directly.
- **Ask once.** A fact can matter in several places. Give it one home and let the user reach it from each relevant section. Preserve the original wording of long answers alongside the details drawn from them.
- **Keep help optional.** Put a small **Suggest** action beside every character creation and editing text field, including custom ones. The floating helper can draft a whole screen, organise a long answer, fix something or explain how to use the app. The user chooses what to keep. Simple edits should feel immediate and work without an AI call.

## Navigation map

**Chat is home.** Tap the companion's name or picture to visit their page. Go there to change something about them. Go to Settings to change what the app may do. Several destinations in this proposal can share a screen.

~~~text
First visit → Create someone → Character
                               ├─ Enter a name → Chat
                               └─ Add details → Chat when ready

Chat
├─ A message → Reply, react, edit, retry or see why they wrote
├─ Their name or picture → Their page
│  ├─ Edit details → Any topic, search or unfinished work
│  ├─ Their life → Today, routines, people, places and stories
│  ├─ You two → Memories, follow-ups, closeness and changes
│  └─ Who they are → Pictures, profile, voice, feelings and edit history
└─ Settings → Chat, messages they start, background work, search,
              pictures, providers and spending, data, Developer
~~~

### Where a visit starts

| Starting point | Where it leads |
| --- | --- |
| First visit ([S00](#s00--getting-started)) | Create someone → Character. Choose providers for Chat or In-app help here, or skip connection and start locally. |
| Import a character or restore a backup | Start from First visit or Settings → Your data. Cancel to return there. After success, open the saved companion or resume creation as appropriate. |
| Unfinished creation | Resume the last topic with the route back to the earlier draft intact. Back from the start of creation returns to First visit with the draft available. Starting over requires a deliberate discard. |
| Saved companion, even without a key | Open [Chat](#chat-at-a-glance) with any unsent message. Resume [unfinished profile work](#editing-after-creation) through their page. Back from Chat leaves the app. |
| Message notification | Open that conversation at the unread exchange. Reply and Mark as read can stay in the notification. Ignore stale links after a restore. |
| Interrupted restore, incompatible data or unreadable companion | [Recovery](#opening-an-older-or-newer-save) takes precedence over every entry. Retry or restore, then check again which start applies. Never offer to create over unreadable data. |

### Creating someone and coming back

**A name is enough.** Offer Chat throughout creation. If the name is missing, take the user to the name in Character. They can continue to Chat or go straight back to the topic that sent them. Once they start chatting, Back should never replay setup.

**For a guided start**, suggest [Character (S01)](#s01--character-creation) → [Relationship (S02)](#s02--relationship) → [Physical Features (S03)](#s03--physical-features) → [Life Story (S04)](#s04--life-story) → [Residence (S05)](#s05--residence) → [Behaviour (S06)](#s06--behaviour).

From Behaviour, choose Chat or explore [Friends (S07)](#s07--friends), [Family (S08)](#s08--family), [Interests (S09)](#s09--interests), [Career / Student Life (S10)](#s10--career--student-life), [How they text (S11)](#s11--how-they-text) and [Routines (S12)](#s12--routines) in any order. Each optional topic returns to that choice. For a different order, open **Edit details** during creation or later from their page. All twelve topics are there, including skipped ones.

**How the user arrived determines the return.** Skip keeps the work and advances on the guided path. On a side trip, finishing or skipping returns to the exact place the user left. Back retraces one visit at a time, preserving drafts and position. Opening a topic directly later never starts the guided path.

> From Relationship, open the film club meeting in Life Story, then Leela in Friends. Back returns to the meeting, then to the relationship draft. Continuing from there leads to Physical Features. When Life Story comes up again, the meeting is already there.

### Editing after creation

From Chat, tap Mina’s name → **Edit details** → **Relationship**. Even if the user skipped this topic, they can start here. Type “We're flatmates”. The editor keeps those words on the phone. Mina still uses the last saved relationship. The message waiting in Chat stays private.

- **Back** from a linked detail returns to the field that opened it. Back from the topic keeps unfinished work under **Edit details**. Show which topic to resume. After a fresh launch, Chat opens first.
- **Save** applies the edit and any confirmed linked changes together. **Cancel** discards this edit and its pending suggestions. Both return to the list of topics in this example. Back through Mina’s page leads to the same Chat. A direct link from elsewhere returns to its caller.
- **If saving fails**, show which answer is still in use. Keep the new words in the editor for **Retry**, even if the user keeps writing. If the phone can't keep the draft either, warn before leaving. A restart can recover only the last copy saved on the phone. If Cancel fails, say the draft is still there and offer to try again.

Saving, cancelling and coming back need no provider. A saved relationship can guide the next reply. It leaves earlier messages, earned closeness and the user's unsent words alone.

### Jumps within a profile

| Starting point | Open the same detail and return |
| --- | --- |
| Character or Pictures | Appearance sketch → Physical Features. A mark with a story → its Life Story event. Return to the draft or portrait in progress. |
| Relationship | Where they met → that event in Life Story. What they call the user → How they text. |
| Life Story or Residence | A person → Friends or Family where relevant. A formative event ↔ its influence in Behaviour. A former home → Life Story. |
| Behaviour | A tag → the setting it affects, such as how often they text first in How they text. |
| Work, study, visits or interests | A regular commitment → its hours in Routines. Interests → Looking things up for search permission. |
| Any profile editor ([S13](#s13--helper-and-suggestions)) | Suggest beside a field or open the floating helper → fill this screen, organise a Bio or fix something → review the affected details → return to the editor. Reopen unfinished suggestions from the relevant topic. |
| Edit details or any topic ([S14](#s14--evolving-storage)) | Add a custom field or reuse one. Browse unfiled entries or search offline by wording or tag → entry → original Bio passage if available. Back restores the entry, then the results. |

### From a conversation

**In Chat ([S15](#s15--context-and-long-chats))**, compose text or attach a photo. Message actions include reply, react, copy or save, edit, restore the original, delete and retry with feedback where available. Stay in Chat for Get reply now, failed sends and pending message review. A quote opens its original even hundreds of messages back. Back restores the reading position.

**Message → Why they said this → What they remember ([S16](#s16--memory-manager)).** Give feedback on the reply or follow a memory to its supporting messages. Back returns through the memory and explanation to the reply. If a source is gone, stay with the memory. Opening an original on the phone leaves any request to forget intact.

### From their page

| Destination | Where to go next |
| --- | --- |
| Their life ([S17](#s17--future-events-and-outreach)) | Today, Routine and hours, People, Places and trips, Storylines, Their past, Diary and Seasons and holidays. Follow a shift, person, home or event back to the same detail in Routines, Friends or Family, Residence or Life Story. |
| You two | Open Closeness here or from Relationship. Visit Yours together for shared rituals, Things to follow up to change or mute a plan, and Big changes for proposals awaiting approval. Keep these paths available after a notice clears. |
| You two → What they remember | The same Memory Manager as in Chat. Search, add or edit a memory, pin it or follow its source. Reach Summaries, How they remember and Forgotten on purpose, including Undo and permission to learn again. |
| Who they are | Edit details opens the same topics as creation. How they text goes straight to voice, limits, style checks and learning from feedback. Feelings covers current mood and repair. |
| Who they are → Pictures or Profile | Open Pictures directly or tap their picture here for saved photos, the main picture, prompts and portrait choices. Open the shareable Profile to edit or redraft it separately from the authored Bio. |
| Who they are → Describe a change | Describe a change or edit directly → Check what this changes when needed. Back returns to wherever review began. Applying or dropping the draft returns to their page. Reopen a waiting review there, try a message without sending, or visit History to undo a change. |

### Settings and interruptions

| From Chat → Settings | What the user can reach |
| --- | --- |
| Chat | Read receipts, pacing, typing, reply context and editable guilt-trip checks. |
| Messages they start | Permission to text first, quiet hours, daily limit → Phone setup and Android notifications. Background work has its own on/off choice in Settings. |
| Looking things up / Pictures | Search permission and findings, or generation permission, frequency and cost. Link here from the relevant interest or picture request. |
| Models and spending | Keys and provider roles, privacy, budget, recent calls, model pool, reply and reading models, and Try a message for comparisons. |
| Help | [In-app guide](#help-using-the-app), search and questions about using Companion. Also reachable from the current screen. |
| Your data | Usage, backup, restore, card import and export, chat export, Companion 2 sharing and deletion. |
| Developer | Testing, diagnostics, model checks, behaviour updates and rollback. |

**Go directly to the missing step.** A missing connection leads to the relevant provider role, a spending warning to the limit and a phone setup warning to the Android permissions involved. Return from these detours to the original task, even if cancelled or unsuccessful. Keep the text, quoted message, selected photo or helper draft. Nothing sends just because the user came back.

### Changing a setting without losing your place

With a photo and quoted reply waiting in Chat, open **Models and spending**. Show today's spend, any charges still being checked, the daily limit and when it resets. Let the user inspect a call by purpose, provider, model, time, cost and outcome. Show retries separately, including a billed result that arrived too late to use. Keep keys and private text out of the list. Raising a limit returns to the blocked task. Ask before retrying it.

**Reply model** and **Reading model** show the current choice in full, including an automatic choice. Let long names wrap. The model pool explains which options are eligible, when it was checked and why a choice is unavailable. Automatic rotation stays within the assigned service, privacy choices and budget. If nothing fits, explain what stopped and keep the user's work. A failed check leaves the last working settings intact.

**When the limit blocks a message.** Alex tries to send a quoted reply with a photo. The limit stops the request before it leaves the phone, so there’s no new charge. Whether Alex raises the limit or cancels, return to the same text, quote and photo. Wait for Alex to choose to send again.

In **Try a message**, start with a sample the user can change. Show which models will receive it and the potential cost before running the comparison. Send only the displayed sample. Keep the replies out of Chat, learning and plans. Comparing doesn't change the selected model. Applying a choice is a separate action.

In **Chat**, keep read receipts on by default. Turning them off hides read status without moving the unread position or changing reply timing. Let the user adjust typing and pacing separately, review the editable checks for pressure or guilt, and return to the same draft. Keep a way to use every swipe action from a labelled menu.

### Opening an older or newer save

After an update, check the saved companion before resuming a draft, opening a notification or doing background work. A successful update returns to the same place. Keep the original words, people, photos, exclusions and unfinished work. Local checks cost nothing.

If the data needs a newer app, say **This save needs a newer version of Companion**. Keep it untouched and offer **Check again** after updating. If conversion failed, offer **Retry** and the existing recovery options. Never start a new companion over the old one. After a restore, review pending requests before anything resumes. A previous installation’s permissions and notification links can't authorise new work.

The [navigation review](tracker.md#navigation-review) flags missing paths in Android and decisions for screen planning.

## S00 · Getting started

Someone who knows only a name can open a chat and write a first message. They can decide who will generate the reply when they're ready to send.

### First visit

Show this on launch when there’s no companion or draft to resume, even if the user has already added a key. An interrupted restore or unreadable companion goes to [Recovery](#where-a-visit-starts) first.

#### What the user sees

~~~text
Companion                                      Skip

Text with someone who has a life of their own.

Start with just a name. Add details on this
phone and connect when you want a reply
or help writing.

[ Create someone ]

Connect API keys                                  ›
OpenRouter, DeepSeek, Refuseless

Import a character                                ›
Character details only

Restore a backup                                  ›
Character and conversations
~~~

**Create someone** is the main action. It opens [Character](#s01--character-creation) immediately, even offline. **Skip** at the top right takes the same route. Give it the spoken label “Skip connection and start creating”. Both leave any saved provider choices alone. Back from the first visit leaves the app.

#### What opens up

- **Connect API keys** opens [provider choices](#connect-api-keys). On return, show any assigned roles in place of the provider list, such as “In-app help · DeepSeek. Choose Chat later.” Local creation stays available.
- **Import a character** and **Restore a backup** open their respective file pickers. Return to the same action on cancellation. If a file can’t be read, explain which file was expected beside that action and let the user choose again. Review before replacing anything. An accepted character opens in creation. After a restore, follow the [normal starting route](#where-a-visit-starts).
- **Keep the choice in view.** Use a brief transition into the chosen task and restore focus to the action that opened it on return. Respect reduced motion. Let text wrap and the page scroll at larger sizes. The floating helper first appears in Character, where there’s something to work on. Leave phone permissions and background choices until the user asks for those features.

#### Coming back

Opening Character and backing out without entering anything leaves this page unchanged. Connecting a provider alone never creates a character, starts a greeting or turns on background work.

Once the user has saved something, even a picture or an unnamed Bio, Back from the start of Character replaces Create someone with **Continue setup**. Use **Continue setting up Mina** when a name is available. Skip now resumes that draft too. Offer **Start over** separately and confirm before discarding work.

If the draft can’t be read, explain that it’s still on the phone. Offer to try again or start over. Skip can bypass connection but must still ask before replacing the unreadable draft. Cancelling keeps it intact.

On a fresh launch, resume a readable draft at the last topic with the route back intact. Once the companion is active, open Chat even without a key. Unfinished profile edits remain available through their page.

**Walkthrough.** In airplane mode, cancel Restore, choose Skip, then go Back without typing. Create someone should still be the main action. Now save a line of Bio without a name and go Back. Continue setup should reopen those words. Closing and reopening the app should take the user straight to the draft. None of these steps needs a provider call.

### Connect API keys

From First visit, let the user choose what they want help with. From an unsent message or the profile helper, open the relevant choice directly. Use the same choices later in Settings → Models and spending → Keys.

~~~text
Connect API keys                             Skip

You can choose either now and change it later.

Chat                               Choose later ›
Replies, memories and planning their day

In-app help                        Choose later ›
Profile suggestions and questions about the app
~~~

Open one row at a time. Show **OpenRouter**, **DeepSeek** and **Refuseless** with any saved keys identified by their last four characters. Offer a saved key again for the other role without asking the user to paste it twice. A previous DeepSeek search key says **Search only** until the user explicitly chooses another use. Explain any privacy restriction next to the affected choice. Individual models stay in Settings.

#### Which service should handle this?

- **Chat** handles replies, memory updates and planning the companion's day. Send only the messages, memories and profile details each task needs. Look for context on the phone first. If a model helps choose between matches, send the Chat provider just the clues needed to choose.
- **In-app help** receives the request and relevant profile material for writing tasks, including any text the user asks it to organise. During edits, [use relevant memories on the phone](#memory-while-editing). Keep conversations, summaries and memories out of automatic attachments, even when the same provider handles both roles. For app questions use the question, screen name and relevant guide entries only.

Choosing a provider reveals one masked key field if needed. Beside it, explain what this provider could receive for the selected role, what it may retain and which uses may cost money. Offer only choices that meet the user’s privacy requirements. The profile helper stays closed here. Never include the key in a help request.

#### Checking and saving

Name the role in the action, for example **Check and use for In-app help**. Before the user chooses it, name the provider that will receive the key and explain the check. Keep the Bio, chat, memories and photos on the phone. Check the key alone where possible. If verification requires a potentially billable test, explain the charge and the short sample it will send, and let the user decline. Leave optional model trials in Settings.

While checking, show progress beside that provider and keep Cancel available. Once the check and save succeed, gently collapse the row, return focus to it and show the provider’s name. Respect reduced motion. A previously verified, eligible key only needs **Use for Chat** or **Use for In-app help**. Assigning one role leaves the other alone.

In Settings, the user can keep keys for all three providers, including one they haven’t assigned yet. Before replacing or removing a shared key, list the uses that would change. To stop using it just for Chat, clear that role and keep the key for help.

| What happened | What the user sees and can do |
| --- | --- |
| The phone is offline or the check is inconclusive | “Couldn’t check this key.” Retry, choose another provider or leave it for later. |
| The provider rejects the key or the account is out of credit | Explain which problem occurred beside the key. Let the user edit it or try again after restoring credit. |
| The phone can’t save the key | “Couldn’t save the new key.” If replacing one, add “Your previous key is still in use.” Keep all assignments as they were. |
| A key is accepted but a model is unavailable | Keep the saved key. Explain that the affected task can’t run yet and offer to retry it later. |

#### Returning to the task

**Back** closes the open choice first. From the list, Back returns to the caller. **Skip** leaves connection setup immediately. After saving a choice, **Done** takes its place. Leaving cancels any unfinished change. A late result can’t replace a key. Reopening shows saved assignments only, with no unfinished key text.

- **First visit** shows the updated choices. The user can still create locally, import or restore.
- **In-app help** returns to the same field with the user’s request and selection intact. Let them decide when to run it or keep writing themselves.
- **Chat** restores the unsent text, quoted message and photo. Connecting never sends a draft, generates a greeting or enables background work.

**Walkthrough.** Choose DeepSeek for In-app help alone. Return to creation and ask for help organising Mina’s Bio. Later, connect OpenRouter for Chat from an unsent message. Return to the draft and try replacing the OpenRouter key in Settings. Cancel during the check. After the result arrives, the original key should still handle Chat, DeepSeek should still handle help and the draft should still be unsent.

### When a profile edit touches a conversation

> My interview moved to Thursday. Can we practise after your bookshop shift?

Chat can use the earlier interview conversation and Mina's hours to answer. Suppose they agree to practise at nine. Later, the user asks the helper to extend Mina's shift until ten. The helper sees the hours. The phone can flag the clash for review without sharing the interview conversation with the helper.

### While the app is closed

Ask separately before allowing background work and remember the choice across restarts.

- **Off.** Chat can still use earlier messages in a live exchange. While the app is closed, make no provider calls and hold pending sends. Reopening alone shouldn't trigger paid catch-up work.
- **On.** The Chat provider can update memories and plan Mina's day within the user's spending limit. If Chat is unassigned, those calls wait. Mina can remember the new interview date even if the user always starts the conversation. Preparing a Thursday check-in also requires permission to text first.

### What can change later

If a connection fails, keep the draft and any working key. Let the user retry, choose another provider or carry on locally. Never silently send their material to a different provider or relax their privacy choices.

In Settings, users can reassign roles or remove a key. Before switching Chat, explain that the new provider may receive relevant excerpts from earlier conversations. Let the user decide whether to retry unfinished requests. Removing Chat leaves the conversation readable. A helper connected with another key keeps working.

Ask about web search and picture generation when the user wants those features. An existing DeepSeek key saved for searches stays limited to searches until the user chooses another use. Show which service will receive the material, what it can receive and how it counts towards today's spending. A picture service may keep what it receives. Offer a way to continue locally. Turning a feature off stops further requests and discards unfinished results. It can't recall a request already sent or undo its charge.

When a task needs an exception to the usual privacy limits, explain exactly what could leave the phone before the user allows it. For example, an optional model helping choose profile details may receive a few eligible clues. Declining leaves selection on the phone if no permitted model is available. Consent to [picture processing](#appearance-and-a-picture) applies only to the chosen visual task.

## S01 · Character creation

Someone who knows only the name “Mina” can open chat right away. Someone who has already written a story can paste it first and choose a name later.

### Character

~~~text
‹ Back             Character                Skip

[ + Picture ]   Name                    Suggest
                Only needed to start chatting

Bio                                     Suggest
Write or paste their story…

More about them                                 ›
Age, gender, pronouns and appearance

[ Start chatting ]
Next · Relationship                             ›
Edit details · Choose any topic                  ›
~~~

**Start with any field.** Leave the keyboard closed until the user chooses where to write. A name and **Start chatting** are enough. The Bio is ready to paste into immediately. As it grows, keep the current line and the way out within reach above the keyboard. The floating helper follows the field in use and stays clear of the text and actions.

Open **More about them** in place with a brief expansion. Keep focus on the chosen field and respect reduced motion. A short appearance sketch can lead straight to [Physical Features](#s03--physical-features). Back returns to that sketch and the same place in the draft.

Age, gender and pronouns are independent and optional. Let users describe each in their own words. Someone can specify “they/them” and leave gender open. Avoid guessing any of these details from a name or photo.

#### Staying in creation

Keep unfinished work on the phone as the user writes. **Skip** and **Next** both keep what’s there and go to [Relationship](#s02--relationship). **Edit details** opens all topics, even without a name. Back from Character returns to [First visit](#coming-back) or the place that opened it. Resume the last topic, including the route back from a jump. Opening a blank field alone leaves nothing to resume.

If saving fails, stay with the visible draft and say “Couldn’t save your changes on this phone.” **Retry** saves the latest work without asking the user to retype it. Let the user keep editing. If they choose to leave anyway, explain which changes are still unsaved. On restart, resume the last successful save.

#### Starting Chat from anywhere

**Start chatting** is available throughout creation. If the name is missing or only spaces, focus Name on this same screen and explain “Add a name to start chatting.” A user sent here from Friends can enter a name and press Start chatting, or use Back or Skip to return to Friends with their edits. Typing a name alone leaves the draft in creation.

Only a successful **Start chatting** save makes this the active companion. Open Chat once with the authored Bio, chosen picture and accepted details in place. Leave unreviewed suggestions available in their topics. Chat can use an undisputed fact the user wrote in the Bio even if its suggested field is blank. Open immediately without a key. Don’t send a greeting or wait for the helper.

If that save fails, keep the draft and offer Start chatting again. After success, reopening goes to Chat. Tap their name → Edit details → Character to return here. In that visit, use [Save, Cancel and Back](#editing-after-creation) in place of the creation actions.

### A Bio and individual answers

Keep the full Bio, up to **2,000 words**, in the user's own words. Show the word count while editing. If a paste goes over the limit, show how many words to cut and let the user shorten or copy it, or undo the paste before continuing. Never silently trim the ending or replace the last valid Bio with a partial one.

Once there’s text, offer **Organise my Bio** beside it and through the [helper](#s13--helper-and-suggestions). Pasting, saving and moving on send nothing. Before the first request, say which service would read the Bio and the relevant existing answers. If help needs a [connection](#connect-api-keys), return to the same text for the user to start the request. If it fails, leave the Bio editable and offer to retry.

The helper groups passages by section and shows which words support each suggested answer. Users can accept a group at once, edit or dismiss individual suggestions, or leave the rest for later. Returning to a pending review shows the remaining suggestions without another request. Someone who started with individual answers can also ask for a draft Bio to revise.

> Mina grew up in Pune. At nineteen she moved to Mumbai to study. She lives in Delhi now.

Life Story can use the childhood in Pune and the move to Mumbai. Residence can start with Delhi. If the user explores her student life, “What did Mina study in Mumbai?” builds on the story. Her current age and whether she's still studying remain open.

If the user already entered Delhi, reuse it without asking again. If they entered another city, leave their answer in place and offer to resolve the difference. A correction updates the linked detail while the original passage remains available for reference.

When a correction leaves the original words in place, show it beside the passage. For example, beside “On Fridays” show **Corrected to Thursdays**. Tap to see [the shift](#when-only-the-end-time-is-known). Back returns to those words. Copying the original Bio still gives the user exactly what they wrote.

### Appearance and a picture

A short sketch can stand alone. “Short curls and a scar” is enough. Let the user jump to Physical Features and return to the same draft, or expand the sketch when they reach that section later. Either way, they edit one description.

**Add picture** offers a photo from the phone or a generated portrait. A selected photo appears beside Name and stays local unless the user asks for analysis. Cancelling or failing to open a replacement keeps the previous picture. The user can change or remove it later.

In **Pictures**, keep up to ten photos. Choose one as the main picture or let them cycle daily or weekly. At ten, ask which one to replace before making or adding another. Keep the original until the replacement saves. Changing the main picture or cycling through photos works offline.

**Describe this photo** sends just the selected photo for analysis. Show the description for review. Let the user write their own, keep it with the photo or combine chosen descriptions into a draft for a portrait. Review the result before use. A late suggestion can't replace a newer edit or bring a removed photo back.

For a generated portrait, require a current age of 18 or over. Show [the chosen details](#choosing-details-for-one-picture), any photo explicitly selected as a reference and the possible cost for both takes. **Make portrait** requests one scene, once each from Muse Image 2 and Flux 3.1. Choosing a main photo or approving its description leaves the photo itself out of both requests.

Show each available take with **Keep** and offer **Keep neither**. If only one succeeds, let the user keep it or retry just the missing take at the displayed cost. If saving fails, offer **Try saving again** without generating again. Leave the previous portrait in place until the choice saves.

For a set of four profile pictures, go to **Pictures**. Show the scenes and potential cost for the whole set. Ask before reusing the chosen main take as a reference for the others. Let the user stop between scenes and keep their earlier choices.

**Walkthrough.** Paste the Pune story without a name. Ask for help, accept the childhood detail and leave Residence for later. Open Friends → Start chatting → Back. Restart and check that Friends reopens. This time add Mina’s name and start chatting without a Chat key. Reopen the app. Chat should be home, and Mina’s page should lead back to the full Bio, the childhood detail and the pending Residence suggestion.

## S02 · Relationship

### Who are they to you now?

~~~text
‹ Back           Relationship              Skip

Who are they to you now?
Describe it in your own words…             0/50

How you met and what changed                  ›
What they call you                            ›

[ Start chatting ]
Next · Physical Features                      ›
Edit details · Choose any topic               ›
~~~

Start with one optional answer of up to **50 words**. “We're flatmates and she's the person I tell good news to first” can be the whole answer. Several roles can coexist. Offer familiar labels when the user wants ideas. Picking **Partner** puts that word in the editable answer. The user can leave it there, expand it or clear it. No label starts selected.

Show accepted details where they belong, with short summaries on closed rows. If the Bio only says “we used to date”, leave the current answer open. The [helper](#s13--helper-and-suggestions) can ask “What's it like between you these days?” or help phrase an answer. The user can write or skip with help unavailable. An unspecified bond still allows warmth and the user's preferred name. Don’t assume close friendship, a shared past or a pet name.

### How they got here

Expand **How you met and what changed** in place. Keep the current answer in view when space allows. Use a brief expansion and respect reduced motion.

- **How you met** accepts up to **100 words**. Reuse a meeting already described in the Bio or [Life Story](#s04--life-story). Offer **Open in Life Story** beside it. The short account can point to a longer event without shortening the original. Returning restores the open group and shows any edits to that meeting.
- **How long you’ve known each other** can stand alone. If the user wants to describe earlier periods, allow a single account, with dates or rough durations where useful. Leave gaps open. When one answer already covers all of this, move on.

> Mina and I met at a college film club six years ago. We were friends, lost touch after graduation and started dating six months ago.

If the user asks “How long have we been together?”, Mina can say “Six months. I still can't believe it's been six years since film club.” A month later, it's about seven months of dating. The gap in contact matters even if the user never gives exact dates for it.

### What they call you

Let the user give a name or describe when a nickname fits. “Alex, but she calls me mate when we’re joking” keeps Alex as the person in the conversation. Open [How they text](#s11--how-they-text) from here for examples and limits. Both places edit the same preference.

### When the relationship changes

Changing the bond can change how Mina speaks while keeping the trust and familiarity built in chat. Follow the current answer consistently in suggestions and replies. If the user wants to adjust closeness itself, they can open **Closeness** separately from here once Chat has started.

| What the user says | What changes |
| --- | --- |
| “We’re flatmates too.” | Add that role alongside the current bond. Leave earlier periods alone. |
| “We started dating in June.” | Keep the earlier friendship and date the new period from June. “Mate” still fits when joking. Use a nickname limited to dating only while that condition holds. |
| “I meant July.” | Correct the start of that same period. Keep the film club meeting and the earlier friendship. |
| “We never dated.” | Remove dating from their shared history and stop using any dating-only nickname. Keep independent preferences and firm wording limits. Leave the current bond open if the user hasn’t described it. |

If replacing a saved answer could mean either a change or a correction, ask which they mean only when it would affect the history. Show any affected dates or forms of address together before applying. If the user leaves the edit unfinished, keep the existing history intact.

### What getting closer changes

Mina might trust Alex with a worry about money and still dislike being teased about it. In **Closeness**, show familiarity, trust, warmth and playfulness separately. Let the user adjust how quickly these can grow in a day. Changing the pace leaves today's relationship intact. Preview what **Start over from a stage** would reset and ask first. Keep their history, shared plans, names and limits.

At the same closeness, Mina as a confidant might ask “want to talk it through?” As a partner she might start with “i'm with you. what are you most worried about?” Either could offer to look at a shared budget if they actually share expenses. Leave an unspecified relationship open.

### Leaving and returning

During creation, **Skip** and **Next** keep the draft and continue to [Physical Features](#s03--physical-features). Back returns to Character. A visit from another topic returns there instead. [Start chatting](#starting-chat-from-anywhere) works here too. Keep the same local save, Retry and resume behaviour as Character.

When [editing after creation](#editing-after-creation), keep changes to the meeting or a nickname in the same relationship draft. Returning from the jump shows the proposed change here. Cancelling the whole edit leaves the meeting and nickname as they were.

**Walkthrough.** Write “friends” and add “mate when we’re joking”. Open the film club meeting in Life Story and add Leela in Friends. Go Back twice. The current answer and a single meeting should be there. Later, save “dating since June”, then correct June to July. Reopen Relationship. There should be one dating period starting in July, the original meeting, the same joking nickname and unchanged earned closeness.

## S03 · Physical Features

~~~text
‹ Back         Physical Features          Skip

How do they look?
Describe them in your own words…

Height, weight and build                    ›
Features and distinctive marks              ›
Clothes and accessories                     ›
+ Add your own detail

[ Start chatting ]
Next · Life Story                           ›
Edit details · Choose any topic              ›
~~~

Show the same sketch the user started in [Character](#appearance-and-a-picture). “Short curls and a scar” can be the whole answer. Show existing details, including those accepted from the Bio, as short summaries under their groups. Someone can leave the sketch blank and go straight to height.

### Add detail where it matters

Expand the chosen group in place with a brief transition. Respect reduced motion and return focus to the summary when it closes. **Add your own detail** lets the user name any feature directly. The [helper](#s13--helper-and-suggestions) can suggest ideas for that feature on request. Typing and saving still work offline.

- **Height and weight.** Offer numeric entry with units, such as 168 cm, 5 ft 6 in or 62 kg. Keep descriptions like “about my height” in the user’s words. Leave build and posture independent.
- **Build, face, skin, eyes and hair.** Let several details apply together. Mina can have wide-set brown eyes with a fleck of gold in the left one. Someone who has already described her curls might want to add how she wears them on humid days.
- **Distinctive marks.** Open the scar from the sketch to say where it is. “A small scar” alone leaves location, colour and origin open. Accept any location for a scar, birthmark or other mark. **Add another** creates a separate entry even if both start as “small scar”. Once described, show “Left eyebrow” and “Right knee” so the user can tell them apart.

Each mark can link to its own [Life Story](#s04--life-story) event. Returning from the story reopens that mark. Moving the knee scar to the other knee leaves the eyebrow scar alone. Removing a mark offers to keep its story.

### What they wear and when

Start with a favourite item, an everyday look or a particular occasion. Offer **When do they wear it?** once there’s something to describe. **Add another** keeps several outfits for the same occasion. A detail can belong to one garment, a whole outfit or a general preference. The user can also say what the companion avoids wearing.

> Mina likes vintage clothes. At the bookshop she usually wears muted blue shirts and small silver hoops. On stocktaking days she wears an old red T-shirt instead.

Blue is a colour, muted describes its tone and vintage describes her style. The user can give any one of these without choosing the others. Red says nothing about whether Mina wants attention. If the user wants to expand on the hoops, “Does she wear them outside work too?” leaves the answer open.

### Choosing details for one picture

Opening Physical Features from a portrait shows **For this picture** and a short description of the proposed shot. Start with the saved details that fit. Let the user include or leave out a mark, pick an outfit or describe a one-off change. Show the revised description before generation. Both takes use the same choices.

| Picture | What belongs in the request |
| --- | --- |
| Head and shoulders | Short curls and the eyebrow scar. Leave out the knee scar and both scars’ stories. |
| A usual shift at the bookshop | The muted blue shirt and silver hoops. |
| Stocktaking | The old red T-shirt in place of the blue shirt, consistent with what Mina said she was wearing. Leave out any older Profile wording that would bring the blue shirt back. |
| Full length, in shorts and a green jacket just this once | Include both visible scars and the chosen clothes. The next ordinary shift still uses the saved work outfit. |

**Use for this picture** returns to the portrait draft. Back or Skip leaves its previous selection intact. Changing the selection costs nothing and never starts generation. If generation fails, keep the selection available to retry and the previous picture intact. Cancelling the portrait drops the one-off choices. Even keeping the finished photo leaves the usual look unchanged. To make a lasting change, open **Edit saved appearance** explicitly.

### What a picture costs

The app sets a limit of USD 0.05 per take. Allow up to USD 0.10 of the daily budget for two takes. Show the estimate and the limit separately. Skip a take if its price can't be checked, exceeds the limit or the remaining budget can't cover the full limit. Explain why. Cancelling, discarding a take or choosing neither may still leave a charge.

If a completed take costs more than USD 0.05 or its charge can't be confirmed, stop all further generation, including pictures Mina might send. Show the amount or **Cost unconfirmed** here and in Settings → Pictures. Keep any usable take available for review. Explain what happened before the user can resume. Resuming never repeats an old request.

### Leaving Physical Features

On the guided path, Back returns to Relationship. **Skip** and **Next** keep the draft and continue to Life Story. A jump from Character returns to the same sketch and position. Keep the [local draft, Retry and Start chatting](#staying-in-creation) behaviour. After creation, **Save** updates the shared appearance for future pictures. Previously saved photos stay as they are.

**Walkthrough.** From Character, expand the scar in the sketch and add a second scar. Link only the knee scar to a story. Restart there, then go Back twice. Reopen Physical Features and check that each scar appears once. Choose the green jacket for one portrait, cancel and open a fresh request. Both marks should still be available and the jacket should be gone.

## S04 · Life Story

~~~text
‹ Back             Life Story             Skip

What happened?
Write about a moment in their life…

Growing up                                   ›
+ Add another story

[ Start chatting ]
Next · Residence                             ›
Edit details · Choose any topic               ›
~~~

“Mina used to do her homework at Asha's kitchen table” can be the whole story. Let the user start anywhere in the companion's life, from an ordinary afternoon to a turning point.

### Pick up a story already started

Show saved stories by their opening words or a title the user gave them. A jump from [Relationship](#s02--relationship) opens the film club meeting directly. From the knee scar in [Physical Features](#s03--physical-features), let the user link an existing story or write what happened. If they go back without choosing either, leave the scar’s origin open.

Once there’s an account, offer **Who, where and when** and **What stayed with them** beneath it. Expand either in place with a brief transition that respects reduced motion. Keep the text in view. Both groups can stay closed.

- “The summer before college” is enough for a date. Leave the place open if it’s unknown.
- Let the user choose an existing person, write a name or describe a group. Asha can simply be a neighbour. Open [Friends](#s07--friends) or [Family](#s08--family) if the user wants to describe that connection. Back returns to this event with the person still linked.
- The [helper](#s13--helper-and-suggestions) can find stories in the Bio on request. Show the supporting passage beside each suggestion. If the meeting is already here, offer the new detail against that meeting. Keep the full Bio intact. If help fails, leave the text and manual links available.

### Growing up

**Growing up** can be the starting point even without an event. If the Bio already says Mina grew up in Pune, a useful next question is “What was her neighbourhood like?” Leave room for several places, including ones she moved between. [Residence](#s05--residence) covers where she lives today.

> Everyone on Mina's street knew each other. She loved being able to wander into Asha's kitchen, but on exam results day she wished the neighbours were a little less curious.

The first sentence describes the street. The second tells us how it felt to grow up there. If the user has supplied both, keep both and move on.

### What stayed with them

The user can describe how the companion felt at the time, how they see it now and whether it affects anything they do. Leave each open. A fond memory can stay a fond memory.

Suppose the user adds “Asha always waited for Mina to bring up her marks. Mina appreciated that.” The helper might ask, “Does Mina give other people that space too?” If the user agrees, link the event to an existing response in [Behaviour](#s06--behaviour) or add one there. Let the user describe when and how often it shows up. Return to the same story with a short summary of the response.

Mina might then text “want a distraction?” while the user waits for results. She can show that care without telling the story.

Under **How much of this story do you already know?**, the user can describe what’s already shared or leave it open. They might remember meeting Mina at film club and have no idea how she felt that evening. Adding the event during setup never counts as telling it in chat.

“We both remember the screening. I didn’t know she was nervous backstage” can stay in the user's own words. If Mina later says “i nearly didn't go”, that shares her hesitation. It still leaves room for the user to learn what happened backstage. Correcting who came along needn't make Mina tell the whole story again.

Mina can say “I told you about the shop” if she actually mentioned it in a message that appeared in Chat. If she only mentioned the shop, leave her hours and why she kept the receipt open. A waiting text, a diary entry and a change in the editor tell the user nothing in conversation. If the user says they already knew something, Mina can take that for granted without inventing an earlier conversation.

### When a story changes

Show the affected details together before applying a correction. Keep unrelated entries out of the review.

| Edit | What the user should see |
| --- | --- |
| “Leela wasn’t at film club that day.” | Correct the meeting in Life Story and Relationship. Remove Leela’s participation there. Keep her in Friends and preserve her other stories. |
| “I linked the knee scar to the wrong day.” | Unlink the mark. Keep both the scar and the event. If the text still attributes the scar to that day, offer to correct the passage too. |
| “Asha never did that. Mina still gives people space.” | Remove the mistaken explanation. Keep the confirmed behaviour about exams and the afternoons at Asha’s table. |
| “These days Mina asks how the exam went.” | Change how she responds now. Keep the earlier habit and the story that shaped it. |

If a correction or deletion happens while a reply is being written, hold back any unsent claim that depends on the old account. A late reply must never restore the story or mark the corrected version as already told.

In History, **Undo** shows what can still be restored. Undoing “Leela wasn’t there” can put her back while keeping a more precise date added later. If the user has since corrected that same guest to Asha, show the two choices and keep Asha unless they decide otherwise. If they deleted the meeting, leave it deleted.

### Leaving Life Story

On the guided path, Back returns to Physical Features. **Skip** and **Next** keep the stories and continue to Residence. On a side trip, return to the exact meeting, mark or behaviour that opened the event. Keep linked edits in the starting draft until confirmed. Cancelling the whole edit leaves the saved account intact.

Use the same [local saving, Retry and Start chatting](#staying-in-creation) behaviour as Character. Resume at the open story after interruption. Once Chat has started, **Their past** on the companion’s page opens these same stories. **Save** applies the reviewed changes.

**Walkthrough.** Open the meeting from Relationship, link Leela and visit her entry in Friends. Restart there and go Back twice. Check that Relationship shows one meeting. Start chatting and ask about film club. While the reply is in progress, correct Leela’s participation. Reopen the meeting from both places. Leela should still be a friend and the correction should stand in both accounts.

## S05 · Residence

~~~text
‹ Back             Residence              Skip

Where do they live now?
A place or a few words about home…

Who lives with them?                         ›
What’s the place like?                       ›
Other homes and stays                        ›

[ Start chatting ]
Next · Behaviour                             ›
Edit details · Choose any topic               ›
~~~

“Delhi” or “a rented flat” can be the whole answer. Leave the size of the flat open. Someone can start with a housemate or a favourite room and never name a city.

Show the home the user already described here or accepted from the Bio. Keep [dismissed suggestions](#what-does-dismissing-a-suggestion-mean) out of the field. If [Life Story](#s04--life-story) mentions growing up in Pune, let the user reuse that place if they still live there. Leave their current home open until they say.

Open one group in place with a brief expansion. Respect reduced motion. On closing it, show a short summary and return focus to that group.

> Mina shares a flat in Delhi with another student. It overlooks a noisy market, but she still takes her tea out on the tiny balcony.

### Who shares the place?

“She shares a flat” is enough. The user can name a housemate, describe the household as a group, mention a pet or leave the arrangements open. If they want to say more, “What's it like living together?” gives them room to describe the everyday pleasures and frustrations.

If the student is Leela from [Friends](#s07--friends), choose her existing entry. The Delhi flat now lists Leela, and her entry links back to that flat. Either route opens the same living arrangement. Sharing a flat alone says nothing about friendship. Likewise, calling Asha [family](#s08--family) leaves where she lives open.

“Leela moved out last week” ends her stay and keeps the time they shared the flat. “I meant a different Leela” lets the user correct just that link. In both cases, keep the original friendship.

### What makes it theirs?

Follow the detail the user cares about, whether it's the neighbourhood, a favourite room or something they can hear from bed.

If the user wants to explore the balcony, the [helper](#s13--helper-and-suggestions) might ask, “What keeps drawing her out there?” The user could [add a field](#a-field-of-their-own) called “Balcony garden” and write “Two pots of basil she's trying to keep alive.” Keep it with this flat. Let the user write and save locally even when help is unavailable.

When the user asks how her morning is going in Delhi, Mina might text “one of my basil plants has a new leaf!” During her visit to Pune, she might say “hang on, need to ask my flatmate to water the basil”.

### Other homes and stays

Offer **Add another home** and **Add a temporary stay**. Let the user choose a place they’ve mentioned before or describe a new one. List each by the user’s description, with any timing they gave. Open the same home or stay from **Places and trips**. During a visit, show “Home · Delhi” and “Staying in Pune until 14 December” together.

| What the user describes | What they should see |
| --- | --- |
| A flat during term and a room at her parents’ during holidays | Both appear as homes. Each has its own people and details. A rough pattern is enough. If it doesn’t settle where she is today, leave that open. |
| A visit to Asha in Pune from 1 to 14 December | The Delhi flat stays home. Today and Chat place Mina in Pune through the 14th and back in Delhi on the 15th, assuming no other plans. Visiting her childhood city leaves the house she’s staying in unspecified. |
| “She moved to Mumbai on the 16th.” | Show the Delhi flat as a former home in Life Story. Ask what came with her where it matters. The balcony stays in Delhi. The basil might move. Leela’s plans are her own. |
| “I meant Mumbai all along.” | Correct the city on the same flat. Keep its household and balcony. Leave the Pune visit intact and avoid inventing a move. |

Suppose Mina keeps train tickets in a blue tin. Moving to Mumbai leaves the tickets linked to the same trips. If the tin used to sit on the Delhi balcony, leave its new location open. Mina might say “they’re in the blue tin. still trying to find it after the move” if she knows she brought it with her.

For a dated stay, show any clashes with [Routines](#s12--routines). Mina can miss an in-person bookshop shift and still attend her online class. Let the user adjust just the affected commitments. A move proposed by the companion still needs [approval](#changes-that-take-time).

### Leaving Residence

On the guided path, Back returns to Life Story. **Skip** and **Next** keep the draft and continue to [Behaviour](#s06--behaviour). A side trip returns to the same home, person or stay. Use the [local draft, Retry and Start chatting](#staying-in-creation) behaviour from Character.

After creation, **Save** applies the reviewed changes. Keep edits made through a linked entry in the same draft until then. If dates are reversed, explain the problem beside them and keep both dates editable. Cancelling the edit leaves the previous dates and plans intact.

**Walkthrough.** Link Leela to the Delhi flat and add the Pune visit. From Places and trips, shorten the visit by one day, then cancel. Today should still show Pune on the 14th. Repeat and save. Mina should now be back in Delhi on the 14th. Her online class, Leela’s entry and the balcony garden should survive both edits.

## S06 · Behaviour

~~~text
‹ Back             Behaviour              Skip

What are they like?
Describe them or something they do…

+ Add personality tags
Habits, values and goals                     ›
Stress and showing care                      ›

[ Start chatting ]
Edit details · Choose another topic          ›
~~~

Start with a description, a few personality tags or one thing the user has noticed about the companion. Reuse what they have already said in the Bio and elsewhere. A single observation can be the whole answer.

If the Bio already mentions a habit, show a short excerpt under **Habits, values and goals**. Tap it to expand the habit in place. Let the user add a reason, describe an exception or [add a field of their own](#a-field-of-their-own). Keep the original passage available. Open only the chosen detail, keep it in view and skip the animation with reduced motion. Writing and choosing tags work offline.

### From personality to small actions

> Mina takes charge when a friend is in trouble but goes quiet when it's her own problem.

Keep both parts in the user's words. If they want suggestions, offer a few distinct ways to build on the description. The user might choose a tag like “protective” or write their own, “the one friends call in a crisis”. A useful follow-up is “What's the first thing she does for a friend in trouble?”

She might ask what's urgent, offer to make a list together or quietly take one task off the friend's hands. Let the user keep several answers, change the wording or add their own. As they type or choose tags, use the new details to narrow the next suggestions. Keep other possibilities available on request.

### Habits, values and motives

Give small gestures and bigger patterns equal room. Mina might fold the corner of a receipt while thinking. She might also set aside part of every paycheque before spending anything else. The user can describe either without deciding how to categorise it.

If they want to explore the saving habit, ask “Is there something she's saving for?” Wanting a place of her own is a goal. Valuing independence might help explain it, or she might simply want a quieter kitchen. The reason can stay open. Leave exact times and commitments to Routines.

### Stress and care

Open a response to see where it applies. For “goes quiet”, show “When it’s her own problem” alongside it. Offer **Different with someone?** to link a person and describe what changes. From [Friends](#s07--friends), open that same exception and return to the friend.

Under pressure, Mina might get quieter and think more clearly. Once the urgent part is over, she might want company but find it hard to ask. If the user says in **Friends** that she can ask Leela to come over, keep that exception with Leela. Mina may still need time before she's ready to talk.

Mina usually takes charge when a friend is in trouble. The user tells her “When I'm overwhelmed, please listen first.” She can do that with them and still be the friend who turns up with a plan for someone else.

> I'm swamped. Can you help me pick one thing to do first?

Mina might reply “okay mate, what's due first?” After a long shift she might have the energy to help choose one task and leave the rest for tomorrow. Next time the user feels overwhelmed, she still listens first. “From now on, ask me if I want ideas or just company” changes what she does with them in future.

A habit, value or response can stand without an origin story. The helper can suggest a link to Life Story or reuse one the user already made. If Mina learnt from Asha to let people bring up their own exam results, keep that detail about exams. Let the user decide how often it comes through. Mina can give someone space without telling them the story.

### Hurt and making up

Under **Stress and showing care**, let the user describe what helps after an argument. Link to **Feelings** for how Mina feels today, any hurt she’s carrying and the recovery settings. Changing what usually helps leaves today’s feelings intact.

Mina tells the user she'd love to run a bookshop. “I'd worry about giving up a steady wage” leaves room for disagreement. “You? Run a bookshop? That's hilarious” might sting. She might reply “i was actually excited to tell you”. Being busy, replying late or spending days apart never counts as a slight.

“Sorry lol” might soften the moment a little. If the user later says “I was worried about the money. I shouldn't have laughed at you”, Mina might answer “thanks. i do want to hear what worries you. give me a bit?” She can accept the apology and still need time. Let the user describe what helps her feel understood. A few sincere words might be enough.

“I said ‘sorry lol’ earlier. That was unfair. I shouldn't have laughed at your plans” is a fresh apology. Take the whole message into account. If Mina asks for a little time, she can still answer a practical question. The user needn't apologise again to get a reply.

By default, hurt can outlast a good mood. Let the user turn this off, clear a particular hurt or adjust how quickly mild hurt fades, how long any hurt can last and how long Mina might be quieter after making up. Count from the original incident, including time apart. An apology can shorten that time, never extend it. If the feeling fades on its own, don't invent a reconciliation.

Show when a current hurt will fade at the latest. Shortening that limit can bring the end forward. A longer limit applies to future incidents. Turning hurt back on leaves a cleared incident in the past.

If Alex rewrites Mina's answer to an apology, the same apology can help only once. If [Retry](#when-a-retry-changes-the-conversation) would remove the apology itself, flag that in the preview. Afterwards, use what remains of the conversation. Don't assume they made up, restart the hurt or extend its deadline.

Keep Mina's usual reply timing. If it still bothers her, she may bring it up gently once in conversation. She can still offer care without pressing for an apology.

While she's hurt, let spontaneous messages wait. If the user asked for a reminder to practise at nine and Mina agreed, she can still send it if it's useful and the user's contact preferences allow it. Once the hurt passes, she can text first again, even if she's a little quieter. Reconsider what matters now before sending anything written earlier.

### When two answers seem to clash

Look first at who is involved, what's happening and when. If that explains the difference, keep both answers.

If “always offers advice straight away” and “only gives advice when asked” still seem to describe the same situation, the helper can ask “When would Mina wait to be asked?” Let the user explain the difference, correct one answer or leave it open.

### When a tag changes a setting

Going quiet about personal trouble says little about who texts first. If the user picks “quiet texter”, show the suggestion beside the tag.

~~~text
quiet texter
Texts first · Sometimes → Rarely             ›
[ Keep tag only ]   [ Also change to Rarely ]
~~~

Tap **Texts first** to inspect the setting in [How they text](#s11--how-they-text) and return to the same choice. **Keep tag only** leaves “sometimes” in place. Tap the tag to revisit the suggestion later. Approval changes the setting in the shared draft. Neither choice changes reply pace or gives permission to send messages.

If they approve and later choose “often” themselves, that choice stands even if they remove the tag. Credit the user for the edit. If they remove the tag without editing the setting, restore “sometimes” or the last approved choice that still applies.

### Leaving Behaviour

Back on the guided path returns to Residence. **Skip** keeps the draft and opens **Edit details** at the six optional topics. Show Friends, Family, Interests, Career / Student Life, How they text and Routines together. Each returns to this choice. Keep all earlier topics accessible and [Start chatting](#starting-chat-from-anywhere) available even if the user still needs to add a name.

On a side trip, finishing or skipping goes back to the exact story, person or tag. Keep linked edits together through [local saves, Retry and resume](#staying-in-creation). After creation, **Save** applies the reviewed changes together. Cancel leaves the saved profile intact. Undo preserves later manual choices.

**Walkthrough.** From [Asha’s story](#s04--life-story), link “lets people bring up their own exam results” and return to the event. In Behaviour, keep “quiet texter” alone and check that **Texts first** still says “sometimes”. Approve “rarely” and save. In How they text, save “often”, then save “rarely” yourself. Remove the tag. The setting should still read “rarely”, credited to you. The exam preference should still appear on Asha’s story.

---

The following topics are optional. The user can explore them in any order and return to them later.

## S07 · Friends

~~~text
‹ Back              Friends               Skip

What’s their social life like?
Describe a friend, a group or a few moments…

+ Add another

[ Start chatting ]
Done · Choose another topic                  ›
~~~

Start with one friend, a group or a few words about the companion's social life. “Mina still has friends from the college film club” is enough. The user can leave everyone unnamed. Leaving Friends blank says nothing about how many friends she has.

Show each entry by its name or opening words. Tap to expand it in place. Keep the chosen line in view and respect reduced motion. Offer **What do they do together?** and **What’s changed?** inside the entry. Leave both closed until asked. A single account can cover the whole group, however often they meet or however close they are.

### Is this the same person?

If the user writes “Leela”, offer matches from the draft and **People** beside the name. Use details the user already gave to tell them apart.

~~~text
Leela · Shares the Delhi flat                ›
Leela · Works at the bookshop                ›
Someone else                                 ›
~~~

Choosing the flatmate opens her existing entry. Add the friendship there. **Someone else** lets the user describe another Leela. They can also keep writing and decide later. Matching works on the phone. A shared name alone never joins two people.

From [Residence](#s05--residence), open the flatmate directly. Show the link back to the Delhi flat. Visiting Friends and going Back without adding anything leaves her a flatmate. From the film club group, **Add someone** can link the same Leela without making her part of every outing. Link a particular meeting in [Life Story](#s04--life-story) separately.

### If someone appears twice

Suppose Leela appears in Family as Mina's cousin and in Career as a colleague. From **People**, choose **Same person?** on either entry to compare the two. Show what came from each place, including the tickets linked to the cousin. The user can leave without deciding. **Keep separate** remembers that choice for this pair, even after a rename. They can reopen the comparison themselves.

**Join** shows one person with both roles. Keep each story and link with the entry it came from. If the names differ, let the user choose the name to display. Leave the wording of old stories and messages intact.

**Separate again** previews where later changes will go. The tickets stay with the cousin. A note entered against the bookshop job stays with the colleague. For “Prefers the window seat” added to the joined person, ask “Which Leela?” If the user leaves it open, keep one copy under **Unfiled** with a way back to both choices. Mina shouldn't attribute it to either person yet.

If the user goes to History and chooses **Undo** on the join, show the same preview. Keep later corrections. For example, if they explicitly chose the colleague as the person who picked a film, the choice stays with her. If they only wrote “Leela picked it” while the entries were joined, leave the person open. Keep the film and the outing.

Save these decisions with the rest of the edit. Cancel keeps the previous arrangement. Correcting who went on one trip only needs a change to that trip.

Before removing someone from **People**, show their roles, linked stories and plans. Offer to end just one role. If the user removes the person, let them keep independent entries and review any surviving mentions. A new person with the same name should never inherit the old links.

### What are they like together?

Follow the connection the user wants to explore. For the film club group, the helper might ask “What do they still do together?” Maybe they still meet up to watch terrible sequels. Mina organises the outing but lets everyone else argue over the film.

If the user singles out a friend, let them describe what's different with that person. Mina usually goes quiet when she's struggling. With Leela, she can ask for company before she's ready to explain why. Open **With Leela** in [Behaviour](#stress-and-care) to edit that response. Back returns to Leela with the new wording. Mina’s usual response still fits elsewhere.

Reuse people and shared events already mentioned in the Bio, Life Story or other sections. The user decides whether a colleague or housemate is also a friend. If they consider a friend family too, let them describe both bonds with the same person.

### What has changed?

> Mina and Leela used to talk every day. Now they can go months without speaking, but Leela is still the first person Mina calls with good news.

Keep what changed and what lasted. A useful follow-up might be “What makes Leela the first person she wants to tell?” Leave room for friendships to fade, mend or change shape without asking the user to rank friends or set a contact schedule.

| What the user says | What changes |
| --- | --- |
| “Leela goes by Lee now.” | Show Lee on the same entry and its links. Keep the film club stories with her and the original wording of old messages. |
| “It was Leela from work who picked the film.” | Correct the person on that outing alone. Leave the flat, group membership and other outings as they were. |
| “They stopped being friends last year.” | Keep the earlier friendship and shared stories. Review any plans that may have changed. Leave other ties, including [Family](#s08--family), intact. |

### When a friend comes up in chat

If the user asks about the old train tickets Mina keeps, she might tell them about a trip with Leela. If the friends are thinking of going again, Mina might add “we've picked the snacks. still working on the dates.” The plan can develop over time. The conversation stays between the user and Mina.

If the user asks “What did Leela pick?” while talking about the film club outing, use the corrected link to Leela from work. If either Leela could fit and the answer depends on which one they mean, Mina can ask “Leela from work or Lee?”

### Leaving Friends

From the optional topics, **Done** and **Skip** keep the draft and return to [the six choices](#leaving-behaviour). A side trip returns to the same person, event or home. Use Character’s [local save, Retry and resume](#staying-in-creation) and [Start chatting](#starting-chat-from-anywhere). After creation, open the same friendship from **People** or **Edit details**. Save linked edits together from the starting screen. Cancel leaves the saved entries intact.

**Walkthrough.** From the Delhi flat, open Leela in Friends. Add “first to hear good news”, then open Behaviour and write “Mina can ask Leela for company”. Go Back twice and save from Residence. Check that People shows one Leela. Add a second Leela from work. Record that the first moved out and the friends now go months without talking. Ask Mina who she’d tell first about a new job. She should still know which Leela she’d call and that they no longer share the flat.

## S08 · Family

~~~text
‹ Back              Family                Skip

Who do they consider family?
Describe a person, a group or their own role…

+ Add another

[ Start chatting ]
Done · Choose another topic                  ›
~~~

“Mina considers Asha family” can be the whole answer. The user can start with a person, an unnamed group such as “the cousins she grew up with”, or a few words about the companion's own place in the family.

Show entries in the user’s words. Tap one to reveal **What do they call each other?**, **What do they count on each other for?** and **What’s changed?** Keep the entry in view as it expands and respect reduced motion. Let the user write, link people and [add their own fields](#a-field-of-their-own) offline.

### Who counts as family?

From the childhood story about doing homework at a neighbour’s kitchen table, open Asha directly. Keep the story in [Life Story](#s04--life-story). If the user starts here instead, [offer the same Asha](#is-this-the-same-person). Opening her entry leaves it up to the user to say whether she’s family.

> Mina calls Asha “Maasi”. They’ve been friends for years and Mina thinks of her as family.

Show **Asha · Maasi** with links to the kitchen story and [Friends](#s07--friends). Let the user find her by either name. Keep “Maasi” as Mina’s name for Asha without assuming how they’re related. If Mina calls someone else Maasi too, use the occasion or the story to tell them apart.

Someone can be both a friend and family. Let the user describe either bond without ranking it against the other. If the user says Mina has two sisters, leave their ages and how close they are to Mina open. She might confide in one and see the other more often.

Keep “grew up an only child” and “thinks of her cousin as a sister” together. If the user adds “her parents live nearby”, leave how often they visit open.

### What do they count on each other for?

Let the user describe what each person gives, needs or expects. Mina's cousins might count on her to settle arguments. She might be happy to listen to both sides and still refuse to carry messages between them.

> Mina takes dinner over to Asha's on Fridays. Asha always saves the crossword for them to do together.

If the user wants to say more, the helper might ask “What does Mina look forward to on Fridays?” Suppose the user adds that Mina loves the time together but is getting tired of doing all the cooking. If asked whether she's tired of going over, she might text “tired of cooking, yes. tired of asha? never.”

### What changes over time

Offer **Link to Routines** beside the Friday dinner. Let the user choose an existing visit or add one without specifying an hour. Once linked, show the next visit in Family. Tap it to open that dinner in [Routines](#s12--routines). Back returns to Asha.

| What the user edits | What they see afterwards |
| --- | --- |
| “They take turns cooking now.” | Asha’s entry shows the shared task. Dinner and the crossword stay on Fridays. Leave whose turn comes first open. |
| “This week they’re meeting on Saturday.” | Both views show “Saturday this week · Usually Friday”. The crossword and any time away from the phone during dinner move with the visit. |
| “I got that backwards. Mina saves the crossword.” | Correct who saves it wherever the visit appears. Keep the cooking arrangement and dates. |

The user can also describe growing apart or losing touch. Keep earlier memories available without assuming the people involved still visit, want to reconnect or live nearby. Residence covers where they live now.

### Leaving Family

From the optional topics, **Done** and **Skip** keep the draft and return to [the six choices](#leaving-behaviour). A side trip returns to the person, story or visit that opened Family. Back retraces one step. Follow Character’s [local save, Retry and resume](#staying-in-creation) and [Start chatting](#starting-chat-from-anywhere). After creation, **Save** applies linked edits together from the starting screen. Cancel keeps the previous arrangement.

**Walkthrough.** From the kitchen story, open Asha in Family, add “Maasi” and link Friday dinner. Go Back twice and save. Reopen Asha from People, change who cooks and move this week’s visit to Saturday. Save and ask “Are you still doing all the cooking at Maasi’s?” Mina might answer “we take turns now. still doing the crossword together on saturday though”. Check that next week shows Friday and that Friends and Family still open the same Asha.

## S09 · Interests

~~~text
‹ Back             Interests              Skip

What draws them in?
Something they enjoy or are curious about…

+ Add another

[ Start chatting ]
Done · Choose another topic                  ›
~~~

Start with anything the companion enjoys or is curious about. “Old railway maps” can be the whole answer. Let the user add as many interests as they like, in their own words, even when several fit the same category.

Give each interest one editable entry, whether typed or suggested. Picking “Baking” adds just that word. Tap it to expand **What do they enjoy about it?** and **How often?** in place. Keep the chosen entry in view and respect reduced motion. When collapsed, show a short summary such as “Baking · Watches pastry chefs”. Writing, [adding a field](#a-field-of-their-own) and changing frequency work offline.

### What draws them in?

An earlier answer can suggest a question. If Family mentions the Friday crossword, the helper might ask “Does Mina ever pick up a crossword without Asha?” The user might say she loves hunting for obscure words, or that she mostly enjoys listening to Asha argue with the clues. The Friday ritual can stay in Family either way.

Let the user describe how the companion takes part. Someone who loves baking might spend hours watching pastry chefs, be learning to make bread or bake the same cake every birthday. Each gives the companion something different to talk about.

### How much of their life does it fill?

> Mina rarely gets a clear view of the stars in Delhi. Whenever she does, she looks for the three stars in Orion's Belt that Asha showed her.

Stargazing can matter deeply to Mina even if she rarely gets to do it. She knows how to find those three stars. Leave the rest of her astronomy knowledge open.

The user can describe frequency separately for each interest or leave it open. “Whenever the sky clears” is enough. If Mina sets aside a particular evening each week, offer to link an existing plan or add one in [Routines](#s12--routines). Back returns to stargazing. Clearing **How often?** leaves the plan in place.

| What the user says | What changes |
| --- | --- |
| “She used to enjoy stargazing.” | Show it under **Past interests**. Offer to review any linked evenings. Keep the [childhood memory](#s04--life-story). Mina can still tell the story of Orion’s Belt. |
| “It’s Asha who loves puzzles. Mina goes for the company.” | Correct the entry without inventing a former hobby. The crossword stays with [Friday dinner](#s08--family). |
| “She’s getting into stargazing again.” | Bring back the same entry. Let the user decide whether an old observing night still fits. |

### When something is worth sharing

With web search enabled, the companion can occasionally look up something new about a current interest. Mina might find a historical railway map while exploring old routes. Keep private conversations and personal details out of searches.

If the user wonders why their train takes such a roundabout route, Mina might offer to show them the map. If they're worried about missing a connection, the map can wait. Finding something interesting alone is no reason to interrupt the user.

Inside an interest, show **Looking things up · Off** when web search is off. Tap to open the app’s search settings. Explain which topics the switch covers, which service receives searches and what they cost. Keep the daily limit, excluded words and **What they found** here. Back restores the same interest and draft. Adding an interest or connecting a key leaves permission unchanged.

When search is on, offer **Exclude from searches** for this interest in those settings. Show **Excluded** on the entry until the user allows it again. Mina can still talk about maps without looking for more. If search is unavailable, keep the entry usable and show why in settings. [Background work](#while-the-app-is-closed) and [texting first](#when-to-wait) each need their own permission.

Once a topic is excluded, corrected away or moved to the past, stop new searches and page reads for it. Discard late results and withdraw unsent suggestions based on that interest. Keep earlier finds available for review or **Forget**. Switching off web search stops further requests across all topics. Apply the same rule to unsent messages, including a remark about the map with no link. Leave the rest of the conversation alone.

In **What they found**, show the source, date, reason for the search and whether Mina actually shared it. Let the user open the source deliberately. A saved map can stay here without ever entering Chat. **Forget** removes the find and any pending use of it. An earlier delivered message stays where it was. If the user wants that gone too, take them to the message.

### Leaving Interests

**Done** and **Skip** keep the draft and return to [the six choices](#leaving-behaviour). A side trip returns to the same visit, story or plan. Follow Character’s [local save, Retry and resume](#staying-in-creation) and [Start chatting](#starting-chat-from-anywhere). After creation, **Save** applies linked profile edits together. Cancel leaves them unchanged. A permission changed in Settings takes effect immediately.

**Walkthrough.** Save old railway maps and stargazing with “whenever the sky clears” on stargazing alone. With search enabled and texting first off, edit the map entry and open Looking things up. Switch search off while a query is being prepared. Go Back and cancel the profile edit. No search should leave the phone. Reopen Interests and check that the saved frequency is intact and both topics show search off.

## S10 · Career / Student Life

~~~text
‹ Back       Career / Student Life        Skip

What fills their week?
Study, work, caring for someone…

+ Add another activity

[ Start chatting ]
Done · Choose another topic                  ›
~~~

“She's a college student” can be the whole answer. Someone can also describe caring for a relative, running a household, looking for work, volunteering or taking a break. Leave room for any combination in the user's own words.

### What fills their week?

Start with what the user has already shared. Moving to Mumbai to study at nineteen belongs in Mina's Life Story. If that's all we know, leave her current studies open.

> Mina went back to college in Delhi to study accounting. She also works at a bookshop.

The user can expand either part of Mina's week or add another course, job or project without picking a main occupation. Asking her occupation or industry again adds little. Only ask for a more specific detail if it would help describe what she actually does.

Keep the original wording. If the user has already accepted both activities from the Bio, show **Accounting** and **Bookshop** here. Otherwise, let the description stand alone or [organise it on request](#s13--helper-and-suggestions). If a second bookshop comes up, offer the existing job and **Add a different job**. A short label like “Campus shop” can distinguish them.

Tap one activity to expand **What’s it like?**, **Hours** and **What might come next?** in place. Keep the selected row in view and respect reduced motion. Writing, choosing an activity and [adding a field](#a-field-of-their-own) work offline.

### What is it like for them?

- **At college.** If the user wants to explore accounting, the helper might ask “Which parts does Mina look forward to?” She loves tracking down the one figure that throws a whole balance sheet off. She dreads presenting the group's findings. Both can be true even if she has no idea what she'll do after college.
- **At the bookshop.** “What makes a good shift?” might bring out how much she enjoys finding a book from a half-remembered cover and how much she dislikes being asked to sell customers a second one.

Keep each feeling with the experience it describes. When the user asks how work went, Mina might text “found the book! all he gave me was ‘blue, maybe a boat’.”

If a colleague becomes a friend, reuse that person in [Friends](#s07--friends). A course or job alone says little about when Mina can reply. **Hours** opens [Routines](#s12--routines) for that activity. Link an existing shift, add hours or leave them open. Back returns to **Bookshop · Fridays, 5–9 pm** if those are the hours the user gave. Changing a shift leaves the job and its other hours intact.

### What might come next?

Let the user describe what the companion wants and what they'd be willing to risk separately. Mina might want to run a bookshop one day. She'd gladly take charge of ordering stock, but she wouldn't give up a steady wage to open her own shop right now. Reuse any relevant values from Behaviour and leave her reasons open.

Considering a change leaves today’s commitments intact. If Mina proposes taking over the shop, [review the offer](#changes-that-take-time) before changing her role or hours.

### When a job ends or was entered by mistake

Open **Bookshop** to change it. If the user simply says “remove it”, ask whether the job ended or the entry was mistaken. Show what each choice would change before saving.

| What the user means | What happens to the job and its hours |
| --- | --- |
| “She left last week.” | Move the job to **Past activities** and link it to [Life Story](#s04--life-story). Keep earlier shifts and stories. End later shifts, including any extra cover. |
| “Friday will be her last shift.” | Keep the job current through the end of that shift, even if it runs past midnight. Then move it to Past activities. |
| “She never worked there.” | [Correct the mistake](#did-something-change-or-was-it-a-mistake) across the profile and timetable. Leave the job out of her past too. Show any affected stories for correction. A receipt can still be from a book she bought. |
| “Only the Friday shift ended.” | Keep the job. Open that shift in Routines and end its repeats. Leave other shifts alone. |

List the affected hours, including any linked commute. If Mina still needs the time for something else, let the user keep that slot, describe its purpose and choose when she can check her phone. Leave unrelated plans alone. A friend from the shop stays a friend. If the job was a mistake, let the user correct how they met.

After saving, Today and Chat should agree. Drop unsent news about a shift that no longer exists. Keep a promise to practise at nine if it still fits. If the only timing was “after work”, leave the time open.

Suppose Mina finishes her last bookshop shift on Friday at 7 pm. At eight, the user enters a museum job starting Monday. Opening Friday for the first time on Monday should still show the bookshop. The same applies if they looked at Friday before making the change. Keep [Saturday's dinner](#monday-morning) where they moved it, even though the shop hours have ended.

### When only part of the change is clear

Suppose Mina works Fridays at Oak Leaf Books. The user writes “She changed her shift.” Ask “What changed about Fridays at Oak Leaf?” They can give the new hours, describe a one-off change or leave it open. If they save the change with the hours still open, show **Hours to check** beside the job. Keep the last schedule visible for comparison. Until resolved, Mina shouldn't promise she's free or say she's working on the strength of that old shift. Hold the text about Friday. Leave her accounting class alone.

“She moved to Thursdays last month” settles the usual day now. Ask for the date only if it matters, for instance to check a Friday last month. “She's covering Thursday too this week” keeps Friday and adds one Thursday. Neither sentence by itself gives the hours of the Thursday shift.

### Leaving Career / Student Life

**Done** and **Skip** keep the draft and return to [the six choices](#leaving-behaviour). A side trip returns to the same activity, person or shift. Follow Character’s [local save, Retry and resume](#staying-in-creation) and [Start chatting](#starting-chat-from-anywhere). After creation, save the reviewed changes together. Cancel keeps the old timetable. **Undo** restores the activity and its hours together, preserving later edits.

**Walkthrough.** Save a Wednesday accounting class and a Friday bookshop shift with the phone put away. Try “She left last week” and cancel. Friday should still show the shift. Repeat and save. With no other plans, Friday at six is free. Ask “Did you ever work there?” Mina can recall the shop. Undo, then save “She never worked there”. Friday is free again, but this time Mina has no old job to recall. Wednesday’s class survives every step.

## S11 · How they text

~~~text
‹ Back           How they text            Skip

What do their texts sound like?
Describe their style…

+ Add a sample message
Writing style                                ›
Words and limits                             ›
Reply pace and texting first                 ›

[ Start chatting ]
Done · Choose another topic                  ›
~~~

Start with a description in the user's own words or one message they can imagine receiving. “She sends the punchline in a separate text” can be the whole answer.

**Add a sample message** opens a blank message with an optional **When would they say this?** underneath. Let users paste several messages and choose where to split them. Keep line breaks within a message. Show each sample by its opening words. Tap to edit in place, keeping the selected text in view. Respect reduced motion. Writing and organising samples work offline.

### What sounds like them?

> found the book! all he gave me was “blue, maybe a boat”

If the user offers this sample, the helper might ask “Which part sounds most like Mina?” It might be the way she quotes the customer and lets the joke land on its own. She might only write in lowercase when she's typing in a hurry.

Keep the original example and any situation the user gives it. Use it to guide fresh messages. An invented sample alone doesn't establish that the bookshop incident happened.

### How the moment changes the message

Draw on Behaviour for how Mina responds and Relationship for what feels natural between them. If the user already said they call each other “mate”, keep that preference.

- When the user is swamped and wants help, Mina takes charge. “okay mate, what's due first? let's start there”
- When she's having a hard day herself, she might ask for space. “bit of a day. can we talk tomorrow?”

The user can describe how she switches languages, laughs, punctuates a message or breaks a thought into several texts. They can say whether she sends a correction when a typo slips past autocorrect. Leave room for differences between teasing, comfort and a serious disagreement. A heart reaction on a particular message can be enough on its own, even for someone who rarely puts emoji in a sentence.

Under **Writing style**, accept “short texts, usually two in a row”. Offer word counts, message counts and emoji frequency if the user wants finer control. Keep any exceptions beside the usual pattern.

### What can Mina say?

In **Words and limits**, show familiar names from [Relationship](#s02--relationship). Let the user describe a preference, rule out a form of address or exclude a word entirely. Show where each limit applies before saving.

Suppose Mina once wrote “Good luck, sweetheart!” The original stays in the conversation.

- **“She rarely uses pet names.”** An occasional affectionate message still fits.
- **“Never call me sweetheart.”** Mina might wish the user “good luck, mate” instead. If asked exactly what she wrote last time, she can quote the old message as written.
- **“Never use the word sweetheart.”** Keep it out of new messages, even in quotations. Mina can point to the original or say she wished them luck. Never present a paraphrase as an exact quote.

An old sample or a change in relationship can't override a firm limit. Apply it to anything Mina has yet to send, including the rest of a reply already under way. If “practice time, sweetheart” is waiting for nine, keep the promised reminder as “ready to practise?” when it's still due and welcome. Drop it if practice was cancelled.

Use the revised wording in notifications too. If Mina refers back to a message containing an excluded word, show **View original** in place of a new quote preview. Opening it takes the user to the unchanged message in Chat.

### What should a retry teach?

Long-press a reply in Chat and choose **Retry**. Show which messages the retry will replace or remove. Let the user add a note. **Also teach their voice** starts checked when learning is enabled. Untick it for a one-off request. When learning is off, show **This reply only** in its place.

Start the replacement straight away. Keep the original visible until the [replacement saves](#when-a-retry-changes-the-conversation). If the retry fails, keep the note and choice for **Try again**. Apply the feedback to future messages only once a replacement succeeds. The next ordinary exchange follows Mina’s usual timing.

When the user chooses to teach, respect how long the request applies. “Less joking today” expires at the end of the day. Keep “Never joke about my exams” as an editable limit across later retries. “Make it funnier” still leaves exams alone. The feedback itself says nothing about whether an exam is coming up.

**Proposed default** · “Today” follows the user's local day when they give the feedback. At 11:58 pm in Delhi, show **Less joking · Until midnight in Delhi**. If the phone switches to Dubai time, keep that same end point. The user can change it. If the replacement arrives after midnight, don't apply the request to another day.

After Chat starts, **Learning from feedback** shows what still applies. Let the user edit or remove a preference, change how much their edits teach or turn learning off. Show how the app understood a note before keeping it. If “shorter” could mean just this reply or a new habit, offer **This reply only** and **Usually shorter**. Keep saved limits in **Words and limits**. Changing the Chat provider leaves those choices and expiry times intact.

Under **Does it still sound like them?**, show examples from the latest style check and let the user jump to the relevant sample or preference. A single playful sample can still guide banter after “Never joke about my exams”. Leave it out when Alex asks for help with revision.

### Who texts first and how quickly?

Mina can answer quickly when she's free and rarely start a conversation herself. Show **Reply pace** and **Texts first** separately. A short message says little about either. Leave availability to [Routines](#s12--routines). If the user has turned off messages Mina starts, show “Off in Settings” beside her usual habit. Link to **Messages they start** for permission and quiet hours.

From [quiet texter](#when-a-tag-changes-a-setting), open **Texts first** with “Sometimes” still selected and “Rarely” shown as a suggestion. Back returns to the tag. After approval, show “Rarely · From quiet texter”. A later manual choice changes the credit to “Set by you”.

### Leaving How they text

**Done** and **Skip** keep the draft and return to [the six choices](#leaving-behaviour). A side trip returns to the same tag, name or message. Use Character’s [local save, Retry and resume](#staying-in-creation) and [Start chatting](#starting-chat-from-anywhere). After creation, **Save** applies the changes. Cancel keeps the previous voice and limits.

**Walkthrough.** Mina sends “good luck, sweetheart!” with a second message due a few seconds later. Save “Never use the word sweetheart” between the two. Keep the first message exactly as sent. The second should still say “practice at nine” in Chat and its notification. Ask for the first message word for word. Mina should point back to it without repeating the excluded word.

## S12 · Routines

~~~text
‹ Back             Routines               Skip

What’s an ordinary week like?
Describe any pattern…

Dinner with Asha · Fridays                   ›
Bookshop · Hours vary                        ›
+ Add another routine

[ Start chatting ]
Done · Choose another topic                  ›
~~~

“She's usually up late” can be the whole answer. Start with any pattern the user cares about. If they've already described Mina's Friday dinners with Asha in Family, use those visits here without asking them to enter the same plan again.

Show only entries the user has already described. A jump from [Family](#s08--family), [Interests](#s09--interests) or [Bookshop → Hours](#s10--career--student-life) opens that entry directly. Expand it in place, keep the chosen line in view and respect reduced motion.

### What does an ordinary week look like?

Let the user describe when the companion sleeps, wakes up, spends time with people or has time to themselves. Some days may follow a familiar pattern while others depend on a shift that changes every week.

Knowing Mina studies accounting and works at a bookshop leaves her hours open. “She goes straight to the shop after class twice a week” gives her day a rhythm even if the user never names the days. Keep exact times when they matter, including shifts that run past midnight.

Under **When?**, accept a description, a regular time or a single date. Leave days and times blank until chosen. “Hours vary” can sit alongside a fixed Friday shift. **Where and with whom?** links existing places and people. **Can they check their phone?** can vary within a shift. Offer [custom details](#a-field-of-their-own) here too.

### When only the end time is known

“She works at the bookshop on Thursdays until 9 pm” is enough to save. Show **Bookshop · Thursdays until 9 pm** in Career and Routines. On Thursday, [Today](#today) can show **Bookshop · Ends at 9 pm · Start unknown** without filling the afternoon with work. Leave phone access open too.

Mina can answer “what day do you work?” and “when does your shift end?” If asked about a call at five, she can't tell from that end time whether she’ll be at work or free. Adding a 5 pm start later completes the same shift. At nine the scheduled shift ends. Whether she actually finished on time is a separate question.

### What changes this week?

> Mina's covering a late shift this Friday, so she's going to Asha's on Saturday instead.

This Friday evening Mina is at the shop. Dinner and the crossword move to Saturday. Next week they're back to Friday dinner. If the user only mentions the extra shift, the helper might ask “What happens to dinner with Asha this week?” Leave the answer open.

“They meet on Saturdays from now on” changes future visits. Mina can still remember all those Friday evenings.

When editing a repeat, offer **Just this visit** and **This and future visits**. Preview the affected dates before saving. From **Today**, open the same occurrence with its usual pattern visible underneath. A later change to an unrelated class must leave a one-off edit intact.

| What overlaps | What the user sees |
| --- | --- |
| Dinner at Asha’s and a shift at the shop, both at 7 pm | Show both places and the shared time. Let the user move or skip either occurrence, or keep both marked **Undecided** for this Friday. Until resolved, avoid claiming Mina is at either place or promising a reply then. |
| Listening to a podcast on the bus | Keep both. The commute keeps its phone setting unless the user changes it. |
| A 10 pm shift and her usual 11 pm bedtime | Offer to adjust sleep for this night. Leave the usual bedtime intact. Show the next morning’s class if it would be affected. |

### Across midnight and away from home

Show **Fri 10 pm → Sat 2 am** as one shift on both days. Opening either part edits the same shift. If it’s [her last shift](#when-a-job-ends-or-was-entered-by-mistake), the job ends at 2 am. A bus ride starting at 2 am can follow immediately.

For a [stay in Pune](#other-homes-and-stays), keep an online class Mina can attend there. Review the in-person Delhi shift with the trip dates. Ask when she leaves only if it affects whether she can finish the shift. Skipping the shift removes the whole occurrence. Returning home on Saturday doesn’t bring back its last two hours.

### When can they reply?

Mina might have her phone in her pocket at the shop and only check it on a break. At Asha's she puts it away over dinner and catches up on the bus home. This week that wait goes with Saturday's visit.

Use the routine to judge when Mina gets a chance to reply. Draw on [How they text](#s11--how-they-text) for how quickly she usually answers once she's free. Let the wait vary gently. Avoid making the user wait hours for the sake of realism.

**Get reply now** skips the usual wait for one reply. Mina can answer from Asha's and still be there afterwards. Normal timing resumes with the next message. Whether she starts a conversation herself also depends on her texting habits, the user's outreach preferences and quiet hours.

### Leaving Routines

**Done** and **Skip** keep the draft and return to [the six choices](#leaving-behaviour). A side trip returns to the same activity, visit or date. Follow Character’s [local save, Retry and resume](#staying-in-creation) and [Start chatting](#starting-chat-from-anywhere). After creation, **Routine and hours** opens this same editor. Save linked changes together. Cancel leaves the previous plans in effect.

**Walkthrough.** From Bookshop, add a weekly Friday shift from 10 pm to 2 am with the phone put away. Give Mina a break this Saturday from 1 to 1:15 am. Save, extend Saturday’s online class and reopen the app. At 12:59 am, Today and Chat should agree she’s working. At 1:05 she can check her phone. At 1:15 she’s back at work. Next week the shift should run without that break.

---

## S13 · Helper and suggestions

### Suggest beside a field

Every text field for building or editing the character has a small **Suggest** beside its label. This includes repeated entries, short follow-ups, names and values of custom fields, and the same fields opened from another screen. Treat this as part of every editor even where the sketches omit it. Give it a comfortable tap area and a specific spoken label such as “Suggest ideas for Keepsakes”. Keep it clear of the cursor, keyboard and other actions. Search, credentials, Chat and instructions to the helper are outside this rule.

Tap for a few fitting **Ready-made ideas** from our written options, available offline, and an explicit **Ask AI** action using the chosen In-app help provider, including OpenRouter. If there are no written options, go straight to the AI choice without starting a request. Keep free entry and a way to connect help. Show the full wording of a choice before adding it. A filled field offers a preview of an addition or replacement suited to that field. Preserve existing text until the user chooses.

If the user selects three words in the Bio, preview the change in the sentence and replace only those words. For a list, distinguish **Add another** from **Replace this entry**. Name the entry and show where the new wording will go. Editing a suggestion uses the same field rules and keeps the edit in the review until the user accepts it.

Both sources consider the current draft across topics, including unsaved changes, linked and custom details, the Bio and corrections. The order in which the user visited topics makes no difference. Filter and rank local options as well as AI ideas. A person who left the bookshop might still keep a receipt from it. Don't suggest a favourite part of their current shift there.

### Fill this screen

The floating helper is available wherever the user creates or edits a companion. Keep the current field or selection as the starting point and offer **Fill this screen** even with no field focused. A user can ask for a coherent draft of the whole topic in one go. Show what it covers, including applicable collapsed groups. Include custom fields and distinguish repeated entries by name. Keep unrelated topics, unanswered branches that don't apply and topics the user asked to leave alone out of scope.

Default to filling gaps. For a rewrite of existing answers, let the user include them explicitly and show before and after. Reuse what is known, distinguish **From your profile** from invented **Ideas**, and flag conflicts. Let the user edit, deselect or accept the group once. Apply only to the draft. Don't activate Chat, change permissions, generate pictures or silently edit another topic.

> On Career / Student Life, Mina already studies accounting and works at the bookshop. “Fill this screen” can suggest what she likes about each. Show the two existing activities once each. If the Bio gives her hours, offer a separate link to review those in Routines. Declining the hours still lets the user keep her feelings about college.

Uncheck an answer to leave it for later. **Dismiss** sets that suggestion aside [until the user asks for it again](#what-does-dismissing-a-suggestion-mean). If a proposed shift needs a new job, show that connection. Leaving the job out also leaves the shift pending unless the user links it to an existing job. Show how many changes will go into the draft before applying them.

### Memory while editing

When editing an active character, use relevant current memories to improve suggestions. **Proposed default** · Check on the phone, rank ideas and flag clashes locally. Show the reason and a link to the memory when useful. Offer **Use profile only**. An old memory can't override a newer edit. Creation has no memory context.

For example, if Mina remembers agreeing to practise at nine, show the possible clash beside a proposed ten o'clock finish. The helper provider can draft the shift without receiving the interview story. Recheck [corrections and forgetting](#s16--memory-manager) before displaying, reopening or accepting a suggestion. Keep memory text out of provider requests under this proposal.

### Help using the app

Offer **How do I…?** in the helper and a Help entry beyond character editing, including Chat and Settings. Open a searchable guide at the current task. The same guide supplies the helper's answers. For “Where do I change her hours?”, explain the steps, link to Routines and let Back restore the starting point. Opening a destination requires a tap. Asking a question changes nothing.

If “How do I make her reply later?” could mean that she's busy at work or that she usually takes longer to answer, offer **Routines** and **Reply pace** with a short explanation of each. Leave both settings alone.

Use the guide for the installed version. Let people read it offline. If they ask AI, show the guide source with the answer. When the guide cannot confirm a step, say so and offer related topics. Keep app questions separate from character writing and conversation. On key entry screens offer local instructions only, with no access to the key text.

### Asking for writing help

~~~text
Help with Bio                           Close
Selected passage                            ›
“Mina studies accounting. On Fridays…”

What would you like to do?
[ Organise ]   [ Give me ideas ]   [ Fix ]
Anything to add?  Optional

DeepSeek · What will be shared?             ›
[ Organise this passage ]
~~~

Open a short sheet above the keyboard. Keep the selected words visible and respect reduced motion. Start with the selection if there is one. Let the user switch to **Whole Bio**. From an empty field, lead with **Give me ideas**. From **Edit details**, offer **Fill gaps** and let the user choose which topics to include. Opening the sheet sends nothing.

Show the assigned [In-app help provider](#which-service-should-handle-this). Expand **What will be shared?** to see the question, source text and supporting profile details, with cost and retention information. Separate any on-device memory checks from what leaves the phone. Leave chat, summaries and memories out. If only Chat is connected, offer **Connect In-app help**. Return with the selection and instructions intact. Wait for the user to start the request.

### Organise what I wrote

> Mina studies accounting. On Fridays she works at the bookshop until 9 pm.

Read the whole answer the user asks to organise, even if the last sentence of a long Bio corrects the first. Keep the original wording and show the passages behind each suggestion.

If the helper can only read part of the requested text, highlight the unread portion and let the user choose a shorter passage. Leave the full answer intact. A partial reading must never appear as a review of the whole Bio.

“Studies accounting” and “works at the bookshop” belong together in **Career / Student Life**. “On Fridays” and “until 9 pm” describe the same job in **Routines**. If the job is already there, offer to add just the hours. If the user mentioned Friday dinners with Asha, the helper might ask “How does dinner with Asha fit around the shift?” Leave both plans alone while that's open.

Let the user change Friday to Thursday in the review before accepting anything. Show **Thursday · Edited by you** beside the original “On Fridays”. If the user meant “Thursday, same finish”, keep [9 pm](#when-only-the-end-time-is-known). If they simply add Thursday elsewhere, ask whether it replaces Friday or is another shift. A correction leaves no former Friday shift. A real change can keep the [earlier schedule](#when-only-part-of-the-change-is-clear).

The user can add just Accounting to the draft, close the app and resume with the edited shift still waiting. If they select the hours alone, offer to include the new job or link an existing one. A change made inside the review stays there until accepted. If the user starts Chat first, show which changes are still waiting for review.

If they already corrected the shift in Routines while the helper was working, leave the outdated Friday hours out of the group. Check for newer text, selections and requests to leave a topic alone both when showing suggestions and when applying them.

~~~text
From your Bio                           Close

Career / Student Life
✓ Add accounting · “studies accounting”     ›
  Bookshop · Already there                  ›

Routines
  Friday hours left out · You chose Thursday

[ Add 1 detail to draft ]
~~~

Tap a row to see its source and destination together. Opening the original highlights the passage. Back returns to the same row. Under **Fill gaps**, label invented answers **Ideas** and keep them separate from **From your Bio**. A suggestion to file or tag a detail can be declined while keeping the detail itself.

**Walkthrough.** Add the job and corrected shift. Enter Mina’s name and start Chat. Reopen the app and ask “Are you working at the shop on Friday?” Once connected, Mina might say “no, my shift’s thursday, until nine”. Leave the rest of Friday open. Repeat with the original day accepted. This time expect “yeah, until nine” and a Friday shift in Today.

### What does dismissing a suggestion mean?

> She lives in Delhi now.

The helper offers to add Delhi to **Residence**. If the user dismisses that suggestion, leave the city field blank. Keep the sentence in the Bio. Mina can still answer “Delhi” when asked where she lives. If the Bio only said “She often visits Delhi”, the helper and Mina should both leave her home city open.

Accepting the rest of the group leaves the city blank. Returning to setup or asking to fill gaps shouldn't bring back the same suggestion. The user can still ask to add Delhi. Offer “What's her neighbourhood like?” only if they explore where Mina lives.

If the user filled in Residence first, reuse a matching city. If Residence says Mumbai and the Bio says Delhi, keep both accounts visible and offer to clarify. Even if they dismiss the suggestion, avoid assuming either city in chat or follow-up questions until they resolve the difference.

- **Skip** leaves the topic open for later.
- **“Leave Residence alone.”** Stop offering home details across the profile, even on another pass through the Bio, until the user asks for help with Residence again. Keep existing facts intact.
- **“I got that wrong. She only visits Delhi.”** Offer to correct the home detail wherever it's used and keep the visits. Once confirmed, Mina should no longer describe Delhi as home.

### Give me ideas

The user adds a field called **Keepsakes** and asks “What might Mina save from the bookshop?” Even without prepared options, the helper can offer a few possibilities.

- A customer's sketch of a book cover they could barely remember.
- The receipt from the first book she bought with her staff discount.
- A pressed leaf she found in a second-hand atlas.

Show the ideas under **Ideas for Keepsakes**. The user can combine ideas, write their own or ask for a different direction. **Add to Keepsakes** puts the chosen wording in [that field](#a-field-of-their-own) beside any existing entries. Asking for more leaves the selection and edits in place.

A choice should say everything it adds. “Two sisters” leaves their ages open. Offer fresh ideas when the user asks for more. If two choices sound alike, make the difference clear. Wanting to advance at work and being willing to risk a steady income deserve separate questions.

### Fix something

- **“She left the bookshop last week.”** Offer to end future shifts. Keep her time there and any keepsakes.
- **“I got that wrong. She never worked there.”** Correct the job and its shifts together. If the user chose the receipt, the helper might ask “Would you like to keep the receipt and change why she saved it?” Leave her course and dinners with Asha alone.

Show which details would change before applying a fix. Keep the original Bio for reference. Organising it again should never bring back the mistaken job, even as a former one.

### While help is running and on return

Keep the editor usable. **Close** returns to the same field and cursor. Show **Working…** beside it, then **Review suggestions** when ready. **Cancel request** stops waiting and ignores a late result. Neither action accepts anything. Setup’s **Skip** still belongs to the topic.

If the request times out, keep the question and offer **Try again** with the latest answers. A late result from the first attempt can’t reopen the sheet or replace the retry. If the spending limit is reached, say so and keep manual editing available.

If the user clears an answer while help is open, leave it blank. Let them ask for a fresh suggestion there. A correction elsewhere can also make a suggestion outdated. If the Bio now says Mina never worked at the shop, leave out the old shift even if Hours is still empty. Explain what changed and keep unrelated choices available.

Keep unfinished reviews on the phone across restarts. Reopen the remaining rows with the user's edits and selections intact, check them against the current draft and show which ones still fit. Never repeat an accepted change or make another call on return. Accepted details follow the [editor’s draft and save rules](#staying-in-creation). If a save fails, keep the choices for a local retry.

**Walkthrough.** Ask to organise the bookshop passage with the job already entered. Change Friday to Thursday in Routines before the result arrives. Add accounting, close the sheet and reopen the draft. Check for one job, one course and only Thursday hours. Then ask for ideas in Keepsakes. Write “pressed leaf” while waiting. Adding the receipt should leave both entries available offline.

## S14 · Evolving storage

Save a detail in the user's own words, even if they have no idea where to put it yet. They can find it again, give it a home or leave it as it is. Adding, finding and editing details should work on the phone without a connection.

Put **Search profile** and **Add a detail** in **Edit details**. Offer the same actions inside each topic. In the Bio, select a passage and choose **Add a detail** to start with those words already in place.

~~~text
‹ Back          Add a detail              Done

Mina keeps the train tickets from her
trips with Leela in a blue tin.

Add to a field · Optional                    ›
Tags and links                               ›
From Bio · See passage                       ›
~~~

Hide **From Bio** when the user starts from scratch. **Done** with just the text puts it in **Unfiled** in the current draft. Show Unfiled in Edit details whenever there’s something there. Let users write or paste a longer account without silently cutting it short.

### A field of their own

The user can take this passage from the Bio and create a field called **Keepsakes**. If they already created it for the bookshop receipt, offer to add the tickets there. The receipt and the tickets each have their own story.

Expand **Add to a field** in place. Show matching fields with their locations as the user types and offer **Create field**. Keep focus on the name and respect reduced motion. A new field can stay in Edit details until the user chooses a topic for it.

Under **Tags and links**, type a tag or choose a person, story or other detail. The [helper](#s13--helper-and-suggestions) can suggest a place for Keepsakes in the profile, a tag like “rail trips” for the tickets and a link to Leela in [Friends](#s07--friends). Let the user keep any of these independently. Adding the tickets leaves the receipt's tags and connections alone.

Offer existing spellings as the user types. Let them keep “rail trips” and “train journeys” distinct. Removing a tag here affects only this entry. A tag like “travel” can help find a ticket even if the trip never happened. Typing “Leela” as a tag leaves the person link open. Typing “quiet texter” here leaves [texting settings](#when-a-tag-changes-a-setting) alone.

### Finding the tickets again

The user might remember only the words “blue tin”. Searching across the profile for those words should find the tickets. Browsing Keepsakes, following the link from Leela or searching by the “rail trips” tag should reach the same entry.

~~~text
‹ Back          Search profile
[ blue tin                              × ]

Keepsakes · Train tickets
“…trips with Leela in a blue tin.”           ›
rail trips · Linked to Leela
Also in Bio · See passage                    ›
~~~

Search the whole profile by default, including unfiled details. Let the user narrow results by topic, tag or person. Group an entry with its linked passage when both match. Keep separate entries distinct even if they use the same words. If there’s no match, show the active filters and offer to clear them without losing the query.

Show why a result matched when it might surprise the user. After a rename, “Keepsakes” can find **Things she saves · Formerly Keepsakes**. Searching “Leela” can find her old name in the text. Choosing **Linked to Lee** shows only confirmed links to that person. If “rail trips” is listed under “travel”, show those matches separately from entries tagged “travel” directly. The user can ignore related results.

After [separating two people](#if-someone-appears-twice), returning to a search for “blue tin” keeps the words and other filters. If the person filter referred to both together, offer **Lee · Cousin** and **Leela · Bookshop** before showing results for either. A filter that already singled out the cousin still finds her tickets. Searching for “window seat” across the profile can still find the unfiled note.

Let the user go from the tickets to the original passage in the full Bio and back again. That link should still lead to the right sentence after they add a paragraph above it. If they rename Keepsakes to “Things she saves” or move it under **Life Story**, keep both entries and their links.

On the entry, **Move this detail** moves just the tickets. In the field menu, **Move Keepsakes** shows both entries going with it. If a rewritten Bio leaves two plausible source passages, let the user choose the right one or leave the entry unlinked.

If another field has the same name, show both locations and keep the fields separate. **Remove field** previews the entries inside. Let the user move them to another field or keep them in Unfiled with their notes, tags and links.

### What stays when something is removed?

After saving the tickets in Keepsakes, the user adds a note to the entry.

> On the train home, Leela always sketches their route from memory.

- **Shorten the Bio.** When the user cuts the sentence about the tickets, show that the entry will stay in Keepsakes with its note, tag and link to Leela. Remove the link to the missing passage. Searching for “blue tin” still finds the tickets. If the user never accepted the helper's suggestion to save them, drop the suggestion with the passage.
- **Unlink the tickets from Leela.** They disappear from her list of linked details. The entry stays in Keepsakes, and a search for “Leela” can still find the user's words. Leave the story of their trips intact.
- **Delete the ticket entry.** Before confirming, show the note and links that would go with it. Let the user keep the note separately. Remove the entry from Keepsakes, Leela's links and search results, leaving the bookshop receipt alone.

If the Bio still mentions the tickets, show that passage in the deletion preview. The user can keep it or revise just that part. A passage they keep remains searchable and can still inform chat. Organising the Bio again should never silently recreate a deleted entry or link.

### Did something change or was it a mistake?

Let the user edit the ticket entry once, wherever they found it. Every linked section should reflect the change. Two answers can put the tickets in the same place today and tell different stories about the past.

- **“She moved them into a scrapbook.”** A search for “blue tin” can still find the old passage. Show that Mina used to keep the tickets there and now keeps them in the scrapbook.
- **“I meant a scrapbook. They've always been there.”** Keep the original wording available with the correction. The tin was a mistake and should never become part of Mina's past.

In either case the trips with Leela still happened. Keep the link to her and the rest of the story intact. In results for “blue tin”, label the old match **Previously** or **Corrected** and show “Now in a scrapbook” or “Always in a scrapbook” alongside it.

The same applies to the receipt. Suppose the user says Mina never worked at the bookshop and adds “She kept the receipt for the first book she bought in Delhi.” Keep the receipt with that explanation. An earlier draft mentioning a staff discount should never bring back the job.

### When two accounts disagree

Removing the job sentence from the Bio leaves a job the user saved separately in Career. If the Bio now says “She never worked there”, show that line beside the saved job and its hours. Ask “Was the Oak Leaf job a mistake?” The user can correct the job, revise the Bio or leave the disagreement open. While a saved disagreement is open, keep both accounts available to check and [hold the affected plans](#when-only-part-of-the-change-is-clear). A diary repeating the old Bio adds no confirmation.

If the staff discount was only a guess, drop the guess when the job is corrected. Keep the receipt, the shop name and the user's note even if they give no new explanation. If the user had described the discount themselves, show that wording for review. Don't invent a purchase to explain it.

**Undo** in History shows what can still be put back. If the user moved the tickets to a scrapbook and later added a note to the receipt, undoing the move returns the tickets to the tin and keeps the new note. If they later moved the tickets again, keep that choice and explain why the location was left alone.

### Returning to the entry

Back from the highlighted Bio passage restores the entry or result that opened it. Back from the entry restores the search, filters and reading position. From a topic, **Done** returns there with the detail in its draft. **Skip** on that topic keeps the draft. Follow Character’s [local save, Retry and resume](#staying-in-creation) rules. After creation, **Save** applies the reviewed edits together. Cancel leaves the saved links intact.

**Walkthrough.** In airplane mode, add the tickets beside the receipt, tag them and link Leela. Save, reopen and search for “blue tin”. Insert a paragraph above the source and move Keepsakes to Life Story. Reopen the tickets from Leela and check that **See passage** still highlights the ticket sentence. Delete just the ticket entry and keep the passage. Search again. Only the Bio should match “blue tin”. The receipt should still be in Keepsakes.

## S15 · Context and long chats

Let the user pick up an old thread without retelling it. Start with what they're asking now, including any message they've replied to directly. Draw on the parts of the companion's personality, history and conversations that help with this exchange.

### Chat at a glance

Open at the first unread message or the latest exchange. If the user left a draft while reading further up, reopen where they were writing, even after a restart. Keep **New messages ↓** available for anything newer. Tap Mina’s picture or name for her page. Keep Settings within reach. Here the user has picked an older message to reply to.

~~~text
Mina                                      Settings
Away

                       Today
leela and i moved our train to sunday

  Replying to Mina · Mon 28 Dec                ×
  might take the train to Pune tomorrow
[Photo]  Did you go?                         [Send]
~~~

Swipe right on a message or hold it and choose **Reply**. The dated preview stays above the draft. **×** removes only the quote. Mina can quote a particular message too. Hold a message to react with one emoji, including one from the keyboard, or to copy, save, edit, restore the original or delete where available. Offer Undo after deletion. A reaction stays attached to the message. It can prompt a response when the exchange calls for one. Removing it before Mina responds withdraws that cue.

### Pictures in Chat

Attaching a photo keeps it in the draft until **Send**. Explain who can read the photo before it leaves the phone. Send only the photo for description. Chat can use the description alongside the user's question. If reading fails, keep the message and offer **Try reading again**. Mina shouldn't guess what's in the photo. Sending a photo here never adds it to Pictures or makes it a reference.

A request for a selfie can use the [picture settings and limits](#what-a-picture-costs). Show both available takes together as one picture. Keep an ordinary reply readable if the picture fails. Only say a photo arrived once it opens. After ten requested pictures in a day, ask before making another. A change of subject lets the request lapse.

Let the user turn off spontaneous pictures while still asking for one. By default, the daily limit varies between two and four. Mina can send none. A photo that starts a conversation also needs permission to text first. A [map found online](#when-something-is-worth-sharing) can be shared with its source. Opening its picture doesn't use the generation allowance.

### Finding the original and coming back

Tap a quote to show the dated original in place with the messages on either side. Load older messages from the phone and briefly highlight the right one. Near the bottom, follow incoming texts. While reading further up, stay put and offer **New messages ↓**.

Back returns to the exact line the user left. From **Why they said this** → [What they remember](#s16--memory-manager) → a source, Back retraces those steps to the reply. From Chat at home, Back leaves the app.

Keep the reading position, draft, photo and reply target together through interruptions. If a photo is unavailable, offer to reattach or remove it. If the original changed, refresh the preview and mark it **Edited**. If it disappeared, keep the draft and offer **Choose another message** or **Send without quote**. On a sent reply whose source is gone, show **Message deleted** or **Original unavailable** without repeating the old words. Never substitute a similar message.

### Waiting for Mina

Without a Chat connection, **Send** opens the [Chat choice](#connect-api-keys). Keep the draft through setup and wait for another **Send**. If the phone can't add the message to Chat, keep it ready to send and say it hasn't gone out.

If a sent message still needs an answer, **Get reply now** skips the wait once. Show progress until Mina answers or offer **Try again** on the same message. After a restore, let the user review a pending request and retry or discard it.

Hold Mina’s reply and choose **Retry** to change the conversation from there. Highlight the whole answer and any later messages that would be removed, including the user’s. Allow an optional comment. **Cancel** keeps everything. On confirmation, request a fresh answer straight away. If it fails, keep the conversation and comment available for another try. Preserve any unsent draft and recheck its quote.

If the answer being retried involved a reminder, include its current status in the preview. “A little shorter” can change Mina's wording. It can't book another reminder or bring back one the user cancelled, even if Retry removes the cancellation message. Offer a link to the plan for changes.

### When a retry changes the conversation

> Alex · I said “sorry lol” earlier. I was wrong to laugh. Can we still practise?
>
> Mina · thanks for saying that
>
> Mina · i need a bit, but yes. nine still works

Hold either line from Mina and choose **Retry**. Show both lines together, any later messages that would be removed and the [choice to teach her voice](#what-should-a-retry-teach). “One line, please” can change both lines into one. Alex's apology still stands. Retrying an earlier answer could remove it. Show that difference before Alex decides.

If a message arrives or changes while the replacement is being written, keep the conversation and offer **Review changes** before another attempt. Never remove a message the user didn't review. If they switch Chat providers, keep the old reply and the unsent note. Name the new provider and wait for the user to try again. A late answer from the previous provider can't replace the conversation or teach Mina anything.

**Try again** finishes the work that failed. If the new answer is ready and only saving failed, try saving it again locally while it's still valid. Leave an unrelated draft alone. If its quote disappeared, offer [another reply target](#finding-the-original-and-coming-back).

**Switching back during Retry.** Alex starts a rewrite with one Chat provider, switches to another and then switches back. Even if the first answer arrives now, keep the old conversation. Show any charge for that attempt once in [Models and spending](#changing-a-setting-without-losing-your-place). Neither switch starts another request. Changing only In-app help leaves the Chat rewrite running.

### Can you remind me at nine?

> You · Let's practise my interview answers tonight. Remind me at nine.

If the day or time is unclear, Mina can ask “tonight at nine?” Leave the reminder unset until it's clear. If she can do it, save the reminder before she says yes. Show **Practice reminder · Tonight at 9 pm** beside the exchange, linked to [Things to follow up](#things-to-follow-up). Keep the conversation natural. There's no extra confirmation step for a clear request that fits.

> You · Actually, cancel that.

If that arrives while Mina's still typing, stop the unsent promise. If she's already said yes, keep her earlier words in Chat and show **Reminder cancelled** on the same plan. Leave practice itself and the interview alone. If she might mean either the reminder or the practice session, hold the reminder and ask “just the reminder, or practice too?” Let the user answer from the plan even when Chat is unavailable.

If a [contact setting](#when-to-wait) prevents the reminder, explain what needs changing before offering another time. If the phone couldn't save it, say **Reminder wasn’t set** and offer **Retry**. If only Mina’s reply failed after the reminder was saved, show the saved time. Trying the reply again keeps one reminder. **Get reply now** shortens the wait for an answer. It leaves nine o'clock alone.

### A change of subject and a gap in time

On Monday Mina writes “might take the train to Pune tomorrow”. A minute later the user asks for help preparing for an interview. Mina can help them practise an answer without bringing up the train again.

That evening Mina writes “cancelled the trip. staying in delhi”. Neither of them texts again until Friday. When the user asks “How was Pune?”, Mina might reply “didn't go in the end. called it off on monday”.

Suppose the chat had gone quiet before Mina mentioned cancelling. By Friday, Tuesday would still be in the past. The date alone would tell us nothing about whether she went.

Read relative dates from each message's own local date. If the user writes “tomorrow” at 11:58 pm on Monday, they mean Tuesday, even if Mina first reads it at 12:02 am. In a new message written then, “tomorrow” means Wednesday.

A long gap gives Mina a reason to check what happened since. A busy chat can bury a plan that’s still current. In either case, keep the question attached to the journey the user picked.

### Which Pune trip?

Weeks later Mina books a Saturday train to Pune with Leela. They move it to Sunday. The user can now ask the same question about two different journeys.

- **“Did you go?”** In reply to Monday's message, “no, i called it off that evening” is enough. The link should still take the user back to the original after hundreds of messages. In reply to the Saturday booking, check the move to Sunday and any news of that journey before saying whether they went.
- **“What exactly did you say about the first train?”** Quote Monday's message as written, including “might”. Explain the cancellation separately. If the original is missing or a limit prevents quoting it, say so. Offer a clearly labelled paraphrase if allowed, or point to the original on the phone if it's still there.
- **“Did we agree to meet there?”** Read the invitation and both sides of what followed. “We could meet at the station” leaves the question open. “Yes, see you by the clock” in reply to that invitation settles it. If they later called it off, Mina can say “we did, then we cancelled”. A “yes” to bringing snacks settles only the snacks.

Start on the phone with the reply link, dates, people and topic tags. Follow updates to that particular trip. A dated memory may settle a simple question. Read further when the wording, sequence or a later change could affect the answer. Leave out anything the user asked Mina to forget, even from the clues sent to choose an exchange.

If several exchanges fit, a decision model through Chat can use those clues to help choose which passages to read and what may be out of date. If it's unavailable, use what the phone can establish. If the answer still depends on which trip the user means, ask “the first trip or the one with Leela?”

Ask only when the distinction matters. If both trips were to Pune, “Which city was it?” can have a simple answer. If the journey is clear but the outcome is missing, say what’s known and what’s still open. Don’t ask the user to pick a trip again.

In **Why they said this**, let the user follow the messages that settled the answer. For the first trip, show Monday’s suggestion and the cancellation together if both are still available and allowed. Keep Mina’s explanation separate from any exact quote so her usual texting style can’t change the quoted words.

### What carries forward?

Choose context afresh for each task. Discussing the cancelled Tuesday trip leaves Sunday's plans with Leela intact. To plan her weekend, Mina needs the revised departure and her usual commitments. The interview practice can stay out of it.

Suppose the user asked “Send me the route map before you and Leela leave.” When preparing that text, check the request, the new departure and whether Mina has already sent the map. If it's unclear which trip a change affects, leave that detail open in the plan and hold any text that depends on it.

If the user adds a Sunday shift while editing, the phone can flag the clash with the train in the draft. Until they save, Mina’s weekend plan stays as it was. Saving a clash calls for review. It doesn't cancel the trip or move the train on its own.

Keep the circumstances with a remembered preference. Mina lets the user bring up their own exam results. She can still ask about their interview, even if they call the news “interview results”.

Apply corrections consistently. If Mina never worked at the bookshop, she can still talk about her first book purchase in Delhi. Leave the shift out of Friday's plans and drop any prepared message about finishing work there.

**Walkthrough.** Tap a quote of Monday’s train message 500 messages back. Let a text arrive while reading the cancellation. Reply to Monday’s message with “Did you go?” and attach a photo. Go Back and reopen Chat after an interruption. Check the position, photo and dated preview. Send once. Tap the new quote and check that it still opens Monday’s message. Repeat with an edit and then a deletion before sending. Neither case should switch the question to Sunday’s trip.

## S16 · Memory Manager

Let the user tell Mina what to remember, see what she picked up in conversation and put it right. The Memory Manager looks after what she knows about the user and their shared experiences. Which memories matter to a particular reply or plan depends on the context.

### What they remember

Open **You two → What they remember** on Mina’s page. Search and editing work on the phone.

~~~text
‹  What they remember                     + Add   ⋯
   Search   commute                              ×
   [All]    Pinned    Routines    Shared moments

   You usually take the 8:10 bus to work         ›
   You told Mina · 2 messages · Pinned

   You like practising interviews on the bus     ›
   Mina’s guess · 1 conversation
~~~

**Add** needs only the user’s own words. Keep topic, kind and importance optional. Offer the same action before the first conversation. When a search finds nothing, offer **Clear search** and show any active filter.

In [Chat](#s15--context-and-long-chats), Mina asks “want to practise on the 8:10?” Open **Why they said this** to see what she recalled. Tap the commute to open that specific memory. If it has changed, mark it **Updated since this reply**. If the link is missing, offer search and let the user choose a match. If it was forgotten, hide the old wording here too.

### Where did that come from?

“I'm on the bus to work today” tells Mina about one journey. “I usually take the 8:10 bus to work” gives her a routine she can remember. If they practise interview questions on the way, she can remember that conversation too.

Let the user search for “commute”, see what Mina remembers and follow it back to the dated messages. When the same routine comes up again, keep one memory with the messages that support it. If the user edits or deletes a source message, check what the remaining conversation still supports.

Distinguish what the user told Mina from anything she worked out for herself. Mina might guess the user prefers practising on the bus. Only the user can confirm that preference, however often Mina mentions it.

“Can we practise on the way?” is a request for this journey. Keep the request separate from whether they practised. If they did, Mina can remember the session. Reading about it in her own diary adds no evidence of a preference. “I like doing this on the bus” gives her a reason to remember one.

Open a memory to see the current wording and **Where it came from**. Show the speaker, date and a short excerpt for each message. Tap one to read it in Chat. If it’s gone, show **Source unavailable** in place of the excerpt and stay here. Keep a direct correction visible even if its original source disappears.

Back from a source restores the memory and any unfinished edit, even after a restart. Continue back through the explanation to the same reply, or to the same search, filters and position on Mina’s page.

### What changed?

Let the user edit a memory directly or explain in chat. How Mina remembers the commute depends on what the user says next. Carry the difference through to later summaries.

- **“I meant the train. I've always taken it.”** Correct the mistake. Mina can still remember practising together. The bus was never the user's usual commute.
- **“I switched to the train this week.”** Remember when the routine changed. Mina can ask how the train compares with the bus.
- **“I might try the train on Monday.”** Leave the usual commute alone. On Tuesday, “did you end up trying the train?” still makes sense if the user hasn't said what happened.

For a guess, offer **Confirm** or **Correct**. When editing an established routine, ask **Was this wrong?** or **Did it change?** Let the user give a date if they know it. Preview what will remain in the past. **Save** applies the edit locally. Cancel leaves Mina’s memory and the original messages alone. If saving fails, keep the edit for Retry.

### What can slip Mina's mind?

Mina might remember that the user takes the train and be hazy about the time. She can ask again when it matters, even if she's asked before. Minor details can fade sooner. Let the user adjust how often Mina asks again and whether bigger things occasionally slip too.

Let the user protect sensitive or important memories from fading. Pinning also gives a memory priority when it fits the conversation. A pinned guess stays a guess. Asking about sourdough shouldn't bring up a pinned commute. A lapse never cancels a reminder Mina agreed to send.

On the memory, explain **Pin** and **Protect from fading** beside the controls. Apply either immediately with Undo. The list menu leads to **How they remember** for general preferences and **Summaries** for daily, weekly and monthly accounts. Hide an outdated account behind **Waiting for an update** until it’s safe to read again.

Open a summary to see the period it covers and follow an item back to its sources. If an update needs a connection, keep unaffected memories available offline. Opening the summary alone costs nothing.

### “Forget what time my train leaves”

> My train leaves at 8:10. Can we practise my interview on the way?

Choose **Forget** on the memory. Offer the whole memory or just a detail. For **Departure time**, show what Mina will keep, which reminders will go and that the message stays on this phone. Let the user narrow the request before confirming.

~~~text
Forget the departure time?

Keep     Your usual train journey
         Interview practice
Stop     The reminder ten minutes before departure

You can still read the original message in Chat.
Mina won’t use the time or ask you for it again.

Cancel                         Forget departure time
~~~

The choice covers the time of this commute wherever Mina learned it. A piano lesson at the same time is separate. If the user asks in Chat and the scope is unclear, show the same choice on the phone. Don't send the passage to a service to decide what to forget.

They practise on the ride. Later the user asks Mina to forget the departure time. Stop using it straight away, even if it was pinned. Don't ask for it again as if it had simply slipped Mina's mind. Mina can still remember practising together.

Drop a guess that the user must leave home by eight if the train was the only reason for it. If the user had corrected that guess to “I go out at eight to walk the dog”, keep their correction. A message timed around the train should be dropped. A practice session they arranged separately can stand.

If the user replies to the original and asks what they wrote, Mina can quote the second sentence as an excerpt. For the exact time or the whole message, let the user open the original on their phone. Following the link doesn't undo the request to forget.

If the original is already attached to a draft, refresh the quote to show only the usable excerpt and label it **Excerpt**. Keep **View original** local. If nothing can be quoted safely, offer **Send without quote** or **Choose another message**. Check the user's own words separately, including a [Retry comment](#when-a-retry-changes-the-conversation). Let them revise those words before sending.

Keep the forgotten time out of new provider requests, even an instruction to omit it from a summary. Separate the usable parts on the phone first. If that would still reveal the time, leave the passage out. Apply the same check to old summaries and late results before using them in replies, diaries or plans. Remove the influence of forgotten memories from [editing suggestions](#memory-while-editing), including waiting reviews. Explain that forgetting can't recall information already sent.

Confirm the change locally, even offline. If it can't be saved, say so, offer **Retry** and hold affected requests and reminders. If the user later types the excluded detail in a new draft, keep it on the phone and offer to edit the draft or review **Forgotten on purpose** before sending. Never silently change their message or take typing it as permission.

### If the user changes their mind

Let the user review what they've asked Mina to forget on the phone. **Undo** restores a memory removed by mistake, keeping guesses distinct from confirmed details. **Let them learn this again** allows fresh evidence from then on. “I still take the 8:10” can establish the time anew. Rereading the old message can't. The earlier guess about leaving home stays forgotten.

Offer Undo immediately and keep both choices under **⋯ → Forgotten on purpose**. Before restoring a detail learned from chat, check its sources again. If its only source changed, show the revised wording for review. If it vanished, let the user supply the detail themselves. Keep the old claim out of recall in both cases.

Undo affects only the selected decision. If the user separately asked Mina to forget the interview, restoring the departure time keeps the interview private. Show which reminders were cancelled. Restoring a memory won't restart them.

**Walkthrough.** Open the pinned commute from Mina’s reply. Both messages mention the bus, but only one gives the time. Start correcting the time, check that message and come back. Cancel the edit. Forget just the departure time. Edit the original message from 8:10 to 8:40, then open **Forgotten on purpose** and tap **Undo**. Check that the app offers 8:40 for review and keeps 8:10 out of recall. The bus routine and interview practice should still be there.

## S17 · Future events and outreach

Mina's day can unfold while the app is closed, even if she never texts first. Start with her routines, the people in her life and anything left unfinished. Leave room for uneventful days.

### Today

From Mina’s page, open **Their life → Today**. Start with what she’s doing and whether she can check her phone. Let the user browse another day without changing the date in Chat.

~~~text
‹  Today                         Saturday 16 Jan

   Now · 7 pm
   Dinner with Asha                            ›
   Phone put away until 9 pm

   Coming up
   9 pm       Bus home                         ›

   Earlier
   4 pm       Finished at the bookshop         ›
~~~

Tap dinner to reveal who’s there and what changed. Expand the row briefly in place and respect reduced motion. **Edit this visit** opens the same occurrence in [Routines](#s12--routines), with the usual helper available there. Back restores Saturday and the place in the list. Keep plans separate from what actually happened. Show a quiet day as it is. Opening Today costs nothing.

Show [a shift with only an end time](#when-only-the-end-time-is-known) on its day even when it can't yet go under **Now**. Let the user add the missing time from there.

### What happens while they're apart?

Mina covers the late shift on Friday, so dinner with Asha moves to Saturday. At seven they're sitting down to eat. Mina can look forward to the crossword. At a quarter to nine they get stuck on sixteen down. From then on she can mention the tricky clue.

At 8:44, even expanding dinner or browsing Sunday should give nothing away. At 8:45 the clue can appear under dinner. Mina still has her phone put away until nine.

On Sunday the answer comes to her on the bus. If the user helped puzzle over the clue in chat, she might text “got it! asha was right about the silent letter”. Otherwise the story can wait until the user asks about her weekend.

### The phone was off all weekend

Suppose instead that the phone was off from Friday to Monday. The user asks “How was dinner?” Start with Mina's routines, the plans she made and any changes since. The app can fill in ordinary events in Mina's own life as needed. Keep the same account in later replies and in her diary, even if she writes it days later.

- **Dinner happened.** If Mina and Asha tried the crossword, she can tell the story on Monday even without a Saturday diary entry. She can't thank the user for helping unless they actually did.
- **“We might meet.”** Leave the visit open unless something in Mina's day settles it. Writing a draft about the crossword doesn't establish that they played. If Asha cancelled before dinner, keep Friday's shift and drop the crossword story and any text that depended on it.
- **“I might visit my sister.”** Only the user can tell Mina how their weekend went. She can ask “did you end up going?” Leave the visit open in her diary too.

Open Diary first on Monday. Saturday can say **No entry yet**. Ask about dinner, then open Saturday in Today. Reverse the order and check the same details. If the user corrects the story, show which part of an older entry has changed. Editing the wording of that entry alone leaves the visit and the conversation as they were.

### Monday morning

Open Chat where the user left it. If they ask “How was dinner?”, a confirmed meal and an uncertain invitation call for different answers.

| What Mina knows | What she might say |
| --- | --- |
| She and Asha were stuck on Saturday. Mina solved it alone the next day. | “we got stuck on sixteen down. came to me on the bus yesterday” |
| They ate together but never opened the crossword. | “we had dinner but didn't get to the puzzle” |
| Only a suggestion to meet survives. | “we talked about saturday. i can't say for sure how it turned out” |

If Alex says “did you two solve it on the bus?”, the question alone doesn't put Asha on the bus. Open **Why they said this** to see which parts came from Saturday and which came from Sunday. If Alex corrects just the crossword, keep the meal and update anything that depended on the puzzle, including unsent news. Leave the [usual Friday visits](#what-changes-over-time) alone.

From **Today**, Monday's museum shift opens the current job. If an earlier bookshop promotion needs attention, show **Needs review** in [Big changes](#changes-that-take-time) with the conflicting dates. Back returns to the same day. Opening the app offline should still let Alex inspect these changes, the blank Diary and the moved interview.

### Things to follow up

Under **You two**, show **Your things** and **Mina’s things** with the nearest dates first. Keep undated plans visible and closed ones under **Show closed**. **Add** needs only a description. Let the user give a date in their own words. Show the date understood before saving. If “after work” is unclear, keep the words and leave the time open.

~~~text
‹  Things to follow up                     + Add

   Your things
   Job interview                               ›
   Thursday 21 Jan · 10 am · Muted

   Practise interview answers                  ›
   Wednesday 20 Jan · 9 pm · Reminder set
~~~

Tap the interview to see the source, change the date or record the outcome. **Mute** stops check-ins about this plan. Replacing Monday with Thursday keeps it muted. **Unmute** allows future check-ins. **Done** and **Called off** close the item. Offer Undo for each quick action. Leave the separately requested reminder alone.

Open practice and choose **Cancel reminder** to keep the session without the text. **Called off** on practice stops both. Either change works offline and updates [Chat](#can-you-remind-me-at-nine) too. If the reminder already appeared, show when it was sent. Cancelling can't take back a message the user may already have seen.

A reminder should make sense by itself. If Mina planned to add “any news about the interview?” and Alex mutes that topic, she can still send “time to practise?” Leave the question out of both Chat and its notification. If the reminder was already handled in their conversation, don't send it again.

“If I get home by nine, remind me then” needs a way for Mina to know. She can ask “shall I remind you at nine if you tell me you're home by then?” If agreed, show **Waiting for you to say you’re home · Until 9 pm**. The user can tell Mina in Chat or tap **I’m home** on the plan. “On my way” leaves it waiting. With no word by nine, let it lapse and keep practice on the list. An ordinary reminder at nine needs no update from the user.

If the phone can't save a cancellation, show **Couldn’t save cancellation** with **Retry** and hold the affected text. If even the pending request couldn't be saved, warn that the reminder may still go out after a restart.

From **Why they wrote first**, open the linked plan. Back returns through the explanation to the message. Preserve unfinished edits through a source visit, Settings or a restart. **Save** updates the date and affected reminders together. If saving fails, keep the draft for Retry and show which date is still in effect.

### Is there still a reason to reach out?

Only messages Mina starts can be written ahead. Replies to the user stay live, with the usual timing. Quiet hours still let the user start a conversation.

> They've moved my interview from Monday to Thursday.

Whether the user tells Mina in chat or edits the date directly, withdraw Monday's check-in. On Thursday evening Mina might ask “did the interview go ahead?” If the user has already written “I got the job!”, Mina can celebrate with them in the moment and drop the waiting question.

If the user says “I'll bring it up myself” or mutes the check-in, Mina can still remember the interview. Leave it to the user to start that conversation. If they cancel the interview, cancel the check-in too.

Before sending, check what has changed since the draft was written. If the user clarified that Mina never worked at the shop, drop any news about her shift. If they asked Mina to forget their train time, drop a message timed around that train even if the text never mentions it.

### When to wait

While Mina is hurt, let spontaneous messages wait. She can still keep a promise to remind the user to practise at nine. Both kinds of message need permission to text first. Respect quiet hours, daily limits and Mina's availability. Wait during a live chat and pause after repeated unanswered messages. If nine falls in quiet hours, flag that when the user asks.

For example, show “Quiet hours start at 9 pm” beside a clashing reminder. Offer **Choose another time** or **Keep plan without reminder**. If permission is missing, link to **Settings → Messages they start** or [Background work](#while-the-app-is-closed) as appropriate. Explain separately if Android notifications are off. A message can still arrive in Chat without an alert.

### When the phone comes back online

Without a signal, a working phone can still deliver a prepared text locally if background work is allowed. Keep it in the conversation and send it only once.

If the phone can only deliver approximately, offer **Around 9 pm** before agreeing. Let the user keep practice without a reminder instead. A late message should show when it actually arrived.

Count the reminder when the words that tell Alex to practise appear. A greeting or typing indicator doesn't count. If the useful time passes first, show **Missed** beside the reminder in [Things to follow up](#things-to-follow-up). Keep the practice session and its outcome separate. Alex might have practised without a prompt.

If the phone was off, discard anything expired, answered, muted or withdrawn before choosing at most one missed message. Give a still useful reminder the user requested priority over a spontaneous check-in. Once practice is over, let the reminder go.

Remember two choices across restarts.

- **Texting first.** If the user turns this off, withdraw pending check-ins, reminders and other messages Mina would start. Turning it back on starts fresh.
- **Background work.** Ask separately and explain which calls may cost money. With permission, Mina's day can continue within the user's spending limit even if the user always starts the conversation. Without it, hold pending sends and make no calls while the app is closed. Reopening alone shouldn't trigger paid work to recreate missed days.

If the user reopens the app while background work is off, check whether a prepared reminder is still useful before showing it. If they turned off texting first, show **Reminder cancelled** on the plan. Turning it back on lets them set a new reminder. Never deliver the withdrawn one.

### Changes that take time

After months of ordering stock, Mina might be ready to manage the bookshop. Propose major changes like this several weeks in advance. Explain how the role would affect her hours and responsibilities. Wait for the user's approval before preparations begin. The new role starts on the agreed date. If the user declines or leaves the proposal unanswered, her current job continues.

The options for the companion to initiate a move or a breakup stay off by default. Enabling either allows a proposal. The user still decides whether it happens.

Open **You two → Big changes** even after dismissing a notice. Under **Waiting for you**, show the reason, preparations, proposed date and affected shifts. **Approve** moves the proposal to **Coming up**, with those details still available. **Decline** closes it. Back leaves the decision open. Undo returns the proposal to **Waiting for you** and withdraws any preparations started by that decision. Keep a paid **Review now** separate from reading or deciding.

If the date has passed without approval, offer a new start date before approval. If the user already approved and the phone was off on the agreed day, keep that date as long as the change still fits. If Mina [leaves the shop](#when-a-job-ends-or-was-entered-by-mistake), stop preparations and mark the proposal **Needs review**. Keep the newer job intact. Once a valid change takes effect, show the new shifts in Today and link to the change in History.

**Walkthrough.** Mute Monday’s interview, move it to Thursday and restart. Check that it still says **Muted**. Leave Wednesday’s practice reminder in place with quiet hours starting at ten. With both permissions on, disconnect the network after the reminder is prepared. Wake the phone at nine and check for one reminder. Repeat with the phone off until 9:05 while practice is still ahead, then with it off until practice is over. Expect one late reminder in the first case and none in the second. Reconnect and share “I got the job!” No interview question should follow. Separately, approve the bookshop promotion and change Mina’s job before the start date. On that date, check Today, Chat and Big changes against the newer job.

---

The [planning tracker](tracker.md) records the screen reviews and the scope of the interactive review.
