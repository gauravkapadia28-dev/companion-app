Item 6, approved: the studio redesign. Three parts, one PR.
 (1) One shared review screen: every way of changing who they are (typing in the form + Save, a field's Suggest picked into
     the form + Save, the "Change something" shaping chat) ends in the same draft review: each changed field shown before and
     after with the changed words marked, and per field Accept / Edit / Skip; then the knock-on effects as today; then Apply,
     one change with one undo (A11).
 (2) The AI can't rewrite text it wasn't asked to touch: a code guard on every AI proposal.
 (3) AI proposals stay small: one idea, at most a few fields, enforced in code.

CORE (Evolution.kt unless stated)
1. New core/src/main/kotlin/com/companionapp/core/EditGuard.kt:
   - `object TextDiff { fun words(a: String, b: String): List<Pair<Char, String>> }` word-level diff (LCS over
     whitespace-split tokens, keeping punctuation attached), ops '=' same, '-' removed, '+' added. Pure, tested.
   - `object EditGuard`:
     - `fun sentences(s: String): List<String>` split on . ! ? and newlines, keeping the delimiter; trims.
     - `fun keepUntouched(old: String, new: String, request: String): String`: for long-text fields. Align old and new
       sentences (LCS on normalised sentences). An old sentence the proposal changed or dropped is only allowed to change if
       it shares a content word (Words.tokens, length > 3, not in Evolution's GENERIC list) with the request, or with the
       added text that replaces it when the request is about that sentence's subject; otherwise the old sentence is put back
       in its place unchanged. New sentences the proposal adds are kept. If old is blank, return new. Returns the merged
       text.
     - `fun guard(before: Map<String,String>, edits: Map<String,String>, request: String, longFields: Set<String>,
       maxFields: Int): Pair<Map<String,String>, List<String>>` - applies keepUntouched to every long field; drops edits
       that end up equal to the old value; if more than maxFields remain, keeps the maxFields whose field name or old value
       shares the most content words with the request (ties: the order the model gave). Returns kept edits and plain-words
       notes for what it held back ("Left Family as it was: the request wasn't about it.").
   - Long fields: personality, values, interests, biography, home, family, friends, work, tags.
2. EvolutionConfig: `val maxFieldsPerProposal: Int = 3` and behaviour/settings/evolution.json gets "maxFieldsPerProposal": 3.
3. ShapingDraft gets `val before: Map<String, String> = emptyMap()` (old value per edited field, captured when the draft is
   made), `val skipped: Set<String> = emptySet()` and `val notes: List<String> = emptyList()` (guard notes).
   - shape(request): after parsing edits, run EditGuard.guard(before = old values of those fields, edits, request,
     longFields, cfg().maxFieldsPerProposal); use the kept edits for impact() and the draft; store before + notes.
   - draftFromEdits(edits, request): direct edits are the user's own words: NO guard (the user typed them), but capture
     `before`. CHANGE: never auto-apply any more; always save and return the open draft so the studio shows the review
     (callers that relied on null-when-applied: update them; the studio navigates to the review when a draft comes back).
   - New `fun setFieldDecision(draftId: String, field: String, accept: Boolean)` (adds to / removes from skipped) and
     `fun editDraftField(draftId: String, field: String, value: String)` (replaces that edit's value, unskips it, and
     recomputes effects with impact-free code path `affected(...)` if the existing code allows, otherwise leave effects as
     they are and mark that they may be stale is NOT needed - just recompute via the same code draftFromEdits uses for
     effects).
   - applyDraft: apply only edits not in skipped; if all are skipped, mark the draft dropped and return null. Knock-on
     effects of skipped fields are not required to be confirmed (filter effects to those caused by kept fields if effects
     record their field; if they don't, keep current behaviour).
4. behaviour/prompts/shaping_system.txt: add rules: "One idea per proposal: change only the fields this one request is about,
   at most three." and "Inside a long field, keep every sentence the request isn't about exactly as it is." behaviour/VERSION
   +1; shift hard-coded behaviour versions in FinishTest.kt and UpdateServerTest.kt by exactly one (only if not already bumped
   in this diff).
5. Tests core/src/test/kotlin/com/companionapp/core/EditGuardTest.kt and additions to EvolutionTest where needed:
   - TextDiff marks one changed word in a sentence; identical strings -> all '='.
   - keepUntouched: request "make her a vet instead of a designer" on a biography with three sentences where the model
     also rephrased an unrelated sentence -> the unrelated sentence comes back word for word, the job sentence changes.
   - guard caps fields at maxFields by relevance and writes a note for each dropped field; drops no-op edits.
   - shape() with a FakeClient proposing 5 field edits keeps at most 3 and stores before/notes.
   - draftFromEdits always returns an open draft (even with no effects) with before captured.
   - applyDraft applies only accepted fields; all skipped -> dropped, card unchanged; one undo restores the card.
   - existing Evolution tests updated for the no-auto-apply change (not weakened: assert the draft then apply it).

APP
   a. GrowingScreen.kt: the draft review (wherever an open ShapingDraft is shown) becomes the shared review:
      - title from draft.summary or "Your edits"; under it guard notes as Note lines.
      - per edited field: the field label; a before/after view built from TextDiff.words(before, after) as an
        AnnotatedString (removed words with SpanStyle(textDecoration = TextDecoration.LineThrough, color =
        MaterialTheme.colorScheme.error), added words with SpanStyle(fontWeight = FontWeight.SemiBold, color =
        MaterialTheme.colorScheme.primary), same words plain); buttons Accept / Skip (FilterChip-like toggle bound to
        skipped) and Edit (opens an OutlinedTextField with the proposed value; Save calls editDraftField).
      - then the existing knock-on effects list and the existing Apply flow; Apply disabled until every kept field's
        effects are confirmed as today.
      - imports for buildAnnotatedString, withStyle, SpanStyle, TextDecoration, FontWeight.
   b. StudioScreen.kt Save: since draftFromEdits now always returns a draft for bible edits, go to the review (onGrowing())
      whenever a draft is returned; keep voice/schedule saving at once as today.
   c. The Suggest button (SuggestField in Common.kt) keeps putting the picked option into the form field only (not saved);
      add a one-line Note under the options: "Picked text goes into the field; you'll see every change before it's saved."
