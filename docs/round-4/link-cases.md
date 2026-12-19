# Companion Link 2.0 · shared decision tables

These rules complete [the wire shapes](link-v2.md). The example IDs s7 and r1 refer to those two samples. The tables change no field names. Both builders implement only their own endpoint. Tests use synthetic data. Begin each numbered scenario from isolated state unless a preceding operation is explicitly named.

## L1 · Agree on validation before integration

**Order matters.** Authenticate the caller of the exact component before reading content. Return no personal details to a caller that fails trust. For a trusted caller verify direction, local access and readiness, then byte ceiling, strict JSON, structure, identity and replay. For a new transaction verify current sequence, per-field eligibility and any operation-specific preconditions. Recheck mutable gates inside the final commit. No confirmation, file read, model call or network request in the write transaction.

| Condition | Decision |
|---|---|
| Missing peer component | Sender shows Update or Install. No fallback to a generic share target. |
| Wrong signer or calling package, inconsistent available UID | Reject before parsing. Sender shows incompatible installation. No identity or data returned. |
| Disabled or retired return grant | OFF even for retry. An already stored receipt cannot reopen permission. |
| Forward gate closes before read or before durable activation | LOCKED. Keep the prior active revision. No implicit unlock. |
| Another installation, restore or link operation owns the writer | BUSY. Do not buffer an operation for later automatic action. |
| Truncated input or invalid shape | INVALID if failure confirmed before commit. Interrupted transport with no valid result is unknown delivery at sender. |
| Unsupported major version | UNSUPPORTED. An unknown optional property on a valid v2 forward packet is different. |
| Storage write or verification fails before commit | STORAGE. If the commit may have happened, consult the receipt before declaring failure. |

Count the root object as depth one. Reject a thirteenth nested container. Reject duplicate member names after unescaping, even inside ignored objects. Do this before conversion to a map can erase a duplicate. Do not coerce strings to integers, accept fractional numbers or turn JSON null into a string. Decode UTF-8 strictly. No byte order mark. All wire names are case-sensitive. A string limit on a return applies to the decoded text, including internal whitespace. An outer byte limit applies to the serialized bytes including escaping and trailing whitespace. Leading or trailing whitespace on an already approved text value is INVALID. The sender trims before showing the final value, then transmits exactly what was approved.

**Forward input matrix**

- The named envelope keys are mandatory, including empty maps and arrays. Require a nonblank name and positive sequence. Optional traits are omitted or strings. A recognized field of the wrong type or malformed current fact invalidates the profile. Never replace an authoritatively supplied profile with half its facts.
- A fact requires id, field and nonblank text. Unknown field names are inert and unsupported future facts must not appear in model context. Ignore unknown edit capabilities completely. A malformed recognized edit token invalidates the envelope. No token ever gets synthesized from a display label.
- A memory requires id, text and at. A message additionally needs role user or companion. A damaged optional history row, including a missing ID, invalid timestamp, blank text or unknown role, is skipped once. Count each rejected row once even if it has three defects. Duplicate valid IDs within one collection make replacement ambiguous and invalidate the whole packet. The same ID in two different collections is legal.
- moreMemories and moreMessages count eligible records excluded by the sender, not private or filtered records. Return PARTIAL when the sum of sender omissions and receiver skips is positive. The result count must fit a positive Android Int. Reject a bogus count that overflows. PARTIAL takes precedence over UNCHANGED. A metadata-only advance with no omissions is UNCHANGED. Only current visible shared data counts for equality. Transfer, time, sequence, grant and token rotation alone are metadata. Invalidate pending approvals on any new base, even when content is equal.

## L2 · Forward sequence and loss of result

A sender keeps one outstanding forward attempt per person. An exact retry means the same serialized bytes and transfer ID, with fresh short-lived access. Do not rebuild the body with a different timestamp or property order. A changed source, vanished staging data or expired attempt requires a new full snapshot with a larger sequence and new transfer ID. An assigned sequence is never reused, even after cancellation. The receiver tracks the current transfer, byte fingerprint, outcome and highest accepted sequence with the installed copy.

| Scenario | Receiver response and both end states |
|---|---|
| F01 Empty, receive s7 | APPLIED. Only after the result does the sender mark base 7 acknowledged. |
| F02 Same s7 before any newer base | UNCHANGED. If the original was PARTIAL replay its count and status. No second activation or private data changes. |
| F03 Existing transfer ID with different bytes | INVALID. Preserve current copy. |
| F04 Fresh ID, same grant, same or lower sequence | STALE. A late s7 after a successful s8 never makes 7 current. |
| F05 s8 identical user-facing facts, rotated tokens | UNCHANGED. Both now use 8. Previously checked proposals require a fresh review. |
| F06 Same person, new grant, sequence below current | Require explicit restored-version confirmation on the private side. Decline yields STALE. Accept installs new baseline and retires old grant. |
| F07 Different person, same name | Require Use as a new person. Cancel yields WRONG_PERSON. Never rebind the prior person's variants by label. |
| F08 Receiver committed s7, result missing | Sender displays unconfirmed. Return referencing 7 is BUSY while unresolved. Exact retry resolves F02. A new acknowledged snapshot also resolves uncertainty. |
| F09 Revocation during transfer | Close further access, ignore late results for the revoked grant. If bytes already committed explain that the remote copy remains. Never claim to recall delivered data. |
| F10 New snapshot omits one deleted memory and skips a malformed message | The deleted memory and skipped message are both absent from active retrieval. Only the malformed row adds to omissions. No merge with the previous history. |

