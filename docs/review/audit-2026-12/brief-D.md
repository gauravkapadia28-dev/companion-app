INTENT (from the owner; one PR; core logic with unit tests, plus the chat UI):
Let the user edit and delete messages, both their own and the companion's.

1. Data. Add to Message: `editedAt: Long? = null`, `originalText: String? = null` (set on the first edit only, never overwritten),
   and `deletedAt: Long? = null` (soft delete). Migrate SqliteStore with new nullable columns and keep backup/restore working.
   Add Store methods editMessage(id, newText, at) and deleteMessage(id, at) (soft). Recent-message and prompt queries skip deleted ones.
2. History. The edited text IS what was said from then on. Every prompt, recall, summary input, decision record, reply-to quote and
   memory capture uses the edited text. A deleted message disappears from all of them.
3. Memory follow-up. After an edit or delete, re-check memories captured from that message's capture window. Mark them for
   re-capture on the next capture pass, or drop them if the message was deleted and nothing else supports them. Never touch memories
   the user wrote or edited themselves. Open loops whose source message is deleted close quietly; on edit they are re-read lazily.
4. Learning from edits (companion messages only). An edit counts as style feedback, stronger than "Not like them": store the
   before/after pair where the existing marks feed voice learning. Add an "Edits teach its style" setting with Off / Light / Normal /
   Strong (default Normal). It scales the weight against a mark, and Off means no learning. Keep it in UserSettings and Settings UI.
5. UI (ChatScreen long-press sheet). Add Edit (a text field, prefilled) and Delete (with confirmation) to every text message, plus an
   "edited" tag under edited bubbles. Tapping the tag shows the original, with "Restore original". Deleting reactions and notices is
   out of scope. Crisis messages cannot be edited or deleted, because the safety record must stay intact.
6. No new model calls. Zero-retention routing is unchanged.
