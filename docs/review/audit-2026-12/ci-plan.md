1. Separate branch CI from APK releases — M / yes / files + owner clicks.
   Files: Set `build.yml` to `permissions: {contents: read}`; remove signing and publication. Add `release.yml`, triggered by pushes to `main`, with a secret-free APK build and a separate `environment: release` publish job with `contents: write`. Sign only the APK from that run.
   Click: Settings → Environments → `release` → Selected branches and tags: allow only the `main` branch. Move `SIGNING_PASSWORD` there and delete its repository copy. Settings → Rules → Rulesets: require PRs and passing CI on `main`, without requiring a second reviewer. If your plan lacks private-repo environment restrictions, keep signing local.
   ELI5: Agent branches can test the app without getting the keys to ship it.
   https://github.com/luca-ramseyer/raml-kql/commit/f563cb85b220dd289cf2060173ff93bc1434eb88#1

2. Protect behaviour tags — S / yes / files.
   Move tag creation into the main release job. Resolve existing `behaviour-vN` to its commit: same as `GITHUB_SHA` means success; different means fail. Create only on confirmed absence; refetch on a creation conflict.
   ELI5: A draft cannot claim a version number that phones trust.

3. Replace `ci-logs` pushes — S / yes / files.
   Use SHA-pinned `actions/upload-artifact` with `if: always()`, `path: build.log`, and `retention-days: 7`.
   ELI5: Each run keeps its own log without needing write access.

4. Pin actions — S / yes / files.
   Replace both `setup-java@v5` references and `setup-gradle@v5` with reviewed full upstream commit SHAs.
   ELI5: CI runs the exact action code you reviewed.
   https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions

5. Isolate update-server credentials — M / later, before enabling / files + owner clicks.
   Hard-code `main` for push and dispatch jobs. Run Gradle in a secret-free job; make publication depend on it. Click: create a main-only `behaviour-release` environment and move signing/upload secrets there; map them only to their respective steps.
   ELI5: Tests never get the keys to publish updates.

6. Verify SSH identity — S / later, before SSH use / files.
   Commit an out-of-band verified `known_hosts` entry; replace `ssh-keyscan` with `StrictHostKeyChecking=yes` and `UserKnownHostsFile` pointing to it.
   ELI5: CI checks the server’s ID before uploading.

7. Publish one signed manifest — L / later / files.
   Update publisher and clients for one envelope containing manifest bytes and signature; upload bundles first, then PUT the envelope to S3 or rename it in place over SSH.
   ELI5: Phones always get matching instructions and proof.

8. Input cleanup — S each / later / files.
   Disable globbing and validate revoke tokens as digits (filenames aren't versions). Use `toIntOrNull()` with a clear error (bad run numbers get explained). Java-escape `UPDATE_SERVER` (special characters stay intact).