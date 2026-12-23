# Companion app: My intent

<<<<<<< HEAD
## Current direction · 21 December 2026

The owner approved four stages for Companion. Map navigation at a high level, plan one screen at a time, design the processes behind the features, then reconcile and validate the build plan. Explain how the app makes decisions and carries changes through to other features. Keep examples where they show what a process must achieve.

**After Stage 2, pause for an interactive review.** Give the owner a lightweight site or PWA based on the PRD at that point so they can try the experience before deeper work. DeepSeek Flash can build it. Mistral 5 Nano can help prepare or check it. The [tracker](../round-5/tracker.md) records the handoff and review.

Design freely, especially during character creation. Keep useful parts of the old Android app at any scale. Upgrade in place if straightforward. If adapting the old app takes more work than a new build with selected parts reused, take the latter approach.

The Bio accepts up to 2,000 words. Use at most 500 words for stress tests. Keep import, backup, restore and switching simple. Finalise them after the rest of the app is built and the data to preserve is known. Set aside inactive-companion behaviour entirely for now.

## Direction from 20 December 2026

This update records the owner's pasted Companion feedback and follow-up instructions in the Codex planning conversation on 20 December 2026 UTC. It applies to **Companion only**. Earlier decisions below still stand where compatible. The [working PRD](../round-5/prd.md) contains proposals. The [tracker](../round-5/tracker.md) records progress.

### Depth on the user's terms

“We're going to make every imaginable option customisable in the app regardless. They only show up when relevant.”

Almost every field is optional. Someone can describe a character in their own words, add a field the app has never offered, or expand a detail as far as they want. Keep each setup screen minimal, with Skip at the top right, collapsible groups and subtle animation. Each screen can suggest useful next fields. Let the simplest related field appear before suggesting a more specific one. Use what the person has already entered, in any order, to narrow the suggestions.

The owner reported lag even with an empty profile. Responsiveness matters from the first interaction. A larger catalogue alone does little for the problems he identified. A scar or birthmark can be anywhere the user specifies. Height needs a numerical entry. Clothing colours, tones and styles have different meanings. “Climbing steadily” and “Steady climb” should not compete as near-identical options. Personality suggestions should fit the character already described.

### What the user can define

The first screen offers API keys for OpenRouter, DeepSeek and Refuseless, plus import and backup restore. Let the user choose any combination of providers and assign broad tasks such as chat and in-app help without requiring detailed routing decisions.

| Section | What the owner wants to express |
| --- | --- |
| Character creation | Name, age, gender, an optional image, a short physical description and a Bio of up to 2,000 words. The description can guide a portrait using Muse and Flux. Offer a jump to Physical Features and a chance to revisit it later. |
| Relationship | The relationship in the user's own words, up to 50 words. Where they met, up to 100 words, with a jump to Life Story. How long they have known each other and how the relationship changed across periods. |
| Physical Features | Height, weight, build, face, skin, eyes, hair, distinctive features, accessories and clothing, including what they wear in different situations. |
| Life Story | Key events, where they grew up, what the place was like and how growing up there felt. Connect to friends, family and behaviour where relevant. |
| Residence | Where they live, who lives with them and what the place is like. Let the user decide how much to describe. |
| Behaviour | A personality description can inform tags and smaller behaviours. Include major and minor habits, values, motivations with optional reasons, responses to stress and ways of showing care. Suggest links to life events. Allow apparent opposites to coexist when they make sense in context. |

After Behaviour, the user can explore Friends, Family, Interests, Career or Student Life, How they text and Routines in any order. All can be added or revised later.

### Help, memory and a life over time

* **Floating helper.** Help fill or fix any part of the profile. Group long answers such as the Bio by relevance, keep the original text, tag it and use it to populate applicable fields further ahead. A user should not have to repeat information already given.
* **Ideas for any field.** Adapt creative-writing prompts to each field. A simpler, inexpensive model can suggest options even for a new field with no prepared choices. Quality still matters. A compact prompt (“<50”, unit unspecified) was an idea to explore. A stronger model may help distinguish conflicting behaviours from meaningful paradoxes.
* **Evolving organisation.** New fields should be easy to categorise, tag, store and retrieve. The owner proposed linked Markdown trees, indexes at each level and tag searches. The underlying storage design remains open.
* **Long chats.** Track topic relevance and elapsed time separately. Information can age even when nobody sends another message. Keep dated, tagged logs so older material can be found again. For a reply, future event or message prepared while the app is closed, select relevant personality, history, memories and conversation. Decide how much earlier dialogue to use verbatim, how long ago it happened and what has changed since.
* **Memory and future events.** Define the Memory Manager's responsibilities in a later pass. Build on the existing behaviour and event processes to emulate the companion's life in real time. Keep useful work, reconcile conflicts and remove assumptions that flatten the character.

