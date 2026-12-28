"""One supervised B05 fixture through Crew 1. Offline unless --send is explicit."""
import argparse
import datetime as dt
import json
import re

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


class BoundedJob(crew.Job):
    def ask(self, who, model, rules, message, effort, **extra):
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


def dispatch(name):
    if not re.fullmatch(r"b05-[a-z0-9-]{1,40}", name):
        raise crew.Stop("Use a fresh b05- job name")
    if not launcher.off_peak(dt.datetime.now(dt.timezone.utc)):
        raise crew.Stop("Outside the allowed window")
    if not (launcher.WORK / "usage.sqlite").is_file():
        raise crew.Stop("Missing shared pilot ledger")
    folder = launcher.WORK / name
    folder.mkdir()
    slip = dict(result="fixture.md", files={}, asked=[], guessed=[], checks=[CHECK],
                parts={"fixture": dict(work=TASK, model="flash")}, tester="flash")
    job = BoundedJob(folder, dict(slip=slip, done={}, left={}))
    job.keep()
    made = job.make("fixture", "", "")
    if set(made["files"]) != {"fixture.md"} or not made["files"]["fixture.md"].strip():
        raise crew.Stop("Unexpected helper output")
    job.done["fixture"] = made
    job.keep()
    crew.save(folder, made["files"])
    verdict, reason = job.judge(CHECK, made["files"], made["proof"])
    job.state["review"] = dict(verdict=verdict, reason=reason)
    job.keep()
    print(json.dumps(job.state["review"]))
    print(f"Inspect {folder} before accepting any work.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--send", metavar="b05-NAME")
    args = parser.parse_args()
    if args.send:
        try:
            dispatch(args.send)
        except crew.Stop as exc:
            parser.error(str(exc))
    else:
        print(TASK, CHECK, sep="\n\n")
