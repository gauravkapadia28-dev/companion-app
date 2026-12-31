"""Offline tests for the B04.1 diagnostic: parsing, the decision rule and the run loop on a fake device."""
import io
import json
from pathlib import Path
import re
import tempfile
import unittest
from unittest import mock

import b041_trace as trace
import b041_verify as verify


def open_lines(total=300, compose=180, measure=60, refresh_at=250, draw_offset=None):
    """A reopen as the debug app logs it: tap at 1000 ms, composition from +20 ms."""
    tap = 1_000_000
    start = tap + 20_000
    end = start + compose * 1000
    draw = tap + (total if draw_offset is None else draw_offset) * 1000
    return [
        "sched tap 1000000 2000000 3",
        "tap 1000",
        f"mark click {tap + 2000} 10",
        f"mark compose_start {start} 100",
        f"span visit_start {start + 1000} 30000 29000",
        f"span nav_save {start + 40000} 5000 4000",
        f"mark composed {end} {100 + compose * 900}",
        "count rows 8",
        "total needs_review 4000 3500 8",
        f"span measure {end + 1000} {measure * 1000} 100",
        f"span refresh {tap + refresh_at * 1000} 2000 1000",
        f"mark draw {draw} 900",
        "sched draw 201000000 12000000 9",
        f"options {tap // 1000 + total} 10 20 0 reading",
    ]


def sample(total, share, toggle=40, block=0, candidate="A", index=1):
    return {"total_ms": total, "share": share, "toggles_ms": [toggle, toggle], "block": block, "index": index,
            "candidate": candidate, "compose_start_ms": 1, "compose_ms": 1, "compose_cpu_ms": 1,
            "measure_ms": 1, "place_ms": 1, "composed_to_draw_ms": 1, "full_ms": None, "rows": 8, "ui_wait_ms": None, "phases_ms": {},
            "effects_before_draw": [], "effects_after_draw": []}


def fixture(total, share, toggle=40):
    """8 blocks of 8 opens. total and toggle may depend on (block, position)."""
    def value(rule, b, i):
        return rule(b, i) if callable(rule) else rule

    return [sample(value(total, b, i), share, value(toggle, b, i), b, trace.ORDER[b], i + 1)
            for b in range(8) for i in range(8)]


def alternate(b, i):
    """Slow and fast opens at every position."""
    return 300 if (b + i) % 2 else 150


class ParseTests(unittest.TestCase):
    def test_open_phases_share_and_effects(self):
        got = trace.parse_open(open_lines())
        self.assertEqual(got["total_ms"], 300)
        self.assertEqual(got["compose_ms"], 180)
        self.assertEqual(got["measure_ms"], 60)
        self.assertEqual(got["share"], 0.8)
        self.assertEqual(got["rows"], 8)
        self.assertEqual(got["phases_ms"]["needs_review"], 4)
        self.assertEqual(got["effects_before_draw"], ["nav_save", "refresh"])
        self.assertEqual(got["ui_run_ms"], 200)
        self.assertEqual(got["ui_wait_ms"], 10)

    def test_effect_after_draw_is_not_counted_before_it(self):
        got = trace.parse_open(open_lines(refresh_at=320))
        self.assertEqual(got["effects_after_draw"], ["refresh"])
        self.assertNotIn("refresh", got["phases_ms"])

    def test_deferred_content_is_timed_to_its_layout(self):
        self.assertIsNone(trace.parse_open(open_lines())["full_ms"])
        later = ["mark full 1350000 950", "span measure 1352000 20000 100"]
        got = trace.parse_open(open_lines() + later)
        self.assertEqual(got["full_ms"], 372)
        self.assertEqual(got["measure_ms"], 60)  # the later layout is not part of the first draw

    def test_missing_mark_fails(self):
        for missing in ("mark composed", "mark draw", "span measure", "tap", "options"):
            lines = [line for line in open_lines() if not line.startswith(missing)]
            with self.assertRaises((ValueError, RuntimeError), msg=missing):
                trace.parse_open(lines)

    def test_overlapping_intervals_count_once(self):
        self.assertEqual(trace.union_ms([(0, 5000), (2000, 7000), (9000, 20000)], 0, 10000), 8)


