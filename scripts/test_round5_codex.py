"""Offline tests for the Round 5 Codex launcher."""
import datetime as dt
import math
import json
from pathlib import Path
import tempfile
import unittest

import round5_codex as runner


def utc(hour, minute=0, day=28):
    return dt.datetime(2026, 12, day, hour, minute, tzinfo=dt.timezone.utc)


class BudgetTests(unittest.TestCase):
    def test_weekday_utc_and_buffer(self):
        for hour, minute in [(0, 50), (1, 0), (3, 59), (5, 50), (6, 0), (9, 59)]:
            self.assertFalse(runner.off_peak(utc(hour, minute)))
        for hour, minute in [(0, 49), (4, 0), (5, 49), (10, 0), (23, 59)]:
            self.assertTrue(runner.off_peak(utc(hour, minute)))
        self.assertTrue(runner.off_peak(utc(7, day=26)))
        self.assertTrue(runner.off_peak(utc(1, day=27)))

    def test_off_peak_rates_and_rounding(self):
        usage = dict(input_tokens=10000, input_tokens_details=dict(cached_tokens=5000),
                     output_tokens=1000)
        self.assertEqual(runner.price("flash", usage), 1365)
        self.assertEqual(runner.price("pro", usage), 5390)
        self.assertEqual(runner.price("flash", dict(input_tokens=1, output_tokens=0)), 1)
        with self.assertRaises(ValueError):
            runner.price("flash", dict(input_tokens=1, output_tokens=9000))

    def test_only_flash_fixture_writers_get_extra_room_within_reserve(self):
        for model in runner.MODELS:
            for phase in (None, "helper", "tester", "helper-brief"):
                limit = 16384 if (model, phase) == ("flash", "helper") else 8192
                self.assertEqual(runner.output_limit(model, phase), limit)
                usage = dict(input_tokens=1_100_000, output_tokens=limit)
                cost = runner.price(model, usage, phase=phase)
                self.assertLessEqual(cost, runner.MODELS[model][-2])
                with self.assertRaises(ValueError):
                    runner.price(model, dict(usage, output_tokens=limit + 1), phase=phase)

    def test_no_usage_keeps_hold_and_limits_survive_reopen(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "usage.sqlite"
            db = runner.ledger(path)
            def book(job, limit=runner.PILOT):
                return runner.reserve_call(db, job, "pro", limit, utc(12))
            book("a")
            with self.assertRaises(ValueError):
                book("a")
            book("b")
            db.close()
            db = runner.ledger(path)
            self.assertEqual(runner.total(db), 1540000)
            book("third")
            with self.assertRaises(ValueError):
                book("fourth")
            for i in range(8):
                book(str(i), runner.LIMIT)
            with self.assertRaises(ValueError):
                book("over", 100000000)
            db.close()

    def test_peak_flash_reservations(self):
        usage = dict(input_tokens=10000, input_tokens_details=dict(cached_tokens=5000),
                     output_tokens=1000)
        self.assertEqual(runner.price("flash", usage, peak=True), 2730)
        self.assertEqual(runner.price("flash", dict(input_tokens=1, output_tokens=0), peak=True), 1)
        worst = dict(input_tokens=runner.PEAK_PROMPT_BYTES + 16000, output_tokens=8192)
        self.assertLessEqual(runner.price("flash", worst, peak=True), 180000)
        db = runner.ledger(":memory:")
        self.addCleanup(db.close)
        def book(name, prompt="fiction", model="flash", limit=runner.PILOT):
            runner.reserve_call(db, name, model, limit, utc(2), crew2_prompt=prompt)
        for args in [("big", "é" * 270001), ("pro", "fiction", "pro"),
                     ("limit", "fiction", "flash", runner.LIMIT)]:
            with self.assertRaises(ValueError):
                book(*args)
        book("first")
        with self.assertRaises(ValueError):
            book("first")
        for i in range(15):
            book(str(i))
        with self.assertRaises(ValueError):
            book("over")
        self.assertEqual(runner.total(db), 2880000)

    def test_recheck_on_every_dispatch(self):
        db = runner.ledger(":memory:")
        with self.assertRaises(ValueError):
            runner.reserve_call(db, "job", "flash", runner.PILOT, utc(2))
        self.assertEqual(runner.total(db), 0)
        db.close()

    def test_stage_rejects_private_and_generated_files(self):
        with tempfile.TemporaryDirectory() as folder:
            for path in [".git/config", ".round5/codex/usage.sqlite", "gradle.properties"]:
                with self.assertRaises((ValueError, FileNotFoundError)):
                    runner.stage(Path(folder), [path])

    def test_pilot_ground_truth(self):
        data = json.loads((runner.ROOT / "docs/round-5/b041-runs.json").read_text())
        groups = [sorted(case["warm"]) for case in data]
        self.assertEqual([len(g) for g in groups], [30] * 8)
        self.assertEqual([g[math.ceil(.95 * len(g)) - 1] for g in groups],
                         [233, 335, 347, 366, 258, 311, 263, 257])
        self.assertEqual(sum(t > 200 for g in groups for t in g), 59)


if __name__ == "__main__":
    unittest.main()