### How this planning round should proceed

“Run skeletal passes first” was the owner's direction for the section outlines. Work across sessions with groups of simpler sub-agents on one section at a time. Outline all sections before refining any in detail. Then revisit sections as needed, plan screens individually and refine the single working PRD over multiple passes. Keep the tracker current. Use the existing app and earlier decisions as sources. No outside research is needed for this planning work.

“Even with any number of refinement passes, the point is to not over-engineer.” The number of passes is flexible. Avoid turning every possible answer into a separate setting, visible question or processing step.

## Earlier intent record · 10–19 December 2026

The original record below collects the owner's requests, decisions and corrections in his words where possible. Dates are UTC. Later instructions take precedence. Changes are noted under “Replaced earlier words”.
=======
This document records what I had asked for, suggested, decided, corrected or ruled out about his Android companion app, in his own words where possible. Each item gives the date (UTC) and where he said it. Where a later word of his replaced an earlier one, it is marked under “Replaced earlier words”, and only the latest counts as current. Claude’s suggestions appear only where he accepted them, and those are marked as accepted.
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56

Sources read: his messages in the main channel, research-and-planning-for-companion-app, vibe-code-prevention, v2, adding-a-module, feedback-and-improvements-round-1 and feedback-and-improvements-round-2 (top-level messages and the threads where he replied), the “Decided so far” table in the design doc, and his Claude Code sessions as session search shows them. Built in four passes on 19 Dec 2026; “How this was made” at the end says what could not be read.

Channel short names: Main (main channel), Research (research-and-planning-for-companion-app), VCP (vibe-code-prevention), v2, Module (adding-a-module), R1 (feedback-and-improvements-round-1), R2 (feedback-and-improvements-round-2), CC (a Claude Code session).

## 1\. What the app emulates

* **The core idea.** “Think Duet meets https://www.layla-network.ai/ … this is not a replacement for a human. This is like a penpal.” (10 Dec, Main)
* **A companion, richer than anything existing.** “I was thinking more like an AI companion, but way more full of features than anything I’ve seen. We’d be encoding multiple different types of behaviours, habits, interests, etc. to emulate realistic interactions. Again: not a replacement for human interactions. Just the highest quality emulation of one.” (10 Dec, Main)
* **A phone relationship, not just a chat.** “Consider the app emulating the experience of communicating over the phone with a close friend or a romantic partner. A text chat is just one interface.” (11 Dec, Research)
* **What to break down.** “What are the different aspects of how an interaction is built or maintained? Let’s break down the behaviours, thinking processes, nuances about personality, maintaining an efficient memory system with processes for curating it, indexing, etc.” (11 Dec, Research)
* **What Duet is a reference for.** “The reference to Duet is to learn from its processes, such as periodically going through ideas and topics to create conversation.” (11 Dec, Research)
* **Relationship type.** “Mix of the three” (friend, close confidant, partner). (11 Dec, Main thread)
* **Not pretending to be human.** “I’m not pretending this is a human, just emulating.” (12 Dec, Research)
* **Engagement-maximising is irrelevant, not the opposite.** On XiaoIce being tuned to keep people chatting: “It’s irrelevant to what we want, no opposite.” (14 Dec, v2)
* **Realism lives in behaviour, and the user drives the experience.** “The realism has to be in their behaviour, not world events. That also separates it from really even better, while being able to drive interactions the way the user wants to experience them.” (14 Dec, v2)
* **Depth is the point.** “Our app is a lot. Which is a good thing.” (16 Dec, R1) “The whole thing feels shallow, I worry about how the rest of the app is going to feel like. We’re doing this thoroughly.” (18 Dec, R2)

## 2\. Channels and media

