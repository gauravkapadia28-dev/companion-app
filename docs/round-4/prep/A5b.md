# A5b · One actual timetable

Source `3a16204a899733d1b0f5d8bc4d84327173c0cb7ed6837ac9d5c2decc2ab3af9d` + working-tree changes. Local differences: `LifeEngine.kt` +15 lines (`RepairCheck` only); `LifeScreen.kt` `LoopSheet` fix; `HoursCopy.kt` new/untracked (`WorkHoursCopy.forCard`). Code-read.

## Current state

- Seed `SimpleSchedule` (Model.kt:142): wake 07:30, sleep 23:45, work Mon–Fri 09:30–18:30 nearby.
- Reader `LifeEngine.routine()` (LifeEngine.kt:78): stored `Routine` else `defaultRoutine(seed)`.
- Writers: `defaultRoutine` (:1277; blank workDays→Mon–Fri; fabricates commutes + 13:00–13:45 lunch at work); `planUsualHours` (:183, `setUsualHours` :167; overlap clash check); `BlockSheet` save (LifeScreen.kt:367-376; no overlap check); `draftLife` (:995/:1002; blank days→all days).
- Live read `liveState` (:581) → `blockAt` (:573; yesterday+today plans, start incl./end excl.) → `ensureDay` (:470) → `codePlan` (:407/:429-435) → `expandBlock` (:369/:375; before-noon sleep→d+1, legacy Life.kt:23).
- Fallback `CompanionEngine.liveState` (Engine.kt:234-235) → `Timing.Schedule.baseState` (Timing.kt:32) on failure: seed only, names "at work" (Timing.kt:48), no overnight work, blank workDays→none (vs weekdays `defaultRoutine`; all days `days()`).
- Display `TheirPage.today/routineAndHours/rightNow` (TheirPage.kt:35/:41/:198); `RoutineHoursScreen` (LifeScreen.kt:196) "Add a block" — brief labels (Add hours/Varies/No fixed hours/Regular commitment/Assign/Clear) + persistent block IDs absent → GAP.

## Anchors (8)

1. Model.kt:142 `SimpleSchedule`
2. LifeEngine.kt:78 `routine()`
3. LifeEngine.kt:1277 `defaultRoutine`
4. LifeEngine.kt:369 `expandBlock` (:375)
5. LifeEngine.kt:581 `liveState` (+:573 `blockAt`)
6. Timing.kt:32 `Schedule.baseState` (Engine.kt:235)
7. LifeTest.kt:71 `routineComesFromTheTimetableUntilItHasItsOwn`
8. UsualHoursTest.kt:43 `changingSleepMovesTonightsSleepBlockAndNothingElse`

## Ordered change map

1. `expandBlock`/`codePlan` clip overnight tails at midnight → split per local date; weekday = start day; translate legacy sleep rule once. Miss: Sat 00:01–02:00 FREE in shift. Test: SH-02…08.
2. `replanFrom` (:465) deletes plans ≥ d only → recompute today+upcoming on save; reconsider crossing neighbours (Sun→Mon). Miss: stale Sunday tail. Test: liveState ±DayPlan ±fallback (GAP).
3. `planUsualHours` (:265) clash check; `BlockSheet` none; `paint` (:387) duration-sorted → reject equal endpoints/invalid times/1-min overlap in block editor; guard paint order. Miss: overlap painted over. Test: UsualHoursTest.kt:139 + ED-01…04.
4. Fallback reads seed only → fallback = live read on same block, exact times. Miss: phantom job. Test: forced-failure test (GAP).
5. `defaultRoutine`/`draftLife` fabricate commute+lunch; blank days→all days → seed only sleep 23:45–07:30 editable; no fabricated lunch/commute; unknown flexible. Miss: phantom weekend job. Test: LifeTest.kt:71 changes.
6. Screen: groups + "Add a block" → prescribed labels + persistent block IDs; SimpleSchedule legacy-only. Miss: legacy periods unlabelable. Test: UI test absent (GAP).

## GAPs

G1 overnight tail dropped + Sat 03:00 sleep→Sunday (SH-03…08, SH-10…13) vs brief. G2 fallback seed-only (SH-02…05, MI-01/02). G3 equal endpoints/invalid times not rejected everywhere (ED-03/04). G4 block editor saves overlaps (ED-02). G5 no zone-change invalidation (ZN-01). G6 no `tagRoutinePlan` test (TG-01). G7 labels/IDs absent.

Clock expansion `A5b-clock.tsv`: 26 rows, Asia/Kolkata, Fri 2027-01-08 → Mon 2027-01-11 (weekdays verified). Fixtures SHIFT (Fri 22:00→Sat 02:00 away shift; Sat 03:00–10:00 sleep; Sat 02:00 adjacent block; Sun→Mon repeat) and MIRA (Mon/Wed 10:00–12:00 nearby study; Sat 08:00–14:00 away work, no commute). Columns: read date/time, zone, block start/end dates, phone, expected availability, next transition, builder/read/fallback, status.
