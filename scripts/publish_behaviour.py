#!/usr/bin/env python3
"""Builds a signed behaviour release for the update server.

Writes, under OUT/<channel>/:
  bundles/behaviour-v<N>.json   every file of the behaviour folder, as {"format":1,"version":N,"files":{path: text}}
  manifest.json                 which bundle is current, its SHA-256 and size, the oldest app build it needs, withdrawn versions
  manifest.json.sig             ECDSA P-256 / SHA-256 signature of manifest.json's exact bytes (DER), made with openssl

The server only serves these files. Phones trust nothing in the manifest until the signature checks out against
a public key built into the app (app/src/main/assets/update-keys/*.pem).

Usage:
  publish_behaviour.py --key private.pem --out site [--behaviour behaviour] [--channel stable]
                       [--live-manifest old-manifest.json] [--revoke 9 --revoke 10] [--min-app-build 14]

--live-manifest is the manifest the server serves now (if any): its withdrawn list is carried over, so a
withdrawal is never undone by the next release. With --revoke, the manifest points at the newest release that
isn't withdrawn, and phones using a withdrawn one go back to the one before.
Only the Python standard library and the openssl command are needed.
"""
import argparse
import datetime
import hashlib
import json
import os
import re
import subprocess
import sys

ALLOWED = re.compile(r"^(VERSION|MIN_APP_BUILD|prompts/[a-z0-9_]+\.txt|settings/[a-z0-9_]+\.json)$")


def read_behaviour(folder):
    files = {}
    for root, _, names in os.walk(folder):
        for name in names:
            full = os.path.join(root, name)
            rel = os.path.relpath(full, folder).replace(os.sep, "/")
            if not ALLOWED.match(rel):
                sys.exit(f"refusing to publish {rel}: only VERSION, MIN_APP_BUILD, prompts/*.txt and settings/*.json go in a bundle")
            with open(full, encoding="utf-8") as fh:
                files[rel] = fh.read()
    if "VERSION" not in files:
        sys.exit("the behaviour folder has no VERSION file")
    for rel, text in files.items():
        if rel.endswith(".json"):
            json.loads(text)  # a broken settings file stops the release here, not on phones
    return files


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--key", required=True, help="private key (PEM, P-256)")
    ap.add_argument("--out", required=True)
    ap.add_argument("--behaviour", default="behaviour")
    ap.add_argument("--channel", default="stable")
    ap.add_argument("--live-manifest")
    ap.add_argument("--revoke", type=int, action="append", default=[])
    ap.add_argument("--min-app-build", type=int)
    a = ap.parse_args()
    if not re.match(r"^[a-z0-9-]+$", a.channel):
        sys.exit("channel names are lower-case letters, digits and dashes")

    files = read_behaviour(a.behaviour)
    version = int(files["VERSION"].strip())
    min_app = a.min_app_build if a.min_app_build is not None else int(files.get("MIN_APP_BUILD", "0").strip() or 0)

    revoked = set(a.revoke)
    if a.live_manifest and os.path.exists(a.live_manifest):
        with open(a.live_manifest, encoding="utf-8") as fh:
            live = json.load(fh)
        revoked |= set(live.get("revoked", []))
        if live.get("version", 0) > version and version not in revoked and not a.revoke:
            sys.exit(f"the server already offers {live['version']}, newer than {version}; phones would ignore this")

    chan = os.path.join(a.out, a.channel)
    bundles = os.path.join(chan, "bundles")
    os.makedirs(bundles, exist_ok=True)

    if version not in revoked:
        body = json.dumps({"format": 1, "version": version, "files": dict(sorted(files.items()))},
                          ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        with open(os.path.join(bundles, f"behaviour-v{version}.json"), "wb") as fh:
            fh.write(body)

    # The manifest names the newest bundle present in OUT that isn't withdrawn.
    present = sorted(int(m.group(1)) for n in os.listdir(bundles)
                     if (m := re.match(r"^behaviour-v(\d+)\.json$", n)))
    good = [v for v in present if v not in revoked]
    if not good:
        sys.exit("no release left to offer: every bundle in the output folder is withdrawn")
    current = good[-1]
    with open(os.path.join(bundles, f"behaviour-v{current}.json"), "rb") as fh:
        body = fh.read()
    if current != version:
        min_app = json.loads(body)["files"].get("MIN_APP_BUILD", "0").strip() or 0

    manifest = {
        "format": 1,
        "channel": a.channel,
        "version": current,
        "minAppBuild": int(min_app),
        "bundle": f"bundles/behaviour-v{current}.json",
        "sha256": hashlib.sha256(body).hexdigest(),
        "size": len(body),
        "publishedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "revoked": sorted(revoked),
    }
    mpath = os.path.join(chan, "manifest.json")
    with open(mpath, "w", encoding="utf-8") as fh:
        json.dump(manifest, fh, indent=2)
        fh.write("\n")
    subprocess.run(["openssl", "dgst", "-sha256", "-sign", a.key, "-out", mpath + ".sig", mpath], check=True)
    print(f"{a.channel}: offers behaviour-v{current}" + (f", withdrawn {sorted(revoked)}" if revoked else ""))


if __name__ == "__main__":
    main()