* **Current:** text messages, reactions, read receipts, links and images from the web, and reading images the user sends. “can’t have voice notes, calls and media in this … It should be able to send images as links from the web where relevant, and read the sent images, but no need for voice input or call emulation.” (11 Dec, Research)
* **Generated pictures (a later addition that replaces the “no generated photos” part above).** Muse Image 2 and Flux 3.1 Image from OpenRouter for profile pictures and “sending pictures about their day, selfies, etc. Between 2-4, unless the user requests for more.” (18 Dec, R2). See section 7.
* **Read receipts.** “Keep the option just like texting apps have. On by default is fine.” (11 Dec, Research)
* **Voice note and meme tags removed.** “Remove the voice note and meme tags” (16 Dec, R1)

## 3\. The character and its life

* **A real-time life.** “The emulated companion’s life is also being emulated realistically and in real time, so processes for those would also have to be considered. Like what job they have, references to other friends, family, city, etc.” (11 Dec, Research)
* **Cast.** “Small cast that can grow. Interactions will only ever be with the companion, no one else. The others can be emulated very simply. No need for group chats.” (11 Dec, Research)
* **City and time zone.** “Same time zone and city … City can change for various reasons and durations as well.” (12 Dec, Research)
* **Change over months.** “let’s not define this too strictly like ‘stable life’ or only two or three larger events in a year. The goal is realism.” (12 Dec, Research) This replaces Claude’s “stable life with small drift” proposal.
* **Big events wait for his yes.** On the evolution review proposing big changes weeks ahead for approval: “Yes, that’s good.” (12 Dec, Research)
* **Breakup or move of its own.** Off by default: “Sure, but possible.” (12 Dec, Research)
* **Shaping events (seeded backstory).** “let’s add the option to define events that shaped their behaviour. What happened? Who was involved? How has that been processed? How does it affect their behaviour now? How often does it show up now? AI can give options to the user too, while building or revising old details.” (14 Dec, v2)
* **Open loops as their own record.** “This should be included. Events about the user’s life, and their own too. But this needs to be detailed much further.” (14 Dec, v2)
* **Interests and the web.** “Emulating interests also means occasionally searching the web, finding new and relevant topics a companion might talk or share about.” (11 Dec, Research)
* **Tracking over time.** “Tracking conversations across multiple threads, moods, behaviors and traits evolving over time, etc. would need their own processes.” (11 Dec, Research)
* **Home, family and friends must reach replies.** Accepted Claude finding (16 Dec, R1): in conversation the companion should know where it lives and who its people are. He said yes to the plan that fixes this.
* **Partner talks differently from close friend.** “4. Yes” to “should a partner talk differently from a close friend at the same closeness stage?” (16 Dec, R1)

## 4\. Realism, friction and imperfection

* **Friction is editable.** “Friction: agreed, but like most if not all things, the user should be able to modify details from the editable side of things.” (12 Dec, Research)
* **Limits on friction.** He quoted, with no verdict, “hurt lasts longer than good moods do, a quick brush-off repairs it slowly, and a hard cap stops a sulk from running for days” among the items to expand. (14 Dec, v2) See open question 3.
* **Closeness growth cap is user-editable.** On a daily cap on how fast closeness grows: “User should be able to modify.” (14 Dec, v2)
* **Typos.** “Imperfection: Agreed, but consider that auto correct exists most of the time (not all) so factor that in” (12 Dec, Research)
* **Forgetting and asking again.** “Asking multiple times is fine. Just vary this frequency based on how minor the details are. Big stuff can also be forgotten some times.” (12 Dec, Research) This replaces Claude’s “only once” rule.
* **No world-event machinery.** On guilt-trip scans, a web check that books and films are real, and moon phases and lunar festivals in code: “Nope, exclude this.” (14 Dec, v2) When Claude asked whether the guilt-trip scan should stay because it is about behaviour: “The user should be able to change this, if we include it.” (14 Dec, v2) See open question 4.
* **Weather.** “Don’t add non-commercial things to this like Open-Meteo.. just in case. Weather can be guessed based on the month and the city.” (12 Dec, Research)
* **Reply timing.** “Replies don’t need to land hours later. They need to vary based on their behaviours, schedules, etc.” (10 Dec, Main) Schedule strictness: gentle realism, “Yeah, sounds good”. (11 Dec, Main thread)
* **Live chat and messages written ahead.** He checked that live chat still works and that writing ahead is only for the companion reaching out first. (11 Dec, Research)

## 5\. The profile, studio and option lists

### Editing the companion

