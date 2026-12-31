"""Crew 2. Local Codex drives transitions. No background jobs or automatic sends."""
import argparse
import hashlib
import json
import os
import re
import sqlite3
import subprocess
import sys
import tempfile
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


def review_data(job, stamp):
    """Forward worker additions only. Git context may include unapproved source lines."""
    raw = proposal(job).read_bytes()
    require(digest(raw) == stamp, "Proposal changed after dispatch")
    lines = {}
    for n, line in enumerate(raw.decode("utf8").split("\n"), 1):
        if line.startswith("+"):
            lines[str(n)] = line
        elif line.startswith("-") and not line.startswith("--- "):
            lines[str(n)] = "-"
        elif line.startswith("@@ "):
            # Hunk headings can contain an unreviewed function signature.
            lines[str(n)] = line.partition(" @@")[0] + " @@"
    return dict(job=job["id"], sha256=stamp, lines=lines)


def run_controls(job):
    targets = job["controls"]
    require(targets and all(f in job["write"] and re.fullmatch(r"scripts/test_\w+\.py", f)
                            for f in targets), "Expected assigned Python tests")
    log = HOME / (job["id"] + ".controls.log")
    runner = Path(__file__).resolve().with_name("crew2_unittest.py")
    env = {k: v for k, v in os.environ.items() if k.upper() in ("SYSTEMROOT", "WINDIR", "TMP", "TEMP")}
    with tempfile.TemporaryDirectory(dir=HOME) as folder, log.open("wb") as out:
        for f in set(inputs(job)):
            if re.fullmatch(r"scripts/\w+\.py", f):
                (Path(folder) / Path(f).name).write_bytes((ROOT / f).read_bytes())
        result = subprocess.run([sys.executable, "-I", "-B", "-S", "-X", "utf8", str(runner),
                                 *(Path(f).stem for f in targets)], cwd=folder, env=env,
                                stdout=out, stderr=subprocess.STDOUT, timeout=90)
    require(result.returncode == 0, f"Offline controls failed. Inspect {log.name} locally")
    return "Offline unittest " + ", ".join(targets)


