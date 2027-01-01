# Round 5 · Build, Lint & S00–S17 Verification Record (`P6-03`)

- **Branch:** `work/round-5-integration`
- **Build & Test Date:** 2027-01-01
- **Untouchable Test Suites Modified:** None (`AcceptanceTest.kt`, `SimulationHarnessTest.kt`, `FeelingsSimulationHarnessTest.kt` untouched)
- **Safety Invariants Preserved:** `NonZdrDecision.ALLOWED` untouched; compiled `SafetyFloor` preserved; `EditorProbe` gated behind `BuildConfig.DEBUG` in `MainActivity.kt`.

---

## Automated Verification Results (Offline)

| Command | Result | Notes |
| --- | --- | --- |
| `.\gradlew.bat -PwithApp=true --offline --no-daemon --console=plain :core:test` | **PASSED (1,539 / 1,539, 0 failures, 1 skipped)** | Includes `AcceptanceTest`, `SimulationHarnessTest`, `FeelingsSimulationHarnessTest`, `UpdateServerTest` (3/3), `Phase0SafetyTest`, `DataInventoryTest`, `StorageV6Test`, `DynamicContextMemoryTest`, `ForgetLeakageAndEmulationTest`, `ContextMemoryBenchmarkTest`, `ReplyContextBaselineTest`, `FeelingsRedesignTest`, `SupplementalDetailMigrationTest`, `GuideTest`, `B05GuideTest`, `GuideLabelConsistencyTest`, `SyncRepairTest`, `CompanionShareTest`, `ChatEngineTest`, `GroundworkTest`. |
| `.\gradlew.bat -PwithApp=true --offline --no-daemon --console=plain :app:assembleDebug` | **PASSED** | Debug APK assembled cleanly. |
| `.\gradlew.bat -PwithApp=true --offline --no-daemon --console=plain :app:assembleRelease` | **PASSED** | Release APK assembled cleanly (`EditorProbe` disabled via `BuildConfig.DEBUG`). |
| `.\gradlew.bat -PwithApp=true --offline --no-daemon --console=plain :app:lintRelease` | **0 real code errors** | 13 errors reported are exclusively the known Compose BOM `2024.12.01` `ProduceStateDoesNotAssignValue` false positives (`ChatScreen.kt` ×8, `FeelingsScreen.kt` ×1, `PicturesScreen.kt` ×3, `TheirPageScreen.kt` ×1). |

---

## S00–S17 & B16/B17 Verification Matrix

Items verified by automated `:core:test` + `:app:assemble*` are marked `[x]` with their test coverage; interactive emulator / physical-phone UI checks remain `[ ]` open until executed on device.

- [x] **Core S00–S17 logic, storage v6, safety, privacy, context/memory, feelings, guide & sync:** Verified offline across all 1,539 `:core:test` cases (`Phase0SafetyTest`, `DataInventoryTest`, `StorageV6Test`, `DynamicContextMemoryTest`, `ForgetLeakageAndEmulationTest`, `ContextMemoryBenchmarkTest`, `FeelingsRedesignTest`, `SupplementalDetailMigrationTest`, `GuideLabelConsistencyTest`, `B05GuideTest`, `UpdateServerTest`, `SyncRepairTest`, `CompanionShareTest`, `AcceptanceTest`, `SimulationHarnessTest`, `FeelingsSimulationHarnessTest`).
- [ ] **S00-A/B/C (Device/Emulator):** `Welcome` `Connect API keys` across process restore (`Screens.KEYS` allowlist); `Background work` toggles OFF and survives restart; Recovery `Restore` via `IsolatedRestoreScreen`.
- [ ] **S01–S08 (Device/Emulator):** Name-only start, `SuggestField` stays open on typing, `heightCm` cm↔ft+in, 14 presets + opt-in portrait preview, Two Leelas split, `TagOfferCards`.
- [ ] **S09 (Device/Emulator):** Excluded interest searchable offline + listed in `LookingThingsUpScreen` (`Allow again`); `strictScoutBlocklist` defaults OFF (Q4); `FoundThings` rejects non-http(s) URLs.
- [ ] **S10, S12 (Device/Emulator):** End job vs mistake, end-only shift, overnight shift + break, dinner move returns to Asha.
- [ ] **S11 (Device/Emulator):** `Never use the word` between bubbles + notification; vague Retry asks `"Apply just to this reply, or usually?"`.
- [ ] **S13 (Device/Emulator):** Both overflow `"Ask helper"` and floating `HelperFab` (Q7); `"What will be shared?"` omits chat/memories; partial accept survives process kill.
- [ ] **S14 (Device/Emulator):** `"blue tin"` rename/move/delete passage survival; auto-migrated `SupplementalDetail`.
- [ ] **S15-A/B/C (Device/Emulator):** 500-msg 140-char dated quote; `linkPreviews = false` makes 0 calls & loads on tap (Q9); kept `KIND_PICTURE` supports `Reply`/`Save to phone`/`Delete`/`Why` without text edit; `Restore original` warns on forgotten text; `Save cap` & `ChoiceNumberField` persist on Back; `Keys` wraps both roles & quotes `"Reply with the single word: ok"`; `Automatic` un-pin; A→B→A Retry single charge.
- [ ] **S16 (Device/Emulator):** `MemoryScreen` state preserved across `MEMORY_ITEM` + Back; `"Pin it (prioritise when relevant)"`; immediate Pin Undo not clobbered by Save; tombstones follow `B10.4`; `WhyScreen` opens exact `MEMORY_ITEM` by ID and compares `current.version > ref.version`; Forget 8:10 / Undo review 8:40.
- [ ] **S17-A/B (Physical Phone):** `TodayScreen` `Now`/`Coming up`/`Earlier`, `"Active hurt"` clear on IO + `clearEmotion(HURT)` + Undo, `"Edit this visit"`, rotation survival; `PictureSettings.spontaneousEnabled` off blocks spontaneous pictures while allowing requested pictures; Wednesday 9 pm 2 wakes = 1 send / 9:05 = 1 / 9:15 = Missed, Doze, reboot, denied notifications.
- [ ] **B16, B16.5, Card 7.3 & B17 (Device/Emulator):** 3-way card import, truncated ZIP rejected, `ShareScreen` `ON_RESUME` refresh; signed behaviour update rollback; Bio correction leak check across Pictures/Scout/Share; unified `Guide`, Owner Journeys A & B, release build `EditorProbe` disabled (`!BuildConfig.DEBUG`).