* **Mobile-friendly editing, two ways.** “The user should also have a mobile friendly UI and UX for the above, and for being able to change details about this companion. As editable formats, or as a small chat interface helping make changes to the information about the character, helping shape how their behavior evolves, etc.” (11 Dec, Research)
* **Edits to the past list their knock-on effects.** “Modifying past details may also impact other things, which should be analysed and listed for the user to confirm or further edit/clarify individual implications.” (12 Dec, Research)
* **Everything editable, plus an AI helper.** “Let’s just plan an interactive AI interface that helps the user change certain specific details about the companion. The user should also be able to modify everything specifically.” (14 Dec, v2; he confirmed with a 👍 that the cut-off sentence meant research on how best to build it)
* **Drafted paragraphs.** “Using AI and the filled information, the user should be able to draft a paragraph (or a few), and then revise it on their own.” (14 Dec, v2)

### Personality tags and suggestions

* **Tags that narrow.** “While selecting personality: should be able to select from tags. Add plenty of them, and narrow down the suggestions based on the earlier ones. Typing should improve suggestions, during for picking, and after, based on what becomes relevant related to the rest of the details that have already been filled in.” (14 Dec, v2)
* **Suggestions built from everything filled so far, in any order.** “Can each recommendation build from the other fields that have been filled so far? This could be out of order.” (16 Dec, R1)
* **Profile switch.** “1. Yes” to dropping “Use in replies” and marking the profile out of date when fields change. (16 Dec, R1)
* **Tags that clash with real settings set the real numbers.** “Let them set the real numbers.” (16 Dec, R1)
* **Usual hours.** “Move it” (to Life, as the routine). (16 Dec, R1)

### Option lists (round 2, 18 Dec)

* **Far more options.** “Suggestions for ‘work’ are pretty limited, add 20-30 more options for each element that makes it up. The total should go up well into the 100s. Deepseek can come up with options, just ask it to vary and not be similar to each other.” (02:33, R2)
* **Same for other fields, consistent with each other.** “Similar for personality, tags, values, interests, life so far, home, family, friends, (I know the parts should make sense with each other, and match other fields)” (02:33, R2)
* **Physical description.** “Physical description of the companion during profile generation with a plethora of options.” (02:33, R2)

<<<<<<< HEAD
### His feedback on build 192 (18 Dec 19:40, R2)
=======
### His feedback on build 192 (18 Dec 19:40, R2), current
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56

He listed these as problems to fix:

* “‘Work’ has such bland options.”
* “What is the search options field under it for?” (an unclear field)
* “If work is defined, why is ‘what they do’ asked again?” and “If work/what they do is defined, why is field or industry asked for?” (duplicated work fields)
* “why do neither have an option for a college student?”
* Single-pick limits he objects to: “How they feel about it”, “Something on the side”, face (“Multiple can be true”), eyes (“Multiple can be true”), first impression, contradiction, “how they show care”, “work and ambition”, “family and duty”.
* Two-pick limits he objects to: small habits, making things, moving, outdoors, screens, music, learning, people.
* “There isn’t a single positive option in ‘under stress’”
* “What even is under ‘how deep it goes’?”
* “The options under ‘Life so far’ are terrible.”
* “Let the user add as many things as possible.”

## 6\. Chat, replies and context

### Chat features

* **Instant Get Reply.** “An instant ‘Get Reply’ button” (14 Dec, v2), and “Yes” to it skipping the usual timing for that message (14 Dec, v2). Still wanted: “why does the get reply now button go away?” (18 Dec, R2)
* **Reply to messages and emoji reactions.** “replying to individual messages by tagging them, and reacting to them with emojis (separate from emojis sent as a reply)” (14 Dec, v2)
* **Swipe right to reply.** (16 Dec, R1)
* **The companion can reply to specific texts too.** “optional, based on relevance” (16 Dec, R1)
* **Reactions can prompt replies.** “Any can, not every reaction needs to one” (16 Dec, R1)
* **Auto-scroll.** “let the chat auto scroll to the bottom when the companion sends a new texts, unless the user has scrolled above past a certain distance” (16 Dec, R1)
* **Any emoji as a reaction.** “allow the emoji responses to be more than the preset ones by picking them from the keyboard (limited to one)” (16 Dec, R1)
* **Retry on long press, with a comment box.** “there should be a retry option on long press of a message too (along with a comments text box if picked to give feedback, if any)” (16 Dec, R1). It works on “Any reply, and it picks up from there. If more messages need to be sent after that edit, that should be allowed.” A retried reply comes “Straight away”. (16 Dec, R1)
* **Settings bug.** The reply model row: “It’s blank and vertical.” (16 Dec, R1)
* **Error seen.** “Couldn’t get a reply: StandaloneCoroutine was cancelled.” (14 Dec, v2)

