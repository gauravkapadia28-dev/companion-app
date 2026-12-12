# Companion

A private Android companion that texts like a close friend or partner, built to the design doc
"An AI companion: what exists, and a combined design".

## Layout

- `app/` is the Android shell in Kotlin and Jetpack Compose: the screens, the SQLite store,
  notifications, scheduling and the encrypted OpenRouter key.
- `core/` is plain Kotlin with no Android in it: the exchange loop, timing, typing slips, voice
  polishing, guardrails and the OpenRouter router with its cost log and daily cap. It has its own
  tests (`./gradlew :core:test`).
- `behaviour/` is the behaviour layer: prompts as text and dials as JSON. The app ships with this
  copy; a later build syncs it from this repository when the app opens.

## Building

Pushes build on GitHub Actions. Each successful build is published under Releases as
`companion-<n>.apk`; open it on the phone to install or update. The app is signed with
`app/sideload.keystore` so every build installs over the last one and keeps your data. That key
only matters for this private repository's sideloaded builds; it is not used anywhere else.

Locally, `./gradlew :core:test` runs without an Android SDK. The app module is included on CI or
with `-PwithApp=true` when an Android SDK and Google's Maven repository are available.

## Privacy

Your OpenRouter key is entered in the app, encrypted with the Android keystore, and never stored
here. Every model call asks OpenRouter for zero-retention providers only (`provider.zdr = true`,
`data_collection = deny`).
