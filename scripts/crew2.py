"""Crew 2. Local Codex drives transitions. No background jobs or automatic sends."""
import argparse
import hashlib
import json
import os
import re
import sqlite3
import subprocess
import sys
from contextlib import closing, redirect_stdout, redirect_stderr
from pathlib import Path

import round5_batch as batch
import round5_codex as launcher

ROOT = launcher.ROOT
HOME = ROOT / ".round5/crew2"
BRANCH = "work/round-5-integration"


def gate(action):
    if action not in ("plan", "status"):
        checkpoint = (ROOT / "docs/round-5/handoff.md").read_text(encoding="utf8")
        require(checkpoint.splitlines().count("Crew execution active") == 1
                and "**Owner pause" not in checkpoint, "Paused by checkpoint")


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


OWNER_REQUIRED = "STOP: explicit owner approval required for any ChatGPT takeover"


def check_scope(jobs):
    grouped = set()
    for job in jobs:
        journey = job.get("journey", "")
        require(isinstance(journey, str) and journey.strip(), "Group jobs by journey before dispatch")
        risk = job.get("risk", "routine")
        if risk == "routine":
            key = (" ".join(journey.casefold().split()), job["kind"])
            require(key not in grouped, "Combine routine work of the same kind and journey")
            require(job["kind"] != "audit", "Independent audits need a specific risk")
            grouped.add(key)
        else:
            require(risk in ("privacy", "data-loss", "persistence", "safety", "distinct-path",
                             "failure", "acceptance") and str(job.get("reason") or "").strip(),
                    "Detailed checks require a named risk and reason")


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
        if send or any("journey" in j or "risk" in j for j in jobs):
            check_scope(jobs)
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
                    self.record(job, "blocked", evidence=OWNER_REQUIRED + ". No retry.")

    def integrate(self, reviews, note):
        """Validate every approval before writing. A failed check leaves applied work visible."""
        require(1 <= len(reviews) <= 2 and note.strip(), "Review one or two patches")
        pending = []
        for name, sha in reviews:
            row = self.latest(name)
            require(row and row[0] == "review", "Expected pending review")
            job = json.loads(row[1])
            require(job["kind"] != "audit" and len(sha) >= 12 and row[2].startswith(sha)
                    and digest(proposal(job).read_bytes()) == row[2], "Review hash mismatch")
            batch.inspect_patch(proposal(job).parent, job, job["_base"])
            pending.append(job)
        for (spec,) in self.db.execute("SELECT spec FROM events WHERE state='review' "
                "AND seq IN (SELECT max(seq) FROM events GROUP BY job)"):
            audit = json.loads(spec)
            if audit["kind"] == "audit":
                require(all(set(j["write"]).isdisjoint(inputs(audit)) for j in pending),
                        "Close overlapping audit first")
        if len(pending) == 2:
            independent(*pending)
        for name, sha in reviews:
            self.advance(name, "apply", note, sha)
        if len(pending) == 2:
            self.check_together(*(j["id"] for j in pending))
        else:
            self.advance(reviews[0][0], "check")

    def draft(self, name):
        state, spec, _, note = self.latest(name)
        job = json.loads(spec)
        if state != "rejected" or job.get("corrects"):
            return OWNER_REQUIRED
        job.update(id=name[:33] + "-r-" + digest(name.encode())[:8], corrects=name,
                   task=job["task"] + "\nDiagnose and correct this failure. Preserve passing behavior. "
                        + note)
        plan = dict(base=job.pop("_base"), jobs=[job])
        path = HOME / (name + ".draft.json")
        path.write_text(json.dumps(plan, indent=2), encoding="utf8")
        return "review " + path.name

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
        independent(a, b)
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


def independent(a, b):
    require(a["id"] != b["id"] and a["_base"] == b["_base"] and
            set(a["write"]).isdisjoint(inputs(b)) and
            set(b["write"]).isdisjoint(inputs(a)), "Require independent jobs at one base")


def execute(crew, args):
    gate(args.action)
    target = args.target
    names = [target]
    extra = ""
    if args.action in ("plan", "send"):
        path = Path(target)
        plan = json.loads(path.read_text(encoding="utf8"))
        jobs = [dict(job, _base=plan["base"]) for job in plan["jobs"]]
        crew.dispatch(path, jobs, args.action == "send")
        if args.action == "plan":
            return f"offline preflight OK ({len(jobs)} jobs)"
        names = [j["id"] for j in jobs]
    elif args.action == "integrate":
        reviews = [item.split(":", 1) for item in target.split(",")]
        crew.integrate(reviews, args.note)
        names = [name for name, _ in reviews]
    elif args.with_job:
        crew.check_together(target, args.with_job)
        names.append(args.with_job)
    else:
        previous = crew.latest(target)
        crew.advance(target, args.action, args.note, args.sha)
        if args.action == "reject" and previous[0] in ("review","applied","checked"):
            extra = crew.draft(target)
        elif args.action == "reject":
            extra = OWNER_REQUIRED
    return " | ".join(f"{name} {state} {stamp[:12]}" for name in names
                      for state, _, stamp, _ in [crew.latest(name)]) + " " + extra


def compact(crew, args):
    log = HOME / "operations.log"
    with log.open("a+", encoding="utf8") as out, redirect_stdout(out), redirect_stderr(out):
        start = out.tell()
        print(args.action, args.target)
        try:
            result = execute(crew, args).strip()
            if args.action == "send":
                out.seek(start)
                charges = re.findall(r"accounted=\$([\d.]+) holds=(\d+)", out.read())
                if charges:
                    result += f" | ${sum(float(c) for c,_ in charges):.6f} holds={sum(int(h) for _,h in charges)}"
            return result[:300]
        except Exception as exc:
            print(repr(exc))
            raise ValueError(" ".join(str(exc).split())[:180] + " | see .round5/crew2/operations.log") from None


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("action", choices=["status","plan","send","reject","integrate","check","finish"])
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
            active = [r for r in rows if r[1] not in ("complete", "rejected")]
            for row in (rows if args.all else active[-6:]):
                print(*(row if args.all else row[:3]))
            if not args.all and len(active) > 6:
                print(len(active)-6, "older active jobs")
            return
        require(args.target, "Supply a plan path or job ID")
        print(compact(crew, args))


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.SubprocessError, sqlite3.Error) as exc:
        sys.exit(str(exc))
