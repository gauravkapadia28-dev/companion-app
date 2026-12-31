"""B04.1 diagnostic: does reopening the Interests picker spend its time rebuilding it?

Start a FRESH DISPOSABLE emulator, then from the repo root:

    python -X utf8 scripts/b041_trace.py --serial emulator-5554 --disposable

Builds the debug APK offline, installs it, clears Companion's data before every block,
and writes docs/round-5/b041-trace.json. scripts/b041.py stays the acceptance check;
this run adds timing marks and cannot pass or fail B04.1.

Rule, fixed before timing and applied to each fixture on its own:
  incomplete      a block has fewer than 75% of its measured opens
  not_reproduced  fewer than 5 measured opens took over 200 ms
  host_load       each toggle is divided by the median toggle at the same position in its
                  block, so process warm-up cancels. Toggles after slow opens then have a
                  median at least 1.5 times those after fast opens (with fewer than 5 fast
                  opens: a raw toggle median over 100 ms)
  rejected        median over slow opens of (composition + picker measure and placement) /
                  tap-to-draw is under 0.5: they do not account for most of the time
  not_rejected    otherwise. This is correlation. It does not prove a fix.
Also report medians by position in the block. In the 26 December samples 47 of the 59
warm opens over 200 ms were among the first 10 of 30, so process warm-up is a rival cause.
"""

import argparse
import ctypes
import hashlib
import json
import math
import os
from pathlib import Path
import re
import statistics
import subprocess
import time

from b041 import APP, MAIN, SEED, Device, adb_path, require

ROOT = Path(__file__).resolve().parents[1]
RESULT = ROOT / "docs" / "round-5" / "b041-trace.json"
ORDER = "ABBABAAB"  # A/B/B/A then B/A/A/B
SLOW_MS = 200
MIN_SLOW = 5
REJECT_SHARE = 0.5
HOST_RATIO = 1.5
TOGGLE_MS = 100
EFFECTS = ("refresh", "nav_save")


def fields(lines, key):
    """Field lists of every line starting with the words of [key]."""
    head = key.split()
    return [parts[len(head):] for parts in map(str.split, lines) if parts[:len(head)] == head]


def first(lines, key):
    found = fields(lines, key)
    if not found:
        raise ValueError(f"Missing '{key}' line")
    return found[0]


def union_ms(intervals, low, high):
    total, reach = 0, low
    for start, end in sorted(intervals):
        start, end = max(start, reach), min(end, high)
        if end > start:
            total += end - start
            reach = end
    return total / 1000


def parse_toggle(lines):
    ms = int(first(lines, "options")[0]) - int(first(lines, "tap")[0])
    require(ms >= 0, "Negative toggle time")
    return ms


