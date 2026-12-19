# Companion · Round 4 | Give me someone I can get to know

**Product plan for the owner.** The decisions below are mine to review. The builder works from one numbered brief at a time. Everything required is in this repository. Baseline is 3a16204 plus the local Round 3 work. No implementation is included.

## What has to feel different

I should be able to start talking to Mira knowing only her name. If I spend twenty minutes creating her, I should notice those twenty minutes later, when she has to leave for a shift, when she understands a throwaway reference, or when her reaction surprises me in a way that fits. I shouldn't have to write a polished biography to get that.

### The first minute

Open to three genuine choices. Create someone, import a card, restore a backup. With a saved draft, lead with Continue. I choose Create, type Mira and see **Start chatting** and **Add details**. The first opens chat with the keyboard available. I can write before connecting a key. The second opens a short list of topics with examples of what each changes. There's no completion score. Mira's name in chat is always the way back.

### Ten minutes if I want them

I open **Their week**, choose Studying and select Architecture. Under “What takes up time?” I pick “Rebuilding models before reviews”. It stays checked. Under “How’s the course going?” I pick both “Loves the studio” and “Dreads critiques”. Under **Add another activity** I choose a café job. Saturday hours belong to the café. Her course still has its own context. I don't have to decide on an employer for the course, explain why she studies at her age or generate any prose.

On the same page I can read **“Architecture · studio projects · nervous about critiques”** and **“Café · Saturdays 8–2 · phone away”**. The summaries come from choices on the phone. Tapping either opens that activity. I leave Looks alone. I set her to short texts, add one example and return to chat. No assistant has filled in an appearance or family history behind my back.

### A week later

Friday I say “how did the review go?” Her context can distinguish a design critique from a work appraisal. She can ask which review if there is no supporting event. She mustn't invent a pass, examiner or date. Saturday at 10 she may take longer to notice me. **Get reply now** still works. If I ask about dinner, I don't want to hear her entire CV. A trait can change how she answers without being recited.

I remove the café job. The review shows the Saturday block and an old draft description, leaves college and my hand-written sleep times alone, and explains what will change. The next Saturday has no fictional shift. Old messages about the café still make sense as history. Undo restores the connection between the job and that block.

## Why this is the order

| Evidence from the working tree | Product decision | Builder brief |
|---|---|---|
| Welcome leads to a key. Resume can bypass welcome. Finishing launches life drafting. | Separate creating, recovering and starting a paid conversation. | [A1 · Entry](a1-entry.md) |
| The picker draws a new set without the chosen ID. More remembers only the previous page. Draft writes occur on every change. | Keep the tapped surface still, measure the interaction, separate layout from saving. | [A2 · Selection](a2-selection.md) |
| 270 work entries include 46 roles. Graduate study embeds teaching. Some “side” items are assets. | Describe separate activities, each with its own follow-up questions. | [A3 · Week](a3-week.md) and [exact content](week-content.md) |
| 2,246 authored options. Several groups allow only one of many compatible traits. | Change relevance and structure before adding more volume. | [A4 · Other eight catalogues](a4-details.md) |
| The single work seed and actual routine disagree. Some screens read prose only. | Make one interpretation of current facts and one source of availability. | [A5 · Life and facts](a5-life.md) |
| Selected traits can fail to reach a suggestion, a later edit or a specific moment. | Verify situations across the whole app. Keep working Round 3 features stable. | [A6 · Living with the result](a6-experience.md) |
| Today's share is a thin copy that can be refused for one long field. | Allow and Sync in this app. All return choices belong in the private app. | [A7 · Share](a7-send.md), [A8 · Apply](a8-apply.md) and [wire agreement](link-v2.md) |

The first internal milestone is a fresh install through a first message and a successful return to edit. The second is the two-activity week through real availability and edited history. The third is the full in-app journey with a simulated peer. Device pairing belongs to Codex's later review. No interim owner testing required.

## Why the details are divided this way

The visible wizard can be fixed without waiting on a new character system. The first milestone should already let a user enter a name, keep an unfinished message, leave setup and come back to the right screen. The next milestone has to demonstrate that the choices matter away from the editor. Adding options before those two foundations risks producing a nicer catalogue attached to the same disappointing experience.

### What an owner should be able to observe

| Moment | Good outcome | A shortcut that fails the experience |
|---|---|---|
| I tap a chip with the keyboard up. | I can see what changed, take it back and continue typing. | A count went up while the option disappeared. |
| I skip appearance. | I can describe Mira later. Chat can start now. | A completion badge keeps prompting, or she quietly gets an invented appearance. |
| I choose school teacher. | I see workplace, tasks and feelings about teaching. | The word school causes her to become a student. |
| Mira volunteers while looking for work. | Her week contains both activities without an assumed employer. | One answer creates a hidden weekday job. |
| I describe a quiet person who becomes playful with friends. | Those traits can express themselves differently with familiarity. | The editor calls the combination impossible or every message recites the traits. |
| I move an interview to Tuesday. | The follow-up follows the correction, including one written ahead. | The reply acknowledges Tuesday but a Monday notification still goes out. |
| I remove a remembered detail. | I can tell what was forgotten, what remains in chat and when the other copy last refreshed. | The app claims the detail vanished everywhere after one local edit. |

### Where to invest effort first

**First, preserve the escape routes.** A failed card read cannot be treated as a new install. A failed save cannot look like “no change”. A selected option must be removable in place even when the original search is gone. The editor and chat should retain the user's own words through every recoverable interruption.

**Then make detail useful.** Stable activity ownership comes before smart scheduling. A role answers what someone does. A block answers when they are busy. A feeling changes how they experience it. Treating any one as the other two is the most important design error to avoid. The local list should let people express conflicting feelings without accidentally programming a calendar. Existing profile depth should remain available behind short, useful entry points.

**Finally, let changes travel deliberately.** Correct the current fact once and make each consumer use it in the right form. A photo needs a visual description. A chat needs the relevant fact. A shared copy needs current context. A private return needs the exact approved changes. There is no single giant paragraph that serves all four.

### Implementation order and proof

| Work in this repo | Mistral prepares ahead | DeepSeek must demonstrate |
|---|---|---|
| A1 then A2 | Entry and recovery tables, current picker writers, conflict and race fixtures | A first conversation and a durable return to editing, offline where appropriate. |
| A3 then A4 | Role crosswalk, local content tables, legacy aliases, conflict classifications and interest coverage | A mixed week, all old meanings preserved, stable choices across the other eight catalogues. |
| A5a then A5b | Consumer trace, old versus new facts, concrete schedule examples | One current interpretation of Mira and matching time behaviour after change, restart and Undo. |
| A6 | Dated journey and interruption ledger | Observable outcomes across chat, memory, outreach, life, pictures, settings and recovery. |
| A7 then A8 | Forward source map, legal return fields, status cases and conditional Undo fixtures | Exact local conformance to the [decision tables](link-cases.md), including loss of acknowledgement. |

Keep changes locally reversible. Preserve legacy reads before switching writers. An older reader unable to understand new data must never become the planned recovery strategy. During development use synthetic copies for migrations and failure testing. Record a way to restore the previous state without erasing the user's working tree. A version bump, signing change, production rollout or invitation to test an interim build is outside this work.

**Handoffs** · [Mistral 5 Nano](mistral-prompt.md) prepares nine small implementation worksheets plus designated data appendices. [DeepSeek V4.1 Flash](deepseek-prompt.md) takes one brief and its matching worksheet at a time. This overview is for the owner. Neither builder needs the intent archive, old reviews or a sibling checkout.
