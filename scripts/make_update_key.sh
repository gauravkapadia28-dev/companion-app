#!/usr/bin/env bash
# Makes the key pair that signs behaviour releases for the update server. Run it once on your own computer.
#
#   scripts/make_update_key.sh update-key-1
#
# It writes update-key-1.private.pem (keep it safe and never commit it; put its contents in the repository secret
# BEHAVIOUR_SIGNING_KEY) and update-key-1.pem (the public half: commit it to app/src/main/assets/update-keys/,
# and the next app build trusts releases signed with it). Keeping two public keys there lets you change keys
# later without stranding phones: ship the new public key in an app build first, then start signing with it.
set -euo pipefail
NAME="${1:-update-key-1}"
[ -e "$NAME.private.pem" ] && { echo "$NAME.private.pem already exists"; exit 1; }
umask 077
openssl ecparam -name prime256v1 -genkey -noout | openssl pkcs8 -topk8 -nocrypt -out "$NAME.private.pem"
umask 022
openssl ec -in "$NAME.private.pem" -pubout -out "$NAME.pem" 2>/dev/null
echo "Private key: $NAME.private.pem (secret BEHAVIOUR_SIGNING_KEY; not for the repo)"
echo "Public key:  $NAME.pem (commit to app/src/main/assets/update-keys/)"