def parse_open(lines):
    """One reopen of the picker. Times in the log are microseconds on the tap's clock."""
    tap_ms = int(first(lines, "tap")[0])
    drawn_ms = int(first(lines, "options")[0])
    total = drawn_ms - tap_ms
    require(total > 0, "Invalid open time")
    tap = tap_ms * 1000
    start, start_cpu = map(int, first(lines, "mark compose_start")[:2])
    draw = int(first(lines, "mark draw")[0])
    composed = [(int(f[0]), int(f[1])) for f in fields(lines, "mark composed") if int(f[0]) >= start]
    require(composed, "Missing 'mark composed' line")
    end, end_cpu = composed[0]
    spans = [(name, int(at), int(wall), int(cpu)) for name, at, wall, cpu in fields(lines, "span")]
    layout = [(name, at, at + wall) for name, at, wall, _ in spans
              if name in ("measure", "place") and start <= at <= draw]
    require(any(name == "measure" for name, _, _ in layout), "Missing picker measure")
    intervals = [(a, b) for _, a, b in layout]
    phases = {}
    for name, at, wall, _ in spans:
        if at <= draw:
            phases[name] = round(phases.get(name, 0) + wall / 1000, 3)
    review = fields(lines, "total needs_review")
    if review:
        phases["needs_review"] = int(review[0][0]) / 1000
    rows = fields(lines, "count rows")
    click = fields(lines, "mark click")
    sample = {
        "total_ms": total,
        "share": round(min(1.0, union_ms([(start, end)] + intervals, tap, draw) / total), 3),
        "click_ms": round((int(click[0][0]) - tap) / 1000, 3) if click else None,
        "compose_start_ms": round((start - tap) / 1000, 3),
        "compose_ms": round((end - start) / 1000, 3),
        "compose_cpu_ms": round((end_cpu - start_cpu) / 1000, 3),
        "measure_ms": round(union_ms([(a, b) for n, a, b in layout if n == "measure"], tap, draw), 3),
        "place_ms": round(union_ms([(a, b) for n, a, b in layout if n == "place"], tap, draw), 3),
        "composed_to_draw_ms": round((draw - end) / 1000, 3),
        "rows": int(rows[0][0]) if rows else None,
        "phases_ms": phases,
        "effects_before_draw": sorted({n for n, at, wall, _ in spans if n in EFFECTS and at + wall <= draw}),
        "effects_after_draw": sorted({n for n, at, wall, _ in spans if n in EFFECTS and at + wall > draw}),
    }
    # When the picker defers part of itself past the first draw, time the layout that completes it.
    full = [int(f[0]) for f in fields(lines, "mark full") if int(f[0]) >= start]
    if full:
        laid_out = sorted(at + wall for name, at, wall, _ in spans if name == "measure" and at >= full[0])
        sample["full_ms"] = round(((laid_out[0] if laid_out else full[0]) - tap) / 1000, 3)
    else:
        sample["full_ms"] = None
    try:
        before, after = first(lines, "sched tap"), first(lines, "sched draw")
        sample["ui_run_ms"] = round((int(after[0]) - int(before[0])) / 1e6, 3)
        sample["ui_wait_ms"] = round((int(after[1]) - int(before[1])) / 1e6, 3)
    except ValueError:
        sample["ui_run_ms"] = sample["ui_wait_ms"] = None  # kernel without schedstat
    return sample


def p95(values):
    return sorted(values)[math.ceil(.95 * len(values)) - 1]


def middle(values):
    values = [v for v in values if v is not None]
    return round(statistics.median(values), 3) if values else None


def describe(samples):
    if not samples:
        return {"n": 0}
    totals = [s["total_ms"] for s in samples]
    toggles = [t for s in samples for t in s["toggles_ms"]]
    names = sorted({name for s in samples for name in s["phases_ms"]})
    return {
        "n": len(samples),
        "total_median_ms": middle(totals),
        "total_p95_ms": p95(totals),
        "over_200_ms": sum(t > SLOW_MS for t in totals),
        "toggle_median_ms": middle(toggles),
        "toggle_p95_ms": p95(toggles) if toggles else None,
        **{f"{key}_median": middle([s[key] for s in samples])
           for key in ("share", "compose_start_ms", "compose_ms", "compose_cpu_ms", "measure_ms",
                       "place_ms", "composed_to_draw_ms", "full_ms", "rows", "ui_wait_ms")},
        "phases_median_ms": {n: middle([s["phases_ms"].get(n, 0) for s in samples]) for n in names},
        "opens_with_effect_before_draw": {e: sum(e in s["effects_before_draw"] for s in samples)
                                          for e in EFFECTS},
    }


def by_position(samples):
    """Medians at each position in a block: shows warm-up after a process start."""
    rows = []
    for index in sorted({s["index"] for s in samples}):
        at = [s for s in samples if s["index"] == index]
        rows.append({"index": index, "n": len(at), "total_ms": middle([s["total_ms"] for s in at]),
                     "compose_ms": middle([s["compose_ms"] for s in at]),
                     "toggle_ms": middle([t for s in at for t in s["toggles_ms"]])})
    return rows


