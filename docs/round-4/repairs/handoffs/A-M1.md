# A-M1 · MiMo V2.6 Pro · readiness, transfer consistency, URI lifecycle, receipts

Status: **complete**. A1, A2 and the A8 return boundary are implemented, L01–07 run green with a fake
peer, and the recovery probes (P1/P5/P6 and the A2 boundary list) are recreated as JVM tests. All prior
dirty A7/A8 work is preserved; the only pre-existing files touched are the ones named below, with the
documented token-lifecycle test adjustments. Offline: `:core:test` 871 tests, 1 gated skip, 0 failures
(audit reference 847 + 24 new); `-PwithApp=true :app:assembleDebug` succeeds.

## Status per task

| Task | Status | Where |
|---|---|---|
| A1 one readiness decision (5 states) | done | `core/.../Readiness.kt` (new), `CompanionEngine.readiness()` |
| A1 gates: recover/mutate pending turn, schedule, execute, dispatch | done | `Engine.kt` (`recoverPendingWork`, `retryPendingReview`, `runDueExchange`, `runExchangeNow`), `CompanionApp.kt`, `ExchangeScheduler.kt`, `MemoryScheduler.kt`, `OutreachAlarm.kt` |
| A1 generation boundary / drop late callbacks | done | `Readiness.storeGeneration/bumpStoreGeneration`, `Engine.generationIsCurrent/adoptStoreGeneration`, bumped at the restore boundary in `CompanionApp.initialize` |
| A1 preserve pending work while blocked; one recovery path | done | gates return `null`/`Nothing` without touching due/force/pending markers |
| A1 probe P1 (counting fake text + image providers) | done | `ReadinessProbeTest` (4 tests) |
| A2 full-source deterministic digest | done | `LinkSnapshot.sourceSignature` + `Digest` (length-delimited typed values, explicit nulls) |
| A2 one consistent view, revision check, busy on churn | done | `LinkSnapshot.build/collectView/pack/digestSource`, `BuildResult.Busy` |
| A2 acknowledged vs tentative edit state, promotion on accepted | done | `LinkAttempt.candidate`, `LinkState.promoteEditState`, `LinkCapabilities.ensure(minNext)`, `LinkSender.planSync/recordResult` |
| A2 unresolved barrier retention, prelaunch failure, cleanup distinction | done | `LinkSender.planSync/recordResult/cleanupOnStartup/discardAttempt` |
| A2 URI lifecycle (serialized open/register, revoke + terminate on disable, replacement, timeout, result, cancellation, restore) | done | `LinkV2Provider` (bounded cancellable pipe), `LinkSender.accessControl` + `AndroidLinkAccess` |
| A2 probes P5/P6 + boundary list | done | `LinkConsistencyTest` (11 tests) |
| A8 lone UTF-16 halves rejected in raw String and decoded escapes | done | `LinkV2.parseReturn(text)`, `LinkV2.hasUnpairedSurrogate`, `ReceiveChangesV2Activity` |
| A8 one serialized return transaction, atomic commit | done | `LinkReturn.apply` (precedence unchanged, all gates rechecked in the transaction) |
| A8 reopen/replay/Undo under simulated failures | done | `LinkReturnTest` r08 legs + `LinkCasesTest` L01/L04 replay legs |
| L01–07 with fake peers | done | `LinkCasesTest` (9 tests, `FakePeer` fixture) |

## Changed paths

Production (new): `core/src/main/kotlin/com/companionapp/core/Readiness.kt`.

Production (edited): `core/.../Engine.kt` (readiness section + gates), `LinkSnapshot.kt` (consistent view,
digest, candidate tokens, Busy), `LinkState.kt` (`LinkAttempt.candidate`, `promoteEditState`),
`LinkSender.kt` (retry comparison, churn busy, candidate persistence/promotion, access hooks),
`LinkCapabilities.kt` (`ensure(minNext)`), `LinkV2.kt` (`hasUnpairedSurrogate`, `parseReturn(text)`),
`LinkReturn.kt` (single-transaction gate order); `app/.../CompanionApp.kt` (readiness, gates, restore
generation bump, access-control wiring), `ExchangeScheduler.kt`, `MemoryScheduler.kt`, `OutreachAlarm.kt`
(worker/scheduler gates), `share/ShareAndroid.kt` (`AndroidLinkAccess`), `share/LinkV2Provider.kt`
(serialized open + bounded pipe), `share/ReceiveChangesV2Activity.kt` (raw-String surrogate gate).

Tests (new): `ReadinessProbeTest.kt` (4), `LinkConsistencyTest.kt` (11), `LinkCasesTest.kt` (9).
Tests (adjusted; both asserted the pre-A2 live-token-mutation behavior that the repair decisions
supersede — D5/P6 and safety A2 "Promote only the matching accepted result"):
`LinkForwardTest.f05UnchangedAdvancesBaseAndRotatesEveryToken` and
`LinkSnapshotTest.localEditsDependenciesAndNewSequencesRotateOnlyWhatTheyShould` now assert the
tentative → accepted → promoted lifecycle explicitly. No other existing test was touched.