class RuleTests(unittest.TestCase):
    def test_counterbalanced_order(self):
        self.assertEqual(trace.ORDER, "ABBABAAB")
        self.assertEqual(trace.p95(list(range(30))), 28)

    def test_rebuild_explains_slow_opens_or_not(self):
        self.assertEqual(trace.decide(fixture(alternate, 0.8), 8)["verdict"], "not_rejected")
        self.assertEqual(trace.decide(fixture(alternate, 0.3), 8)["verdict"], "rejected")

    def test_toggles_slowing_with_opens_mean_host_load(self):
        got = trace.decide(fixture(alternate, 0.8, lambda b, i: 90 if (b + i) % 2 else 40), 8)
        self.assertEqual(got["verdict"], "host_load")
        always_slow = trace.decide(fixture(300, 0.8, 140), 8)
        self.assertEqual(always_slow["verdict"], "host_load")

    def test_warm_up_alone_is_not_host_load(self):
        # Early opens and their toggles are both slow on an idle host.
        got = trace.decide(fixture(lambda b, i: 300 if i < 3 else 150, 0.8,
                                   lambda b, i: 100 if i < 3 else 40), 8)
        self.assertEqual(got["verdict"], "not_rejected")
        self.assertEqual([row["total_ms"] for row in got["by_position"]][:4], [300, 300, 300, 150])

    def test_fast_run_and_lost_blocks_give_no_conclusion(self):
        self.assertEqual(trace.decide(fixture(150, 0.9), 8)["verdict"], "not_reproduced")
        rows = [s for s in fixture(300, 0.9) if s["block"] != 3]
        got = trace.decide(rows, 8)
        self.assertEqual((got["verdict"], got["short_blocks"]), ("incomplete", [3]))

    def test_warmups_and_failures_are_excluded(self):
        rows = fixture(300, 0.9)
        rows.append(dict(sample(5000, 0.1), warmup=True))
        rows.append({"block": 0, "candidate": "A", "failed": "x"})
        self.assertEqual(trace.decide(rows, 8)["summary"]["all"]["n"], 64)


class Fake(trace.Trace):
    """Answers the shell commands the run loop sends, the way the debug app would."""
    settle = 0

    def __init__(self, fail_block=None):
        super().__init__(mock.Mock(adb="adb", serial="emulator-5554"), io.StringIO())
        self.log, self.open, self.checked, self.blocks, self.fail_block = [], False, False, 0, fail_block

    def ready_line(self):
        picks = self.case["picks"]
        return f"ready {self.case['candidate']} {self.case['state']} {picks} 100 200 true Mina 5"

    def shell(self, command):
        if command.startswith("log -t B041 "):
            marker, _, rest = command.removeprefix("log -t B041 ").partition(" && ")
            self.log.append(marker)
            return self.shell(rest)
        if command.startswith("logcat -d"):
            return "\n".join(self.log)
        if command.startswith("pm clear"):
            self.open = self.checked = False
            self.blocks += 1
            return "Success"
        if "B041HarnessActivity" in command:
            self.log.append(f"seeded {self.case['state']} {self.case['picks']}")
        elif command.startswith("am start -W"):
            assert "--ez diag true" in command
            self.log.append(self.ready_line())
        elif command.startswith("dumpsys window"):
            return f"mCurrentFocus {trace.MAIN}"
        elif command == "input keyevent BACK":
            self.open = False
            self.log.append(self.ready_line())
        elif command.startswith("input tap"):
            if self.blocks - 1 == self.fail_block:
                raise subprocess_error()
            if not self.open:
                self.open = True
                self.log += open_lines()
            else:
                self.checked = not self.checked
                self.log += ["tap 2000", f"options 2040 10 20 {int(self.checked)} reading"]
        return ""


def subprocess_error():
    return RuntimeError(f"adb failed at {trace.Path.home()}/sdk/adb")


