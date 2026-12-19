# A4 · Make the other eight catalogues worth using

**Scope** · behaviour/settings/options_*.json except work, tags vocabulary, OptionCatalog, OptionFit, CharacterParts, OptionPicker, appearance and interest consumers. Reuse the stable picker. Local actions only. Preserve all old meanings and IDs. Add search aliases for changed labels. Do not collapse rich options into a small questionnaire.

**Default** · Open only the first relevant group. Give subsequent groups a chosen-value summary. “Add a detail” exposes the rest. A setting that can reasonably be true alongside another is multi-select. Exclusive states replace visibly. Group caps below take precedence over broad max=1 settings. Enforce impossibilities locally and preserve ordinary tension. Never guess identity or erase imports.

| File · baseline count | Order and interaction decision | Acceptance example |
|---|---|---|
| Appearance · 368 | Start with hair, face and eyes, then style and distinguishing details. Height, base skin tone and current hair length allow one each. Allow multiple compatible builds, colours, textures, features, accessories, clothes and ways of carrying themselves. Facial hair is under More details for everyone unless already picked or directly searched. Never infer from names or pronouns. If no hair, collapse styling and ask before removing incompatible choices. | A woman sees no beard question by default. Imported moustache remains editable. A fringe, curls, dark roots, silver streaks and both a fast stride and busy hands coexist. |
| Personality · 194 | First impression → how they show care → under pressure → habits → contradictions → at their best. Group stress responses under Regains balance, Reaches out, Withdraws, Gets reactive. First row mixes “Makes a plan”, “Calls a friend”, “Takes a short walk”, “Asks for help”, “Breaks it into small tasks”, “Goes quiet”, “Talks fast”, “Overthinks it”. Reuse matching meanings. Distinguish a trait from a tag with actual settings. | Quiet first impressions and talkative with close friends can both be true. At least four constructive choices visible immediately. |
| Values · 186 | Lead with actions under What matters, then lines they won't cross, money, ambition, duty and outlook. For ambition and duty prioritize trade-offs. Add “Turns down overtime for family”, “Saves for a career break”, “Helps without lending money”, “Won’t take credit for others’ work”. | Wants promotion and protects weekends are compatible. Never infer a career or a relative from a value alone. |
| Interests · 332 authored | Put a frequency control beside each chosen interest. No global depth list. Options are Unspecified, Occasionally, Weekly, Most days. Keep specific legacy details such as dawn birdwatching separately visible. One frequency per interest, unlimited interests. | Guitar weekly and baking occasionally can change independently. Remove with linked detail preview, undo both, search all 300 base interests. |
| Life so far · 288 | Use the event treatment below. | A specific move and a first job can inform replies without a fabricated trauma. |
| Home · 205 | Dwelling → household → neighbourhood → how long → details → pets. One primary dwelling and tenure duration. Multiple compatible household members and neighbourhood traits. Lives alone is exclusive with co-residents. | Parents plus younger brother works. A cat never implies another human resident. |
| Family · 217 | People → closeness → roles → obligations → tensions. Allow multiple roles, bonds and compatible parent details. Add Chosen family, No contact, Prefer not to say. The last is an editor preference, never a character fact. | Can be both the peacemaker and the person who fixes things. No contact never triggers invented weekly calls. |
| Friends · 186 | Circle → people → how they keep in touch → recurring plans → how friendships changed. Make contact methods, roles and changes multi-select. Keep a single current overall circle size. Calls among friends describe their world, never enable voice features in chat. | A monthly meet-up and daily group chat coexist. Friends and family entries can link to an existing People record without creating duplicates. |

### Interest migration

OptionCatalog.withPerInterestDepth currently generates IDs ending in sometimes whose visible label and text say “often”. Preserve that old meaning as Often (legacy) until edited. Never reinterpret it as Occasionally from the ID. New choices store an explicit per-interest frequency rather than generating three synthetic catalogue items for every interest on startup. Keep a legacy ID resolver for imported profiles. A named detail like birdwatching at dawn can coexist with Weekly. Only frequency variants replace one another. Test old sometimes, weekly, daily, all 32 authored variants and all base interests without an invented preference.

### Life so far

The current pool mixes “A letter”, a specific move at 22, and duplicate first-job tutoring options. Start with **Places they grew up**, **Things they learned**, **First responsibilities**, **Changes of direction**, **Small wins**, **Relationships**. Keep **Loss and setbacks** folded. Do not lead with tragedy. Offer these early choices, reusing existing meanings where exact.

- Helped at the family shop after class · Saved up for their first laptop · Taught themselves to cook after moving out · Changed courses after the first year.
- Moved back home to help family · Made a close friend on the commute · Got their first paid tutoring student · Built a piece of furniture they still use.

Preview the full underlying assertion before selecting any label that hides an age, event, loss or life change. Group duplicate tutoring IDs under one visible choice, retain either existing ID on import. Hide a move at 22 for a known age of 20. Unknown age cannot be assigned a date. Provide optional **When**, **Who was there** and **What stayed with them** via Their past. Only explicit Save creates a shaping event. Do not turn every biographical pick into a separate memory.

**Data check** · For each file test label versus saved assertion, alias search, dependencies, exclusions, sensible first eight, legacy IDs, custom entries, selected-only export and import. Validate bundled and synchronized catalogues before activation. Keep the last good version on invalid update. Preserve these interaction rules when older valid catalogues are cached. Respect label 40 and text 90 limits. Never solve duplicated choices by dropping historical selections.

## Distinguish an invalid combination from an interesting person

**Decision order** · First enforce structural requirements and true mutual exclusion. Next check the scope of a statement. Finally use catalogue proximity as a ranking hint. A legacy far edge by itself never justifies removing, disabling or hiding a value. Resolve edges in both directions. Do not infer semantics by parsing the name of the option. Some friends IDs start with friend_, not friends_.

