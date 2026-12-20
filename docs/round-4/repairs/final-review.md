# Companion · Round 4 final local review

All six handoffs are present. Review included uncommitted and new files on 31a40e5.

## Corrections and decisions

- WeekSection previously persisted schedule changes while the user was editing. Removal now changes the draft only. Saving detaches removed activities in the card transaction and keeps the scheduled hours and labels. Delete or change the blocks separately under Routine and hours. Undo restores the previous links when the week and links have not diverged. Retire removed numeric activity IDs to prevent a replacement inheriting the old schedule. Added a regression covering removal, re-add, commit and Undo.
- Show full assertions on all 103 outstanding catalogue review items and six side activities, including the existing no-side-work choice. Preserve old IDs and meanings. Retain the existing split IDs, volunteer wording and archived retirement detail. Avoid new tutor duplicates or interpreting a city college as a student or driving as a commute. Place and commute search shortcuts remain outside week search. Verify search relevance with a user on device. Import and restore now explain their different scopes at entry.
- The final APK's bundled option files and week content were decoded and compared with the working sources. The catalogue contains 1,063 qualifying options and 22 qualifying side choices. No behaviour version changed. A separately cached newer behaviour bundle can affect what an installed app displays.

## Verification

Offline core suite and debug assembly passed. XML recorded 921 tests in 133 suites, zero failures or errors and one skipped live probe. Still to check on Android are actual picker timings, rapid taps, keyboard and accessibility, rotation, notifications, restore interruptions and real SQLite replay across restart.

## Cross-app checks

A local JVM probe used Companion’s LinkSender and LinkReturn with Companion 2’s LinkV2Receiver, ChangeReview and ReturnCodec. It used the LinkCasesTest synthetic store and fake clock, with no network. All 24 combinations passed. The 16 masks covered voice replacement, adding an interest, memory and relationship note. Eight additional masks substituted relationship kind. The empty selection produced no approval. Every other packet carried only the selected test markers, applied once and returned UNCHANGED on exact replay. The probe ran under the main app's ignored build directory. It exercised the actual core implementations without Android IPC.

## Release decision

Local development build only. Both debug APKs were signed by the Android debug certificate, which matches neither pinned peer. These APKs cannot demonstrate phone-to-phone Sync. Preserve both production pins. For release evidence, use a trusted pair and a wrong-signer control on isolated Android devices. Exercise actual URI permissions, cancellation during read, lost activity results, process restart and manual replay. No device was connected via adb and the SDK has no emulator or system image. No live providers, paid calls, release signing, version bump or publication were used.
