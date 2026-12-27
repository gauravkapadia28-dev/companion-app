# Companion

A private Android companion that texts like a close friend or partner, built to the design doc
"An AI companion: what exists, and a combined design".

Start with the [Round 5 integration checkpoint](docs/round-5/handoff.md).

## Layout

- `app/` is the Android shell in Kotlin and Jetpack Compose: the screens, the SQLite store,
  notifications, scheduling and the encrypted OpenRouter key.
- `core/` is plain Kotlin with no Android in it: the exchange loop, timing, typing slips, voice
  polishing, guardrails and the OpenRouter router with its cost log and daily cap. It has its own
  tests (`./gradlew :core:test`).
- `behaviour/` is the behaviour layer: prompts as text and dials as JSON. The app ships with this
  copy; a later build syncs it from this repository when the app opens.

## Building

Pushes to `main` and `claude/**` are tested and built on GitHub Actions. To publish an app, run **Build app** by hand on
`main` with **publish** ticked. The build appears under Releases as `companion-<n>.apk`; open it on the phone to install or update. The release APK is signed on CI by
`.github/scripts/sign.sh`. Builds up to 9 were signed with `app/sideload.keystore`, whose password
was in this repository. Once the `SIGNING_PASSWORD` repository secret exists, CI makes a new key
locked with that password, commits it to `app/signing/` with a key-rotation lineage, and removes
the old key. Android (9 and later) then accepts builds signed with the new key as updates over the
old ones, so your data stays, and the old key can no longer sign updates.

Locally, `./gradlew :core:test` runs without an Android SDK, and `tools/check-app.sh` compiles the screens without one. The app module is included on CI or
with `-PwithApp=true` when an Android SDK and Google's Maven repository are available.

## Behaviour updates from your own server (built, off by default)

Phones take newer behaviour releases from the GitHub repo (a read-only token in Settings), as before. A second
route is ready for when the app goes to other people: signed releases served as plain files from a server you
control. `scripts/make_update_key.sh` makes the signing key pair; the public half goes in
`app/src/main/assets/update-keys/`, the private half in the secret `BEHAVIOUR_SIGNING_KEY`.
`scripts/publish_behaviour.py` builds and signs a release, and `.github/workflows/publish-behaviour.yml` publishes
it once its variables and secrets exist (it lists them). A phone uses the server only after "Update server" is
picked in Settings, and only takes a release whose signature matches a key its build carries. The design doc's
"Sharing the app" tab has the whole plan.

## Privacy

Your OpenRouter key is entered in the app, encrypted with the Android keystore, and never stored
here. Every model call asks OpenRouter for zero-retention providers only (`provider.zdr = true`,
`data_collection = deny`).
