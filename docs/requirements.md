# What the app must do

The owner's requirements, in plain statements. Where this and an older plan differ, this wins. [PLAN.md](PLAN.md) says what is being built now, and the [PRD](round-5/prd.md) describes each screen.

## What it is

- An emulation of talking over the phone with a close friend, confidant or partner. It doesn't replace people and never claims to be human.
- The realism is in the companion's behaviour, not in world events. The user steers the experience. Tuning for engagement is not a goal.
- Depth is wanted. Thoroughness matters more than speed, but don't over-engineer: not every answer needs its own setting, question or processing step.

## Conversation

- Text, reactions, read receipts (on by default, can be turned off), links and pictures. No voice notes, calls, voice input, group chats, or talking to anyone but the companion.
- Replies vary with the companion's habits and schedule. They needn't land hours later. **Get Reply** skips the timing and stays available.
- Reply to one message by swipe or long press; the companion can too, when it fits. Any single emoji works as a reaction. Not every reaction gets a reply.
- Long press offers Retry with an optional comment. It works on any reply, continues from there, and answers straight away.
- The chat scrolls to new messages unless the user has scrolled well above.
- Typos are allowed, bearing in mind that phones correct most of them.
- Forgetting and asking again is fine, more often for small things.

## The companion's life

- It runs in real time: job, home, family, friends, city, routine. Same time zone and city as the user by default; the city can change, for any length of time.
- A small cast that can grow. No quota of big events. Big changes wait for the user's yes. A breakup or move of its own is off by default.
- Past events can shape behaviour: what happened, who was involved, how it was processed and how often it shows.
- Things to follow up are kept for both the user and the companion.
- It looks things up now and then from its interests. No logic about why they don't meet. No free non-commercial services; guess the weather from month and city.
- Friction exists, starts from a real cause, and has limits the user can edit, as is how fast closeness grows. The check for guilt-tripping is an editable setting.

## Creating and editing

- Almost every field is optional. People can use their own words, add their own fields and go as deep as they like, in any order. Each screen starts small, with Skip.
- Suggestions build on whatever has been filled in so far. Relevance matters more than the number of options. Near-duplicates are a fault. No small pick limits: let people add as many as they like, and let opposites coexist when they make sense.
- Don't ask for the same thing twice. Include students. Offer positive answers too, for instance under stress.
- The Bio takes up to 2,000 words, the relationship 50, and how they met 100.
- The helper can fill or fix any part, organise long text without losing the original, and suggest ideas for any field.
- Editing the past lists what else it affects, for the user to confirm. A tag that clashes with a real setting offers to change the setting.
- The first screen offers keys for OpenRouter, DeepSeek and Refuseless, plus import and restore. The user chooses which service does chat and which does help.
- It must respond quickly, from the first tap, even with an empty profile.
- Keep: chat as home, their name opens their page, quick choices save at once with Undo, writing screens have Save, Developer last in Settings.

## Memory and context

- Judge what is relevant for each reply instead of sending everything. Track both topic and elapsed time. Older material stays dated and findable.
- Decisions come from fixed rules, helped by small decision models. A decision model without zero retention may see profile items.

## Pictures

- Up to ten stored pictures, one of them the profile picture.
- The companion can send pictures of its day, usually two to four a day, more if asked. Each offers two takes of the same picture, one per model, based on its description.
- Picture prompts are cleaned and limited. Above $0.05 a picture, stop and warn.

## Services, privacy and cost

- Everything lives on the phone, with backup and export. People bring their own keys.
- Zero retention first. Others are a last resort, except where a picture or decision model is allowed above.
- Rotate through models around DeepSeek Flash's quality and off-peak price, or better. The list of models checks itself.
- Background work must use paid calls sparingly.
- Behaviour files can sync from GitHub. A separate update server is built but unused.

## Companion 2

- A separate app by the same owner. It receives a copy of the companion when the user taps Send, and may send approved changes back. A new name means a new companion.
- Private-chat settings belong there. Its builder doesn't change this repo.

## How work is done

- Merging and pushing are approved. Releases, behaviour versions and signing wait for the owner's yes.
- Fix findings together after an audit. The owner tries the app once a whole stage is finished.
- Not now: the Play Store, billing, selling, inactive companions.
- Keep the owner's name, addresses, quoted messages, PC user name and device identifiers out of the repo.
