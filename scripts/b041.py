"""B04.1 matched editor measurements on a disposable Android emulator.

python scripts/b041.py --serial emulator-5554 --disposable --smoke
Remove --smoke for 10 cold and 30 warm topic opens, 50 checks and 50 searches
per case. Startup is separate. Times use device uptime through the first draw,
excluding adb polling. This resets the debug app's data for each case.
"""

import argparse
import itertools
import json
import math
import os
from pathlib import Path
import re
import shutil
import statistics
import subprocess
import time
import xml.etree.ElementTree as ET

APP = "com.companionapp"
SEED = APP + "/.debug.B041HarnessActivity"
MAIN = APP + "/.MainActivity"


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def adb_path():
    sdk = os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")
    sdk = Path(sdk) if sdk else Path.home() / "AppData/Local/Android/Sdk"
    return shutil.which("adb") or str(sdk / "platform-tools/adb.exe")


class Device:
    def __init__(self, args, output):
        self.command = [args.adb, "-s", args.serial, "shell"]
        self.output = output
        self.case = {}

    def shell(self, command):
        result = subprocess.run(self.command + [command], check=True, timeout=30,
                                stdout=subprocess.PIPE, encoding="utf-8", errors="replace")
        return result.stdout.strip()

    def record(self, event, **data):
        line = json.dumps(dict(self.case, event=event, **data))
        print(line, file=self.output, flush=True)
        print(line, flush=True)

    def verify(self):
        require(self.shell("getprop ro.kernel.qemu") == "1", "Emulator required")
        require(self.shell(f"run-as {APP} id").startswith("uid="), "Debug APK required")
        require(SEED in self.shell(f"cmd package resolve-activity --brief -n {SEED}"),
                "Debug fixture activity missing")
        self.record("device", serial=self.command[2], model=self.shell("getprop ro.product.model"),
                    fingerprint=self.shell("getprop ro.build.fingerprint"),
                    api=self.shell("getprop ro.build.version.sdk"), build="debug",
                    animations=self.shell("settings list global | grep animation_scale"))

    def action(self, command, *events):
        # Fence each input so stale log entries cannot satisfy a later measurement.
        marker = f"mark{time.monotonic_ns()}"
        output = self.shell(f"log -t B041 {marker} && cat /proc/uptime && {command}")
        require("Error:" not in output, output)
        start = round(float(output.split()[0]) * 1000)
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            log = self.shell("logcat -d -v raw -s B041:I")
            lines = log.partition(marker)[2].strip().splitlines()
            values = {}
            for line in filter(str.strip, lines):
                key, *fields = line.split()
                values.setdefault(key, fields)
            if all(key in values for key in events):
                return start, values
            time.sleep(0.1)
        raise RuntimeError(f"Missing {set(events) - values.keys()} after {command}: {lines[-10:]}")

    def hierarchy(self):
        for _ in range(3):
            path = f"/data/local/tmp/b041-{time.monotonic_ns()}.xml"
            xml = self.shell(f"uiautomator dump {path} && cat {path} && rm {path} || true")
            if "<hierarchy" in xml and "</hierarchy>" in xml:
                return ET.fromstring(xml[xml.index("<hierarchy"):xml.index("</hierarchy>") + 12])
            time.sleep(.5)
        raise RuntimeError(f"No UI hierarchy: {xml[:160]}")

    def name(self, enter=False):
        root = self.hierarchy()
        field = root.find(f".//node[@package='{APP}'][@class='android.widget.EditText']")
        require(field is not None, "Name input missing")
        if enter:
            require(not field.get("text"), "Expected unnamed draft")
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", field.get("bounds")))
            self.shell(f"input tap {(x1+x2)//2} {(y1+y2)//2} && input text Mina")
            time.sleep(0.5)
            return self.name()
        self.record("name", text=field.get("text"), focus=field.get("focused"))
        require(field.get("text") == "Mina", "Name lost")
        return field.get("focused") == "true"

    def cold(self, unnamed=False):
        self.shell(f"am force-stop {APP}")
        processes = self.shell("ps -A -o PID,NAME")
        require("PID" in processes and not re.search(r"\scom\.companionapp(?::\S+)?\s*$", processes, re.M)
                and not self.shell(f"pidof {APP} || true"),
                "Process death unverified")
        start, logs = self.action(f"am start -W -n {MAIN} --es candidate {self.case['candidate']}", "ready")
        ready = self.ready(logs, unnamed)
        self.pid = self.shell(f"pidof {APP}")
        require(self.pid.isdigit(), "Main process missing")
        self.record("startup", pid=self.pid, stopped=True, ms=int(ready[-1]) - start)
        # The starting window can still consume touches after Compose's first draw.
        # Wait outside both timing intervals. Never retry a missing input as a pass.
        time.sleep(1)
        focus = self.shell("dumpsys window | grep mCurrentFocus")
        require(MAIN in focus or f"{APP}/{APP}.MainActivity" in focus,
                f"Expected MainActivity focus: {focus}")
        return ready

    def ready(self, logs, unnamed=False):
        ready = logs["ready"]
        require(ready[:3] == [self.case["candidate"], self.case["state"], str(self.case["picks"])],
                f"Fixture mismatch: {ready}")
        require(ready[5:7] == ["true", "blank" if unnamed else "Mina"],
                f"Lost Bio, custom detail, selections or name: {ready}")
        return ready

    def frames(self, stage):
        report = self.shell(f"dumpsys gfxinfo {APP}")
        counts = dict(re.findall(r"(Total frames rendered|Janky frames|Number Missed Vsync):\s*(\d+)", report))
        require("Janky frames" in counts, "No frame statistics")
        self.record("frames", stage=stage, counts=counts)

    def run(self, candidate, state, picks, smoke):
        self.case = dict(candidate=candidate, state=state, picks=picks)
        require(self.shell(f"pm clear {APP}") == "Success", "Fixture reset failed")
        _, logs = self.action(f"am start -n {SEED} --es fixture {state} --ei picks {picks}", "seeded")
        require(logs["seeded"] == [state, str(picks)], "Incorrect seed")
        if state == "creation":
            self.cold(unnamed=True)
            require(self.name(enter=True), "Typing lost focus")
            self.shell("input keyevent HOME")
            time.sleep(1)

        cold, warm, taps = (1, 1, 2) if smoke else (10, 30, 50)
        samples = {}

        def measure(metric, begin, end, **info):
            ms = int(end) - int(begin)
            require(ms >= 0, f"Invalid {metric} timing")
            samples.setdefault(metric, []).append(ms)
            self.record(metric, ms=ms, **info)

        for i in range(cold + warm):
            if i < cold:
                ready = self.cold()
                if i == 0:
                    self.name()
            else:
                # Back destroys the picker and lays out the caller's fields again.
                # This diagnostic includes shell key injection, unlike the tap metrics.
                start, logs = self.action("input keyevent BACK", "ready")
                ready = self.ready(logs)
                self.record("editor_return", ms=int(ready[-1]) - start)
                require(self.shell(f"pidof {APP}") == self.pid, "Unexpected warm restart")
            x, y = ready[3:5]
            _, logs = self.action(f"input tap {x} {y}", "tap", "options", "search")
            drawn, x, y, checked, option = logs["options"]
            measure("cold" if i < cold else "warm", logs["tap"][0], drawn, option=option, checked=checked)
            search_x, search_y = logs["search"][1:3]
            if i < cold:
                self.frames("cold including startup")
                if i == cold - 1:
                    self.shell(f"dumpsys gfxinfo {APP} reset")
        self.frames("warm")
        self.shell(f"dumpsys gfxinfo {APP} reset")
        for _ in range(taps):
            _, logs = self.action(f"input tap {x} {y}", "tap", "options")
            drawn, x, y, new, row = logs["options"]
            require(row == option and {checked, new} == {"0", "1"}, f"Unexpected check: {logs}")
            checked = new
            measure("check", logs["tap"][0], drawn, option=row, checked=new)
        self.frames("check")
        self.shell(f"dumpsys gfxinfo {APP} reset")
        self.shell(f"input tap {search_x} {search_y}")
        time.sleep(0.5)
        for _ in range(taps):
            _, logs = self.action("input text a", "query", "results")
            measure("search", logs["query"][0], logs["results"][0])
            self.action("input keyevent DEL", "options")
        self.frames("search including clear")
        for key, values in samples.items():
            self.record("summary", metric=key, n=len(values), median=statistics.median(values),
                        p95=sorted(values)[math.ceil(.95 * len(values)) - 1], smoke=smoke)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default=adb_path())
    parser.add_argument("--serial", required=True)
    parser.add_argument("--disposable", action="store_true", required=True,
                        help="Confirm this is a disposable emulator. Clears all Companion data.")
    parser.add_argument("--smoke", action="store_true")
    parser.add_argument("--candidate", choices=["A", "B"])
    parser.add_argument("--state", choices=["creation", "editing"])
    parser.add_argument("--picks", type=int, choices=[0, 150])
    args = parser.parse_args()
    require(re.fullmatch(r"emulator-\d+", args.serial), "Explicit emulator serial required")

    def cases(value, defaults):
        return [value] if value is not None else defaults[:1] if args.smoke else defaults

    directory = Path(__file__).resolve().parents[1] / ".round5"
    directory.mkdir(exist_ok=True)
    path = directory / f"b041-{time.time_ns()}.jsonl"
    print(path, flush=True)
    with path.open("x", encoding="utf-8") as output:
        device = Device(args, output)
        try:
            device.verify()
            for case in itertools.product(cases(args.picks, [0, 150]),
                                          cases(args.state, ["creation", "editing"]),
                                          cases(args.candidate, ["A", "B"])):
                picks, state, candidate = case
                device.run(candidate, state, picks, args.smoke)
        except Exception as error:
            device.record("blocked", reason=str(error))
            raise


if __name__ == "__main__":
    main()
