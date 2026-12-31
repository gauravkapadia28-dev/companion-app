"""Crew 1 patch mode. Only the integrator reviews, applies and runs proposals."""
import argparse
import datetime as dt
import json
import re
import sqlite3
import subprocess
import tempfile
from concurrent.futures import ThreadPoolExecutor, as_completed
from threading import Event
from contextlib import closing
from pathlib import Path

import round5_codex as launcher
import round5_patch


def git(*args):
    return subprocess.check_output(["git", *args], cwd=launcher.ROOT).decode("utf8").strip()


def validate(plan, *, crew2=False):
    base, jobs = plan["base"], plan["jobs"]
    if git("branch", "--show-current") != "work/round-5-integration":
        raise ValueError("Wrong integration branch")
    if not re.fullmatch(r"(?:[0-9a-f]{40}|[0-9a-f]{64})", base) or git("merge-base", base, "HEAD") != base:
        raise ValueError("Reconcile the plan with current HEAD before dispatch")
    audits = sum(job["kind"] == "audit" for job in jobs)
    if not jobs or audits > 1 or (not crew2 and len(jobs) - audits > 2):
        raise ValueError("Require independent jobs and at most one read-only audit" if crew2 else
                         "Up to two independent proposals and one read-only audit")
    if len(jobs) > 1 and any(j.get("corrects") for j in jobs):
        raise ValueError("A supervised correction runs alone")
    names, writes = set(), set()
    for job in jobs:
        name, files, targets = job["id"], job["files"], job["write"]
        if not re.fullmatch(r"b\d\d-[a-z0-9-]{1,40}", name) or name in names:
            raise ValueError("Use unique, short bNN-job names")
        names.add(name)
        if job["kind"] not in ("test", "fix", "audit"):
            raise ValueError("Expected test, fix or audit")
        if job["kind"] == "fix" and not (job.get("reproduced") or "").strip():
            raise ValueError("Each independent repair needs a reproduced failure")
        if not isinstance(targets, list) or (job["kind"] == "audit") != (not targets):
            raise ValueError("Only read-only audits must have an empty write list")
        if "controls" in job:
            controls = job["controls"]
            if (not isinstance(controls, list) or not controls or job.get("profile", "direct") != "direct"
                    or not all(isinstance(f, str) and f in targets and re.fullmatch(r"scripts/test_\w+\.py", f)
                               for f in controls) or len(set(controls)) != len(controls)):
                raise ValueError("Controls must name distinct assigned Python tests in a direct job")
        if not files or not all(job[k].strip() for k in ("task", "verify")):
            raise ValueError("Supply inputs, output paths, a task and a verification step")
        if re.search(r"sk-[a-zA-Z0-9_-]{16,}|-----BEGIN .*PRIVATE KEY", job["task"]):
            raise ValueError("Possible secret in task")
        for path in files + targets:
            if not re.fullmatch(r"(?:app|core|scripts)/(?:[\w-]+/)*[\w-]+\.(?:kt|py)", path):
                raise ValueError(f"Unexpected source path {path}")
        for path in targets:
            if path.casefold() in writes:
                raise ValueError(f"Overlapping output {path}")
            writes.add(path.casefold())
            if job["kind"] == "test" and not (
                re.fullmatch(r"scripts/test_\w+\.py", path) or
                re.fullmatch(r"(?:app|core)/src/test/[\w/-]+Test\.kt", path)
            ):
                raise ValueError("Test workers can propose only test files")
            if path not in files and (launcher.ROOT / path).exists():
                raise ValueError(f"Existing target must be a reviewed input: {path}")
        if (set(git("ls-files", "--", *files).splitlines()) != set(files)
                or git("diff", "--name-only", base, "HEAD", "--", *files)
                or git("status", "--porcelain", "--", *files)):
            raise ValueError(f"{name}: inputs must be tracked and unchanged at the pinned revision")
        # Run the launcher's path, size and secret checks for the whole batch before spending.
        with tempfile.TemporaryDirectory() as folder:
            launcher.stage(Path(folder), files)
            parts = round5_patch.parts(job)
            sizes = [len(round5_patch.prepare(Path(folder), part)[0].encode()) for part in parts]
            if crew2 and max(sizes) > launcher.PEAK_PROMPT_BYTES:
                raise ValueError("Narrow the Crew 2 prompt to fit the peak reservation")
            size = sum(sizes)
            print(f"  Flash {job.get('profile','direct')} | requests={len(parts)} | prompt bytes={size}")
        print(f"{name} {job['kind']} -> {', '.join(targets) or 'report.md'}\n  check: {job['verify']}")
    for job in jobs:
        if (writes - {p.casefold() for p in job["write"]}) & {p.casefold() for p in job["files"]}:
            raise ValueError("A worker depends on another worker's output")


