"""One command for the B04 and B05 device check on a disposable emulator.

    python -X utf8 scripts/b05_verify.py --serial emulator-5554 --disposable

Runs the core tests, builds and installs the debug APK, then walks creation, resume, the first
chat, Help and profile search by tapping the real screens with fictional words. Uses
clean starts for independent cases and checks the debug database in memory (Python 3.11+). Writes
docs/round-5/b05-verify.json. Uses no key and makes no model call. Clears all Companion data.
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

import b041_trace as trace
from b041 import APP, MAIN, SEED, adb_path, require

ROOT = trace.ROOT
RESULT = ROOT / "docs" / "round-5" / "b05-verify.json"
SECRETS = ("DEEPSEEK_API_KEY", "OPENROUTER_API_KEY", "MISTRAL_API_KEY", "LIVE_PROBES", "UPDATE_GOLDEN")
BIO = "Grew_up_by_the_sea"
SKIP = "Skip connection and start creating"


def centre(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    return (x1 + x2) // 2, (y1 + y2) // 2


def find(root, label, exact=True):
    """The first node showing label as its text or spoken description."""
    for node in root.iter("node"):
        for value in (node.get("text", ""), node.get("content-desc", "")):
            if value == label or (not exact and label in value):
                return node
    return None


def fields(root):
    return [n for n in root.iter("node") if n.get("class") == "android.widget.EditText"]


class Journey:
    def __init__(self, adb, serial):
        self.command = [adb, "-s", serial, "shell"]

    def shell(self, command):
        return subprocess.run(self.command + [command], check=True, timeout=30, stdout=subprocess.PIPE,
                              encoding="utf-8", errors="replace").stdout.strip()

    def screen(self):
        for _ in range(3):
            path = f"/data/local/tmp/b05-{time.monotonic_ns()}.xml"
            xml = self.shell(f"uiautomator dump {path} && cat {path} && rm {path} || true")
            if "<hierarchy" in xml and "</hierarchy>" in xml:
                return ET.fromstring(xml[xml.index("<hierarchy"):xml.index("</hierarchy>") + 12])
            time.sleep(0.5)
        raise RuntimeError("No screen contents")

    def wait(self, label, exact=True, seconds=12):
        deadline = time.monotonic() + seconds
        seen = []
        while time.monotonic() < deadline:
            root = self.screen()
            node = find(root, label, exact)
            if node is not None:
                return node
            seen = [n.get("text") for n in root.iter("node") if n.get("text")]
            time.sleep(0.4)
        raise RuntimeError(f"Did not see {label!r}. Saw: {seen[:12]}")

    def tap_node(self, node):
        x, y = centre(node)
        self.shell(f"input tap {x} {y}")
        time.sleep(0.7)

    def tap(self, label, exact=True):
        self.tap_node(self.wait(label, exact))

    def tap_below(self, label, exact=True):
        for _ in range(5):
            root = self.screen()
            node = find(root, label, exact)
            if node is not None:
                self.tap_node(node)
                return
            x, y = centre(root.find("node"))
            self.shell(f"input swipe {x} {y * 3 // 2} {x} {y // 2} 400")
        self.tap(label, exact)

    def open_profile_search(self):
        # The editor remembers its list offset, including a visit to Routines at the bottom.
        self.wait("Who they are")
        root = self.screen()
        if find(root, "Search profile") is None:
            x, y = centre(root.find("node"))
            self.shell(f"input swipe {x} {y // 2} {x} {y * 3 // 2} 110")
            time.sleep(1)
        self.tap("Search profile")

    def open_supplemental_detail(self):
        # The picker has a separate "Add a detail" above Refresh ideas.
        for _ in range(5):
            root = self.screen()
            refresh = find(root, "Refresh ideas")
            if refresh is not None:
                for node in root.iter("node"):
                    if node.get("text") == "Add a detail" and centre(node)[1] > centre(refresh)[1]:
                        self.tap_node(node)
                        self.wait("The detail")
                        return
            x, y = centre(root.find("node"))
            self.shell(f"input swipe {x} {y * 3 // 2} {x} {y // 3} 110")
            time.sleep(1.8)
        raise RuntimeError("Did not find the supplemental detail button below Refresh ideas")

    def type(self, index, words):
        boxes = fields(self.screen())
        require(len(boxes) > index, f"No text box {index}")
        self.tap_node(boxes[index])
        self.shell(f"input text {words}")
        time.sleep(1)

    def back(self):
        self.shell("input keyevent BACK")
        time.sleep(0.8)

    def hide_keyboard(self):
        if "mInputShown=true" in self.shell("dumpsys input_method | grep mInputShown || true"):
            self.back()

    def restart(self):
        self.shell("input keyevent HOME")
        time.sleep(1)
        self.shell(f"am force-stop {APP}")
        self.start()

    def start(self):
        output = self.shell(f"am start -W -n {MAIN}")
        require("Error:" not in output, output)
        time.sleep(1.5)

    def stopped_database(self):
        self.shell(f"am force-stop {APP}")
        # Do not silently verify a stale database if the storage configuration changes.
        path = "databases/companion.db"
        for suffix in ("-wal", "-journal"):
            self.shell(f"run-as {APP} test ! -s {path}{suffix}")
        return subprocess.check_output(self.command[:-1] + [
            "exec-out", "run-as", APP, "cat", path], timeout=30)


def check_activation(snapshot, expected_bio, expected_gender="", expected_pronouns=""):
    db = sqlite3.connect(":memory:")
    try:
        db.deserialize(snapshot)
        row = db.execute("SELECT value FROM kv WHERE key='character'").fetchone()
        require(row is not None, "Missing saved card")
        card = json.loads(row[0])
        require(card.get("name") == "Mina" and card.get("biography", "") == expected_bio,
                "Unexpected saved name or Bio")
        require(card.get("gender", "") == expected_gender and card.get("pronouns", "") == expected_pronouns,
                "Gender or pronouns changed during activation")
        require(not db.execute("SELECT 1 FROM kv WHERE key='firstrun.state'").fetchone(),
                "Creation draft still present")
        require(not db.execute("SELECT 1 FROM messages").fetchone(), "Unexpected greeting")
        # A missing relationship currently decodes as close friend in CharacterCard.
        require(card.get("relationship") == "" and card.get("relationshipKind", "") == "",
                "The saved card assumes a relationship")
    finally:
        db.close()


def name_only_without_bond_or_greeting(j):
    j.start()
    j.tap(SKIP)
    j.wait("Character")
    j.type(0, "Mina")
    j.hide_keyboard()
    j.tap("Start chatting")
    j.wait("Settings")
    j.restart()
    j.wait("Settings")
    j.wait("Mina")
    check_activation(j.stopped_database(), "")


def identity_after_restart(j, label, value):
    j.start()
    j.tap(SKIP)
    j.wait("Character")
    j.type(0, "Mina")
    j.hide_keyboard()
    j.tap_below("More about them")
    j.tap_below(label)
    j.shell("input text " + value)
    j.hide_keyboard()
    j.wait(value)
    j.restart()
    j.wait("Character")
    if find(j.screen(), "More about them") is not None:
        j.tap_below("More about them")
    j.wait(value)
    j.tap_below("Start chatting")
    j.wait("Settings")
    j.restart()
    j.wait("Mina")
    check_activation(j.stopped_database(), "", expected_gender=value if label == "Gender" else "",
                     expected_pronouns=value if label == "Pronouns" else "")


def gender_without_pronouns(j):
    identity_after_restart(j, "Gender", "Nonbinary")


def pronouns_without_gender(j):
    identity_after_restart(j, "Pronouns", "they")


def search_after_move_and_delete(j):
    j.shell(f"am start -W -n {SEED} --es fixture search --ei picks 0")
    time.sleep(1)
    j.restart()
    j.tap("Mina")
    j.tap("Edit details")
    j.open_profile_search()
    j.type(0, "Lantern")
    j.hide_keyboard()
    j.tap("amber")
    j.wait("Lantern distractor · Wording · Tag: amber")
    j.tap("Leela")
    suffix = " · Wording · Tag: amber · Linked to Leela"
    # Scroll off the first page but stay clear of the bottom clamp after deletion.
    j.wait("Lantern 0" + suffix)
    require(find(j.screen(), "Lantern distractor", exact=False) is None, "Person filter ignored")
    x, y = centre(j.screen().find("node"))
    j.shell(f"input swipe {x} {y * 3 // 2} {x} {y // 2} 400")
    time.sleep(1)
    root = j.screen()
    rows = [n for n in root.iter("node") if n.get("text", "").endswith(suffix)]
    require(len(rows) >= 3 and find(root, "Lantern 0" + suffix) is None, "Search did not scroll")
    # Use adjacent numbered results so deleting one leaves a known successor.
    candidates = [row for row, following in zip(rows, rows[1:])
                  if row.get("text").split()[1].isdigit() and following.get("text").split()[1].isdigit()]
    require(candidates, "No adjacent numbered results")
    row = candidates[len(candidates) // 2]
    label, bounds = row.get("text"), row.get("bounds")
    number = int(label.split()[1])
    j.tap_node(row)
    j.tap_below("Move detail")
    j.wait("Shelf (1 of 2) · Current")
    j.tap("Shelf (2 of 2)")
    j.wait("Moved in your draft.")
    j.tap("Move detail")
    j.wait("Shelf (2 of 2) · Current")
    j.back()
    j.wait("Passage")
    j.back()
    moved = j.wait(label)
    require(moved.get("bounds") == bounds, "Move lost the search position")
    j.tap_node(moved)
    j.tap_below("Delete detail")
    j.tap("Delete")
    j.wait("This detail is no longer in your draft. Go back to see the remaining results.")
    j.back()
    following = j.wait(f"Lantern {number + 1}" + suffix)
    require(centre(following)[1] == centre(row)[1] and find(j.screen(), label) is None,
            "Deletion lost the search position or left the deleted result")


def settings_keeps_only_current_attachments(j):
    """Check durable state across a Settings detour, then repeat after explicit removal."""
    j.shell(f"am start -W -n {SEED} --es fixture composer --ei picks 0")
    time.sleep(1)
    j.restart()

    def snapshot():
        j.wait("Unsent quote draft")
        db = sqlite3.connect(":memory:")
        try:
            db.deserialize(j.stopped_database())
            rows = dict(db.execute("SELECT key,value FROM kv WHERE key LIKE 'chat.unsent%' OR key='debug.b041.quote'"))
            require(db.execute("SELECT count(*) FROM messages").fetchone()[0] == 1, "Unexpected send")
            require(rows["chat.unsent_draft"] == "Unsent quote draft", "Draft body changed")
            rest = json.loads(rows["chat.unsent_draft_rest"])
            require(rest["quotedId"] == int(rows["debug.b041.quote"]), "Wrong quote")
            return rest
        finally:
            db.close()

    original = snapshot()
    path = original["photoPath"]
    require(re.fullmatch(r"/data/(user/0|data)/" + re.escape(APP) + r"/files/images/fixture_\d+\.jpg", path),
            "Unexpected fixture photo path")
    digest = j.shell(f"run-as {APP} sha256sum {path}")
    j.start()
    for remove in (False, True):
        j.wait("Photo ready to send")
        if remove:
            j.tap("Remove photo")
        j.tap("Settings")
        j.wait("Models and spending")
        j.restart()
        j.wait("Replying to ", exact=False)
        expected = dict(original)
        if remove:
            expected.pop("photoPath")
        require(snapshot() == expected, "Settings changed the quote, attachment or reading position")
        if remove:
            j.shell(f"run-as {APP} test ! -f {path}")
        else:
            require(j.shell(f"run-as {APP} sha256sum {path}") == digest, "Photo bytes changed")
            j.start()


def chat_help_keeps_attachments(j):
    def check():
        j.wait("Unsent quote draft")
        root = j.screen()
        require(find(root, "Photo ready to send") is not None, "Missing photo")
        require(any(n.get("text", "").startswith("Replying to ") and "Fictional quoted reply" in n.get("text")
                    for n in root.iter("node")), "Missing quote")

    j.shell(f"am start -W -n {SEED} --es fixture composer --ei picks 0")
    time.sleep(1)
    j.restart()
    check()
    j.tap("Help")
    j.tap("All help topics")
    j.wait("For where you were")
    j.back()
    check()
    reply_later_routes(j, "Unsent quote draft")
    check()
    j.restart()
    check()


def unnamed_bio_help_selection(j):
    j.start()
    j.tap(SKIP)
    j.wait("Character")
    j.type(1, BIO)
    j.hide_keyboard()
    j.tap(BIO)
    j.shell("input keyevent KEYCODE_MOVE_END; input keycombination 59 21")
    j.tap("Help")
    j.wait("These screens open once you've started chatting.")
    j.back()
    j.wait("Search the guide")
    j.back()
    j.wait("Character")
    j.shell("input text X")
    j.wait(BIO[:-1] + "X")


def settings_and_keys_help(j, draft):
    j.tap("Settings")
    j.wait("Settings")
    j.tap_below("Models and spending")
    j.tap_below("Keys")
    for system_back in (False, True):
        j.wait("Keys")
        j.tap("Help")
        j.wait("How do I add or replace a key?")
        root = j.screen()
        require(not fields(root) and not any(n.get("text", "").startswith("Open ") for n in root.iter("node")),
                "Key help exposed a field or navigation link")
        j.back() if system_back else j.tap("Back")
    j.wait("Keys")
    j.back()
    j.wait("Models and spending")
    j.back()
    for system_back in (False, True):
        j.wait("Models and spending")
        j.tap("Help")
        j.wait("For where you were")
        j.back() if system_back else j.tap("Back")
    j.wait("Models and spending")
    j.back()
    j.wait(draft)


def editor_help_restores_selection(j):
    """A replacement detects a lost selection even when the original words are still visible."""
    j.start()
    j.tap("Mina")
    j.tap("Edit details")
    j.tap("Character")
    for system_back, before, after in [(False, "Mina", "MinX"), (True, "MinX", "Mina")]:
        j.tap_node(j.wait(before))
        j.shell("input keyevent KEYCODE_MOVE_END; input keycombination 59 21")  # Shift + Left
        j.tap("Help")
        j.wait("For where you were")
        if system_back:
            j.type(0, "hours")
            j.hide_keyboard()
            j.wait("hours")
            j.back()
        else:
            j.tap("Back")
        j.wait("Character")
        j.shell("input text " + after[-1])
        require(j.wait(after).get("focused") == "true", "Help lost the selected name")
    j.hide_keyboard()


def unfinished_detail_survives_restart(j):
    j.start()
    j.tap(SKIP)
    j.wait("Character")
    j.type(0, "Mina")
    j.hide_keyboard()
    j.tap_below("Edit details", exact=False)
    j.wait("Details for Mina")
    j.tap_below("Interests")
    j.wait("Interests")
    j.open_supplemental_detail()
    j.type(0, "Sea_glass")
    j.type(1, "coast")
    j.wait("Sea_glass")
    j.wait("coast")
    j.restart()
    # A modal may hide the topic title from the accessibility tree.
    j.wait("The detail")
    values = {n.get("text"): n.get("focused") for n in fields(j.screen())}
    require("Sea_glass" in values and values.get("coast") == "true",
            "Lost the unconfirmed detail, tags or tag focus")


def overlong_detail_stays_visible(j):
    # Start with the restored dialog, and exercise the limit without changing
    # the user's clipboard. adb input text sends keystrokes, not a paste.
    j.type(0, "x" * (241 - len("Sea_glass")))
    j.hide_keyboard()
    j.wait("240 character limit", exact=False)
    words = fields(j.screen())[0].get("text", "")
    require(len(words) == 241 and words.replace("x", "") == "Sea_glass",
            "The editor discarded characters past the limit")


def reply_later_routes(j, draft):
    destinations = ("Routine and hours", "How they text")
    for title in destinations:
        j.tap("Help")
        j.tap("Make them reply later")
        j.wait("Open " + destinations[0])
        j.wait("Open " + destinations[1])
        j.tap("Open " + title)
        j.wait(title)
        j.back()
        j.wait(draft)
        j.hide_keyboard()


def walk(j):
    """Each step is (name, action). A later step needs the earlier ones, so the first failure stops."""

    def skip_then_back_leaves_no_work():
        j.start()
        j.tap(SKIP)
        j.wait("Character")
        j.back()
        j.wait("Create someone")

    def unnamed_bio_offers_continue():
        j.tap("Create someone")
        j.wait("Character")
        j.type(1, BIO)
        j.hide_keyboard()
        j.back()
        j.wait("Continue setup")

    def restart_reopens_the_bio():
        j.restart()
        j.wait("Character")
        bio = j.wait(BIO)
        require(bio.get("class") == "android.widget.EditText" and bio.get("focused") == "true",
                "The Bio text returned without restoring the input focus")
        j.hide_keyboard()

    def start_chatting_asks_for_the_name():
        j.tap("Start chatting")
        j.wait("Add a name to start chatting.")

    def activate_with_saved_bio():
        j.shell("input text Mina")
        time.sleep(1)
        j.hide_keyboard()
        j.tap("Start chatting")
        j.wait("Settings")
        require(find(j.screen(), "Mina") is not None, "Chat does not show the name")

    def unsent_words_survive_a_restart():
        j.type(0, "see_you_at_nine")
        j.restart()
        j.wait("see_you_at_nine")

    def help_keeps_the_unsent_words():
        j.hide_keyboard()
        j.tap("Help")
        j.wait("How do I\u2026?")
        j.tap("Make them reply later")
        j.wait("Open Routine and hours")
        j.wait("Open How they text")
        j.tap("Back")
        j.tap("Back")
        j.wait("see_you_at_nine")

    def help_returns_to_keys_and_settings():
        settings_and_keys_help(j, "see_you_at_nine")

    def reply_later_opens_each_destination():
        reply_later_routes(j, "see_you_at_nine")

    def help_search_stays_closed_after_routines():
        j.tap("Help")
        j.wait("Search the guide")
        j.tap_below("Find something you wrote about them")
        j.tap("Open Search profile")
        j.wait("Words, a name or a tag")
        j.back()
        j.wait("Who they are")
        j.tap_below("Routines")
        j.wait("Routine and hours")
        j.back()
        j.wait("Who they are")
        require(find(j.screen(), "Words, a name or a tag") is None, "Search reopened after Routines")
        j.back()
        j.wait("see_you_at_nine")

    def search_opens_the_passage_and_returns():
        j.tap("Mina")
        j.tap("Edit details")
        j.open_profile_search()
        j.type(0, "sea")
        j.hide_keyboard()
        j.tap(BIO)
        j.wait("Passage")
        j.tap("Go to this field")
        j.wait("Life story")
        require(any(n.get("text") == BIO and n.get("focused") == "true" for n in fields(j.screen())),
                "Search did not focus the Bio field")
        j.hide_keyboard()
        j.back()
        j.wait("Passage")
        j.tap("Back")
        j.wait("Search profile")
        require(any(n.get("text") == "sea" for n in fields(j.screen())), "Lost the search query")
        j.wait(BIO)

    def meeting_search_focuses_the_private_field():
        j.back()
        j.wait("Who they are")
        j.tap_below("Relationship")
        j.wait("How you met")
        j.type(2, "We_met_at_a_film_club")
        j.hide_keyboard()
        j.back()
        j.open_profile_search()
        j.type(0, "film_club")
        j.hide_keyboard()
        j.tap("We_met_at_a_film_club")
        j.wait("Passage")
        j.wait("How you met")
        j.tap("Go to this field")
        j.wait("Relationship")
        require(any(n.get("text") == "We_met_at_a_film_club" and n.get("focused") == "true"
                    for n in fields(j.screen())), "Search did not focus How you met")

    def save_review_preserves_search():
        j.hide_keyboard()
        j.tap("Save")
        j.wait("Check what this changes")
        j.back()
        j.wait("Relationship")
        j.hide_keyboard()
        j.back()
        j.wait("Passage")
        j.wait("How you met")
        j.back()
        j.wait("Search profile")
        j.wait("We_met_at_a_film_club")
        require(any(n.get("text") == "film_club" for n in fields(j.screen())), "Lost query after Save review")

    def saved_bio_without_bond_or_greeting():
        check_activation(j.stopped_database(), BIO)

    return [(step.__name__, step) for step in (
        skip_then_back_leaves_no_work, unnamed_bio_offers_continue, restart_reopens_the_bio,
        start_chatting_asks_for_the_name, activate_with_saved_bio, unsent_words_survive_a_restart,
        help_keeps_the_unsent_words, help_returns_to_keys_and_settings,
        reply_later_opens_each_destination, help_search_stays_closed_after_routines,
        search_opens_the_passage_and_returns, meeting_search_focuses_the_private_field,
        save_review_preserves_search, saved_bio_without_bond_or_greeting)]


def cases(j):
    def isolated(step):
        return [(step.__name__, lambda: step(j))]
    return [walk(j), isolated(name_only_without_bond_or_greeting) + isolated(editor_help_restores_selection),
            isolated(gender_without_pronouns), isolated(pronouns_without_gender),
            isolated(unnamed_bio_help_selection), isolated(chat_help_keeps_attachments),
            isolated(search_after_move_and_delete),
            isolated(settings_keeps_only_current_attachments),
            isolated(unfinished_detail_survives_restart) + isolated(overlong_detail_stays_visible)]


def verification_passed(report):
    return (report.get("core_tests_passed") is True and "build_error" not in report
            and bool(report.get("apk_sha256") and report.get("android_api"))
            and report.get("not_run") == []
            and [(s["step"], s["passed"] is True) for s in report["steps"]] ==
            [(name, True) for case in cases(None) for name, _ in case])


def stage(command, **options):
    print("\n>>> " + " ".join(Path(str(part)).name for part in command), flush=True)
    try:
        return subprocess.run([str(part) for part in command], cwd=ROOT, **options).returncode == 0
    except OSError as error:
        print(trace.clean(error))
        return False


def run_cases(journey, report, save):
    """Run the independent journeys after verifying the disposable device and installing the APK."""
    report["android_api"] = journey.shell("getprop ro.build.version.sdk")
    journeys = cases(journey)
    report["not_run"] = [name for case in journeys for name, _ in case]
    for case in journeys:
        require(journey.shell(f"pm clear {APP}") == "Success", "Reset failed")
        for name, step in case:
            try:
                step()
                result = {"step": name, "passed": True}
                print(f"passed  {name}", flush=True)
            except Exception as error:
                result = {"step": name, "passed": False, "why": trace.clean(error)}
                print(f"FAILED  {name}: {trace.clean(error)}", flush=True)
            report["steps"].append(result)
            report["not_run"].remove(name)
            save()
            if not result["passed"]:
                break
    save()


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", required=True, help="From 'adb devices'")
    parser.add_argument("--disposable", action="store_true", required=True,
                        help="Confirm this is a disposable emulator. Clears all Companion data.")
    parser.add_argument("--adb", default=adb_path())
    parser.add_argument("--reuse", action="store_true", help="Allow an emulator that already has Companion")
    args = parser.parse_args()
    require(re.fullmatch(r"emulator-\d+", args.serial), "Explicit emulator serial required")
    journey = Journey(args.adb, args.serial)
    require(journey.shell("getprop ro.kernel.qemu") == "1", "Emulator required")
    require(args.reuse or not journey.shell(f"pm path {APP} || true"),
            "Companion is already on this emulator. Use a fresh one, or --reuse to erase its data.")
    for name in SECRETS:
        os.environ.pop(name, None)
    env = dict(os.environ)
    env.setdefault("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk"))
    report = {"revision": trace.git("rev-parse", "HEAD"),
              "uncommitted_changes": bool(trace.git(
                  "status", "--porcelain", "--untracked-files=no", "--", ".",
                  f":(exclude)docs/round-5/{RESULT.name}")),
              "steps": []}

    def save():
        RESULT.write_text(json.dumps(report, indent=1) + "\n", encoding="utf-8", newline="\n")

    gradle = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    report["core_tests_passed"] = stage([gradle, "--offline", ":core:test", "--rerun", "--console=plain"], env=env)
    save()
    try:
        apk = trace.build()
        report["apk_sha256"] = hashlib.sha256(apk.read_bytes()).hexdigest()
        require(stage([args.adb, "-s", args.serial, "install", "-r", apk], timeout=300), "Install failed")
    except Exception as error:
        report["build_error"] = trace.clean(error)
        save()
        sys.exit(f"Build or install failed. Send the error lines above and {RESULT.name}.")

    run_cases(journey, report, save)
    print(f"\nCore tests passed: {report['core_tests_passed']}. Send back: docs/round-5/{RESULT.name}")
    if not verification_passed(report):
        sys.exit(1)


if __name__ == "__main__":
    main()
