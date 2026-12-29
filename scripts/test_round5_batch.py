"""Offline tests use real git checks, a temporary ledger and fictional worker output."""
import json
import subprocess
import tempfile
import threading
import unittest
from pathlib import Path
from unittest.mock import patch

import round5_batch as batch


class BatchTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.work = Path(temp.name)
        self.path = self.work / "plan.json"
        self.enterContext(patch.object(batch.launcher, "WORK", self.work))
        self.window = self.enterContext(patch.object(batch.launcher, "off_peak", return_value=True))
        self.worker = self.enterContext(patch.object(batch.launcher, "run"))
        root = self.work / "fiction"
        (root / "scripts").mkdir(parents=True)
        self.enterContext(patch.object(batch.launcher, "ROOT", root))
        (root / "scripts/example.py").write_bytes(b"example = True\n")
        for args in (["init", "-q", "-b", "work/round-5-integration"],
                     ["add", "scripts/example.py"], ["commit", "-qm", "fictional input"]):
            subprocess.run(["git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                            "-c", "commit.gpgsign=false", "-c", "core.autocrlf=false", *args], cwd=root, check=True)
        self.base = batch.git("rev-parse", "HEAD")
        self.jobs = [dict(id=f"b05-{k}", kind="test", files=["scripts/example.py"],
                          write=[f"scripts/test_fiction_{k}.py"], task="Fictional", verify="offline")
                     for k in ("a", "b")]
        self.ledger = self.work / "usage.sqlite"
        batch.launcher.ledger(self.ledger).close()

    def dispatch(self, send=True):
        self.path.write_text(json.dumps(dict(base=self.base, jobs=self.jobs)), encoding="utf8")
        batch.run(self.path, send=send)

    def fake(self, args, ledger, limit):
        self.assertEqual((args.model, args.edit, ledger, limit), ("flash", False, self.ledger, batch.launcher.PILOT))
        self.assertEqual(args.patch_job["id"], args.job)
        folder = self.work / args.job
        folder.mkdir()
        path = f"scripts/test_fiction_{args.job[-1]}.py"
        (folder / "changes.patch").write_bytes(
            f"diff --git a/{path} b/{path}\nnew file mode 100644\n--- /dev/null\n+++ b/{path}\n@@ -0,0 +1 @@\n+assert True\n".encode())

    def test_parallel_checks_without_applying(self):
        barrier = threading.Barrier(2, timeout=10)
        def worker(*args):
            barrier.wait()
            self.fake(*args)
        self.worker.side_effect = worker
        self.dispatch()
        self.assertEqual(self.worker.call_count, 2)
        for job in self.jobs:
            self.assertFalse((batch.launcher.ROOT / job["write"][0]).exists())
        with self.assertRaisesRegex(ValueError, "Already dispatched"):
            self.dispatch()
        self.assertEqual(self.worker.call_count, 2)

    def test_offline_and_no_partial_dispatch(self):
        self.dispatch(False)
        self.window.return_value = False
        with self.assertRaisesRegex(ValueError, "Off-peak"):
            self.dispatch()
        self.window.return_value = True
        self.jobs[1]["kind"] = "fix"
        with self.assertRaisesRegex(ValueError, "independent"):
            self.dispatch()
        self.jobs[1]["kind"] = "test"
        self.jobs[1]["write"] = self.jobs[0]["write"]
        with self.assertRaisesRegex(ValueError, "Overlapping"):
            self.dispatch()
        self.worker.assert_not_called()

    def test_blocked_job_preserves_sibling_and_does_not_retry(self):
        def worker(args, *rest):
            if args.job == "b05-b":
                raise SystemExit("timeout")
            self.fake(args, *rest)
        self.worker.side_effect = worker
        with self.assertRaisesRegex(ValueError, "Stop and diagnose"):
            self.dispatch()
        self.assertTrue((self.work / "b05-a/changes.patch").is_file())
        self.assertEqual(self.worker.call_count, 2)

    def test_unassigned_output_stops(self):
        self.jobs = self.jobs[:1]
        self.jobs[0]["write"] = ["scripts/test_fiction_other.py"]
        self.worker.side_effect = self.fake
        with self.assertRaisesRegex(ValueError, "Stop and diagnose"):
            self.dispatch()
        self.assertEqual(self.worker.call_count, 1)

    def test_local_changes_block_before_spending(self):
        (batch.launcher.ROOT / "scripts/example.py").write_bytes(b"changed = True\n")
        with self.assertRaisesRegex(ValueError, "unchanged"):
            self.dispatch()
        self.worker.assert_not_called()

    def test_audit_and_parallel_boundaries(self):
        a, b = self.jobs
        audit = dict(b, kind="audit", write=[])
        for jobs, reason in [
            ([dict(a, kind="audit")], "empty write"),
            ([dict(audit, id=a["id"]), audit], "one read-only"),
            ([dict(a, corrects="b05-old"), b], "alone"),
            ([dict(a, profile="split")], "split"),
            ([dict(a, kind="fix", reproduced="failure", write=a["files"]), audit], "depends"),
        ]:
            self.jobs = jobs
            with self.assertRaisesRegex(ValueError, reason):
                self.dispatch()
        self.worker.assert_not_called()


if __name__ == "__main__":
    unittest.main()