class RunTests(unittest.TestCase):
    def run_fake(self, fake):
        saved = []
        with mock.patch.object(trace.time, "sleep"), mock.patch.object(trace, "host_snapshot", dict), \
                mock.patch("builtins.print"):
            entry = trace.run_fixture(fake, "editing", 0, 4, lambda e: saved.append(json.dumps(e)), traces=False)
        return entry, saved

    def test_full_run_on_fake_device(self):
        entry, saved = self.run_fake(Fake())
        self.assertEqual(len(entry["samples"]), 8 * 5)
        self.assertEqual(sum(s["warmup"] for s in entry["samples"]), 8)
        self.assertEqual("".join(b["candidate"] for b in entry["blocks"]), "ABBABAAB")
        self.assertEqual(entry["samples"][0]["toggles_ms"], [40, 40])
        self.assertEqual(entry["verdict"], "not_rejected")
        self.assertEqual(entry["summary"]["A"]["n"], 16)
        self.assertTrue(json.loads(saved[-1])["verdict"])

    def test_failed_block_is_kept_without_local_paths(self):
        entry, saved = self.run_fake(Fake(fail_block=2))
        failures = [s for s in entry["samples"] if "failed" in s]
        self.assertEqual([f["block"] for f in failures], [2])
        self.assertIsNone(re.search(re.escape(str(trace.Path.home()) + "/"), saved[-1]))
        self.assertEqual(entry["verdict"], "incomplete")


def bench_records(warm=180, skip=None):
    return [dict(event="summary", candidate=c, state=s, picks=p, metric=m, n=n, median=1,
                 p95=warm if m == "warm" else 1, smoke=False)
            for c, s, p in verify.CASES for m, n in verify.SAMPLES.items() if (c, s, p, m) != skip]


class VerifyTests(unittest.TestCase):
    def test_targets_are_judged_per_editor(self):
        self.assertEqual(verify.judge(bench_records())["candidates"], {"A": "met", "B": "met"})
        self.assertEqual(verify.judge(bench_records(warm=201))["candidates"], {"A": "not_met", "B": "not_met"})

    def test_missing_row_is_not_a_pass(self):
        got = verify.judge(bench_records(skip=("B", "editing", 150, "warm")))
        self.assertEqual(got["candidates"], {"A": "met", "B": "incomplete"})
        self.assertEqual(verify.judge([])["candidates"], {"A": "incomplete", "B": "incomplete"})

    def test_one_command_runs_every_stage_and_records_failures(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            (root / "docs" / "round-5").mkdir(parents=True)
            apk = root / "app.apk"
            apk.write_bytes(b"apk")
            ran = []

            def run(command, **options):
                ran.append(" ".join(map(str, command)))
                if "shell" in command:
                    return mock.Mock(stdout="1" if "qemu" in command[-1] else "", returncode=0)
                if any(part.endswith("b041.py") for part in command):
                    (root / ".round5" / "b041-1.jsonl").write_text(
                        "\n".join(map(json.dumps, bench_records(warm=250))), encoding="utf-8")
                return mock.Mock(returncode=1 if ":core:test" in command else 0)

            with mock.patch.object(verify, "ROOT", root), \
                    mock.patch.object(verify, "RESULT", root / "docs" / "round-5" / "b041-verify.json"), \
                    mock.patch.object(verify.subprocess, "run", run), \
                    mock.patch.object(verify.trace, "git", lambda *a: ""), \
                    mock.patch.object(verify.trace, "build", lambda: apk), \
                    mock.patch("sys.argv", ["x", "--serial", "emulator-5554", "--disposable", "--adb", "adb"]), \
                    mock.patch("builtins.print"):
                verify.main()
            report = json.loads((root / "docs" / "round-5" / "b041-verify.json").read_text(encoding="utf-8"))
        self.assertFalse(report["core_tests_passed"])
        self.assertEqual(report["benchmark"]["candidates"], {"A": "not_met", "B": "not_met"})
        self.assertEqual(report["quote_return"], {"A": True, "B": True})
        self.assertTrue(report["diagnostic_completed"])
        stages = (":core:test", " install ", "b041.py", "b041_quote.py", "b041_trace.py")
        order = [name for line in ran for name in stages if name in line]
        self.assertEqual(order, [":core:test", " install ", "b041.py", "b041_quote.py", "b041_quote.py",
                                 "b041_trace.py"])

if __name__ == "__main__":
    unittest.main()
