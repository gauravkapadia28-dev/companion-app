# A3 · Their week is made of activities

**Build with week-content.md only.** UI FirstRunScreen, WhoTheyAreScreen, OptionPicker. Core Model.CharacterCard, OptionCatalog, CardMigration, Data.CardExport. Local behaviour/settings/options_work.json. No network. Do not replace the user's own words.

**Open** · One question, “What fills their week?” with eight clear entry points from the content sheet. Beneath them show **Something else**, **Write it myself** and search. If the user already wrote prose, lead with it and show optional Add an activity instead of asking for their occupation again. Never assert a role from a keyword. If search finds a specific role, choosing it goes directly to its detail card. “School teacher” means paid work. “Architecture” offers Studying architecture and Working as an architect separately.

**Activity card** · Title, one line of chosen details, optional Routine link, Edit. First choice opens the relevant questions only. All are optional. **Done** returns to the list with **Add another activity**. A second selection creates a sibling, never converts the first. Multiple courses or jobs are valid. Order by creation, with Move up. The first is the lead for summaries only. No mandatory primary job. Every child group and custom entry belongs to one activity. Study feelings cannot drift to a job. One tap on a collapsed card returns to its details. Each group supports “In my own words”.

**Storage decision** · Add a backward-readable optional week to CharacterCard. Null means legacy, present with zero activities means deliberately empty. Each activity holds a persistent local ID, kind, title, ordered choices by question with stable ID and human-readable meaning, and optional custom detail. Hours belong to RoutineBlock references, outside this structure. Keep work as independent prose. Use the existing local catalogue for workplace, job, side and compatible choices. Store new role-specific content as bundled data with stable namespaced IDs. Keep selected text when a future bundle lacks an ID. Search is indexed locally. No change to the behaviour publisher's live version.

**Read old data without writing on launch** · Project old work picks into a preview. Preserve original IDs for export and rollback. After explicit save use the typed week as the sole source of structured week facts. Ignore the old projection when typed data exists. Retain v2 card extension round trips. No mixed double rendering.

| Existing pick suffix after work_ | Interpretation |
|---|---|
| job_student | Study, college |
| job_student_weekends | Study plus paid work on weekends. Do not infer which days or times. |
| job_college_tutor, job_weekend_tutor | Study plus tutoring. Preserve the old timing where stated. |
| job_graduate_student | Preserve teaching as a separately removable detail for this old combined pick. New postgraduate selection makes no teaching claim. |
| job_caregiver, job_looking_for_work, job_between_jobs, job_career_break, job_freelancer | Care, search, break, break, independent respectively. Between jobs does not prove an active search. |
| job_volunteer | Old copy also asserts work. Preserve that as a separate removable activity. A new volunteer selection stands alone. |
| Other existing job IDs including work_teacher | Paid work with the actual label. Offer Change type for independent work. Never rely on ID prefix for classification. |
| Old field, workplace, side, feeling, setup or other details | Attach only when one owner is unambiguous. Otherwise show “Other week details” with Assign or Remove. Keep saved setup as narrative. Never manufacture hours. |

**Changes** · Changing type shows what stays, details to reassign and linked hours. Keep free text unless explicitly removed. Removing a card shows affected routine blocks. Remove attached blocks with confirmation, or retain them detached with an edited neutral label. Cancel changes nothing. Show contradictory prose beside the proposed change. An old and a new job can coexist. Only remove on explicit action. Undo restores the whole group. See typed facts consumed by later work, never overwrite prose with generated summaries.

**Proof** · Persist and re-import one study and two jobs, each with a different feeling. Search and browse must give the same result. Change one job to freelance, then undo. Test identical titles, unsupported IDs, legacy combinations, “I teach at a college”, no answer, retired, and a 48-year-old student. Assert an imported choice never disappears and no follow-up requires invented information.

## A3.1 · Keep the role, the activity and the timetable distinct