An exact retry compares original bytes, while UNCHANGED on a new sequence compares accepted content. Never use the timestamp as either test. Verify receipts under the current identity, grant and direction. A previous person’s receipt cannot authorize an operation for a new one.

## L3 · Atomic return and lost acknowledgement

Each newly approved packet is a single operation. Match a receipt by person, grant, direction and transfer ID, then compare its exact bytes by fingerprint. Check existing receipts before freshness of the referenced base or fields. A valid old receipt confirms historical application, not that the approved value remains current. Unknown is not an instruction to resend.

| Scenario from acknowledged s7 | Decision and evidence |
|---|---|
| R01 First r1 | APPLIED. One character change, one memory, one relationship note, one history entry, one receipt. |
| R02 Lost result, exact retry, same grant | UNCHANGED. Show “Already received”. No further edits, charges, notifications or generated work. |
| R03 Same ID, even a single value changed | INVALID. Never patch an earlier approval. |
| R04 Voice changed locally before first r1 | STALE. Zero inserts including memory. Keep the private draft for review. |
| R05 Only an unrelated chat arrived | APPLIED. No field or base changed. |
| R06 New s8 acknowledged before first r1 | STALE. Checking the original packet again does not refresh its base. |
| R07 Successful r1, then local Undo or s8, then exact retry | UNCHANGED if grant still valid. Never redo the edit. Show historical receipt separately from current facts. |
| R08 Error after memory insert and before note | STORAGE after rollback. All values and row counts match preflight. An exact manual retry may succeed once. |
| R09 A return with both forms of relationship, a rating, repeated topic, empty array alone or unknown key | INVALID. A memory alone with an empty changes array is valid. |
| R10 Wrong person, disabled link, no current base | WRONG_PERSON for a mismatched person with active link. OFF when disabled. STALE for missing acknowledged base with no unresolved attempt. |

After uncertain return, a newer Sync does not prove receipt from matching prose. Keep an encrypted record of the unresolved operation while the same grant remains valid. A user may retry those exact bytes. If already accepted R07 applies, otherwise R06 prevents new application. Never generate a new transfer ID automatically for the same uncertain submission. Discarding an unresolved packet explains that it may already have been applied. No approval survives a changed proposal.

### Exact approval subset fixture

Use a fresh variant of s7 for the checkbox matrix, separate from R01–R10. Replace its interests edit capability with add_interests set to e4 and keep voiceNotes e1 and relationshipKind e3. Keep the shared “Ceramics” text. Reset both peers to this acknowledged baseline for every row. Use a different transfer per combination. The following literal fixture values define the four independent bits, in order.

| Bit | Approved value in the narrow return | Exclusion when clear |
|---|---|---|
| A | voiceNotes with token e1 and value “Brief texts, dry humour” | No voice change or original note. |
| B | add_interests with token e4 and value “Collects concert tickets” | No interest change or baseline interest text. |
| M | memory from r1 | No memory key. |
| R | relationship note from r1 | No relationship key. |

Changes appear in A then B order when present. Keep an empty changes array for an optional-only delivery. Test 0000 as no activity launch and no packet. 1010 contains voice plus memory, one field in changes and two items shown. 1111 contains two changes and both optional keys. For the alternate-kind run replace the R note with kind partner and token e3. Do not send both. These fixtures exercise the exact same protocol as the base examples.

## L4 · Compact fixture recipes

Use the sample JSON as literal seed files in local tests. Make one mutation per case. Retain the original byte array for resends. For exact byte boundaries pad a valid object after its closing brace with ASCII spaces to 16,777,216 or 32,768 UTF-8 bytes. One extra space must fail as TOO_LARGE. Also test small JSON carrying 140 supplementary-plane emoji in a memory, then add one ASCII character. That gives 280 and 281 UTF-16 units despite visually fewer glyphs. Check composed and decomposed accents, right-to-left text and quote escaping without silently normalizing approved values.

Include identity matches, omitted optional keys versus explicit null, duplicate escaped property names, malformed UTF-8 on the forward stream, more than one bad row and newly added ignorable forward metadata. Both local suites must agree on status, omitted count and whether a receipt and visible state were committed. Never compare payloads by pasting private content into logs.
