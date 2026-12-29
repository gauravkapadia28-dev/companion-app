"""Crew 2. Local Codex drives transitions. No background jobs or automatic sends."""
import argparse
import hashlib
import json
import os
import re
import sqlite3
import subprocess
import sys
from contextlib import closing
from pathlib import Path

import round5_batch as batch
import round5_codex as launcher

ROOT = launcher.ROOT
HOME = ROOT / ".round5/crew2"
BRANCH = "work/round-5-integration"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def snapshot(paths):
    h = hashlib.sha256()
    for path in sorted(set(paths)):
        h.update(path.encode() + b"\0")
        h.update(hashlib.sha256((ROOT / path).read_bytes()).digest())
    return h.hexdigest()


def inputs(job):
    return job["files"] + job["write"]


def proposal(job):
    artifact = "report.md" if job["kind"] == "audit" else "changes.patch"
    return launcher.WORK / job["id"] / artifact


def check_code(job):
    """Only fixed local checks, never commands supplied by a worker."""
    files = job["write"]
    python_files = [f for f in files if f.endswith(".py")]
    for f in python_files:
        compile((ROOT / f).read_bytes(), f, "exec")
    if len(python_files) == len(files):
        return "Python syntax"
    tests = [Path(f).stem for f in files if f.startswith("core/src/test/") and f.endswith("Test.kt")]
    app = any(f.startswith("app/") for f in files)
    require(tests or app, "Supply an affected test in the patch or add a reviewed check profile")
    cmd = [str(ROOT / "gradlew.bat"), "--offline", "--console=plain"]
    if tests:
        cmd += [":core:test"]
        for test in tests:
            cmd += ["--tests", "*" + test]
    if app:
        cmd += ["-PwithApp=true", ":app:assembleDebug"]
    env = {k:v for k,v in os.environ.items() if not re.search(
        "API_KEY|LIVE_PROBES|UPDATE_GOLDEN|TOKEN|SECRET|PASSWORD", k, re.I)}
    sdk = Path.home() / "AppData/Local/Android/Sdk"
    if (sdk / "platforms/android-35").is_dir():
        env["ANDROID_HOME"] = env["ANDROID_SDK_ROOT"] = str(sdk)
    log = HOME / (job["id"] + ".log")
    with log.open("wb") as out:
        result = subprocess.run(cmd, cwd=ROOT, env=env, stdout=out, stderr=subprocess.STDOUT, timeout=1200)
    require(result.returncode == 0, f"Check failed. Inspect {log} locally")
    return " ".join(cmd[1:])