def decide(samples, opens):
    """samples: every row of one fixture, warmups and failures included."""
    good = [s for s in samples if not s.get("warmup") and "failed" not in s]
    short = [b for b in range(len(ORDER)) if sum(s["block"] == b for s in good) < math.ceil(.75 * opens)]
    summary = {"all": describe(good),
               **{c: describe([s for s in good if s["candidate"] == c]) for c in "AB"}}
    slow = [s for s in good if s["total_ms"] > SLOW_MS]
    fast = [s for s in good if s["total_ms"] <= SLOW_MS]
    result = {"summary": summary, "slow": len(slow), "fast": len(fast), "by_position": by_position(good)}
    if short:
        return dict(result, verdict="incomplete", short_blocks=short)
    if len(slow) < MIN_SLOW:
        return dict(result, verdict="not_reproduced")
    if len(fast) >= MIN_SLOW:
        usual = {row["index"]: max(1, row["toggle_ms"]) for row in result["by_position"]}

        def relative(rows):
            return statistics.median(t / usual[s["index"]] for s in rows for t in s["toggles_ms"])

        ratio = round(relative(slow) / relative(fast), 3)
        result["toggle_slow_to_fast"] = ratio
        loaded = ratio >= HOST_RATIO
    else:
        loaded = middle([t for s in slow for t in s["toggles_ms"]]) > TOGGLE_MS
    share = middle([s["share"] for s in slow])
    result["slow_share_median"] = share
    result["slow_composed_to_draw_median_ms"] = middle([s["composed_to_draw_ms"] for s in slow])
    if loaded:
        return dict(result, verdict="host_load")
    return dict(result, verdict="rejected" if share < REJECT_SHARE else "not_rejected")