def inspect_patch(folder, job, base):
    patch = folder / "changes.patch"
    if not patch.stat().st_size:
        raise ValueError("No patch. Inspect report.md for missing context")
    if git("diff", "--name-only", base, "--", *job["files"]):
        raise ValueError("Inputs moved during dispatch")
    stats = git("apply", "--numstat", "-z", str(patch)).rstrip("\0").split("\0")
    paths = {line.split("\t", 2)[-1] for line in stats}
    if paths != set(job["write"]):
        raise ValueError("Patch paths differ from the assigned outputs")
    git("apply", "--check", str(patch))


def inspect_audit(folder, job, base):
    if (folder / "changes.patch").stat().st_size or not (folder / "report.md").read_text(encoding="utf8").strip():
        raise ValueError("Expected only a read-only audit report")
    if git("diff", "--name-only", base, "--", *job["files"]):
        raise ValueError("Audit inputs changed")


def propose(job, base, ledger, stop, crew2):
    name = job["id"]
    folder = launcher.WORK / name
    args = argparse.Namespace(job=name, model="flash", edit=False, files=job["files"],
                              task=job["task"], patch_job=job, batch_stop=stop, crew2=crew2)
    try:
        launcher.run(args, ledger, launcher.PILOT)
        if job["kind"] == "audit":
            inspect_audit(folder, job, base)
        else:
            inspect_patch(folder, job, base)
        return "review"
    except (round5_patch.ContextNeeded, round5_patch.InvalidProposal) as exc:
        stop.set()
        state = "context" if isinstance(exc, round5_patch.ContextNeeded) else "invalid"
        return f"{state}: {exc}"
    except (SystemExit, ValueError, OSError, subprocess.SubprocessError) as exc:
        stop.set()
        return f"blocked: {str(exc)[:180]}"


def run(path, *, send=False, on_start=None, on_ready=None, on_failure=None, crew2=False):
    plan = json.loads(Path(path).read_text(encoding="utf8"))
    try:
        validate(plan, crew2=crew2)
    except (KeyError, TypeError, AttributeError, subprocess.CalledProcessError) as exc:
        raise ValueError(f"Invalid plan or unavailable revision: {exc}") from exc
    if not send:
        print("Offline only. Inspect the plan and selected source before sending.")
        return
    ledger = launcher.WORK / "usage.sqlite"
    jobs = plan["jobs"]
    if not ledger.is_file():
        raise ValueError("Existing pilot ledger required")
    if not crew2 and not launcher.off_peak(dt.datetime.now(dt.timezone.utc)):
        raise ValueError("Off-peak window and existing pilot ledger required")
    with closing(sqlite3.connect(ledger.as_uri() + "?mode=ro", uri=True)) as db:
        if launcher.total(db) + len(jobs) * launcher.MODELS["flash"][-2] > launcher.PILOT:
            raise ValueError("Insufficient pilot headroom for the batch")
        for job in jobs:
            if (launcher.WORK / job["id"]).exists() or db.execute(
                    "SELECT 1 FROM calls WHERE job=?", (job["id"],)).fetchone():
                raise ValueError("Already dispatched. Review existing results before replanning")
        if on_start:
            on_start(plan)
        stop = Event()
        failures = []
        with ThreadPoolExecutor(max_workers=len(jobs)) as pool:
            futures = {pool.submit(propose, j, plan["base"], ledger, stop, crew2): j["id"] for j in jobs}
            for future in as_completed(futures):
                name, status = futures[future], future.result()
                calls, cost, holds = db.execute(
                    "SELECT count(*), coalesce(sum(amount),0), count(*)-count(usage) FROM calls WHERE job=?",
                    (name,)).fetchone()
                state, _, detail = status.partition(": ")
                print(f"{name}: {state} | requests={calls} accounted=${cost/1e6:.6f} holds={holds}", flush=True)
                if status != "review" or holds:
                    stop.set()
                    if holds:
                        state, detail = "blocked", "Usage hold. Reconcile before any further spending."
                    if on_failure:
                        on_failure(name, state, detail)
                    failures.append(f"{name} {state}")
                    if state == "blocked":
                        print(detail[:180])
                elif on_ready:
                    on_ready(name)
        if failures:
            raise ValueError("Stop and diagnose. " + ", ".join(failures) + ". No automatic retry.")
    print("Review patches one at a time. Nothing applied or executed.")