class Crew:
    def __init__(self, db):
        self.db = db
        db.execute("""CREATE TABLE IF NOT EXISTS events(
            seq INTEGER PRIMARY KEY, job TEXT, state TEXT, spec TEXT, fingerprint TEXT,
            evidence TEXT, revision TEXT, at TEXT DEFAULT CURRENT_TIMESTAMP)""")

    def latest(self, name):
        return self.db.execute("SELECT state,spec,fingerprint,evidence FROM events WHERE job=? ORDER BY seq DESC LIMIT 1",
                               (name,)).fetchone()

    def record(self, job, state, fingerprint="", evidence=""):
        self.db.execute("INSERT INTO events(job,state,spec,fingerprint,evidence,revision) VALUES(?,?,?,?,?,?)",
                        (job["id"], state, json.dumps(job, sort_keys=True), fingerprint, evidence,
                         batch.git("rev-parse", "HEAD")))
        self.db.commit()
        print(job["id"], state, fingerprint[:12], evidence[:120])

    def dispatch(self, path, jobs, send):
        if not send:
            batch.run(path)
        for job in jobs:
            require(not self.latest(job["id"]), "Existing job. Inspect status before a correction")
            parent = job.get("corrects")
            if parent:
                row = self.latest(parent)
                require(row and row[0] == "rejected", "Record the specific failure first")
                prior = json.loads(row[1])
                require(not prior.get("corrects") and prior["kind"] == job["kind"]
                        and prior["write"] == job["write"],
                        "One correction on the same outputs. Escalate further failures")
                for (spec,) in self.db.execute("SELECT spec FROM events WHERE state='dispatching'"):
                    require(json.loads(spec).get("corrects") != parent, "Correction already dispatched")
            if job["kind"] == "fix":
                require(job.get("reproduced"), "Record the baseline failure before requesting a repair")
        if not send:
            return
        ready = set()
        started = []
        def start(plan):
            require(jobs == [dict(j, _base=plan["base"]) for j in plan["jobs"]], "Plan changed")
            for job in jobs:
                self.record(job, "dispatching")
                started.append(job)
        def reviewable(name):
            job = next(j for j in started if j["id"] == name)
            self.record(job, "review", digest(proposal(job).read_bytes()))
            ready.add(name)
        try:
            batch.run(path, send=True, on_start=start, on_ready=reviewable)
        finally:
            for job in started:
                if job["id"] not in ready:
                    self.record(job, "blocked", evidence="Inspect transport, budget and report. No retry.")

    def check_together(self, first, second):
        require(first != second, "Supply two different applied jobs")
        pending = []
        for name in (first, second):
            row = self.latest(name)
            require(row and row[0] == "applied", "Both jobs must be applied")
            job = json.loads(row[1])
            require(snapshot(inputs(job)) == row[2], "Assigned files changed. Review before continuing")
            pending.append((job, row[2]))
        a, b = (job for job, _ in pending)
        require(a["_base"] == b["_base"] and
                not set(a["write"]).intersection(inputs(b)) and
                not set(b["write"]).intersection(inputs(a)), "Require independent jobs at one base")
        result = check_code(dict(id=first + "-and-" + second, write=a["write"] + b["write"]))
        require(all(snapshot(inputs(job)) == stamp for job, stamp in pending), "Inputs changed during check")
        for job, stamp in pending:
            self.record(job, "checked", stamp, result)

    def advance(self, name, action, note="", sha=""):
        row = self.latest(name)
        require(row, "Unknown job")
        state, spec, stamp, _ = row
        job = json.loads(spec)
        if action == "reject":
            require(state in ("blocked","dispatching","review","applied","checked"), "Already closed")
            require(len(note.strip()) >= 12, "Record failure and expected behavior")
            return self.record(job, "rejected", stamp, note)
        if job["kind"] == "audit":
            require(action == "finish" and state == "review", "Read-only audits require finish or reject")
            require(len(sha) >= 12 and stamp.startswith(sha), "Supply the reviewed report hash")
            require(len(note.strip()) >= 20, "Record independent verification and evidence location")
            report = proposal(job)
            require(digest(report.read_bytes()) == stamp, "Audit report changed after dispatch")
            batch.inspect_audit(report.parent, job, job["_base"])
            return self.record(job, "complete", stamp, note)
        if action == "apply":
            require(state == "review", "Requires a delegated patch ready for review")
            require(len(sha) >= 12 and stamp.startswith(sha) and note.strip(), "Supply reviewed patch hash and rationale")
            patch = proposal(job)
            require(digest(patch.read_bytes()) == stamp, "Patch changed after dispatch")
            batch.inspect_patch(patch.parent, job, job["_base"])
            batch.git("apply", str(patch))
            return self.record(job, "applied", snapshot(inputs(job)), note)
        require(state in ("applied","checked"), "Review and apply the patch first")
        require(snapshot(inputs(job)) == stamp, "Assigned files changed. Review before continuing")
        if action == "check":
            if state == "checked" and all(f.endswith(".py") for f in job["write"]):
                print(name, "unchanged assigned files, check already recorded")
                return
            result = check_code(job)
            require(snapshot(inputs(job)) == stamp, "Inputs changed during check")
            return self.record(job, "checked", stamp, result)
        require(action == "finish" and state == "checked", "Run the fixed offline checks first")
        require(len(note.strip()) >= 20, "Record the actual acceptance result and evidence location")
        require(not batch.git("status", "--porcelain", "--", *job["write"]), "Commit reviewed outputs first")
        self.record(job, "complete", stamp, note)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("action", choices=["status","plan","send","reject","apply","check","finish"])
    p.add_argument("target", nargs="?")
    p.add_argument("--note", default="")
    p.add_argument("--sha", default="")
    p.add_argument("--with-job", help="Check two independent applied proposals together")
    p.add_argument("--all", action="store_true", help="Include closed jobs in status")
    args = p.parse_args()
    require(not args.with_job or args.action == "check", "--with-job requires check")
    require(batch.git("branch", "--show-current") == BRANCH, "Wrong branch")
    HOME.mkdir(parents=True, exist_ok=True)
    with closing(sqlite3.connect(HOME / "history.sqlite")) as db:
        crew = Crew(db)
        if args.action == "status":
            rows = db.execute("SELECT job,state,substr(fingerprint,1,12),substr(evidence,1,100) FROM events "
                              "WHERE seq IN (SELECT max(seq) FROM events GROUP BY job) ORDER BY seq").fetchall()
            print("Crew 2 |", batch.git("rev-parse", "--short", "HEAD"), "|", len(rows), "jobs")
            for row in rows:
                if args.all or row[1] not in ("complete", "rejected"):
                    print(*row)
            return
        require(args.target, "Supply a plan path or job ID")
        if args.with_job:
            crew.check_together(args.target, args.with_job)
        elif args.action in ("plan", "send"):
            path = Path(args.target)
            plan = json.loads(path.read_text(encoding="utf8"))
            jobs = [dict(job, _base=plan["base"]) for job in plan["jobs"]]
            crew.dispatch(path, jobs, args.action == "send")
        else:
            crew.advance(args.target, args.action, args.note, args.sha)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.SubprocessError, sqlite3.Error) as exc:
        sys.exit(str(exc))
