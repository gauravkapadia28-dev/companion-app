Item 7: personality tag picker. behaviour/settings/tags.json ALREADY EXISTS (276 tags; do not edit it): {"tags":[{"id","label",
"group","aka":[..],"near":[ids],"far":[ids],"prompt"}]}.

CORE
1. New file core/src/main/kotlin/com/companionapp/core/Tags.kt:
   - @Serializable data class Tag(id: String, label: String, group: String = "", aka: List<String> = emptyList(),
     near: List<String> = emptyList(), far: List<String> = emptyList(), prompt: String = "")
   - @Serializable data class TagsConfig(tags: List<Tag> = emptyList())
   - class TagVocab(cfg: () -> TagsConfig):
     - byId(id), byLabel(label) (case-insensitive, trimmed).
     - parse(cardTags: String): List<String> = comma-separated labels, trimmed, blanks and duplicates (case-insensitive) dropped.
       A card stores LABELS, not ids, so a person can type their own; a label not in the vocabulary is a custom tag.
     - format(labels: List<String>): String = joinToString(", ").
     - hidden(picked: List<String>): Set<String> ids that are in `far` of any picked known tag.
     - rank(picked: List<String>, showAll: Boolean = false, limit: Int = 12): List<Tag>. Candidates = all tags not already picked
       (by label) and, unless showAll, not in hidden(picked). score = (number of picked tags whose `near` contains it, plus the
       number of its own `near` that are picked) - 2 * (same count for `far`) + 0.5 if no picked tag shares its group.
       Sort by score desc, then by the tag's index in the vocabulary (stable), take(limit). With nothing picked, return a spread:
       the first tag of each group in turn, round-robin, up to limit.
     - filter(query: String, picked: List<String>, limit: Int = 12): tags whose label or any aka starts with the query
       (case-insensitive, trimmed) or whose label contains it as a whole word; label-prefix matches first; picked excluded; empty
       query -> empty list.
     - phrases(labels: List<String>): List<String>: for a known tag with a non-blank prompt, the prompt; otherwise
       "You are <label>." for custom or prompt-less tags.
   - class TagAssist(engine: CompanionEngine): suspend fun suggest(query: String, picked: List<String>): List<String>.
     Calls engine.router.call("tag_suggest", [system, user]). System = behaviour prompt "tag_suggest_system" filled with name/user.
     User = "THE CARD\n<engine.cardTextFor(card)>\n\nTAGS PICKED: <labels or (none)>\n\n" + (if query blank "SUGGEST MORE TAGS THAT
     FIT THE WHOLE CARD" else "SUGGEST TAGS FOR: <query>"). Parse {"tags":["..",..]} -> trimmed lowercased labels, 1-4 words
     each, not already picked, take(5). On failure return empty (rethrow CancellationException). When a suggested label matches a
     vocabulary tag (byLabel or aka), return the vocabulary label instead.
2. Behaviour.kt: new LAST constructor parameter `tags: TagsConfig = TagsConfig()`, loaded from "settings/tags.json" exactly like
   shaping/loops are loaded.
3. Model.kt CharacterCard: add `val tags: String = ""` right after `personality` (comma-separated labels).
4. Evolution.kt: add "tags" to EvolutionConfig.editableFields default list right after "personality", and add
   `"tags" -> c.tags` to fieldOf. (cardWith already works for any string field.)
5. Engine.kt:
   - `val tagVocab = TagVocab { behaviour().tags }` and `val tagAssist by lazy { TagAssist(this) }`.
   - cardText: right after the Personality line, if the card has tags, append "How it shows: " + phrases joined with " ".
6. behaviour: prompts/tag_suggest_system.txt (you suggest short personality tags for {name}, a companion character a person is
   writing; JSON only {"tags": [...]}; up to 5; ordinary recognisable traits, 1-4 lowercase words each; fit the card and don't
   contradict the picked tags; no diagnoses, nothing sexual, no slurs). models.json job "tag_suggest": model z-ai/glm-5.3-flash,
   fallback deepseek/deepseek-v4.1-flash-1214, maxTokens 300, temperature 0.7, reasoning enabled false.
   behaviour/VERSION 13 -> 14; shift every hard-coded behaviour version number in core tests FinishTest.kt and UpdateServerTest.kt
   by exactly one.
7. Tests core/src/test/kotlin/com/companionapp/core/TagsTest.kt: the repo tags.json loads via repoBehaviour() (public, in
   EngineTest.kt) with >= 250 tags, unique ids and labels, and no dangling near/far ids; rank puts a near tag above an unrelated
   one and hides far tags unless showAll (use a small hand-built TagsConfig); filter by prefix, by aka, excludes picked;
   parse/format round-trip and dedupe; phrases for known and custom; cardText (via engine.composeMessages system text, or the
   public engine.cardTextFor) contains a tag's prompt once the card has that tag; TagAssist maps "night owl" to the vocabulary and
   drops picked ones (FakeClient).

UI (app/src/main/java/com/companionapp/ui/StudioScreen.kt only, plus Common.kt if needed):
   Right after the Personality Field add a "Personality tags" block:
   - Note: "Tap to add. Tags that clash with ones you've picked are hidden."
   - Picked tags as a FlowRow of InputChip/FilterChip(selected = true) with the label; tapping removes it (c = c.copy(tags = ...)).
     Use androidx.compose.foundation.layout.FlowRow with @OptIn(ExperimentalLayoutApi::class).
   - A Field "Find a tag" (query state). If query is blank, show app.engine.tagVocab.rank(picked, showAll) as chips (tap adds);
     else show filter(query, picked) as chips. If the query is not blank and filter is empty, show an AssistChip
     "Suggest tags for '<query>'" that calls tagAssist.suggest(query, picked) in app.scope.launch and shows the results as chips;
     plus a chip "Add '<query>' as my own" that adds the typed text as a custom tag.
   - TextButton "Show clashing tags too" / "Hide clashing tags" toggling showAll. TextButton "Suggest more" (calls
     tagAssist.suggest("", picked), shows results as chips, "Thinking…" while running).
   - Picked = app.engine.tagVocab.parse(c.tags); adding = c.copy(tags = format(picked + label)).
