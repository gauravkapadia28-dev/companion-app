"""No provider access. Exercise Crew's real parsing against fictional replies."""
import json
from pathlib import Path
import tempfile
import threading
import unittest
from unittest.mock import patch

import round5_crew as adapter


class CrewTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        for key, value in [("WORK", self.root), ("off_peak", lambda now: True)]:
            self.enterContext(patch.object(adapter.launcher, key, value))
        self.run_job = self.enterContext(patch.object(adapter.launcher, "run"))
        self.enterContext(patch.object(adapter.crew, "api", side_effect=AssertionError("direct API")))

    def test_closed_window(self):
        with patch.object(adapter.launcher, "off_peak", return_value=False):
            with self.assertRaises(adapter.crew.Stop):
                adapter.dispatch("b05-test")
        self.run_job.assert_not_called()
        self.assertFalse(list(self.root.iterdir()))

    def test_review_has_same_job_and_sees_fixture(self):
        (self.root / "usage.sqlite").touch()
        self.run_job.side_effect = [
            "=== FILE: fixture.md ===\nCheck newer Amber\n=== PROOF ===\nProposed only",
            '{"verdict":"fail","quote":"Check newer Amber","why":"Missing control"}']
        adapter.dispatch("b05-test")
        self.assertEqual(self.run_job.call_count, 2)
        for call, phase in zip(self.run_job.call_args_list, ["helper", "tester"]):
            args, path, limit = call.args
            self.assertEqual("copied verbatim from fixture.md" in args.task, phase == "tester")
            self.assertEqual((args.job, args.model, args.files, args.edit), ("b05-test", "flash", [], False))
            self.assertEqual((path, limit, call.kwargs["phase"]),
                             (self.root / "usage.sqlite", adapter.launcher.PILOT, phase))
        self.assertIn("Check newer Amber", args.task)
        state = json.loads((self.root / "b05-test/state.json").read_text(encoding="utf8"))
        self.assertEqual(state["review"]["verdict"], "fail")
        with self.assertRaises(FileExistsError):
            adapter.dispatch("b05-test")

    def test_no_arbitrary_output_or_review(self):
        (self.root / "usage.sqlite").touch()
        self.run_job.return_value = "=== FILE: ../other.md ===\nwrong"
        with self.assertRaises(adapter.crew.Stop):
            adapter.dispatch("b05-test")
        self.assertFalse((self.root / "other.md").exists())
        self.run_job.assert_called_once()

    def test_pass_needs_evidence_in_fixture(self):
        (self.root / "usage.sqlite").touch()
        self.run_job.side_effect = [
            "=== FILE: fixture.md ===\nCheck Amber\n=== PROOF ===\nProposed only",
            '{"verdict":"pass","quote":"Proposed only","why":"ok"}']
        with self.assertRaisesRegex(adapter.crew.Stop, "without evidence"):
            adapter.dispatch("b05-test")

    def test_parallel_helpers_isolate_work_and_share_one_reviewer(self):
        (self.root / "usage.sqlite").touch()
        both = threading.Barrier(2, timeout=5)

        def reply(args, path, limit, *, phase):
            self.assertEqual(path, self.root / "usage.sqlite")
            self.assertEqual(limit, adapter.launcher.PILOT)
            if phase == "helper":
                both.wait()
                return f"=== FILE: fixture.md ===\n{args.job}\n=== PROOF ===\nproposed"
            self.assertTrue(adapter.REVIEW.locked())
            self.assertIn(args.job, args.task)
            return json.dumps(dict(verdict="pass", quote=args.job, why="fictional"))

        self.run_job.side_effect = reply
        adapter.dispatch_fields("demo")
        for case in ("rename", "remove"):
            name = f"b05-{case}-demo"
            self.assertEqual((self.root / name / "fixture.md").read_text().strip(), name)
        with self.assertRaises(adapter.crew.Stop):
            adapter.dispatch_fields("demo")
        self.assertEqual(self.run_job.call_count, 4)

    def test_one_failure_keeps_the_other_result_without_retry(self):
        (self.root / "usage.sqlite").touch()

        def reply(args, path, limit, *, phase):
            if "rename" in args.job:
                raise SystemExit("output limit")
            if phase == "helper":
                return "=== FILE: fixture.md ===\nKeep child\n=== PROOF ===\nproposed"
            return '{"verdict":"pass","quote":"Keep child","why":"control"}'

        self.run_job.side_effect = reply
        with self.assertRaisesRegex(adapter.crew.Stop, "b05-rename-demo"):
            adapter.dispatch_fields("demo")
        self.assertTrue((self.root / "b05-remove-demo/fixture.md").exists())
        self.assertEqual(self.run_job.call_count, 3)


if __name__ == "__main__":
    unittest.main()
