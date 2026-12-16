#!/usr/bin/env python3
"""Autopilot for one PR: consultant models build, test, fix and review; the orchestrator reads only the summary.

  autopilot.py build  BRIEF.md FILE...   Sol writes the change, then the test loop, then the review loop.
  autopilot.py review BRIEF.md           Review loop only, on the current `git diff` (then the test loop).
  autopilot.py test   BRIEF.md           Test loop only (fix until core tests pass).
  autopilot.py cifix  BRIEF.md LOGFILE   Sol fixes a CI failure (app module, which only builds on CI), then the test loop.

Roles: Sol (GPT-6.2 Sol) writes and judges; Kimi K3.1 Pro fixes failing tests first, Sol takes over if Kimi
can't; Gemini 4 Hydrogen, GLM 5.3 Flash and Haiku 5.5 review independently. All calls go through orcall
(zero-retention providers only, secrets stripped, the round's dollar ledger). Model output is parsed into
SEARCH/REPLACE edits and applied here; it is never executed. Signing files are refused by apply_edits.
Writes BUILD_OUT/summary.md.
"""
import os, re, subprocess, sys
sys.path.insert(0, os.path.dirname(__file__))
import orcall
from build import EDIT_RULES, ROOT, OUT, apply_edits, read_files

REPO_RULES = """REPO RULES
- core/ is plain Kotlin (tests: ./gradlew :core:test). app/ is Android Compose and only compiles on CI, so be exact there:
  every import you use must be added, @Composable on any function that calls composables, no APIs that need opt-in
  without @OptIn.
- A change under behaviour/ bumps behaviour/VERSION by one, and the hard-coded behaviour version numbers in
  core/src/test/kotlin/com/companionapp/core/FinishTest.kt and UpdateServerTest.kt shift by exactly one (only if not
  already bumped in this diff: check the diff).
- New Behaviour config objects are the LAST constructor parameter of Behaviour and are loaded like the others.
- Never touch signing, keystores, release keys or .github/scripts.
- Calls that carry chat or profile text go through the app's Router (it enforces zero retention); do not bypass it."""

SUMMARY = []
def log(s):
    print(s); SUMMARY.append(s)


def sh(cmd, timeout=900):
    p = subprocess.run(cmd, cwd=ROOT, shell=True, capture_output=True, text=True, timeout=timeout)
    return p.returncode, p.stdout + p.stderr


def changed_files():
    sh("git add -N .")
    _, out = sh("git diff --name-only -- . ':(exclude)scripts'")
    return [f for f in out.split() if os.path.exists(os.path.join(ROOT, f)) and not f.endswith("tags.json")]


def diff():
    sh("git add -N .")
    # The review tooling itself is never part of a PR's diff, so the models can't "tidy" it away.
    return sh("git diff -- . ':(exclude)behaviour/settings/tags.json' ':(exclude)scripts'")[1]


def ask(role, system, user, max_tokens=12000, effort="medium"):
    for i, e in enumerate((effort, "low", False)):
        try:  # a retry gets more room: an empty answer usually means reasoning used up max_tokens
            r = orcall.call(role, system, user, max_tokens=max_tokens * (1 + i), temperature=0.2, reasoning=e)
        except RuntimeError as ex:
            if e is False: break  # some endpoints refuse reasoning off
            raise
        print(f"  [{role}] ${r['cost']:.4f} total=${r['total']:.3f}")
        if r["text"].strip():
            return r["text"]
    raise RuntimeError(f"{role} returned no text")


def edit(role, task, files, extra="", effort="medium", attempts=2):
    sys_p = "You are a senior Kotlin/Android engineer making one change in an existing app.\n" + REPO_RULES + "\n\n" + EDIT_RULES
    user = f"TASK:\n{task}\n\n{extra}\n\nCURRENT FILES:\n{read_files(files)}"
    for i in range(attempts):
        text = ask(role, sys_p, user, effort=effort)
        open(f"{OUT}/{role.lower()}_edit_{len(SUMMARY)}_{i}.txt", "w").write(text)
        applied, errors = apply_edits(guard(text))
        print(f"  applied={applied} errors={len(errors)}")
        if not errors:
            return applied
        user = (f"TASK:\n{task}\n\nSome blocks did not apply (the others did and are in the files below):\n" + "\n".join(errors) +
                f"\n\nResend ONLY the failed blocks against the files as they are now.\n\nCURRENT FILES:\n{read_files(files)}")
    return -1


def guard(text):
    """Drops edit blocks aimed at the tooling under scripts/: models may not change their own harness."""
    return re.sub(r"FILE:\s*scripts/\S+\s*\n<<<<<<< SEARCH\n.*?>>>>>>> REPLACE", "", text, flags=re.S)


def files_in(text):
    found = set(re.findall(r"((?:core|app)/src/[\w/]+\.kt)", text))
    found |= {m.replace("file://" + ROOT + "/", "") for m in re.findall(r"file://(\S+?\.kt)", text)}
    return [f.replace(ROOT + "/", "") for f in found if os.path.exists(os.path.join(ROOT, f.replace(ROOT + "/", "")))]