def host_snapshot():
    """Memory and CPU load of the computer running the emulator. No names or paths."""
    try:
        if os.name == "nt":
            class Memory(ctypes.Structure):
                _fields_ = [("size", ctypes.c_ulong), ("load", ctypes.c_ulong)] + [
                    (n, ctypes.c_ulonglong) for n in ("total", "free", "tp", "fp", "tv", "fv", "ev")]
            memory = Memory(size=ctypes.sizeof(Memory))
            ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(memory))

            def times():
                values = [ctypes.c_ulonglong() for _ in range(3)]
                ctypes.windll.kernel32.GetSystemTimes(*map(ctypes.byref, values))
                return [v.value for v in values]

            before = times()
            time.sleep(.5)
            idle, kernel, user = (b - a for a, b in zip(before, times()))
            return {"cpus": os.cpu_count(), "memory_free_mb": memory.free >> 20,
                    "memory_total_mb": memory.total >> 20,
                    "cpu_busy_percent": round(100 * (1 - idle / max(1, kernel + user)))}
        info = dict(re.findall(r"(\w+):\s*(\d+)", Path("/proc/meminfo").read_text()))
        return {"cpus": os.cpu_count(), "memory_free_mb": int(info["MemAvailable"]) // 1024,
                "memory_total_mb": int(info["MemTotal"]) // 1024, "load_1m": os.getloadavg()[0]}
    except Exception as error:  # a missing host figure must not lose the run
        return {"cpus": os.cpu_count(), "unavailable": type(error).__name__}


def clean(error):
    """Error text safe to commit: no home or repository paths."""
    text = f"{type(error).__name__}: {error}"
    for path, label in ((str(ROOT), "<repo>"), (str(Path.home()), "~")):
        for form in (path, path.replace("\\", "/"), path.replace("\\", "\\\\")):
            text = text.replace(form, label)
    return text[:600]


class Trace(Device):
    settle = 0.4

    def capture(self, command, *events):
        """Run [command] and return every B041 line it caused, once [events] have all appeared."""
        marker = f"mark{time.monotonic_ns()}"
        output = self.shell(f"log -t B041 {marker} && {command}")
        require("Error:" not in output, output)
        deadline = time.monotonic() + 15
        while True:
            lines = self.shell("logcat -d -v raw -s B041:I").partition(marker)[2].strip().splitlines()
            seen = {line.split()[0] for line in lines if line.strip()}
            if set(events) <= seen:
                break
            require(time.monotonic() < deadline, f"Missing {set(events) - seen} after {command}: {lines[-8:]}")
            time.sleep(0.1)
        time.sleep(self.settle)  # effects that run after the first draw
        return self.shell("logcat -d -v raw -s B041:I").partition(marker)[2].strip().splitlines()

    def launch(self, unnamed=False):
        self.shell(f"am force-stop {APP}")
        require(not self.shell(f"pidof {APP} || true"), "Process death unverified")
        lines = self.capture(f"am start -W -n {MAIN} --es candidate {self.case['candidate']} --ez diag true",
                             "ready")
        ready = self.ready({"ready": first(lines, "ready")}, unnamed)
        time.sleep(1)
        focus = self.shell("dumpsys window | grep mCurrentFocus")
        require(MAIN in focus or f"{APP}/{APP}.MainActivity" in focus, f"Expected MainActivity focus: {focus}")
        return ready

    def prepare(self, candidate, state, picks):
        self.case = dict(candidate=candidate, state=state, picks=picks)
        require(self.shell(f"pm clear {APP}") == "Success", "Fixture reset failed")
        lines = self.capture(f"am start -n {SEED} --es fixture {state} --ei picks {picks}", "seeded")
        require(first(lines, "seeded") == [state, str(picks)], "Incorrect seed")
        if state == "creation":
            self.launch(unnamed=True)
            require(self.name(enter=True), "Typing lost focus")
            self.shell("input keyevent HOME")
            time.sleep(1)
        return self.launch()

    def reopen(self, ready):
        """Open the picker, toggle its first row off and on again, go Back."""
        lines = self.capture(f"input tap {ready[3]} {ready[4]}", "tap", "options")
        # Raw lines go to the local file only; the console shows one line per open.
        print(json.dumps(dict(self.case, event="open_lines", lines=lines)), file=self.output, flush=True)
        sample = parse_open(lines)
        _, x, y, checked, option = first(lines, "options")
        sample.update(option=option, toggles_ms=[])
        for _ in range(2):
            lines = self.capture(f"input tap {x} {y}", "tap", "options")
            _, x, y, now, row = first(lines, "options")
            require(row == option and {checked, now} == {"0", "1"}, f"Unexpected toggle: {now} {row}")
            checked = now
            sample["toggles_ms"].append(parse_toggle(lines))
        lines = self.capture("input keyevent BACK", "ready")
        return sample, self.ready({"ready": first(lines, "ready")})

    def system_trace(self, ready, name):
        """One extra open under Perfetto, kept local. The app's B041 sections appear in it."""
        remote = "/data/misc/perfetto-traces/b041.pftrace"
        self.shell(f"perfetto --background -o {remote} -t 6s -b 32mb -a {APP} sched gfx view")
        time.sleep(1)
        self.capture(f"input tap {ready[3]} {ready[4]}", "tap", "options")
        time.sleep(6)
        local = ROOT / ".round5" / name
        subprocess.run([self.command[0], "-s", self.command[2], "pull", remote, str(local)],
                       check=True, timeout=60, stdout=subprocess.DEVNULL)
        return name


def run_fixture(device, state, picks, opens, save, traces=True):
    entry = {"state": state, "picks": picks, "order": ORDER, "blocks": [], "samples": []}
    save(entry)
    for block, candidate in enumerate(ORDER):
        info = {"block": block, "candidate": candidate, "host": host_snapshot()}
        entry["blocks"].append(info)
        index = 0
        try:
            ready = device.prepare(candidate, state, picks)
            info["guest"] = device.shell("cat /proc/loadavg; grep MemAvailable /proc/meminfo")
            for index in range(opens + 1):  # index 0 is the discarded warmup
                sample, ready = device.reopen(ready)
                sample.update(block=block, candidate=candidate, index=index, warmup=index == 0)
                entry["samples"].append(sample)
                device.record("sample", **{k: sample[k] for k in ("index", "warmup", "total_ms", "share")})
        except Exception as error:
            entry["samples"].append({"block": block, "candidate": candidate, "index": index,
                                     "warmup": index == 0, "failed": clean(error)})
            device.record("failed", block=block, reason=clean(error))
        else:
            if traces and block >= len(ORDER) - 2:
                try:
                    info["system_trace"] = device.system_trace(ready, f"b041-{state}-{picks}-{candidate}.pftrace")
                except Exception as error:
                    info["system_trace"] = clean(error)
        save(entry)
    entry.update(decide(entry["samples"], opens))
    save(entry)
    return entry


def git(*arguments):
    return subprocess.run(["git", *arguments], cwd=ROOT, check=True, capture_output=True,
                          encoding="utf-8").stdout.strip()


def build():
    env = dict(os.environ)
    if not env.get("ANDROID_HOME"):
        env["ANDROID_HOME"] = str(Path.home() / "AppData/Local/Android/Sdk")
    gradle = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    subprocess.run([str(gradle), "--offline", "-PwithApp=true", ":app:assembleDebug", "--console=plain"],
                   cwd=ROOT, env=env, check=True)
    return ROOT / "app/build/outputs/apk/debug/app-debug.apk"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", required=True, help="From 'adb devices'")
    parser.add_argument("--disposable", action="store_true", required=True,
                        help="Confirm this is a disposable emulator. Clears all Companion data.")
    parser.add_argument("--adb", default=adb_path())
    parser.add_argument("--apk", type=Path, help="Use this debug APK instead of building")
    parser.add_argument("--reuse", action="store_true", help="Allow an emulator that already has Companion")
    parser.add_argument("--opens", type=int, default=15, help="Measured opens per block")
    parser.add_argument("--fixture", action="append", help="state:picks, default editing:0 and editing:150")
    parser.add_argument("--out", type=Path, default=RESULT, help="Result file")
    args = parser.parse_args()
    result = args.out.resolve()
    require(re.fullmatch(r"emulator-\d+", args.serial), "Explicit emulator serial required")
    require(args.opens >= 4, "At least 4 opens per block")
    chosen = [(s, int(p)) for s, p in (f.split(":") for f in args.fixture or ["editing:0", "editing:150"])]
    require(all(s in ("creation", "editing") and p in (0, 150) for s, p in chosen), "Unknown fixture")

    (ROOT / ".round5").mkdir(exist_ok=True)
    raw = ROOT / ".round5" / f"b041-trace-{time.time_ns()}.jsonl"
    with raw.open("x", encoding="utf-8") as output:
        device = Trace(args, output)
        require(device.shell("getprop ro.kernel.qemu") == "1", "Emulator required")
        require(args.reuse or not device.shell(f"pm path {APP} || true"),
                "Companion is already on this emulator. Use a fresh one, or --reuse to erase its data.")
        revision = git("rev-parse", "HEAD")
        dirty = bool(git("status", "--porcelain", "--untracked-files=no", "--", ".",
                         ":(exclude)docs/round-5/b041-trace.json",
                         ":(exclude)docs/round-5/b041-trace-after.json",
                         ":(exclude)docs/round-5/b041-verify.json"))
        apk = args.apk or build()
        subprocess.run([args.adb, "-s", args.serial, "install", "-r", str(apk)], check=True, timeout=180)
        device.verify()
        report = {"revision": revision, "uncommitted_changes": dirty, "prebuilt_apk": bool(args.apk),
                  "apk_sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
                  "rule": __doc__.split("Rule, fixed before timing", 1)[1].strip().splitlines(),
                  "device": {k: device.shell(f"getprop {p}") for k, p in (
                      ("model", "ro.product.model"), ("fingerprint", "ro.build.fingerprint"),
                      ("api", "ro.build.version.sdk"))},
                  "animation_scales": device.shell("settings list global | grep animation_scale || true"),
                  "fixtures": []}

        def save(entry):
            if not any(e is entry for e in report["fixtures"]):
                report["fixtures"].append(entry)
            result.write_text(json.dumps(report, indent=1) + "\n", encoding="utf-8", newline="\n")

        for state, picks in chosen:
            run_fixture(device, state, picks, args.opens, save)

    print()
    for entry in report["fixtures"]:
        totals = entry["summary"]["all"]
        print(f"{entry['state']} {entry['picks']} picks: {entry['verdict']}  "
              f"(n={totals['n']}, p95={totals.get('total_p95_ms')} ms, "
              f"slow share={entry.get('slow_share_median')}, "
              f"composed-to-draw={entry.get('slow_composed_to_draw_median_ms')} ms)")
    print(f"\nWritten: {result}")


if __name__ == "__main__":
    main()
