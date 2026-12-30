"""Offline Crew 2 transition checks against a private fictional git checkout."""
import sqlite3
import threading
from contextlib import closing
from unittest.mock import patch

import crew2
import test_round5_batch as fixtures
import unittest


class Workflow(unittest.TestCase):
    def setUp(self):
        fixtures.BatchTest.setUp(self)
        self.enterContext(patch.object(crew2, "ROOT", crew2.launcher.ROOT))
        self.crew = crew2.Crew(self.enterContext(closing(sqlite3.connect(":memory:"))))
        self.jobs = [dict(j, _base=self.base, journey=route)
                     for j, route in zip(self.jobs, ("creation", "saved editing"), strict=True)]
        self.worker.side_effect = lambda *args: fixtures.BatchTest.fake(self, *args)
        fixtures.BatchTest.dispatch(self, False)

    def test_routine_grouping_and_exceptions(self):
        a, b = self.jobs
        with self.assertRaisesRegex(ValueError, "Combine"):
            self.crew.dispatch(self.path, [a, dict(b, journey=" Creation ")], True)
        with self.assertRaisesRegex(ValueError, "Group jobs"):
            crew2.check_scope([dict(a, journey="")])
        with self.assertRaisesRegex(ValueError, "named risk"):
            crew2.check_scope([dict(a, risk="privacy")])
        with self.assertRaisesRegex(ValueError, "audits"):
            crew2.check_scope([dict(a, kind="audit")])
        crew2.check_scope([a, dict(b, journey="creation", risk="persistence",
                                   reason="Different write path on restart")])
        self.worker.assert_not_called()

    def test_rejected_correction_stops_without_takeover(self):
        job = dict(self.jobs[0], corrects="b05-original")
        self.crew.record(job, "rejected")
        self.assertEqual(self.crew.draft(job["id"]), crew2.OWNER_REQUIRED)
        self.worker.assert_not_called()

    def test_checkpoint_and_compact_output(self):
        from types import SimpleNamespace
        self.enterContext(patch.object(crew2, "HOME", crew2.ROOT))
        path = crew2.ROOT / "docs/round-5/handoff.md"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("**Owner pause**\nCrew execution active")
        args = SimpleNamespace(action="send", target=str(self.path))
        with self.assertRaisesRegex(ValueError, "Paused"):
            crew2.compact(self.crew, args)
        self.worker.assert_not_called()
        path.write_text("Crew execution active")
        result = crew2.compact(self.crew, args)
        self.assertEqual(result.count(" review "), 2)
        self.assertLessEqual(len(result), 300)
        name = self.jobs[0]["id"]
        self.crew.advance(name, "reject", "Expected two rows, received one")
        self.crew.draft(name)
        plan = crew2.json.loads((crew2.ROOT / (name + ".draft.json")).read_text())
        self.assertEqual(plan["jobs"][0]["corrects"], name)
        self.assertEqual(plan["jobs"][0]["write"], self.jobs[0]["write"])

    def test_integrate_validates_both_before_one_check(self):
        self.crew.dispatch(self.path, self.jobs, True)
        a, b = [(j["id"], self.crew.latest(j["id"])[2][:12]) for j in self.jobs]
        with self.assertRaises(ValueError):
            self.crew.integrate([a, (b[0], "invalid")], "Reviewed")
        self.assertEqual(self.crew.latest(a[0])[0], "review")
        with patch.object(crew2, "check_code", return_value="OK") as check:
            self.crew.integrate([a, b], "Reviewed")
            check.assert_called_once()
        for name, _ in [a,b]:
            self.assertEqual(self.crew.latest(name)[0], "checked")

    def test_review_check_and_commit_gates(self):
        self.crew.dispatch(self.path, self.jobs, True)
        name = self.jobs[0]["id"]
        step = self.crew.advance
        stamp = self.crew.latest(name)[2]
        with self.assertRaises(ValueError):
            step(name, "finish")
        with self.assertRaises(ValueError):
            step(name, "apply", "reviewed", "wrong")
        step(name, "apply", "Reviewed test", stamp)
        with self.assertRaises(ValueError):
            step(name, "finish", "Missing verification")
        step(name, "check")
        step(name, "check")
        note = "Fictional acceptance result in offline test"
        with self.assertRaises(ValueError):
            step(name, "finish", note)
        git = crew2.batch.git
        git("add", self.jobs[0]["write"][0])
        git("-c","user.name=Test","-c","user.email=test@example.invalid","-c","commit.gpgsign=false","commit","-qm","fiction")
        step(name, "finish", note)
        self.assertEqual(self.crew.latest(name)[0], "complete")
        self.assertEqual(self.crew.latest(self.jobs[1]["id"])[0], "review")

    def test_shared_check_requires_both_snapshots_and_one_runner(self):
        self.crew.dispatch(self.path, self.jobs, True)
        names = [j["id"] for j in self.jobs]
        for name in names:
            self.crew.advance(name, "apply", "Reviewed fixture", self.crew.latest(name)[2])
        with patch.object(crew2, "check_code", wraps=crew2.check_code) as runner:
            self.crew.check_together(*names)
            runner.assert_called_once()
            self.assertEqual(runner.call_args.args[0]["write"], [j["write"][0] for j in self.jobs])
        self.assertEqual([self.crew.latest(n)[0] for n in names], ["checked", "checked"])

    def test_shared_check_rejects_drift_before_recording_either_job(self):
        self.crew.dispatch(self.path, self.jobs, True)
        names = [j["id"] for j in self.jobs]
        for name in names:
            self.crew.advance(name, "apply", "Reviewed fixture", self.crew.latest(name)[2])
        def drift(job):
            (crew2.ROOT / job["write"][-1]).write_text("changed")
        with patch.object(crew2, "check_code", side_effect=drift):
            with self.assertRaisesRegex(ValueError, "Inputs changed"):
                self.crew.check_together(*names)
        self.assertEqual([self.crew.latest(n)[0] for n in names], ["applied", "applied"])

    def test_tampering(self):
        self.crew.dispatch(self.path, self.jobs, True)
        job = self.jobs[0]
        stamp = self.crew.latest(job["id"])[2]
        crew2.proposal(job).write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "Patch changed"):
            self.crew.advance(job["id"], "apply", "Reviewed", stamp)

    def test_no_send_on_budget_or_window_block(self):
        self.window.return_value = False
        with self.assertRaises(ValueError):
            self.crew.dispatch(self.path, self.jobs, True)
        self.assertIsNone(self.crew.latest(self.jobs[0]["id"]))
        self.worker.assert_not_called()

    def test_parallel_test_repair_and_audit_with_serial_review(self):
        self.jobs[1].update(kind="fix", reproduced="Fictional failure", profile="split",
                            write=["scripts/fiction.py", "scripts/test_fiction_b.py"])
        self.jobs.append(dict(self.jobs[0], id="b05-audit", kind="audit", write=[],
                              risk="privacy", reason="Check excluded fictional data"))
        fixtures.BatchTest.dispatch(self, False)
        barrier = threading.Barrier(3, timeout=10)

        def worker(args, *rest):
            barrier.wait()
            folder = self.work / args.job
            if args.patch_job["kind"] == "audit":
                folder.mkdir()
                (folder / "report.md").write_text("Fictional finding")
                (folder / "changes.patch").write_bytes(b"")
            else:
                fixtures.BatchTest.fake(self, args, *rest)
                if args.patch_job["kind"] == "fix":
                    with (folder / "changes.patch").open("ab") as out:
                        out.write(b"diff --git a/scripts/fiction.py b/scripts/fiction.py\nnew file mode 100644\n"
                                  b"--- /dev/null\n+++ b/scripts/fiction.py\n@@ -0,0 +1 @@\n+example = True\n")
        self.worker.side_effect = worker
        self.crew.dispatch(self.path, self.jobs, True)
        for job in self.jobs:
            self.assertEqual(self.crew.latest(job["id"])[0], "review")
        name = "b05-audit"
        stamp = self.crew.latest(name)[2][:12]
        note = "Checked fictional control in local evidence"
        with self.assertRaisesRegex(ValueError, "Read-only"):
            self.crew.advance(name, "apply", note, stamp)
        with self.assertRaisesRegex(ValueError, "hash"):
            self.crew.advance(name, "finish", note, "wrong")
        report = crew2.proposal(self.jobs[-1])
        report.write_text("changed")
        with self.assertRaisesRegex(ValueError, "changed"):
            self.crew.advance(name, "finish", note, stamp)
        report.write_text("Fictional finding")
        self.crew.advance(name, "finish", note, stamp)
        self.assertEqual(self.crew.latest(name)[0], "complete")
        self.assertFalse((crew2.ROOT / "scripts/fiction.py").exists())
        self.assertEqual(self.worker.call_count, 3)