### How replies are built

* **Decisions by deterministic processes, aided by decision models.** “have a decision making algorithm via deterministic processes, aided by Decision models from Openrouter (if you think that’s a good idea), and then use for synthesizing responses to the user. Context bloat shouldn’t be a concern then, plus we have our own memory system anyway, right?” (14 Dec, v2)
* **Research first, explained simply.** “Conduct some research/analysis into possible methods and then we’ll look into it with ELI5 explanations” (14 Dec, v2)
* **Efficient context.** “Deepseek models also often struggle with too much context, and the paid API should be used as efficiently as we can plan for it. So consider the processes for background emulation accordingly.” (11 Dec, Research)
* **Skills-style context chosen per reply (current).** “Treat them how skills work: not everything needs to be filled in AI’s context every time. Let’s use decision models to refine what’s the relevant items and under what relevant field to decide what to add to context while generating things like replies. (ZDR if possible, the smarter free one if not.)” (18 Dec 19:40, R2)
* He asked how long chats avoid bloat (16 Dec, R1); Claude’s answer (the last 18 messages plus recalled memories) drew no objection.

### Images the user stores

* **Up to 10 images, one as profile picture.** “an option to be able to read and story up to 10 images. This can also be created to make a combined prompt for image generation. (done elsewhere) (try to pick from unrestricted models that can process images, zero retention can be ignored because no other context goes with it.)” and “So main image would be to be different from the others, and something that can be changed by the user (or cycled between by the emulated companion.)” Later: “The images should be stored along with a profile of the companion too, with the main one acting like a profile picture.” (14 Dec, v2)

## 7\. Pictures the companion makes

* **Models and use.** “Can we use Muse Image 2 and Flux 3.1 Image from Openrouter? It’s cheap (\~$0.01 per image), image gen gets used maybe a few times a day at the most, likely only for the fixed set of images in the profile. (Few times a day: sending pictures about their day, selfies, etc. Between 2-4, unless the user requests for more. The queries should be sanitized so we don’t get restricted.)” (18 Dec, R2)
* **Not ZDR is fine for pictures.** “These models may not be ZDR and that’s fine.” (18 Dec, R2)
* **Grounded in the description.** “image gen queries should be grounded to the characters description that gets generated along with profile generation.” (18 Dec, R2)
* **Cost stop.** “Moniter the price of each query. If costs go above $0.05 per image, hard stop and warn the user somewhere.” (18 Dec, R2)
* **Two options.** “Lets give two options each time.” (18 Dec, R2). Claude read this as two takes per picture, one per model, and he did not object. See open question 5.

## 8\. Models, privacy and cost

* **OpenRouter key, DeepSeek-class models, switching.** “I’m planning to run this with providers for uncensored Deepseek with an openrouter API key” (10 Dec, Main). “it should be able to either switch to or cycle between multiple models and providers for each based on pricing, speed, etc.” (11 Dec, Research)
* **Zero retention first.** “let’s first try how it performs with only providers that don’t keep copy of our messages. We’ll consider the alternative(s) later.” (12 Dec, Research)
* **Unrestricted and near Flash.** “we’re cycling between unrestricted models similar to deepseek v4.1 flash and v4 Pro (in performance and cost) and zero retention, right?” (14 Dec, v2)
* **Current rule: a rotating pool.** “Any model works, as long as it’s around as smart as Deepseek v4 flash or better, ZDR, and unrestricted. (And of course around deepseek flash’s off-peak pricing) Keep rotating through them, keeping in mind availability and pricing.” (18 Dec 03:00, R2)
* **The quality bar is a guide.** “‘at or above V4 Flash’s 86.11’ not a strict requirement, should be close at the very least, better if and when possible” (18 Dec, R2)
* **His model list.** “non ZDR names in that list are only the last resort” and “The list is yours to verify, take it with a bag of salt.” “Whatever’s helpful from that list, we can add to our own.” (18 Dec, R2)
* **Self-updating model check.** “That small script can run, and take it ahead on its own, I don’t need to recheck.” (18 Dec, R2) He asked whether the nightly check should be weekly; Claude kept it nightly at about a hundredth of a cent, and he said “You can continue”. (18 Dec, R2)
* **Abliterated models.** He asked whether any cheap, fairly smart, ZDR abliterated models are worth adding (18 Dec, R2). None exist on OpenRouter.
* **Decision models.** ZDR if possible, “the smarter free one if not.” (18 Dec, R2)
<<<<<<< HEAD
* **Web search.** On the DeepSeek Search API: “Deepseek it is I guess. Try to make the searches careful then.” (12 Dec, Research). The earlier direction that the DeepSeek key “is only to be used for searches, nothing else” (14 Dec, v2) was broadened by the provider choices requested on 20 Dec.
=======
* **Web search.** On the DeepSeek Search API: “Deepseek it is I guess. Try to make the searches careful then.” (12 Dec, Research). The DeepSeek key “is only to be used for searches, nothing else.” (14 Dec, v2)
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56
* **Cost.** He asked about the monthly cost after the first month (12 Dec, Research). Claude Duet credits and his Claude Code limits also matter to him: “I’m trying to save Duet credits too” (18 Dec, R2).

