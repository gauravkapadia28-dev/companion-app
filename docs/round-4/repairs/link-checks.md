## Shared Link decisions for both repositories

Implement only the local endpoint. Local ../link-v2.md and ../link-cases.md define wire spelling, limits, authentication and error precedence. Do not change the protocol, pins, signing, caller checks or trust a display name. These cases are the paired acceptance tests. Each side uses synthetic fixtures and a fake peer independently. Record expected and observed status, count and durable state after reopen.

| Case | Sequence | Required outcome |
|---|---|---|
| L01 | p1 g1 s7, then exact replay, then changed bytes under s7 | Apply once, replay without mutation, changed bytes INVALID. If first was PARTIAL with two sender omissions and one bad optional row, replay PARTIAL 3, overriding contradictory fixture wording. |
| L02 | Lose s7 result, edit or delete a middle shared message, tap Sync | No replay of removed text. Fresh ID and higher sequence. No edits means manual retry can reuse exact bytes within retention. No automatic launch. |
| L03 | Acknowledge s7, attempt oversized s8 before launch, return valid edit against s7 | TOO_LARGE leaves s7 usable. A launched unresolved transfer blocks new application with BUSY. Acknowledged s9 invalidates unsent s7 approvals even on unchanged display text. |
| L04 | Voice + memory checked, interest and relationship unchecked. Lose result after commit. Undo locally, Sync again, retry exact return in same grant | Only voice and memory crossed. Receipt reports UNCHANGED without replaying effects. With no receipt old base is STALE. New grant or person disables old retry. |
| L05 | Same name p2, restored p1 g2 with lower sequence, then retired g1 | Explicit new-person choice, explicit restore choice, retired grant rejected. Cancel preserves current state. Higher fresh grant for same person follows normal rules. |
| L06 | Valid padded UTF-8 exactly 16 MiB forward and 32 KiB return, then +1, multilingual 300 KiB history, lone surrogate, wrong signer, revoked grant | Limits inclusive. Reject oversized input before replacement, accept valid history, reject malformed return without substitution. No data exposure or writes on untrusted calls. |
| L07 | Field edit after Sync vs unrelated chat, one stale item among three, custom relationship label, append plus replace same topic | Field conflict rejects whole operation, chat alone does not. No conflicting kind change or duplicate topic. Never reset stage or Bond. |

Use original packet bytes for retry, never reconstruct from current UI. Unknown means missing, malformed or contradictory result. Never infer success from a later matching value. Persist before external launch. Kill and reopen at each persistence boundary. A completed transfer and its receipt must agree after restart. Changing grant, person or installation invalidates old authority. Previously copied data cannot be recalled by switching Allow off.
