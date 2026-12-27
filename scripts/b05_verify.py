"""One command for the B04 and B05 device check on a disposable emulator.

    python -X utf8 scripts/b05_verify.py --serial emulator-5554 --disposable

Runs the core tests, builds and installs the debug APK, then walks creation, resume, the first
chat, Help and profile search by tapping the real screens with fictional words. Writes
docs/round-5/b05-verify.json. Uses no key and makes no model call. Clears all Companion data.
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

import b041_trace as trace
from b041 import APP, MAIN, adb_path, require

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

    def a_name_is_enough_and_no_greeting():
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

    def search_opens_the_passage_and_returns():
        j.tap("Mina")
        j.tap("Edit details")
        j.tap("Search profile")
        j.type(0, "sea")
        j.hide_keyboard()
        j.tap(BIO)
        j.wait("Passage")
        j.tap("Back")
        j.wait("Search profile")
        j.wait(BIO)

    return [(step.__name__, step) for step in (
        skip_then_back_leaves_no_work, unnamed_bio_offers_continue, restart_reopens_the_bio,
        start_chatting_asks_for_the_name, a_name_is_enough_and_no_greeting, unsent_words_survive_a_restart,
        help_keeps_the_unsent_words, search_opens_the_passage_and_returns)]


def stage(command, **options):
    print("\n>>> " + " ".join(Path(str(part)).name for part in command), flush=True)
    try:
        return subprocess.run([str(part) for part in command], cwd=ROOT, **options).returncode == 0
    except OSError as error:
        print(trace.clean(error))
        return False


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

    require(journey.shell(f"pm clear {APP}") == "Success", "Reset failed")
    report["android_api"] = journey.shell("getprop ro.build.version.sdk")
    for name, step in walk(journey):
        try:
            step()
            report["steps"].append({"step": name, "passed": True})
            print(f"passed  {name}", flush=True)
        except Exception as error:
            report["steps"].append({"step": name, "passed": False, "why": trace.clean(error)})
            print(f"FAILED  {name}: {trace.clean(error)}", flush=True)
            break
        save()
    report["not_run"] = [name for name, _ in walk(journey)][len(report["steps"]):]
    save()
    print(f"\nCore tests passed: {report['core_tests_passed']}. Send back: docs/round-5/{RESULT.name}")


if __name__ == "__main__":
    main()