| Pair or pattern in today's data | New behaviour |
|---|---|
| work_setup_night_shifts and home_with_young_kids | Compatible. No warning or ranking penalty. |
| work_seniority_retired and work_job_student | Compatible. Study may follow retirement. |
| work_feel_love with leaving or feeling stuck | Compatible. Both can be selected in one role. |
| home_lives_alone and family_big_joint | Compatible. A large family need not share an address. |
| home_inside_spare and home_inside_plants | Compatible. Styling preferences are not housing rules. |
| friend_touch_voice_notes and friend_touch_monthly | Compatible. Different channels or friends can have different patterns. |
| Values including honesty and status, freedom and family duty, peace and adventure | Compatible. Do not require an explanation for ordinary tension. |
| Only child and an asserted sibling, no pets and owning a pet, living alone and an actual co-resident | Exclusive within the same present household or family scope. Show exact blockers, replacement and Cancel. |
| No pet of their own and feeding street dogs | Compatible. Use assertion meaning, not the pets group alone. |
| Age at a particular past move greater than confirmed current age | Ineligible until corrected. Preserve legacy text for review. No invented birthday. |
| Parent living nearby and a deceased parent, different contacts, past versus current location | Check scope if both explicitly refer to the same subject and period. Otherwise do not presume they do. |

Default for remaining far edges is an optional “Do both apply?” in View chosen, with Keep both. It is never a forced replacement. Encode the approved exceptions and exclusions centrally by stable identity and same-scope semantics. Apply the same rules to browsing, search, imported picks and checking settings recommendations. A one-sided legacy edge must not give opposite outcomes when selected in reverse.

### What gets saved and what gets shared

**No contact** is an explicit fact. **Prefer not to say** is a local choice to leave a topic alone, suppress its completion reminder and skip generated fill suggestions. **Skip for now** leaves it open. Neither automatically deletes an existing family history. If material already exists, explain that declining to add detail won't erase it and offer a separate review. Never present the editor's privacy preference as the character's own attitude.

**Looks** · A saved optional detail should surface even if its group normally starts collapsed. Removing that last detail restores the compact default on the next visit. Search for a beard can reveal that section. Incidental text mentioning another person's beard cannot. A manually approved photo prompt and visible appearance are different data. Updating hair invalidates dependent generated text but never overwrites a manual prompt without showing the discrepancy.

**Past** · Selecting “tutoring” and linking an event is a relationship between two records. Editing the label doesn't duplicate the event. Removing a topic pick asks Keep historical event or Remove linked event. Default Keep. Never cascade from a past event to deleting a named person. Show a specific sentence and its consequence in the existing review. Old “first job” does not create an active job.

### Compatibility check

Keep the active catalogue change atomic across all nine files. When a release omits an optional file, use the applicable bundled fallback and resolve references against the resulting active set. Sync.validate currently combines candidate and old IDs. A reference valid only in a discarded old file must not pass. Run OptionValidator with the restricted settings keys and the actual active IDs. Preserve old display meanings in saved profiles across a changed or removed option. Never silently rewrite them on download. Validate fallback, stale cached release, rollback and a newly delivered partial catalogue independently.

### Do not let a short label invent a second fact

Several existing chip statements quietly commit the owner to much more than the label. Keep the original assertions for old profiles. The new picker should default to the narrow choice below. Reuse an existing ID only for its original meaning. A different meaning requires a separate durable ID, even if its label is similar. Preserve one visible entry for the old combined version when it is selected. Don't start with two near-identical options.

| Current ID | New primary choice | Optional detail that must not be automatic |
|---|---|---|
| home_lives_alone | Lives alone | Likes living alone |
| home_place_shared | Shares a flat | Exactly two other people |
| home_place_near_station | Lives near a station | A two-minute walk |
| home_with_young_kids | Lives with young children | Exactly two |
| family_parents_nearby | Parents live nearby | Visits most weeks |
| family_parents_divorced | Parents divorced | The separation stayed civil |
| family_parents_strict | Parents were strict | “Turned out fine” is a judgement. Omit from new choices. |
| friend_circle_one | One best friend | Wants no more close friends |
| biography_grew_up_small_town | Grew up in a small town | Moved to a city for work |
| biography_grew_up_army_family | Grew up in an army family | Moved every two years |
| values_matters_kindness | Values kindness | Ranks it above every other value |

Keep the same exclusions for the narrow forms where the meaning still applies. For all other unmapped compound choices preserve their meaning and give the owner a visible qualifying line before committing. The line can expand within the same location. No new confirmation modal per tap. Offer a simple custom alternative. Do not mass-rewrite existing descriptions based on a keyword match. Never equate differing opinions, relatives or life stages with a contradictory identity.

## Mistral worksheet · A4

Produce separate appendices per topic. Extract the actual part IDs, max settings, exact far pairs and legacy depth identifiers from the local options files. Collapse reciprocal edges to one pair and preserve direction as a column. Classify only using the table above, structural exclusivity and stated default. Add both tap orders for each hard exclusion. Flag ambiguous subjects for review. Prepare one fixture per base interest with the legacy depth ID if present, plus frequency-change and deselect checks. Use a compact list for mechanically identical cases. Never assign personality, age, gender or employment based on an alias.

Also prepare the 11 approved narrower entries above as literal label, existing full assertion, exact extra assertion and separately selectable status. For the other entries only flag candidates whose text includes a number, named schedule, implied cause, relationship or evaluative phrase absent from the label. Quote the exact unmatched fragment. This is an editorial inventory. The renderer preserves and reveals the assertion unless the table authorizes a split. No other semantic rewriting.