## 9\. Where it runs, sync and sharing

* **On the phone.** “On the phone. (If PWA can’t run background processes, let’s make an app with the interfaces, the behavior emulation scripts, etc. — the stuff we might need to develop further or fix later can be synced with a GitHub repo every time the app is opened.) That’s where the data should also live, with backup and export.” (11 Dec, Research). This replaces “an app of our own, a progressive web app if that’s easier” (10 Dec, Main).
* **Android.** (11 Dec, Research thread)
* **Phone maker.** “is this needed? skip?” (12 Dec, Research)
* **Giving it to others.** “Yep, BYOK.” Behaviour updates from “my own server (not a server I own, as a service). Can we plan for this now, but not implement it right away” and “you can build it, but it won’t be used right now. Just ready for switching.” The Play Store is “too far away for now.” (13 Dec, Research)
* **Switching companions by backup.** He asked whether export and import can switch companions (18 Dec, R2), then “I don’t understand what could change if that companion isn’t loaded/relevant” (18 Dec, R2 thread). This is unanswered; see open question 6.

## 10\. The Companion 2 link

* **Purpose.** “This is for connecting our main app to a different one. That is also made by me, so there’s no privacy concerns.” (16 Dec, Module)
* **Copying data is fine.** On copying persona, memories and recent chat once the private-chat lock is open: “Yep, that’s fine.” On carrying full copies of chats and memories: “Yep, that’s fine. I’m the one building both apps.” (16 Dec, Module)
* **Private settings belong in the other app.** “Shouldn’t it just enable character settings to be synced and have the rest handled in the other app?” (16 Dec, Module)
* **The other builder stays out of this repo.** “I don’t want the other builder to touch our app as far as I can help it.” (16 Dec, Module)
* **Losing old private chats was fine then.** “Losing chats right now is not a problem. Neither app has anything.” (16 Dec, Module)
* **A new name means a new companion.** “Easy fix, check the name (that’s plenty). If it’s new, treat it as a new one.” He applies it in Companion 2 himself. (18 Dec, R2)
* Merges he approved: “Yes, merge 23”, “Yes, merge both” (24 and 25), “Merge 26”. (16 Dec, Module)

## 11\. Build process and how he works with builders

<<<<<<< HEAD
The named builder lineups and build sequences below describe earlier rounds. For current planning, follow the 20 and 21 December instructions above, with the later decisions taking precedence.