## API / data compatibility notes (read this before building on the link or readiness code)

1. **`Readiness` (new, core)** — `Readiness.decide(restoreBlocked, hasStoredCard, cardUnreadable, reviewPending)`
   is the single pure decision; `StoreUnverified / CorruptCard / PendingReview / AbsentSetup / Ready`.
   `allowsWork` is the hard boundary: `CorruptCard`, `StoreUnverified` and `PendingReview` block recover,
   schedule, execute and dispatch. **`AbsentSetup` deliberately allows work** — it keeps the established
   blank-companion exchange path (existing regression tests rely on it; blocking it would be new policy).
   UI routing should keep using `Entry.decide` for screens; both decisions coexist.
2. **`CompanionEngine`** — new: `readiness()`, `generationIsCurrent()`, `adoptStoreGeneration()`.
   `recoverPendingWork()` now returns **null without touching any state** while blocked (pending turn,
   `KEY_FORCE`, cue and messages preserved exactly). `retryPendingReview()` refuses on
   `CorruptCard`/`StoreUnverified` (needs Retry-of-restore or Restore first) and otherwise clears the
   review marker and reconciles once. `runDueExchange()`/`runExchangeNow()` return
   `ExchangeOutcome.Nothing` while blocked and never write `KEY_PENDING_TURN`/`KEY_DUE` on that path.
3. **Store generation** — `Readiness.KEY_STORE_GENERATION` ("readiness.store_generation", absent = 0).
   `CompanionApp.initialize` bumps it and calls `engine.adoptStoreGeneration()` at the restore boundary
   **before** anything is scheduled. An engine created before a bump refuses late work. A-D3 (restore/
   import) must keep the bump + adopt pairing at every store-swap boundary.
4. **`LinkSnapshot`** — `sourceSignature(store, card, now, options = emptyMap(), weekContent = EMPTY,
   tags = emptyList())` gained three defaulted parameters (pass them from `planSync`-like callers or the
   digest will miss option/week-driven facts). It returns `""` on a churning read; treat `""` as unknown
   and force a fresh snapshot. `BuildResult` gained **`Busy`** — every `when` over it must handle it
   (bounded churn is a recoverable busy state, never `TooLarge`, never approximate equality). `Built`
   gained `candidateEdit: LinkEditState` (tentative tokens). **`build` is now pure with respect to live
   tokens** — it never writes `companionlink.edit`.
5. **Edit-token lifecycle (behavioral change, mandated by A2/D5/P6)** — `LinkState.editState` is the
   **acknowledged** record and only advances when `LinkSender.recordResult` accepts a matching result
   (APPLIED, UNCHANGED and PARTIAL all promote via `LinkState.promoteEditState`). Tokens inside a packet
   are **tentative** until its result is accepted; a TOO_LARGE refusal, failed staging, exception or
   definite rejection leaves the acknowledged record untouched; `LinkCapabilities.ensure(..., minNext)`
   floors the mint so IDs issued to a launched attempt are never reused (the outstanding attempt's
   candidate is the floor). A local edit during flight still fails `tokenMatches` after acknowledgement
   (version drift). Peer-visible consequence: pending approvals die when a newer base is acknowledged
   (L03), exactly as link-v2 requires.
6. **`LinkAttempt`** — new persisted field `candidate: LinkEditState?` (old markers decode as null and
   keep the acknowledged record as-is). It travels with sequence, fingerprint and transfer binding and is
   cleared on resolution. `sourceRevision` is now the full-source digest; a legacy/empty `sourceRevision`
   forces a fresh snapshot (never an approximate match).
7. **`LinkSender`** — new message `RETRY_BUSY` (local churn/prelaunch-replacement busy; distinct from the
   peer-busy copy), and `accessControl: LinkAccessControl?` (volatile hook). The app installs
   `com.companionapp.share.AndroidLinkAccess` in `initialize`; it revokes the temporary URI read grant
   first and then terminates active delivery on disable, replacement, timeout, result, cancellation and
   restore. Do not call `LinkProviderStreams.register` — it is gone; reads go through
   `LinkProviderStreams.openBounded(scope, transfer, file)` (cancellable bounded pipe; closing it stops
   delivery even when a duplicated fd escaped; bytes already read cannot be recalled).
8. **`LinkV2`/`LinkReturn` (A8)** — `LinkV2.hasUnpairedSurrogate(String)` is public;
   `parseReturn(text)` rejects a lone UTF-16 half in the raw String **before** UTF-8 conversion (no `?`
   substitution), and StrictJson already rejects unpaired halves in decoded `\u` escapes. Valid pairs pass
   untouched. `ReceiveChangesV2Activity` applies the same raw-String gate before conversion — keep it if
   the activity is edited. `LinkReturn.apply`'s signature is unchanged; the L1 order is preserved
   (local access → byte ceiling → strict JSON → structure → identity → replay → freshness) and every
   mutable gate is rechecked inside the one store transaction that commits effects, field versions,
   history, receipt and conditional Undo together. Failed members roll back to zero partial effects.
