# Data inventory

Every record the app keeps, and where it goes. `DataInventoryTest` reads this table: it fails when the code stores a name that isn't here, when a name here is no longer stored, and when **Delete** doesn't match what each button does.

`kv/` is a setting-like value, `rec/` a JSON record, `table/` a database table and `file/` something outside the database. `*` stands for an ID or date. In **Delete**, *chat*, *memory*, *life* and *costs* are the four buttons in Your data; *everything only* means just **Delete everything**, which also removes all the others. *Partly* is explained in the row and has a test of its own.

| Record | Backup | Card export | Chat export | Delete | Companion 2 |
| --- | --- | --- | --- | --- | --- |
| Messages: `table/messages` | yes, including deleted and original wording | no | yes, what is visible: words, photo and picture captions | chat | yes, visible text only |
| Chat episodes used to recall the conversation: `table/conversation_episodes` | yes | no | no | chat | no |
| Links sent in the chat: `table/shared_urls` | yes | no | no | chat | no |
| What a reply was built from: `table/exchange_provenance` | yes | no | no | chat, memory | no |
| Tags on indexed items: `table/item_tags` | yes | no | no | partly (chat removes msg/episode; memory removes memory/summary; derived rebuildable) | no |
| People and things on indexed items: `table/item_entities` | yes | no | no | partly (chat removes msg/episode; memory removes memory/summary; derived rebuildable) | no |
| Dates on indexed items: `table/item_temporal` | yes | no | no | partly (chat removes msg/episode; memory removes memory/summary; derived rebuildable) | no |
| Bond changes: `table/bond_events` | yes | no | no | life | no |
| Search index state: `table/index_state` | yes | no | no | everything only | no |
| Reactions and which message a reply answers: `rec/reaction` `rec/msg_reply` | yes | no | no | chat | no |
| Photo links and what a photo or link showed: `kv/image.path.*` `kv/image.desc.*` `kv/link.desc.*` `rec/preview` | yes | no | no | chat | no |
| Photo and picture files: `file/images` | yes | no | no | chat except Their pictures | no |
| Picture takes in the chat: `kv/picture_takes.*` `kv/picture_kept.*` `kv/picture_unsaved.*` | yes | no | no | chat | no |
| Reply under way: `kv/exchange.due` `kv/exchange.last_answered` `kv/exchange.held` `kv/exchange.force` `kv/exchange.force_turn` `kv/exchange.pending_turn` `kv/exchange.reaction_cue` `kv/exchange.delete_pending` `kv/exchange.retry_up_to` `kv/exchange.retry_note` `kv/exchange.retry_draft` `kv/exchange.stances` `kv/image.request` `kv/image.ask_pending` | yes; after a restore it waits for review | no | no | chat | no |
| Why they said this: `kv/exchange.decision.*` | yes | no | no | chat | no |
| What was recalled for a reply: `kv/recall.*` | yes | no | no | chat, memory | no |
| Why they texted first: `kv/opening.why.*` | yes | no | no | chat, life | no |
| Your edits to their messages: `kv/voice.message_edit.*` | yes | no | no | chat | no |
| Unsent message and place in the chat: `kv/chat.unsent_draft` `kv/chat.unsent_draft_rest` `kv/chat.unsent_reply` `kv/chat.unsent_photo` | yes | no | no | everything only | no |
| Chat screen marks: `kv/chat.dot_seen` `kv/chat.read_tracked_since` `kv/chat.way_back_seen` | yes | no | no | everything only | no |
| Style preferences from feedback: `kv/voice.retry_notes` `kv/voice.scoped_notes` `kv/voice.note_id` | yes | no | no | everything only | no |
| Memories: `table/memories` | yes | no | no | memory | yes, without anything forgotten |
| Daily, weekly and monthly accounts: `table/summaries` | yes | no | no | memory | no |
| Memories forgotten on purpose: `table/tombstones` | yes; newer ones survive an older backup | no | no | everything only | no, only obeyed |
| Forgotten details and corrected mistakes: `kv/memory.exclusion.*` `kv/memory.wrong_claim.*` `kv/memory.next_exclusion` `kv/memory.exclusions_revision` | yes; newer ones survive an older backup | no | no | everything only | no, only obeyed |
| What a memory used to be: `kv/memory.past.*` | yes | no | no | memory | no |
| Unfinished edit to a memory: `kv/memory.edit_draft.*` | yes | no | no | memory | no |
| Learning progress: `kv/memory.capture_now` `kv/memory.capture_wait` `kv/memory.capture_window.*` `kv/memory.recapture_message.*` `kv/memory.pending_recapture.*` `kv/memory.rebuild_summary.*` `kv/memory.nightly_wait` `kv/memory.last_error` `kv/memory.last_nightly` | yes | no | no | memory | no |
| Where learning starts: `kv/memory.captured_through` `kv/memory.curated_at` `kv/memory.nightly_done` `kv/memory.starts_at` | yes | no | no | partly: moved on by memory, so the old chat isn't learned again | no |
| Things to follow up: `rec/loop` | yes | no | no | partly: memory for those from the chat with no reminder still to come, life for those from storylines | no |
| Follow-ups from before Things to follow up: `rec/thread` | yes | no | no | memory, life | no |
| Reminders: `rec/reminder` | yes; after a restore they are checked before they send | no | no | partly: chat clears finished ones; memory and life those whose plan has gone | no |
| Follow-up bookkeeping: `kv/loops.next_id` `kv/loops.migrated` `kv/reminders.next_id` | yes | no | no | everything only | no |
| Which storylines were followed: `kv/loops.stories` | yes | no | no | life | no |
| Reminder offered in the last reply: `kv/reminder.offered` | yes | no | no | chat | no |
| Character: `kv/character` | yes | yes, except what deleted details said | the two names | everything only | name and allowed fields, without anything forgotten; not custom fields, homes, bond history, nicknames or separate interests |
| Earlier card and notes about reading it: `kv/character.before_v2` `kv/character.unreadable_notice` `kv/data.version` `kv/profile.replies_switch_removed` | yes | no | no | everything only | no |
| ID counters: `kv/profile.next_field` `kv/profile.next_entry` `kv/detail.next_id` `kv/homes.last_number` `kv/bond.next_id` `kv/interests.next` `kv/week.last_activity_number` `kv/week.last_side_number` `kv/usnote.next_id` `kv/life.next_id` `kv/life.last_block_number` `kv/shaping.next_id` | yes | no, the card's own IDs are reserved on import | no | everything only | no |
| Links from activities to hours: `kv/week.routine_links` | yes | no | no | partly: life removes the links and keeps each activity's choice | no |
| Kept conflicts and what tags set: `kv/draft.kept_conflicts` `kv/draft.tag_ledger` | yes | no | no | life | no |
| Unfinished edits, creation and suggestions: `kv/draft.who_are.*` `kv/draft.picker_nav.*` `kv/firstrun.state` `kv/helper.review.*` | yes | no | no | everything only | no |
| Routine: `rec/routine` | yes | no | no | life | yes, hours, places and who with |
| One-off changes and day plans: `rec/occurrence` `rec/plan` `rec/events` `rec/state` | yes | no | no | life | no |
| People: `rec/cast` | yes | no | no | life | name, relation and traits |
| Joined and separated people: `rec/person_join` `rec/person_apart` `rec/person_link` | yes | no | no | life | no |
| Storylines, places, diary and illness: `rec/story` `rec/place` `rec/diary` `rec/illness` `rec/life.illness_drawn` | yes | no | no | life | no |
| Weather, climate and festivals: `rec/weather` `rec/climate` `rec/festivals` | yes | no | no | life | no |
| Their past: `rec/shaping_event` | yes | no | no | life | yes, what shows now |
| About us notes: `rec/us_note` | yes | no | no | life | yes, both ways |
| Shared history: `rec/shared` | yes | no | no | life | no |
| History, suggestions to review and described changes: `rec/change` `rec/proposal` `rec/shaping` | yes | no | no | life | no |
| Life bookkeeping: `kv/life.nightly_done` `kv/life.nightly_retry_at` `kv/life.drafted` `kv/life.last_nightly` `kv/life.routine_sleep_translated` `kv/life.zone` `kv/life.illness_draws_migrated` `kv/life.last_continuity` `kv/evolution.last` `kv/evolution.last_consistency` `kv/evolution.last_review` `kv/evolution.shared_done` `kv/evolution.shared_used.*` `kv/shaping.seeded` | yes | no | no | life | no |
| What they found: `rec/find` `kv/scout.count.*` `kv/scout.festivals_checked` `kv/scout.last` `kv/scout.last_run` | yes | no | no | life | no |
| Texting first: `rec/outreach.rare_day` `kv/outreach.last` `kv/outreach.last_plan` `kv/outreach.planned` `kv/outreach.planned_at` `kv/outreach.toggle_version` | yes | no | no | life | no |
| First messages planned or sent: `rec/opening` | yes | no | no | partly: life for all, memory for those not sent yet | no |
| Their pictures: `rec/companion_image` `kv/companionimage.next_id` `kv/companionimage.pick` `kv/companionimage.cycle` `kv/companionimage.seed` | yes | no | no | everything only | no |
| Picture price stop, prices and daily counts: `kv/image.stop` `kv/image.price.*` `kv/image.sent.*` `kv/image.asked.*` | yes | no | no | everything only | no |
| Cost log: `table/cost_log` `kv/spend.held.*` | yes | no | no | costs | no |
| Cost counter: `kv/spend.next_id` | yes | no | no | everything only | no |
| Settings: `kv/settings` | yes | no | no | everything only | no |
| Models: `kv/pool.state.*` `kv/pool.last_check` `kv/pool.turn.*` `kv/router.cycle.*` `kv/router.no_private.*` `kv/router.over_price.*` `kv/router.reasoning_mandatory.*` `kv/roles.chat_version` | yes | no | no | everything only | no |
| Behaviour releases: `kv/behaviour.sync` `rec/behaviour_release` | yes | no | no | everything only | no |
| Test conversations: `rec/replay` | yes | no | no | everything only | no |
| Trial weeks, written from their life and memory: `rec/sim` | yes | no | no | memory, life | no |
| Setup and backup dates: `kv/setup.phone_done` `kv/setup.phone_not_now` `kv/data.last_backup` `kv/share.last_sent` | yes | no | no | everything only | no |
| Background permission and pending review: `kv/install.background_optin` `kv/startup.review_pending` `kv/readiness.store_generation` | yes, but never carries permission: cleared after a restore | no | no | everything only | no |
| Sharing permission and transfers: `kv/companionlink.grant` `kv/companionlink.attempt` `kv/companionlink.base` `kv/companionlink.result` `kv/companionlink.receipt.*` | yes, but never carries permission: cleared after a restore | no | no | everything only | only the IDs a transfer needs |
| Sharing identity and versions: `kv/companionlink.person` `kv/companionlink.seq.*` `kv/companionlink.edit` `kv/companionlink.fieldver.*` `kv/companionlink.memver.*` | yes | no | no | everything only | only the IDs a transfer needs |
| Service keys and which does what: `file/vault` | no, they stay on this phone | no | no | everything only | no |
| Transfer being sent: `file/link-stage` | no | no | no | everything only | it is the transfer |
| Restore bookkeeping: `file/restore` `file/install-generation` | no | no | no | everything only | no |

## What this doesn't promise

- A deleted message leaves the chat, exports and sharing at once, but its row stays in the database and so in later backups until **Delete the chat**.
- A photo can't be deleted by itself yet. It goes with **Delete the chat**.
- Card export is a file the user makes for themselves, so it holds their own words about the character in full, including a Bio sentence about something they've asked to have forgotten.
- A backup file is not encrypted.
- If a restore was cut off and another backup is used instead, forgotten details written down before the first restore still carry over. If none were, the confirmation says the backup may bring them back.
- Restoring brings back a memory that was edited or a message that was deleted since the backup. Only what was forgotten on purpose or marked as wrong is held back.
