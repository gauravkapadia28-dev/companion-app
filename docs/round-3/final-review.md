# Round 3 independent review

Reviewed the local companion-app changes on top of 3a16204, including the untracked sources. The audit and repair handoff are historical records. This review covers the follow-up fixes before the owner tries the app.

## Follow-up changes

- **Reply delivery.** A silent honesty retry could discard the fallback at scheduling time. A denial could also survive alongside it. The final check now examines the filtered text, delivers a written fallback on its own when needed, and keeps crisis responses separate. A transaction commits the reply bubbles, completion marker and associated state together. The interruption test fails a write during the second bubble and recovers the complete reply once. This protects local delivery, not remote billing if a request is interrupted.
- **Privacy.** The previous picture filter passed unrelated biography through if it lacked known warning words. Profile descriptions now contribute recognized visual traits only. This can omit unusual descriptions. The separate appearance and scene inputs still use filtering, so no general guarantee of anonymization applies to arbitrary prose. The Why view derives field explanations locally instead of storing arbitrary decision-model explanations. It retains exclusions from the first selection pass.
- **Editing.** The picker now considers all fields for recommendations and conflicts. Removal and Undo act on the field that owns the choice. A cross-field warning permits keeping both choices. Changing an interest's frequency replaces its previous frequency, and removing the interest removes that dependent detail.
- **Restore.** The original cancellation requests did not wait for active work to stop. All five Android worker types now run through the same background scope as the app. Restore waits for jobs to finish cancellation before replacing files. A failed swap gives the app a usable scope again and reschedules work. JVM tests simulate worker cleanup, cancellation and failed replacement. They do not exercise Android file replacement or process restart.
- **Windows tooling.** The update tests locate Git for Windows tools and use the installed Python interpreter on this machine. No temporary python3.exe copy or permanent PATH change is needed.

## Verification on 19 December 2026

With ANDROID_HOME set to the local SDK and LIVE_PROBES disabled, `.\gradlew.bat --offline --console=plain --continue -PwithApp=true :core:test :app:assembleDebug` succeeded. Across 96 classes, 675 tests passed and one live probe was skipped. There were no failures or errors. All three update server tests passed without a temporary shim. The working tree passed `git diff --check`.

The debug APK at `app/build/outputs/apk/debug/app-debug.apk` is 34,382,008 bytes. Android build tools verified its v2 signature and reported package com.companionapp, version 0.1.1, code 1, minimum API 29. The archive passed its integrity check and all 65 bundled behaviour files matched the workspace byte for byte.

SHA-256 `7498e14abe02cfeca685ec9b7951eb3026a548e921b66c15ebf7396c3aeeeb29`

## Boundaries

No live provider calls, device installation, release, behaviour bump, signing configuration change, database schema change or multi-companion migration. The non-ZDR decision fallback stays inactive. The existing friction setting continues to suppress proactive openings during friction. Behaviour stays at 24. The default debug APK shares its application ID with the release app. Keep an existing installation intact if Android rejects an update.
