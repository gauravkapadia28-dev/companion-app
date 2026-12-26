"""Check real Chat navigation separately from timed opens on the B041 emulator."""
import argparse
import re
import time
from pathlib import Path

from b041 import APP, MAIN, SEED, Device, adb_path, require


class Chat(Device):
    def screen(self):
        time.sleep(.5)
        root = self.hierarchy()
        self.nodes = {n.get("text"): n.get("bounds") for n in root.iter("node")
                      if n.get("package") == APP and n.get("text")}
        require(self.nodes, "No Companion controls found")

    def tap(self, label, hold=False):
        require(label in self.nodes, f"Missing {label}, visible {list(self.nodes)}")
        l, t, r, b = map(int, re.findall(r"\d+", self.nodes[label]))
        xy = f"{(l+r)//2} {(t+b)//2}"
        self.shell(f"input swipe {xy} {xy} 750" if hold else f"input tap {xy}")
        self.screen()

    def check(self, stage, attached):
        banner = any(s.startswith("Replying to ") and "Fictional quoted reply" in s
                     for s in self.nodes)
        draft = "Unsent quote draft" in self.nodes
        self.record(stage, banner=banner, draft=draft)
        require(draft and banner == attached, f"Incorrect composer at {stage}")

    def run_chat(self, candidate):
        self.case = dict(candidate=candidate)
        require(self.shell(f"pm clear {APP}") == "Success", "Fixture reset failed")
        self.action(f"am start -n {SEED} --es fixture editing --ei picks 150", "seeded")
        launch = f"am start -W -n {MAIN} --es candidate {candidate} --ez chat true"
        self.shell(f"am force-stop {APP} && {launch}")
        self.screen()
        self.check("initial", False)
        self.tap("Fictional quoted reply", hold=True)
        self.tap("Reply")
        for attached in (True, False):
            if not attached:
                self.tap("✕")
            self.check("composer", attached)
            for edit in (False, True):
                self.tap("Mina")
                require("Edit details" in self.nodes, "Profile missing")
                if edit:
                    self.tap("Edit details")
                    require("Who they are" in self.nodes, "Editor missing")
                    self.shell("input keyevent BACK")
                    self.screen()
                    require("Edit details" in self.nodes, "Editor did not return to profile")
                self.shell("input keyevent BACK")
                self.screen()
                self.check("editor return" if edit else "profile return", attached)
        self.tap("Fictional quoted reply", hold=True)
        self.tap("Reply")
        self.check("before restart", True)
        self.shell(f"am force-stop {APP}")
        require(not self.shell(f"pidof {APP} || true"), "App still running")
        self.shell(launch)
        self.screen()
        self.check("restart", True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", default=adb_path())
    parser.add_argument("--disposable", required=True, action="store_true",
                        help="Clear Companion data on this disposable emulator")
    parser.add_argument("--candidate", required=True, choices=["A", "B"])
    args = parser.parse_args()
    folder = Path(".round5")
    folder.mkdir(exist_ok=True)
    with (folder / f"quote-{args.candidate}.jsonl").open("a", encoding="utf8") as out:
        device = Chat(args, out)
        device.verify()
        device.run_chat(args.candidate)
