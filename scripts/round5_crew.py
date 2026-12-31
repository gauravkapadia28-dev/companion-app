"""Supervised Crew 1 scratch patches and legacy fixtures. Offline unless explicitly sent."""
import argparse
import datetime as dt
import json
import re
from concurrent.futures import ThreadPoolExecutor
from threading import Lock

import crew
import round5_codex as launcher


TASK = """Design one offline regression for a private profile draft at 3fd1289.
Mina has fields a and b both labelled Meadow. Entries one and two in a have
identical text Finch, notes Amber and Slate respectively and link to c1.
Simulate the proposed editor action session.edit(ProfileDetails.move(card, id, fieldId)), then
session.persist() to flush the private draft. session.leave() closes the writer.
Reopening reconstructs the draft over the saved character. An unrelated save
can happen elsewhere before reopen. Only explicit Apply publishes reviewed edits.
Design a minimal counterexample where a concurrent change to one sibling can
be silently lost by applying the other's move. Specify ordered operations,
checks on private and published records, a failed or blocked save and a
successful control. Either safe conflict handling or a lossless merge is valid.
Do not assume a conflict API or claim execution. Return only fixture.md."""
CHECK = ("Would the fixture catch a lost newer note or a move of the wrong ID "
         "after reopen, while allowing a safe resolution and a successful control?")

FIELD_CASES = {
    "rename": (
        "Fields a and b both named Meadow contain Finch entries one and two respectively. "
        "Rename only b, then move it to Life story. Real renames retain search aliases, typo fixes do not. "
        "Check exact IDs after reload, cancellation, and a separate typo correction control.",
        "Does the fixture distinguish the intended ID from its twin and a real rename from a typo correction?"),
    "remove": (
        "Field a contains entries one and two plus child field c containing three. Field b has the same "
        "name as a. Remove a after preview. Direct entries go to Unfiled or a chosen field. Children move "
        "up one level with contents intact. Include cancellation, links, notes, IDs and restart checks.",
        "Would this detect a lost or duplicated entry or a child incorrectly emptied on parent removal?"),
}
REVIEW = Lock()


class BoundedJob(crew.Job):
    def ask(self, who, model, rules, message, effort, **extra):
        if who == "tester":
            rules += ("\nFor a pass, quote one short continuous excerpt copied verbatim from fixture.md itself. "
                      "Preserve spelling, case, punctuation and Markdown. Quotes from PROOF or the question "
                      "cannot support a pass. Use cant_tell if the fixture alone is insufficient.")
        task = rules + "\n\n" + message
        if model != "flash" or who not in ("helper", "tester") or "tools" in extra:
            raise crew.Stop("Only an offline fixture and one Flash review are allowed")
        if len(task) > 24000 or re.search(r"sk-[a-zA-Z0-9_-]{16,}|-----BEGIN .*PRIVATE KEY", task):
            raise crew.Stop("Check task length and content")
        args = argparse.Namespace(job=self.folder.name, model=model, edit=False, files=[], task=task)
        report = launcher.run(args, launcher.WORK / "usage.sqlite", launcher.PILOT, phase=who)
        if who == "helper" and not report.lstrip().startswith("=== FILE: fixture.md ===\n"):
            raise crew.Stop("Missing fixture header")
        if who == "tester":
            try:
                review = json.loads(report)
            except ValueError:
                review = None
            if not isinstance(review, dict) or not all(isinstance(review.get(k), str)
                                                       for k in ("quote", "why", "verdict")):
                raise crew.Stop("Malformed reviewer response")
            quote = review["quote"].strip()
            if review["verdict"] == "pass" and (not quote or quote not in self.done["fixture"]["files"]["fixture.md"]):
                raise crew.Stop("Pass without evidence in the fixture")
        return report, []


def dispatch(name, task=TASK, check=CHECK):
    if not re.fullmatch(r"b05-[a-z0-9-]{1,40}", name):
        raise crew.Stop("Use a fresh b05- job name")
    if not launcher.off_peak(dt.datetime.now(dt.timezone.utc)):
        raise crew.Stop("Outside the allowed window")
    if not (launcher.WORK / "usage.sqlite").is_file():
        raise crew.Stop("Missing shared pilot ledger")
    folder = launcher.WORK / name
    folder.mkdir()
    slip = dict(result="fixture.md", files={}, asked=[], guessed=[], checks=[check],
                parts={"fixture": dict(work=task, model="flash")}, tester="flash")
    job = BoundedJob(folder, dict(slip=slip, done={}, left={}))
    job.keep()
    made = job.make("fixture", "", "")
    if set(made["files"]) != {"fixture.md"} or not made["files"]["fixture.md"].strip():
        raise crew.Stop("Unexpected helper output")
    job.done["fixture"] = made
    job.keep()
    crew.save(folder, made["files"])
    with REVIEW:
        verdict, reason = job.judge(check, made["files"], made["proof"])
    job.state["review"] = dict(verdict=verdict, reason=reason)
    job.keep()
    print(json.dumps(job.state["review"]))
    print(f"Inspect {folder} before accepting any work.")


def dispatch_fields(run):
    """Separate scratch folders and job limits, one shared pilot ledger and one reviewer at a time."""
    if not re.fullmatch(r"[a-z0-9-]{1,32}", run):
        raise crew.Stop("Use a short lowercase run name")
    names = {case: f"b05-{case}-{run}" for case in FIELD_CASES}
    if any((launcher.WORK / name).exists() for name in names.values()):
        raise crew.Stop("A field job already exists for that run")

    def field_case(case):
        task, check = FIELD_CASES[case]
        dispatch(names[case], "Propose one fictional offline regression at fec698b. "
                 "Changes stay in a private draft until Apply. " + task +
                 " Do not claim execution. Return only fixture.md.", check)

    failures = []
    with ThreadPoolExecutor(max_workers=2) as workers:
        futures = {case: workers.submit(field_case, case) for case in names}
        for case, future in futures.items():
            try:
                future.result()
            except (crew.Stop, SystemExit, OSError) as error:
                failures.append(f"{names[case]}: {error}")
    if failures:
        raise crew.Stop("\n".join(failures))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--batch", metavar="PLAN", help="Validate a patch batch offline")
    mode.add_argument("--send-batch", metavar="PLAN", help="Dispatch a reviewed local Flash patch batch")
    mode.add_argument("--send", metavar="b05-NAME")
    mode.add_argument("--send-fields", metavar="RUN", help="Two supervised Flash fixtures, one reviewer at a time")
    args = parser.parse_args()
    if args.send_batch or args.send_fields is not None or args.send:
        from crew2 import gate
        gate("send")
    try:
        if args.batch or args.send_batch:
            import round5_batch
            round5_batch.run(args.batch or args.send_batch, send=bool(args.send_batch))
        elif args.send_fields is not None:
            dispatch_fields(args.send_fields)
        elif args.send:
            dispatch(args.send)
        else:
            print(TASK, CHECK, sep="\n\n")
            for case, (task, check) in FIELD_CASES.items():
                print(case, task, check, sep="\n")
    except (crew.Stop, ValueError, OSError) as exc:
        parser.error(str(exc))
