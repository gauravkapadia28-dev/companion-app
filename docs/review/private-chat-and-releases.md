# The old private-chat module and past releases

Read-only review, 27 December 2026, by an AI reviewer. Nothing here was run on a phone, and the Companion 2 repo was not opened. Items 1 to 10 describe build 98; check whether they still hold in Companion 2.

## In this app today

The module left this app on 16 December. No code of it is live, and the start-up clean-up covers everything the review found build 98 creating (its folder, keys, vault entries and signal row). What remains is the link that sends a copy of the companion to Companion 2. Its caller, signature, size, revocation and replay checks showed no concrete defect. Four faults were found; card 8.1 in [PLAN.md](../PLAN.md) fixes them:

1. A forgotten detail that is also in the profile is still sent.
2. After forgetting a whole memory, every share is reported as incomplete.
3. Importing a different character with the same name keeps the old permission.
4. A relationship kind sent back can leave the old label in place.

## To check in Companion 2

1. **No age check on the character.** The shared copy dropped the age and the gate asked only about the user. Block anyone under 18, and any character whose age is missing.
2. No handling of a crisis or distress.
3. The spending cap could be passed when a call's cost was unknown.
4. Leaving during a call, or an answer that couldn't be read, lost the cost.
5. Deleting a variant erased its month of spending.
6. Storage that couldn't be decrypted was treated as empty and then overwritten.
7. One tap unlocked it for 30 days, with no device lock and no screenshot protection.
8. The prompt said nothing was shared or logged, but no retention limit was requested. Edited prompts were saved unencrypted.
9. The persona placeholder put a whole block where a name belonged.
10. The model ID may be malformed.

## Past releases

- 160 releases, builds 2 to 197, all published by the build workflow. Builds 2 to 13 predate the current signing key.
- Builds 92, 94, 95, 96, 97 and 98 were tagged from code that contains the old module.
- Seven files (builds 2, 9, 60, 102, 130, 149 and 197) were opened and searched for the personal details and for common API key formats. None were found. None of those seven is one of the six module builds, and the other 153 were not opened.
- Published files can't be repaired in place. The fix is a new release from current code, which waits for the owner's yes.