=======
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56
* **Order of work.** “consider what the app is supposed to emulate, then conduct research for the ideal way to implement those. After all the research is done, we’ll analyse how to put it all together, and create the final build plan.” (11 Dec, Research) “You can detail this in multiple passes and chunk, focusing depth to where it’s needed.” (11 Dec, Research)
* **Decisions mostly delegated.** “‘you, for decisions only.’ This will become complex, and I won’t be able to help much. I’ve described my intent, and unless there’s major conflict, you can handle it.” (13 Dec, VCP)
* **No vibe-coded slop.** “Let’s try to make sure this isn’t vibe coded slop.” Pyramid drafting, routing and cascading, skill/agent switching. (13 Dec, VCP) “Adversarial review of the current build, and ensuring the simulation is as realistic as it gets, with the freedom over it that we want, with extreme care over security and privacy.” (13 Dec, VCP thread)
* **Cheap models for review and research.** “we’re sticking to anything around Deepseek V4.1’s cost and performance only.” (13 Dec, VCP thread) “use model with performance and price comparable to Deepseek V4.1 Flash (off-peak)” (14 Dec, VCP) “hard stop at $2 for research should be plenty. That’s not a goal either, if the research seems sufficient, stop at any point.” (14 Dec, Research) “$5-10 should be plenty, though neither is a target. Target is a good app.” (14 Dec, v2)
* **The panel.** “It can be an adversarial panel when reviewing and planning, used in parallel while building or researching (building on the inferences from each other’s previous search results to refine their own, with each researching a separate sub domain, followed by adversarial critique/debate …)” (14 Dec, v2)
* **Builder lineup (14 Dec, v2).** “Use Opus 5.5 High to drive the build process, RARELY building and fixing on its own.” Small issues: DeepSeek V4.1 Flash. Medium issues and CI fixes: V4 Pro plans, reviews and suggests, V4.1 Flash develops. Reviewer A: GLM 5.3 Flash. Reviewer B: Claude Haiku 5.5. Judge: V4 Pro. Claude’s own suggestions “are welcome, but try after you’ve gone through the suggestions and everything is done by the other models.”
* **Consultant models (15 Dec, CC).** With his weekly limits at 88%, consultant models via OpenRouter (GPT-6.2 Sol, Gemini 4 Hydrogen, Qwen4-Max, Kimi K3.1 Pro) for $2-3 more, directed as Claude sees fit.
* **Model updates.** DeepSeek V4.1 Flash moved to V4.1-Flash-1214, and he asked for running sessions to switch. (14 Dec, Main)
* **The round pattern (17-18 Dec).** Claude writes a detailed plan and does the risky steps, MiMo V2.6 Pro expands it, DeepSeek V4.1 Flash builds in Cline, and Claude reviews. “Do you think it might be better if you detailed the plan further, I used Deepseek to make the changes, and you reviewed the code/made fixes at the end/key stages?” then “Pause it, do the split” and “I’ll use Cline to make the build” (17 Dec, R1). The same for audits: “Make a plan for MiMo-V2.6 Pro to expand upon. Then a prompt for MiMo-V2.6 Pro to do that. Then a prompt for Deepseek V4.1 Flash to act on that plan. The goal is to take care of the fixes, but mainly to run the audit we always do.” (18 Dec, R2)
* **Plan quality.** “Please sharpen the plan. Consider how might things break … The order matters too … only the end output matters. Where further work doesn’t need to be done, skip.” (16 Dec, R1) For UX: “Grouping features should be the simple part … Designing how the UX flows might be what needs the most work.” (16 Dec, R1)
* **Testing only at the end.** “I want to try the app only after the entire has been worked upon. After Deepseek builds and you review, I will ask you to LATER audit the new changes, and the overall functioning of the app.” (17 Dec, R1)
* **Fix all findings at once, after the audit.** “Fixing them all at once might be better? after the audit is done?” (18 Dec, R2)
* **No exact-word stop gates.** “That’s effort spent on reasoning. Let’s skip this, revise the prompts to exclude it. I’ll pay attention this time.” (18 Dec, R2) This replaces Claude’s exact-words gating.
* **Signing.** He agreed to move the signing key into a secret (“Move it”) and then to switch to a new key (“Switch to a new key”). (13 Dec, Research)
* **Reviews take their time.** “Repo is updated till step 27. Please spend a long time and go over the changes made now, and earlier.” (17 Dec, R1)
* **Merges, releases and behaviour bumps wait for his yes.** For example “Raise it now” (17 Dec, R1), and “Yes” to behaviour 24 and “Please merge” (18 Dec, R2).
* **Plan first, simply.** “Plan an audit … Run the plan by me simply first.” (18 Dec, R2) Still pending: who does the audit’s judgement calls, Claude or DeepSeek.
* **UI/UX redesign decisions accepted.** “Your recommendations are perfect.” These were: the chat as home, tap their name to open their page, quick choices save at once with Undo while writing screens have Save, Developer last in Settings, retry feedback teaches their voice by default with a box to untick, and character settings on their page. (16 Dec, R1; accepted Claude suggestions)

## 12\. Things he ruled out

