# B05 field routes

Use the [planned field inventory](technical-planning.md#character-field-inventory) for acceptance. This map records what the installed callers expose. An accessible screen alone does not prove that an edit survives review or reaches the right record.

Creation starts at Character. **Edit details** opens its topic list. After activation use the character name, **Edit details**, then **Who they are**. The two lists share the stored card fields. Creation saves locally before activation. An editor change stays private until Save and Apply.

| Input | Creation | After activation | Remaining checks or gaps |
| --- | --- | --- | --- |
| Name, age, gender, pronouns | Character, More about them or Basics | Character | Only name is required. API 37 verified each optional field separately through creation, restart and activation. Saved editing restored all three, applied Gender and Pronouns, skipped Age and discarded a later Age edit. |
| Bio | Character and Life so far | Character and Life so far | Same biography. The catalogue is on Life so far. Core verified an oversized selection replacement, private recovery and correction to 2,000 words. Check the Save warning on device. |
| Appearance | More about them and Looks | Looks | Shared sketch and choices. No dedicated paired controls for height, weight, conditional features, marks or outfits in these forms. Check one-picture text separately. |
| Bond, meeting and what they call you | Relationship, with the name also in Basics | Relationship | Meeting uses free text. Check suggestions, dated changes, nicknames and role history separately. |
| Personal history and events | Bio and biography choices | Life so far and Their past | The editor can attach an existing event to a saved detail. Creating an event from a particular mark and returning there is open. |
| City, home and stays | City in Basics, description in Home | City and description in Home | Both search routes must land on the correct topic. Check individual dated stays through Places and trips. |
| Personality, tags and values | Personality and tags, Values | Corresponding topics | Confirm setting changes independently from tag wording. Check goals, stress and repair beyond the shared prose. |
| Friends and family | Friends and Family text and choices | Corresponding topics plus People | Check repeated groups and nested edits. Joined-person and split evidence is in the build log. |
| Interests | Interests text and choices | Interests | Both core routes preserved unknown IDs and prose. Creation passed exact 241-character paste with a notice. Saved editing retained both values and tag focus across rotation. |
| Work and activities | Week | Week | Both use WeekSection when available. Check separate activities, visits and exceptions with their own IDs. |
| Voice, samples, preferences and limits | How they text | How they text and its settings page | Both hosts expose sample suggestions and limits. Saved multiline text and pace survived restart. Minimum 5 and maximum 16 survived restart and activation. Saved bubble limit and undo passed in core. Initiation permission remains separate. |
| Waking, sleep and work hours | Routines | Routine and hours | Creation picker cancellation preserved both times. Confirmed 08:30 wake with unchanged 23:45 sleep after restart. Variable days and exceptions belong to B08. |
| Custom fields and values | Add a detail and Manage fields | Same controls plus links to existing people and stories | Check all parent types. Unfiled, duplicates, removal and moves have targeted evidence. |
| Proposed wording | Suggest and choice previews where available | Same controls and draft review | Creation Bio passed offline selection, edit, cancellation, append and replace. Editing persisted privately until Apply. Event People passed a delayed reply and second duplicate replacement. Triggers uses the same control. |

The implementation starts in `FirstRunScreen.kt`, `WhoTheyAreScreen.kt` and `TopicContent.kt`. `EditorFields.kt`, `SharedFields.kt` and `OptionPicker.kt` define the common controls. Group controls by shared behavior and storage route. Check typing, choices, skipping, restart and cancellation once per applicable route. Follow Crew 2 for justified exceptions. Compare the stored identifiers and unrelated fields. Keep provider tests offline.

### Scope of the shared checks

Both hosts use `TopicContent.textWithChoices` for prose and picks. In Basics, Bio has text only. Open Life so far for the picker. `ProfileDetailDialog` can select an existing story from the supplied list. It has no create-and-return action. Creation supplies no saved stories. Keep the missing nested event route with B07 and the mark entry point with B08. B05 still owns preserving the originating field and pending words across a return. Separate B08 checks cover picture-specific clothing, interest frequency and schedules.
