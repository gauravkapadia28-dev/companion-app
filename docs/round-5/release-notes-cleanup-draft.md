# Round 5 · Release Notes Cleanup Draft (`P6-04` / PR 29 Card 8.3)

> **Status:** Draft for explicit owner sign-off. **No GitHub releases or tags have been edited, published, or deleted.**
> **Inventory source:** Local git tags (`git tag --list --sort=-creatordate`, offline).

## Policy (Q10 / PR 29 Card 8.3)

1. Mark all pre-newest app build releases **`SUPERSEDED`**.
2. Mark the **six historical builds containing the retired private module** **`DO NOT USE — retired private module`**.
3. **Never delete any release or tag without explicit owner approval.**

---

## Release Inventory (from local tags)

- **Newest app build tag:** `build-251` *(leave active until superseded by the Round 5 release)*
- **Pre-newest app build tags to mark `SUPERSEDED`:**
  - `build-197` down through `build-2` (excluding the six historical builds below, which receive the stronger `DO NOT USE` notice).
- **Behaviour bundle tags (informational — separate from app APK releases):**
  - `behaviour-v24` (newest), `behaviour-v23` down through `behaviour-v7`.

---

## Proposed Notices

### 1. Notice for Pre-Newest App Releases (`SUPERSEDED`)

> **SUPERSEDED** — This build has been superseded by a newer release. Please install the latest release instead.

### 2. Notice for the Six Historical Builds Containing the Retired Private Module (`DO NOT USE`)

> **DO NOT USE — retired private module** — This historical build contained a retired private module that has since been removed from Companion. Do not install or use this build. Upgrade to the latest release; any leftover keys from the retired module are cleaned up automatically.

**Owner confirmation needed before applying to GitHub:**
- [ ] Confirm the exact 6 tag names among `build-2..build-197` that shipped the retired private module (not determinable from offline tag names alone without inspecting remote release assets/notes).
- [ ] Approve editing those GitHub release notes (no releases or tags will be deleted).
