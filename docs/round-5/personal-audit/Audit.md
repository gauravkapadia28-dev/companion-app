# Companion personal-use audit

All 49 [queue requirements](../build-queue.md) across B06–B17 were reviewed at 3fd1289. Seven were verified in core, 18 have implementation evidence and need further tests, and 24 have partial coverage or evidence. These are requirements of different sizes, not a completion percentage. No acceptance boxes were closed.

The offline suite recorded 1,347 passes and one skip. The last two reviews used existing results. No new device tests or live app calls were made. The crew generated 12 fictional exercises for an estimated $0.00601305 total. Source review stayed local.

## Before relying on personal data

1. Test namesake imports without an existing link and interrupt a backup restore. Verify that identities, photos and chat remain together.
2. Check the actual outgoing model comparison request. Composition currently receives profile, memories and recent messages despite the screen wording.
3. Connect the Android Helper review path and test picture recovery after process death. Keep paid retries explicit.
4. Verify draft recovery, exclusions, charging, notifications and the two owner journeys on a phone. Resolve the outstanding B05 search and restart checks. Keep Companion 2 next and defer wider release and TalkBack.

## Planning estimate

Allow 40–90 focused engineering and test hours for a personal candidate, then 1–2 weeks of use and refinement. The working assumptions are 12–25 hours for integration and privacy fixes, 10–25 for data and recovery checks, and 18–40 for Android journeys, regressions and fixes. These are judgment ranges, not measured throughput. They assume no major storage redesign. Reassess after the namesake and restore experiments. Crew spend for fictional examples cannot predict total development cost.

## Evidence by section
- [B06 · Provider roles and spending](B06.md)
- [B07 · People, events and places](B07.md)
- [B08 · Appearance, interests and commitments](B08.md)
- [B09 · Behaviour and voice](B09.md)
- [B10 · Memory and permitted evidence](B10.md)
- [B11 · Helper](B11.md)
- [B12 · Live Chat and Retry](B12.md)
- [B13 · Today, Diary and changes](B13.md)
- [B14 · Follow-ups and delivery](B14.md)
- [B15 · Pictures and discovery](B15.md)
- [B16 · Data and build operations](B16.md)
- [B17 · Guide and owner verification](B17.md)