def test_once():
    code, out = sh("./gradlew :core:test -q 2>&1 | grep -v 'Picked up'")
    errs = "\n".join(l for l in out.splitlines() if l.startswith("e:") or "FAILED" in l or "BUILD" in l)
    if "e:" in errs:
        return False, errs[:6000]
    if "FAILED" in out or "BUILD FAILED" in out:
        _, f = sh("python3 scripts/review/failures.py")
        return False, (f or errs)[:6000]
    return True, ""


def test_loop(task, extra_files=(), rounds=4):
    for i in range(rounds + 1):
        ok, errs = test_once()
        if ok:
            log(f"- core tests pass (after {i} fix rounds)"); return True
        if i == rounds:
            break
        role = "KIMI" if i < 2 else "SOL"
        files = sorted(set(changed_files()) | set(files_in(errs)) | set(extra_files))
        print(f"[test loop {i}] {role} fixing:\n{errs[:800]}")
        edit(role, task, files, extra="THE CHANGE IS MOSTLY DONE; CORE TESTS FAIL. Fix the cause (code or a wrong test), "
             "never delete or weaken a test that checks the task's behaviour.\n\nFAILURES:\n" + errs +
             "\n\nCURRENT DIFF:\n" + diff()[:60000], effort="medium")
    log(f"- core tests STILL FAIL after {rounds} rounds:\n{errs[:1500]}")
    return False


def review_loop(task):
    d = diff()
    sys_r = ("You are an adversarial code reviewer. Find real defects in this diff: bugs, crashes, compile errors (app/ "
             "only builds on CI: check imports and @Composable), races, data loss, privacy leaks, broken tests, behaviour "
             "the task asks for that is missing. Quote the line for each. No style nits. Number them; say NONE if none.\n"
             + REPO_RULES)
    u = f"TASK:\n{task}\n\nDIFF:\n{d}"
    revs = {}
    for role, eff in (("HYDRO", "high"), ("GLM", None), ("HAIKU", False)):
        try:
            revs[role] = ask(role, sys_r, u, max_tokens=6000, effort=eff) if eff is not None else \
                orcall.call(role, sys_r, u, max_tokens=4000)["text"]
        except Exception as e:
            revs[role] = f"(failed: {e})"
    open(f"{OUT}/reviews.txt", "w").write("\n\n".join(f"# {k}\n{v}" for k, v in revs.items()))
    files = changed_files()
    judge_sys = ("You are the lead engineer and judge. Three reviewers looked at the same diff. Check each finding against "
                 "the diff and the files. First write a section VERDICTS: one line per finding, REAL or NOT REAL, with the "
                 "reason. Reject findings that contradict the task's stated design. Then, for the REAL ones only, give the "
                 "fixes as edit blocks.\n" + REPO_RULES + "\n\n" + EDIT_RULES.replace("Return ONLY edit blocks", "Return the edit blocks"))
    text = ask("SOL", judge_sys, f"TASK:\n{task}\n\nDIFF:\n{d}\n\n" +
               "\n\n".join(f"REVIEWER {k}:\n{v}" for k, v in revs.items()) + f"\n\nCURRENT FILES:\n{read_files(files)}",
               max_tokens=14000, effort="high")
    open(f"{OUT}/judge.txt", "w").write(text)
    verdicts = text.split("FILE:")[0].strip()
    applied, errors = apply_edits(guard(text))
    log("## Review verdicts\n" + verdicts[:4000])
    log(f"- judge fixes applied: {applied}, failed to apply: {len(errors)}")
    if errors:
        edit("SOL", task + "\n\nApply these review fixes that failed to apply:\n" + "\n".join(errors) + "\n\n" + text[:8000], files)


def main():
    mode, brief_path, rest = sys.argv[1], sys.argv[2], sys.argv[3:]
    task = open(brief_path).read()
    start = orcall.spent()
    if mode == "build":
        n = edit("SOL", task, rest, effort="medium")
        log(f"- Sol build: {n} edits applied")
        test_loop(task, rest)
        review_loop(task)
        test_loop(task, rest)
    elif mode == "review":
        review_loop(task); test_loop(task)
    elif mode == "test":
        test_loop(task)
    elif mode == "cifix":
        logtxt = open(rest[0]).read()[-20000:]
        files = sorted(set(changed_files()) | set(files_in(logtxt)))
        edit("SOL", task, files, extra="CI (which compiles the Android app module) FAILED. Fix it.\n\nCI LOG TAIL:\n" + logtxt,
             effort="high")
        test_loop(task)
    _, stat = sh("git diff --stat")
    log("## Diff\n" + stat[-2500:])
    log(f"- spent this run: ${orcall.spent() - start:.3f}; round total ${orcall.spent():.3f}")
    open(f"{OUT}/summary.md", "w").write("\n".join(SUMMARY))


if __name__ == "__main__":
    main()
