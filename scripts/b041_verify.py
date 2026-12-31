"""One command for the B04.1 device check on a fresh disposable emulator.

    python -X utf8 scripts/b041_verify.py --serial emulator-5554 --disposable

Runs the core tests, builds and installs the debug APK, runs the unchanged benchmark
(scripts/b041.py) for all eight cases, the quote-return check for both editors and the
reopen diagnostic. Writes docs/round-5/b041-verify.json and b041-trace-after.json.
A failed stage is recorded and the later ones still run. Clears all Companion data.
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys

import b041_trace as trace
from b041 import APP, adb_path, require

ROOT = trace.ROOT
RESULT = ROOT / "docs" / "round-5" / "b041-verify.json"
AFTER = ROOT / "docs" / "round-5" / "b041-trace-after.json"
TARGETS = {"cold": 800, "warm": 200, "check": 100, "search": 150}  # P95, ms
SAMPLES = {"cold": 10, "warm": 30, "check": 50, "search": 50}
CASES = [(c, s, p) for p in (0, 150) for s in ("creation", "editing") for c in "AB"]
SECRETS = ("DEEPSEEK_API_KEY", "OPENROUTER_API_KEY", "MISTRAL_API_KEY", "LIVE_PROBES", "UPDATE_GOLDEN")


def judge(records):
    """The acceptance table from a b041.py log. Missing or short rows are never a pass."""
    found = {(r["candidate"], r["state"], r["picks"], r["metric"]): r
             for r in records if r.get("event") == "summary" and not r.get("smoke")}
    rows, missing = [], []
    for case in CASES:
        for metric, target in TARGETS.items():
            row = found.get(case + (metric,))
            if row is None or row["n"] != SAMPLES[metric]:
                missing.append(" ".join(map(str, case + (metric,))))
                continue
            rows.append(dict(candidate=case[0], state=case[1], picks=case[2], metric=metric,
                             median=row["median"], p95=row["p95"], target=target, met=row["p95"] <= target))
    verdicts = {}
    for candidate in "AB":
        short = any(m.startswith(candidate) for m in missing)
        missed = [r for r in rows if r["candidate"] == candidate and not r["met"]]
        verdicts[candidate] = "not_met" if missed else "incomplete" if short else "met"
    return {"rows": rows, "missing": missing, "candidates": verdicts,
            "blocked": [r.get("reason", "")[:300] for r in records if r.get("event") == "blocked"]}


def stage(command, **options):
    """Run one step. Output stays on the console. Returns whether it succeeded."""
    print("\n>>> " + " ".join(Path(str(part)).name for part in command), flush=True)
    try:
        return subprocess.run([str(part) for part in command], cwd=ROOT, **options).returncode == 0
    except OSError as error:
        print(trace.clean(error))
        return False


def script(name, *arguments):
    return [sys.executable, "-X", "utf8", ROOT / "scripts" / name, *arguments]


def bench_logs():
    return {p for p in (ROOT / ".round5").glob("b041-*.jsonl") if re.fullmatch(r"b041-\d+\.jsonl", p.name)}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", required=True, help="From 'adb devices'")
    parser.add_argument("--disposable", action="store_true", required=True,
                        help="Confirm this is a disposable emulator. Clears all Companion data.")
    parser.add_argument("--adb", default=adb_path())
    parser.add_argument("--reuse", action="store_true", help="Allow an emulator that already has Companion")
    args = parser.parse_args()
    require(re.fullmatch(r"emulator-\d+", args.serial), "Explicit emulator serial required")

    def shell(command):
        return subprocess.run([args.adb, "-s", args.serial, "shell", command], check=True, timeout=30,
                              stdout=subprocess.PIPE, encoding="utf-8", errors="replace").stdout.strip()

    require(shell("getprop ro.kernel.qemu") == "1", "Emulator required")
    require(args.reuse or not shell(f"pm path {APP} || true"),
            "Companion is already on this emulator. Use a fresh one, or --reuse to erase its data.")
    for name in SECRETS:
        os.environ.pop(name, None)
    env = dict(os.environ)
    env.setdefault("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk"))
    (ROOT / ".round5").mkdir(exist_ok=True)
    report = {"revision": trace.git("rev-parse", "HEAD"),
              "uncommitted_changes": bool(trace.git(
                  "status", "--porcelain", "--untracked-files=no", "--", ".",
                  *(f":(exclude)docs/round-5/{name}" for name in (RESULT.name, AFTER.name, "b041-trace.json")))),
              "targets_p95_ms": TARGETS}

    def save():
        RESULT.write_text(json.dumps(report, indent=1) + "\n", encoding="utf-8", newline="\n")

    gradle = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    report["core_tests_passed"] = stage(
        [gradle, "--offline", ":core:test", "--rerun", "--console=plain"], env=env)
    save()
    try:
        apk = trace.build()
        report["apk_sha256"] = hashlib.sha256(apk.read_bytes()).hexdigest()
        require(stage([args.adb, "-s", args.serial, "install", "-r", apk], timeout=300), "Install failed")
    except Exception as error:
        report["build_error"] = trace.clean(error)
        save()
        sys.exit(f"Build or install failed. Send the error lines above and {RESULT.name}.")

    device = ["--serial", args.serial, "--adb", args.adb, "--disposable"]
    before = bench_logs()
    report["benchmark_completed"] = stage(script("b041.py", *device))
    records = [json.loads(line) for path in sorted(bench_logs() - before)
               for line in path.read_text(encoding="utf-8").splitlines()]
    report["benchmark"] = judge(records)
    for record in report["benchmark"]["blocked"]:
        print("Blocked:", record)
    report["benchmark"]["blocked"] = [trace.clean(RuntimeError(r)) for r in report["benchmark"]["blocked"]]
    save()
    report["quote_return"] = {c: stage(script("b041_quote.py", *device, "--candidate", c)) for c in "AB"}
    save()
    report["diagnostic_completed"] = stage(script(
        "b041_trace.py", *device, "--apk", apk, "--reuse", "--out", AFTER))
    save()

    print(f"\nCore tests passed: {report['core_tests_passed']}. Quote return: {report['quote_return']}")
    for candidate, verdict in report["benchmark"]["candidates"].items():
        missed = [f"{r['state']}/{r['picks']} {r['metric']} {r['p95']}>{r['target']}"
                  for r in report["benchmark"]["rows"] if r["candidate"] == candidate and not r["met"]]
        print(f"Editor {candidate}: {verdict} {missed}")
    print(f"\nSend back: docs/round-5/{RESULT.name} and docs/round-5/{AFTER.name}")


if __name__ == "__main__":
    main()
