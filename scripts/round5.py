"""Print a small offline handoff from the Round 5 checklist. No API or git writes."""
import re
import sys
from pathlib import Path

DOCS = Path(__file__).resolve().parents[1] / "docs" / "round-5"


def read(name):
    return (DOCS / (name + ".md")).read_text(encoding="utf-8")


def tasks():
    queue = read("build-queue")
    rows = re.split(r"^## (B\d{2}) · .+$", queue, flags=re.M)
    if rows[1::2] != [f"B{i:02}" for i in range(1, 18)]:
        sys.exit("Check headings in build-queue.md")
    for task, body in zip(rows[1::2], rows[2::2]):
        items = re.findall(r"^- \[([ xX])\] (.+)$", body, re.M)
        if not items or len(items) != body.count("- ["):
            sys.exit(f"Check checklist formatting in {task}")
        for index, (mark, text) in enumerate(items, 1):
            yield task, index, mark == " ", text


def handoff():
    pending = [(task, i, text) for task, i, todo, text in tasks() if todo]
    if not pending:
        return "All boxes checked. Verify evidence and open issues against build-process.md before final audit."
    task, i, text = pending[0]
    briefs = read("implementation-briefs")
    if task == "B01":
        brief = briefs.split("## First assignment · B01", 1)[1].split("## How to take", 1)[0].strip()
    else:
        brief = next(line for line in briefs.splitlines() if line.startswith(f"| {task} ·"))
    return f"""Work in companion-app only. Resume {task}.{i}.
Read docs/round-5/handoff.md for current ownership and scope before starting.
Use build-process.md for checks and off-peak-plan.md for resource rules.
Check git status and the latest build-log.md entry. Preserve unrelated edits. Check prerequisites.
Read the matching PRD and technical sections under docs/round-5. Links below are relative to that folder.

Current step
{text}

Full task boundary
{brief}

Test the current step with fictional fixtures. Follow the evidence and stop rules in the process.
Log the result and tick only verified work. Never use live app keys, push, publish or modify companion-2."""


if __name__ == "__main__":
    print(handoff())
