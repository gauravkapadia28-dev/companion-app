Approved suggestion 4: per-field history in the studio. Every accepted change is already a ChangeSet (Evolution.history(),
kind "change") with `cardBefore` (the card JSON before it) and `at`. Show the last few earlier values of a field under it
("was: ..., 3 Dec") with a one-tap "Use this" to put an old value back into the form. No model calls, no new storage.
No behaviour/ change (so no version bump).

CORE
1. Evolution.kt: `data class FieldValue(val value: String, val at: Long, val source: String)` (source = the ChangeSet source:
   studio, shaping, evolution) and
   `fun fieldHistory(field: String, current: CharacterCard = engine.character(), limit: Int = 3): List<FieldValue>`:
   - walk history() (already newest first), skip undone ChangeSets and ones with null cardBefore;
   - read the field from cardBefore with the same JSON helpers used by diffLines/cardJson (fieldOf works on a CharacterCard;
     decode cardBefore with lenientJson to a CharacterCard and use fieldOf, which covers the editable string fields; for a
     field fieldOf doesn't know return empty);
   - keep a value only if it is not blank, differs (trimmed) from current's value and from every value already kept
     (dedupe, case-sensitive after trim); `at` = that ChangeSet's at (the time it stopped being the value);
   - take(limit).
   - `fun fieldHistoryAll(current: CharacterCard = engine.character(), limit: Int = 3): Map<String, List<FieldValue>>` for
     all editableFields in one pass over history (decode each cardBefore once), omitting empty lists. The studio calls this
     once, not once per field.
2. Tests in core/src/test/kotlin/com/companionapp/core/FieldHistoryTest.kt (see EvolutionTest for engine setup):
   - two studio edits of personality (recordStudioEdit) -> history lists the two older values newest first with times.
   - an undone change is skipped; a value equal to the current one is skipped; duplicates collapse; limit respected.
   - fieldHistoryAll agrees with fieldHistory for two fields and omits untouched fields.
   - deleting the character's history (the existing wipe path that removes "change" records, Data.wipe LIFE) leaves no
     history.

APP app/src/main/java/com/companionapp/ui/StudioScreen.kt (+ Common.kt if a shared composable fits better)
   - In StudioScreen, `val history = remember { app.engine.evolution.fieldHistoryAll() }` (computed once on open; recompute
     after Save is not needed because Save leaves the screen).
   - A small `@Composable fun FieldHistory(values: List<FieldValue>, onUse: (String) -> Unit)` shown directly under a Field
     when values is not empty: a collapsed TextButton "Earlier versions (n)" (n in words for 1-3 is fine as a digit here, it is
     UI text) that expands to rows: the value (maxLines 2, ellipsis), then "was until 3 Dec · studio" in bodySmall
     (date with DateTimeFormatter "d MMM", Locale.getDefault(), from the clock's zone via java.time.Instant/ZoneId.systemDefault),
     and a TextButton "Use this" that calls onUse(value).
   - Add it under these Fields: Name, Age, Pronouns, What they are to you, City, Work, Personality, Values, Interests,
     Life so far, Home, Family, Friends - keyed by the card field name ("name", "age", "pronouns", "relationship", "city",
     "work", "personality", "values", "interests", "biography", "home", "family", "friends"), each onUse doing the same
     c = c.copy(field = it) its Field does. Restoring only changes the form; Save still goes through the knock-on check.
   - Imports: com.companionapp.core.FieldValue, java.time.*, java.time.format.DateTimeFormatter, java.util.Locale as needed.