* Voice notes, calls, voice input and call emulation. (11 Dec)
* Group chats, and talking to anyone but the companion. (11 Dec)
* Logic about not meeting despite living in the same city. (12 Dec)
* Non-commercial services such as Open-Meteo. (12 Dec)
* World-event realism in code: checks that books and films are real, moon phases and lunar festivals. (14 Dec)
* A fixed “stable life” or a quota of big events. (12 Dec)
* Asking again “only once”. (12 Dec)
* Voice note and meme tags. (16 Dec)
* Exact-word stop gates in builder prompts. (18 Dec)
* The other app’s builder changing this repo. (16 Dec)
* The Play Store, billing and selling, for now. (13 Dec)

## Replaced earlier words

<<<<<<< HEAD
* The 18 Dec request for hundreds of options is qualified by the 20 Dec feedback. Preserve breadth through custom entry and relevant suggestions. Option counts alone do not establish quality.
* The 14 Dec DeepSeek search-only direction gives way to user-selected provider roles on 20 Dec. The owner has not specified how to migrate previously saved keys.
* The 20 Dec request for detailed section planning was clarified later that day. Complete the skeletal passes first. Detailed work follows across separate passes.
=======
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56
* A PWA “if that’s easier” (10 Dec) was replaced by a native app if a PWA can’t run background work, with scripts synced from GitHub (11 Dec).
* No generated photos (11 Dec) was replaced by generated pictures with Muse Image 2 and Flux 3.1 (18 Dec).
* Models “similar to deepseek v4.1 flash and v4 Pro” (14 Dec) were replaced by a rotating pool: around V4 Flash or better, ZDR, unrestricted, near Flash’s off-peak price (18 Dec).
* Claude’s exact-word stops (18 Dec 07:12) were removed at his word (18 Dec 08:36).
* Claude’s $10 research hard stop became $2, and not a target (14 Dec).
* The single and two-pick limits built in round 2 were replaced by “Let the user add as many things as possible” (18 Dec).

## Open questions (Now Answered)

1. **Pictures and ZDR.** On 14 Dec, image-reading models could skip zero retention “because no other context goes with it”, and on 18 Dec picture models may skip it too. Should picture prompts carry the companion’s description and a scene from the chat, given that this context leaves under non-ZDR terms? Answered: Yes, limited.
2. **“Unrestricted”.** The current pool is open-weight with no added moderation, and OpenRouter has no abliterated models. Is “open-weight with no added filter” enough, or should a weaker abliterated model from elsewhere be allowed for some jobs? Answer: No, that's for companion 2 app.
3. **Friction limits.** You quoted the friction caps (hurt lasts longer, slow repair after a brush-off, a hard cap on sulks) with no verdict. Should these stand as defaults the user can edit, like closeness growth? Answer: Yes
4. **The guilt-trip scan.** You excluded the outbound guards, then said “The user should be able to change this, if we include it.” Is it in as an editable setting, or out? Answer: Editable
5. **“Two options each time”.** Is that two takes of the same picture, one from each model, as built, or two different pictures to pick from? Answer: two takes of the same picture, one from each model
<<<<<<< HEAD
6. **Switching companions.** The earlier answer was “Keep living”. On 21 December the owner set inactive-companion behaviour aside entirely for now.
=======
6. **Switching companions.** You asked what could change in a companion that isn’t loaded. Should an unloaded companion pause completely, or keep living its life in the background? Answer: Keep living
>>>>>>> 8cfa323aeaea73d8976e5ed3e6c5d985bd62ddc215a7aa422ba1304109dc8a56
7. **Decision models.** The free fallback may keep prompts. Should a free, non-ZDR model ever see profile items, or should the app skip the decision step when no ZDR model is free? Answer: Route between different ones on each query and a non-ZDR model seeing profile items should be fine.

## How this was made

Pass 1 gathered every message of his in the seven channels’ timelines and the threads he replied in, plus the design doc’s decision table. Pass 2 reread each of those against the draft and added missed items (Get Reply, the 10 stored images, the friction caps, the phone maker, DeepSeek search). Pass 3 checked for replaced words and gathered them under “Replaced earlier words”. Pass 4 checked his Claude Code sessions through session search and added the 13 Dec vibe-code-prevention thread reply, the 15 Dec consultant-models message, and signing and review items; a final reread found nothing else new, so the passes stopped.

Not read: the channel memories (the read tool refuses channels), the round 1 change list, UI plan, feature review and round 2 plan Docs in full (their decisions are covered from his replies), the repo’s docs folder (no repo access in this run), and the full transcripts of his Claude Code sessions, which were read only through search. One reply of his may be missing: his answer on 14 Dec to whether the research panel should use OpenRouter’s Exa search add-on.