9. **Persisted-state compatibility** — no schema migration needed: `LinkAttempt.candidate` and
   `readiness.store_generation` are new optional keys; receipts (`companionlink.receipt.*`), edit state
   (`companionlink.edit`), base, result and field versions keep their shapes. Receipts stay outside the
   chat/memory/life wipes as before.
10. **For the later DeepSeek integration tests** — the A8 note asks for a supplemental detail added after
    an import to be covered there: `SupplementalDetails`/`add_<topic>` rows created by a return are
    ordinary card `additionalDetails` entries (id prefix `ad`, source `companion2`, own version), so an
    import followed by a return-add must keep both. A-D3/A-D4 should add that case to the import suite.

## Before / after observations (probes)

- **P1 (D1)** — before: `recoverPendingWork` + `runDueExchange` on a corrupt card dispatched to the model
  with the blank fallback (audit observed `providerCalls=2`). After (`ReadinessProbeTest`): corrupt card +
  pending forced turn + durable pending-turn marker, two boots, the worker body invoked directly and due
  timers run → 0 text calls, 0 image calls, 0 fabricated rows; pending turn/force preserved; restoring the
  valid same-store card yields exactly one recovery path and one reply; a second boot replays nothing; a
  different-store restore never moves person one's work; a stale store generation drops late work.
- **P5 (D2)** — before: editing an older message kept `sourceSignature` equal (`retry=true seq=1` reusing
  staged bytes containing edited-away text). After (`LinkConsistencyTest`): fresh ID, higher sequence, no
  replay of the removed text; an equal-length middle edit behaves the same; an unchanged source still
  allows the exact retry within retention.
- **P6 (D5)** — before: a TOO_LARGE build rewrote `companionlink.edit` (`tokenBefore=e4 tokenAfter=e30
  matches=false`). After: the acknowledged token is byte-identical and still matches after the refusal;
  L03's "TOO_LARGE leaves s7 usable" is proven end-to-end in `LinkCasesTest`.
- **D11 (A8)** — before: `parseReturn(String)` substituted `?` for a lone surrogate (`Ok(memory=a?b)`).
  After: raw String and escaped `\ud800` are `Invalid` with zero writes; `😀` applies untouched.

## Commands and results

```powershell
.\gradlew.bat :core:test --offline --rerun-tasks --console=plain   # 871 tests, 1 skipped (gated), 0 failed
.\gradlew.bat -PwithApp=true :app:assembleDebug --offline --console=plain   # BUILD SUCCESSFUL
```

Per-suite (counted from test-results XML): LinkCasesTest 9, LinkConsistencyTest 11, ReadinessProbeTest 4
(24 new; 847 audit reference + 24 = 871), LinkForwardTest 11, LinkReturnTest 17, LinkSnapshotTest 7,
LinkWireTest 5, Round4GapClosureTest 8, ForcedRecoveryTest 9, EntryReviewTest 3, AuditRegressionTest 8,
CompanionShareTest 12 — all green, 0 failures, 1 skip total (the pre-existing gated LiveProbeTest skip; no
live probes were run).

## Outstanding tests and dependencies

- **Device-only (blocked here; decisive follow-up for the Codex hardware pass):** an open racing disable
  and a stalled reader against the new bounded pipe (`LinkV2Provider`), real WorkManager/AlarmManager
  worker gating, `revokeUriPermission` behaviour, and a paired two-app exchange with a wrong-signer caller
  (`peerSignedWithReleaseKey` paths are compile-checked only). SQLite reopen of the R01/R07/R08/Undo
  fixture on `SqliteStore` via androidTest is still open (core uses `InMemoryStore` with a failing-store
  wrapper for the rollback legs).
- **L01 PARTIAL wording** — implemented as decided: two sender omissions + one bad optional row ⇒
  PARTIAL 3, and the exact replay reports PARTIAL 3 again without mutation ("overriding contradictory
  fixture wording").
- **Dependency notes for the next lanes:** A-D1 may rely on `Engine.readiness()`/`Entry.decide` for the
  review/recovery UI and must not re-add pending-turn mutations that bypass the gates. A-D2 must keep
  `LinkCapabilities` as the final authority for tokens/custom labels/protected selections (no parallel
  eligibility logic) and must handle `BuildResult.Busy`. A-D3 (restore/import/keys) must keep
  `Readiness.bumpStoreGeneration` + `engine.adoptStoreGeneration()` + `LinkSender.onRestoredOrReset`
  together at every store-swap boundary and must not resurrect `LinkProviderStreams.register`. A-D4
  should rerun the full suites fresh and count from XML.
- Nothing was committed, pushed, signed or published; no live services, real keys or personal data were
  used. All pre-existing uncommitted work and audit records are untouched.