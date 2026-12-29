"""Offline Crew 2 transition checks against a private fictional git checkout."""
import sqlite3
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
        self.jobs = [dict(j, _base=self.base) for j in self.jobs]
        self.worker.side_effect = lambda *args: fixtures.BatchTest.fake(self, *args)
        fixtures.BatchTest.dispatch(self, False)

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
