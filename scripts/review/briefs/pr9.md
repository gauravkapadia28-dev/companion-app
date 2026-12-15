Item 9: profile text. "Draft profile" in the studio writes 1 to 3 paragraphs about the companion from the filled-in card.
(Image descriptions join the input once item 8 exists; not now.)

CORE
1. Model.kt CharacterCard: right after `biography` add
   `/** Display text for the studio header and sharing; AI-drafted, user-edited. */ val profileText: String = ""` and
   `/** When on, profileText also goes into the reply prompt. Off by default: the card fields are the source of truth. */
   val profileInReplies: Boolean = false`.
   Do NOT add either to EvolutionConfig.editableFields: they are not "who it is" fields, so the studio saves them at once
   (bibleEdits/withBible already do that for non-editable fields) and evolution never edits them.
2. New file core/src/main/kotlin/com/companionapp/core/Profile.kt:
   - `enum class ProfileLength(val label: String, val paragraphs: Int, val words: String) { SHORT("Short", 1, "40 to 70"),
     ONE("One paragraph", 1, "90 to 140"), THREE("Three paragraphs", 3, "220 to 320") }`
   - `enum class ProfileVoice(val label: String) { THIRD("About them"), FIRST("In their words") }`
   - `class ProfileDraft(private val engine: CompanionEngine)` with
     `suspend fun draft(card: CharacterCard, length: ProfileLength, voice: ProfileVoice): String?`:
     - system = behaviour prompt "profile_draft_system" with {name} and {user} filled the way TagAssist/ShapingAssist fill theirs.
     - user = "THE CARD\n" + engine.cardTextFor(card.copy(profileText = "", profileInReplies = false)) + "\n\nTAGS: " +
       (tag labels or "(none)") + "\n\nLENGTH: ${length.paragraphs} paragraph(s), ${length.words} words in all\nVOICE: " +
       (THIRD -> "third person, about ${name}" ; FIRST -> "first person, as ${name} describing themselves") +
       "\n\nWrite the profile." (cardTextFor already includes shaping events' effectNow lines.)
     - engine.router.call("profile_draft", [system, user]). Clean the text with a pure `fun clean(raw: String, length:
       ProfileLength): String` (internal or public, testable): trim; strip a ``` fence and surrounding quotes; drop a
       leading "Profile:"/"**Profile**" heading line; collapse 3+ newlines to a blank line; keep at most length.paragraphs
       paragraphs (split on blank lines). Blank result -> null.
     - Any exception -> null, except CancellationException which is rethrown.
3. Engine.kt: `val profileDraft by lazy { ProfileDraft(this) }` next to tagAssist. In cardText, after "Life so far", when
   c.profileInReplies && c.profileText.isNotBlank(): line("Profile", c.profileText).
4. behaviour: prompts/profile_draft_system.txt: you write a short profile of {name}, a companion character {user} wrote,
   for {user} to read and share; plain prose, no headings, no lists, no markdown; only what the card says or plainly
   implies, invent nothing new (no new people, places, events or facts); warm and specific, not flattering, no clichés
   like "a tapestry of"; never sexual; follow LENGTH and VOICE exactly; reply with the profile text only.
   models.json job "profile_draft": model deepseek/deepseek-v4.1-flash-1214, fallback z-ai/glm-5.3-flash, maxTokens 900,
   temperature 0.7, reasoning enabled false (same shape as the tag_suggest entry).
   behaviour/VERSION 14 -> 15; shift every hard-coded behaviour version number in core tests FinishTest.kt and
   UpdateServerTest.kt by exactly one.
5. Tests core/src/test/kotlin/com/companionapp/core/ProfileTest.kt (look at TagsTest.kt for engine/FakeClient setup):
   - draft sends job "profile_draft"; the user message has the card's personality, a picked tag, a shaping event's
     effectNow, the LENGTH and VOICE lines, and NOT an existing profileText.
   - clean: strips a fence and a "Profile:" heading; SHORT keeps 1 paragraph of a 3-paragraph reply; THREE keeps 3.
   - failure (FakeClient throws) -> null.
   - cardTextFor includes the profile text only when profileInReplies is on.
   - CharacterCard with profileText round-trips through saveCharacter/character(); an old JSON without the fields
     still loads with the defaults.
   - deleting the character (the existing wipe/delete path used by other deletion tests) leaves no profileText behind.

UI (app/src/main/java/com/companionapp/ui/StudioScreen.kt only)
   - Under the TopBar (only when the card has a name and profileText is not blank), show the first 200 characters of
     profileText as a Note-style header line, so the studio opens with who they are.
   - New `@Composable private fun ProfileSection(app: CompanionApp, c: CharacterCard, onChange: (CharacterCard) -> Unit)`
     placed right after the Friends Field, with Section("Profile"):
     - Note: "A short write-up of them for you to read or share. Drafted from the fields above; edit it freely."
     - Two rows of FilterChips: ProfileLength values (default ONE) and ProfileVoice values (default THIRD), held in
       remember state.
     - Button "Draft profile" (disabled while running or when c.name is blank; "Drafting…" while running). If profileText
       is blank, draft at once. If not, first show a Note "Replace your current profile?" with TextButtons "Replace" and
       "Keep mine". The draft runs in app.scope.launch with try/catch (rethrow CancellationException); on null show Note
       "Couldn't draft this time." Before replacing, keep the old text in `previous` state; then show TextButton "Undo"
       (one level) that puts `previous` back and clears it. Pass `c` (with the in-progress edits) to draft, not the saved
       card. Guard against a stale result: ignore it if another draft started after it.
     - Field("Profile", c.profileText, { onChange(c.copy(profileText = it)) }, minLines = 5).
     - Row with Switch(checked = c.profileInReplies) and Text "Use in replies"; Note under it: "Off: it's only for show.
       On: it's added to what they know about themselves, which can drift from the fields above."
     - TextButton "Share" (enabled when profileText not blank): Intent(Intent.ACTION_SEND) type "text/plain" with
       EXTRA_TEXT = name + "\n\n" + profileText, started via LocalContext.current with Intent.createChooser. Add the
       imports (android.content.Intent, androidx.compose.ui.platform.LocalContext, androidx.compose.material3.Switch, etc.).
   - Call it as `ProfileSection(app, c) { c = it }`. Keep everything else in the screen as it is.
