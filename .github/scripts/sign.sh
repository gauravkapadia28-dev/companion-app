#!/usr/bin/env bash
# Signs the release APK. Usage: sign.sh <unsigned.apk> <signed.apk>
#
# The app moves from the old sideload key (whose password was in this repo) to a new key whose password
# lives only in the repository secret SIGNING_PASSWORD. Android's key rotation (APK signature scheme v3,
# Android 9+) carries a lineage that says the new key takes over from the old one, so updates keep
# installing over earlier builds and keep their data. The old key loses the right to sign updates.
#
#   - app/signing/release.p12 exists: sign with the new key and the lineage.
#   - SIGNING_PASSWORD is set but there's no new key yet: make the new key and the lineage once, commit
#     them, remove the old key from the tree, then sign with the new key.
#   - Neither: sign with the old key, and rehearse the rotation with a throwaway password so a mistake
#     shows here before it matters.
set -euo pipefail

IN="$1"; OUT="$2"
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
APKSIGNER="$BT/apksigner"; ZIPALIGN="$BT/zipalign"
NEW_KS=app/signing/release.p12
LINEAGE=app/signing/lineage.bin
OLD_KS=app/sideload.keystore
OLD_PASS=companion-sideload
ALIAS=companion

ALIGNED=$(mktemp --suffix=.apk)
"$ZIPALIGN" -f -p 4 "$IN" "$ALIGNED"

make_key() { # <keystore> <password env var>
  keytool -genkeypair -keystore "$1" -storetype PKCS12 -alias "$ALIAS" -keyalg RSA -keysize 4096 \
    -validity 36500 -dname "CN=Companion" -storepass:env "$2" -keypass:env "$2" >/dev/null
}

rotate() { # <new keystore> <password env var> <lineage out>
  "$APKSIGNER" rotate --out "$3" \
    --old-signer --ks "$OLD_KS" --ks-key-alias "$ALIAS" --ks-pass "pass:$OLD_PASS" \
      --set-installed-data true --set-shared-uid true --set-permission true --set-auth true --set-rollback false \
    --new-signer --ks "$1" --ks-key-alias "$ALIAS" --ks-pass "env:$2"
}

sign_new() { # <keystore> <password env var> <lineage> <out>
  "$APKSIGNER" sign --ks "$1" --ks-key-alias "$ALIAS" --ks-pass "env:$2" \
    --lineage "$3" --min-sdk-version 29 --rotation-min-sdk-version 28 --v1-signing-enabled false --v2-signing-enabled false --out "$4" "$ALIGNED"
}

check() { # <apk> <expected lineage size>
  local out; out=$("$APKSIGNER" verify --verbose --print-certs "$1")
  echo "$out" | grep -E "Verified using|Number of signers|Signer.*certificate SHA-256" || true
  if [ -n "${2:-}" ]; then
    "$APKSIGNER" lineage --in "$1" --print-certs | grep -c "certificate SHA-256" | grep -qx "$2" \
      || { echo "The APK doesn't carry a lineage of $2 keys"; exit 1; }
    echo "Lineage: $2 keys (old key, then the new one)"
  fi
}

if [ -f "$NEW_KS" ]; then
  [ -n "${SIGNING_PASSWORD:-}" ] || { echo "app/signing/release.p12 is here but the SIGNING_PASSWORD secret is missing"; exit 1; }
  sign_new "$NEW_KS" SIGNING_PASSWORD "$LINEAGE" "$OUT"
  check "$OUT" 2
elif [ -n "${SIGNING_PASSWORD:-}" ]; then
  echo "Switching to the new signing key (one time)."
  mkdir -p app/signing
  make_key "$NEW_KS" SIGNING_PASSWORD
  rotate "$NEW_KS" SIGNING_PASSWORD "$LINEAGE"
  sign_new "$NEW_KS" SIGNING_PASSWORD "$LINEAGE" "$OUT"
  check "$OUT" 2
  git rm -q "$OLD_KS"
  git add "$NEW_KS" "$LINEAGE"
  git -c user.name=ci -c user.email=ci@users.noreply.github.com commit -qm "Switch to the new signing key

The new key's password is only in the SIGNING_PASSWORD secret. The lineage lets builds signed with it
install over earlier ones, and the old key can no longer sign updates."
  git push -q origin "HEAD:${GITHUB_REF}"
  echo "Committed the new key and lineage, and removed the old key from the tree."
else
  echo "No SIGNING_PASSWORD secret yet: signing with the old key."
  "$APKSIGNER" sign --ks "$OLD_KS" --ks-key-alias "$ALIAS" --ks-pass "pass:$OLD_PASS" --min-sdk-version 29 --out "$OUT" "$ALIGNED"
  check "$OUT"
  echo "Rehearsing the switch with a throwaway key:"
  TMP=$(mktemp -d); export REHEARSAL_PASS=$(head -c 24 /dev/urandom | base64)
  make_key "$TMP/new.p12" REHEARSAL_PASS
  rotate "$TMP/new.p12" REHEARSAL_PASS "$TMP/lineage.bin"
  sign_new "$TMP/new.p12" REHEARSAL_PASS "$TMP/lineage.bin" "$TMP/rehearsal.apk"
  check "$TMP/rehearsal.apk" 2
  rm -rf "$TMP"
fi
