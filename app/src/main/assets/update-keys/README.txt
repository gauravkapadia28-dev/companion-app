Public keys that behaviour releases from the update server must be signed with, one PEM file each (*.pem).
Make a pair with scripts/make_update_key.sh and commit only the public half here. With no .pem file, the
app never takes a release from a server, whatever address is set.
