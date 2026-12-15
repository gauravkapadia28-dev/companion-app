#!/usr/bin/env python3
"""Builder loop for round 2: cheap models write the code, the orchestrator only steers.

  build.py small  TASK.md FILE...   Flash writes edits directly.
  build.py medium TASK.md FILE...   Pro plans, Flash writes, Pro reviews the diff, Flash applies the fixes.
  build.py fix    TASK.md FILE...   Pro diagnoses a failure (log in TASK.md), Flash writes the fix.
  build.py review TASK.md           GLM and Haiku review `git diff` independently, Pro judges; prints verdict.

Edits come back as SEARCH/REPLACE blocks and are applied here; model output is never executed.
All calls go through orcall (zero-retention providers, secret stripping, the round's dollar ledger).
"""
import os, re, subprocess, sys
sys.path.insert(0, os.path.dirname(__file__))
import orcall

ROOT = subprocess.check_output(["git", "rev-parse", "--show-toplevel"], text=True).strip()
OUT = os.environ.get("BUILD_OUT", "/tmp/build_out")
os.makedirs(OUT, exist_ok=True)

EDIT_RULES = """Return ONLY edit blocks in exactly this format, one per change, no prose outside them:

FILE: relative/path/from/repo/root
<<<<<<< SEARCH
exact lines copied from the current file (enough to be unique)
=======
replacement lines
>>>>>>> REPLACE

To create a new file, use an empty SEARCH section. Keep SEARCH sections short but unique; copy them character for
character, including indentation. Kotlin style: match the surrounding code. Do not touch signing, keystores or
.github/scripts. Tests go in core/src/test/kotlin/com/companionapp/core/. Plain Kotlin in core/ has no Android imports."""

BLOCK = re.compile(r"FILE:\s*(\S+)\s*\n<<<<<<< SEARCH\n(.*?)\n?=======\n(.*?)\n?>>>>>>> REPLACE", re.S)


def read_files(paths):
    parts = []
    for p in paths:
        full = os.path.join(ROOT, p)
        body = open(full).read() if os.path.exists(full) else "(new file)"
        parts.append(f"=== {p} ===\n{body}")
    return "\n\n".join(parts)


def apply_edits(text):
    errors, applied = [], 0
    for path, search, replace in BLOCK.findall(text):
        full = os.path.join(ROOT, path)
        if ".github/scripts" in path or "keystore" in path or "signing" in path.split("/"):
            errors.append(f"{path}: refused (signing files are off limits)"); continue
        if not search.strip():
            if os.path.exists(full) and open(full).read().strip():
                errors.append(f"{path}: empty SEARCH but the file exists"); continue
            os.makedirs(os.path.dirname(full), exist_ok=True)
            open(full, "w").write(replace.rstrip("\n") + "\n"); applied += 1; continue
        if not os.path.exists(full):
            errors.append(f"{path}: no such file"); continue
        cur = open(full).read()
        n = cur.count(search)
        if n != 1:
            errors.append(f"{path}: SEARCH found {n} times:\n{search[:300]}"); continue
        open(full, "w").write(cur.replace(search, replace, 1)); applied += 1
    return applied, errors


def write_and_apply(task, files, plan="", attempts=3):
    sys_p = "You are a careful senior Kotlin/Android engineer implementing one change in an existing app.\n" + EDIT_RULES
    user = f"TASK:\n{task}\n\n" + (f"PLAN FROM THE LEAD:\n{plan}\n\n" if plan else "") + f"CURRENT FILES:\n{read_files(files)}"
    for i in range(attempts):
        r = orcall.call("FLASH", sys_p, user, max_tokens=8000, temperature=0.1)
        open(f"{OUT}/flash_{i}.txt", "w").write(r["text"])
        applied, errors = apply_edits(r["text"])
        print(f"[flash try {i}] applied={applied} errors={len(errors)} cost=${r['cost']:.4f} total=${r['total']:.3f}")
        if not errors and applied:
            return True
        user = (f"TASK:\n{task}\n\n" + (f"PLAN:\n{plan}\n\n" if plan else "") +
                f"Some edit blocks did not apply (others did, and are now in the files below):\n" + "\n".join(errors) +
                f"\n\nResend ONLY the blocks that failed, against the files as they are now.\n\nCURRENT FILES:\n{read_files(files)}")
    return False


def diff():
    subprocess.run(["git", "add", "-N", "."], cwd=ROOT)
    return subprocess.check_output(["git", "diff"], cwd=ROOT, text=True)


def pro(system, user, max_tokens=8000):
    for effort in ("low", False):  # reasoning can eat the allowance and leave no text; then try without it
        r = orcall.call("PRO", system, user, max_tokens=max_tokens, temperature=0.2, reasoning=effort)
        print(f"[pro] cost=${r['cost']:.4f} total=${r['total']:.3f}")
        if r["text"].strip():
            return r["text"]
    raise RuntimeError("Pro returned no text twice")


def main():
    mode, task_path, files = sys.argv[1], sys.argv[2], sys.argv[3:]
    task = open(task_path).read()
    if mode == "small":
        ok = write_and_apply(task, files)
    elif mode in ("medium", "fix"):
        what = "Diagnose the failure below and say exactly what to change" if mode == "fix" else "Plan this change"
        plan = pro("You are the lead engineer. " + what + ": which files, which functions, the exact behaviour, edge cases, "
                   "and the tests to add. Be concrete and brief (no code longer than a few lines). Do not plan changes to "
                   "signing or release keys.", f"TASK:\n{task}\n\nFILES:\n{read_files(files)}")
        open(f"{OUT}/plan.txt", "w").write(plan)
        ok = write_and_apply(task, files, plan)
        if ok and mode == "medium":
            rev = pro("You are the lead engineer reviewing a junior's diff against your plan. List only real defects "
                      "(bugs, missed plan items, broken compile, missing tests) as numbered fix instructions. If none, reply "
                      "exactly LGTM.", f"TASK:\n{task}\n\nPLAN:\n{plan}\n\nDIFF:\n{diff()}")
            open(f"{OUT}/pro_review.txt", "w").write(rev)
            if "LGTM" not in rev[:20]:
                ok = write_and_apply(task + "\n\nFIX THESE REVIEW POINTS:\n" + rev, files, plan)
    elif mode == "review":
        d = diff()
        sys_r = ("You are an adversarial code reviewer. Find real defects in this diff: bugs, crashes, races, data loss, "
                 "privacy leaks, broken tests, missing behaviour from the task. Quote the line for each. No style nits. "
                 "Number them; say NONE if there are none.")
        a = orcall.call("GLM", sys_r, f"TASK:\n{task}\n\nDIFF:\n{d}", max_tokens=3000)["text"]
        b = orcall.call("HAIKU", sys_r, f"TASK:\n{task}\n\nDIFF:\n{d}", max_tokens=3000)["text"]
        verdict = pro("You are the judge. Two reviewers looked at the same diff. For each finding decide REAL or NOT REAL "
                      "against the diff itself, with one line of reason. Then list the REAL ones as numbered fix "
                      "instructions under a heading FIXES (or 'FIXES: none').",
                      f"TASK:\n{task}\n\nDIFF:\n{d}\n\nREVIEWER A:\n{a}\n\nREVIEWER B:\n{b}")
        open(f"{OUT}/review.txt", "w").write(f"# A\n{a}\n\n# B\n{b}\n\n# JUDGE\n{verdict}")
        print(verdict[-3000:])
        ok = True
    print(f"done ok={ok} spent=${orcall.spent():.3f}")


if __name__ == "__main__":
    main()