def check_code(job, members=None):
    """Only fixed local checks, never commands supplied by a worker."""
    files = job["write"]
    python_files = [f for f in files if f.endswith(".py")]
    for f in python_files:
        compile((ROOT / f).read_bytes(), f, "exec")
    results = [run_controls(item) for item in members or [job] if item.get("controls")]
    if len(python_files) == len(files):
        return " + ".join(["Python syntax", *results])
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
    return " + ".join([*results, " ".join(cmd[1:])])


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
            batch.run(path, crew2=True)
        for job in jobs:
            require(not self.latest(job["id"]), "Existing job. Inspect status before a correction")
            parent = job.get("corrects")
            if "proposal" in job:
                data = job["proposal"]
                require(isinstance(data, dict), "Expected a pinned worker proposal")
                original = self.latest(data.get("job"))
                require(original, "Unknown proposal")
                source = json.loads(original[1])
                require(source["kind"] != "audit" and source["_base"] == job["_base"]
                        and ((parent == source["id"] and original[0] == "rejected")
                             or (job["kind"] == "audit" and original[0] == "review")),
                        "Proposal must belong to the reviewed job or rejected parent")
                require(data == self.review_packet(source), "Stale or modified proposal")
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
        def failed(name, state, detail):
            job = next(j for j in started if j["id"] == name)
            if job.get("corrects") or job.get("profile") == "split":
                state = "blocked"
            self.record(job, state, evidence=detail)
            ready.add(name)
        try:
            batch.run(path, send=True, on_start=start, on_ready=reviewable, on_failure=failed, crew2=True)
        finally:
            for job in started:
                if job["id"] not in ready:
                    self.record(job, "blocked", evidence=OWNER_REQUIRED + ". No retry.")

    def integrate(self, reviews, note):
        """Validate every approval before writing. A failed check leaves applied work visible."""
        require(len(reviews) >= 1 and note.strip(), "Review one or more patches")
        seen = set()
        pending = []
        for name, sha in reviews:
            require(name not in seen, "Supply each approved job once")
            seen.add(name)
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
                require(all(set(j["write"]).isdisjoint(inputs(audit))
                            and audit.get("proposal", {}).get("job") != j["id"] for j in pending),
                        "Close overlapping audit first")
        for index, left in enumerate(pending):
            for right in pending[index + 1:]:
                independent(left, right)
        for name, sha in reviews:
            self.advance(name, "apply", note, sha)
        if len(pending) == 1:
            self.advance(reviews[0][0], "check")
        else:
            self.check_together(*(j["id"] for j in pending))

    def review_packet(self, job):
        row = self.db.execute("SELECT fingerprint FROM events WHERE job=? AND state='review' "
                              "ORDER BY seq DESC LIMIT 1", (job["id"],)).fetchone()
        require(row, "No reviewed proposal")
        return review_data(job, row[0])

    def review_draft(self, name, risk, reason):
        row = self.latest(name)
        require(row and row[0] == "review", "Expected a pending worker proposal")
        job = json.loads(row[1])
        require(job["kind"] != "audit", "Cannot review an audit as a patch")
        packet = self.review_packet(job)
        audit = dict(id=name[:29] + "-audit-" + packet["sha256"][:7], kind="audit",
                     files=job["files"], lines=job.get("lines", {}), write=[], proposal=packet,
                     journey=job["journey"], risk=risk, reason=reason,
                     task="Independently review the proposal for this risk: " + reason +
                          ". Check the requested behavior, negative control, scope and safety. "
                          "Identify specific failures or missing evidence. Original assignment follows.\n"
                          + job["task"], verify=job["verify"])
        check_scope([audit])
        return self.write_plan(name + ".review", job["_base"], audit)

    def write_plan(self, stem, base, job):
        path = HOME / (stem + ".json")
        with path.open("x", encoding="utf8") as out:
            json.dump(dict(base=base, jobs=[job]), out, indent=2)
        return "review " + path.name

    def draft(self, name):
        state, spec, _, note = self.latest(name)
        job = json.loads(spec)
        if state != "rejected" or job.get("corrects"):
            return OWNER_REQUIRED
        if job["kind"] != "audit" and self.db.execute(
                "SELECT 1 FROM events WHERE job=? AND state='review'", (name,)).fetchone():
            job["proposal"] = self.review_packet(job)
        job.update(id=name[:33] + "-r-" + digest(name.encode())[:8], corrects=name,
                   task=job["task"] + "\nDiagnose and correct this failure. Preserve passing behavior. "
                        + note)
        return self.write_plan(name + ".draft", job.pop("_base"), job)

    def check_together(self, *names):
        require(len(set(names)) == len(names) and len(names) >= 2,
                "Supply at least two different applied jobs")
        pending = []
        for name in names:
            row = self.latest(name)
            require(row and row[0] == "applied", "Every job must be applied")
            job = json.loads(row[1])
            require(snapshot(inputs(job)) == row[2], "Assigned files changed. Review before continuing")
            pending.append((job, row[2]))
        for index, (left, _) in enumerate(pending):
            for right, _ in pending[index + 1:]:
                independent(left, right)
        log_id = hashlib.sha256("\0".join(names).encode("utf-8")).hexdigest()[:12]
        combined = dict(id=log_id, write=[path for job, _ in pending for path in job["write"]])
        result = check_code(combined, [job for job, _ in pending])
        require(all(snapshot(inputs(job)) == stamp for job, stamp in pending), "Inputs changed during check")
        for job, stamp in pending:
            self.record(job, "checked", stamp, result)

    def advance(self, name, action, note="", sha=""):
        row = self.latest(name)
        require(row, "Unknown job")
        state, spec, stamp, _ = row
        job = json.loads(spec)
        if action == "reject":
            require(state in ("context","invalid","blocked","dispatching","review","applied","checked"), "Already closed")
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
    elif args.action == "review":
        return crew.review_draft(target, args.risk, args.note)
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
        if args.action == "reject" and previous[0] in ("context","invalid","review","applied","checked"):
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
    p.add_argument("action", choices=["status","plan","send","review","reject","integrate","check","finish"])
    p.add_argument("target", nargs="?")
    p.add_argument("--note", default="")
    p.add_argument("--risk", default="routine", help="Named risk for an independent review draft")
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
                print(*(row if args.all or row[1] in ("context","invalid","blocked") else row[:3]))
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