A role is a choice in a catalogue. An activity is one instance in this person's life. A timetable block belongs to an instance. “Café work” can be one role used by two activities with different hours and feelings. Never key UI rows, saved selections or Undo by role, title, array index or number of activities. Use a persistent activity ID throughout. Give every custom detail an ID as well. Catalogue choices need a local instance association even when the same choice appears twice.

| Action | Write | Must stay unchanged |
|---|---|---|
| Choose Architecture from study search | One study instance with subject Architecture. | No architect job, hours, studio, enrollment level or feelings inferred. |
| Choose the architecture example | Create or explicitly attach the subject and model-building task in one action. | No grade, deadline, anxiety or timetable unless chosen. |
| Add café shifts while studying | Second instance with its own questions. No automatic start time. | All study detail and order. |
| Change café to freelance catering | Keep ID on confirmed conversion. Show retained compatible facts and unresolved details before commit. | Other activities, notes and hours not explicitly reviewed. |
| Add the same café a second time | Offer Edit existing or Add separate activity. Ask for an optional distinguishing label. | Never silently merge two sets of commitments. |
| Remove the final item | Save an explicit empty week. | No replay of legacy picks, no implicit unemployment, no loss of independent prose. |

Every change is draft-only until Save. Preview consequences from old versus new state once. Changing the order on screen is not a new job. Treat dismissal without confirming a role conversion as Cancel. A prepared draft attached to an older week must not be re-applied after a different edit.

## A3.2 · Legacy conversion algorithm

1. Classify by the explicit job mapping above, then by the original catalogue part. IDs include work_teacher and work_baker alongside work_job_ entries. Parsing the prefix alone will miss valid occupations. Read the upstream text for a combined pick, even where its label is shorter.
2. Materialize a read-only preview with repeatable local keys. Do not mint new permanent IDs on every recomposition. On the first accepted save, allocate stable persisted IDs once and bind dependent draft details in that same transaction. Subsequent openings read only that saved structure.
3. Combine facts already asserted by one legacy compound choice. If two legacy choices might describe the same job, show both origins and offer explicit consolidation. A generic legacy “Works weekends” plus a second employer is insufficient evidence to attach Saturday shifts there.
4. With multiple possible owners, retain the original assertion as an unassigned week detail. Never attach all old career feelings to the first role. A single visible role still needs a compatible detail kind. A retired seniority choice is a retirement fact, not evidence of current employment. A saved interest in teaching does not create a teaching activity.
5. Archive original IDs as compatibility evidence. Exclude that archive from future derived facts, option conflict scans, active profile suggestions, private sync, and auto-generated hours. Portable exports must not republish removed facts through old picks. Write current typed data into the extension with only an accurate legacy projection, omitting a legacy combination if it would add an assertion. Keep archival data internal to a full backup or edit history.

**Worked migration** · A saved “student who works weekends” plus “tutors alongside college”, old workplace “a city college” and feeling “wants to leave” are not proof of two courses or a tutoring job at that college. Show the study, weekend-work and tutoring assertions. Leave workplace and feeling unassigned until reviewed. A second Save without changes must yield the same active facts and same IDs.

**Product rule for relevance** · Working and studying together is routine. Paid employment and being between jobs may need context. Offer “These describe different periods” and move the older one into an editable past note only on confirmation. A past job must not keep controlling availability. Retired plus studying, job search plus weekend shifts, and care plus night work are ordinary combinations. Never hide them.

## Mistral worksheet · A3

Use week-content.md and only the job and side parts of options_work.json. Produce a compact crosswalk of the 46 current job IDs grouped by the fixed mapping, one ID per row in a separate appendix. Preserve exact compound assertions. Prepare the 30 side labels in a second table keyed to the original full ID with legacy label as search alias and existing statement intact. For each of the eight starter rows supply the exact selected facts and two facts that must stay absent. Flag a count, length or assertion mismatch rather than changing the decision. DeepSeek should be able to use just the relevant table during data entry.
