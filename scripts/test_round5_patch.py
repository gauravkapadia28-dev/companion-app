"""No provider traffic. Exercise the patch path with fictional input and replies."""
import argparse
from contextlib import closing
import http.client
import io
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import round5_codex as runner
import round5_patch as proposal


class PatchTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.src = "scripts/example.py"
        self.dst = "scripts/test_example.py"
        self.file = self.root / self.src
        self.file.parent.mkdir()
        self.original = b"x = 1\r\n# excluded\r\ny = 2\r\n"
        self.file.write_bytes(self.original)
        self.job = dict(files=[self.src], write=[self.src, self.dst], task="fiction",
                        lines={self.src: [[1, 1], [3, 3]]})
        self.prompt, self.sources = proposal.prepare(self.root, self.job)
        self.edits = [dict(path=self.dst, first=0, last=0, text="assert True"),
                      dict(path=self.src, first=1, last=1, text="# new\nx = 3"),
                      dict(path=self.src, first=3, last=3, text="y = 4")]

    def answer(self):
        return json.dumps(dict(report="fictional", edits=self.edits))

    def test_interface_preflight_never_widens_reviewed_lines(self):
        self.job["requires"] = {self.src: ["x = 1", "excluded"]}
        with self.assertRaisesRegex(ValueError, "Required interface missing"):
            proposal.prepare(self.root, self.job)
        self.job["requires"][self.src] = ["x = 1", "y = 2"]
        prompt, _ = proposal.prepare(self.root, self.job)
        self.assertNotIn("excluded", prompt)

    def test_context_request_is_distinct_from_partial_output(self):
        for extra in ({}, {"needs": ["picker semantics"]}):
            reply = json.dumps(dict(report="picker semantics", edits=[], **extra))
            with self.assertRaisesRegex(proposal.ContextNeeded, "picker semantics"):
                proposal.materialize(self.root, self.job, self.sources, reply)
        self.edits = self.edits[:1]
        with self.assertRaisesRegex(ValueError, "Missing assigned edit"):
            proposal.materialize(self.root, self.job, self.sources, self.answer())
        self.assertFalse((self.root / self.dst).exists())

    def test_syntax_failure_before_any_scratch_write_or_execution(self):
        self.edits[0]["text"] = "def broken("
        with self.assertRaisesRegex(proposal.InvalidProposal, "test_example.py line 1"):
            proposal.materialize(self.root, self.job, self.sources, self.answer())
        self.assertEqual(self.file.read_bytes(), self.original)
        self.assertFalse((self.root / self.dst).exists())

    def test_review_citations_cover_only_forwarded_lines(self):
        job = dict(self.job, kind="audit", write=[], proposal={"lines": {"6": "+assert True"}})
        prompt, sources = proposal.prepare(self.root, job)
        finding = dict(path="@proposal", line=6, claim="vacuous", check="mutate", control="restore")
        reply = dict(report="finding", findings=[finding])
        self.assertIn("vacuous", proposal.audit_report(reply, sources))
        self.assertNotIn("excluded", prompt)
        finding["line"] = 5
        with self.assertRaisesRegex(ValueError, "reviewed line"):
            proposal.audit_report(reply, sources)
        job["proposal"]["lines"]["6"] = "+sk-" + "x" * 20
        with self.assertRaisesRegex(ValueError, "secret"):
            proposal.prepare(self.root, job)

    def test_original_coordinates_and_line_endings(self):
        self.assertNotIn("excluded", self.prompt)
        proposal.materialize(self.root, self.job, self.sources, self.answer())
        self.assertEqual(self.file.read_bytes(), b"# new\r\nx = 3\r\n# excluded\r\ny = 4\r\n")
        self.assertEqual((self.root / self.dst).read_bytes(), b"assert True\n")

    def test_refuse_invalid_ranges_before_dispatch(self):
        for ranges in ([], [[0, 1]], [[2, 1]], [[1, 4]], [[True, 1]]):
            with self.assertRaises(ValueError):
                proposal.prepare(self.root, dict(self.job, lines={self.src: ranges}))

    def test_refuse_entire_reply_on_invalid_edits(self):
        for extra in (dict(path="../other.py"), dict(first=2), dict(first=1, last=1),
                      dict(last=4), dict(text="\0"), dict(first=True), dict(text="y = 2")):
            with self.subTest(extra=extra), self.assertRaises(ValueError):
                self.edits[-1] = dict(dict(path=self.src, first=3, last=3, text="new"), **extra)
                proposal.materialize(self.root, self.job, self.sources, self.answer())
        for reply in ("{", "null", '{"edits":[],"report":"missing"}'):
            with self.assertRaises(ValueError):
                proposal.materialize(self.root, self.job, self.sources, reply)
        self.assertEqual(self.file.read_bytes(), self.original)
        self.assertFalse((self.root / self.dst).exists())

    def test_relay_to_scratch_git_diff(self):
        self.run_relay("response.completed")

    def test_incomplete_billed_but_not_materialized(self):
        self.run_relay("response.incomplete")

    def test_missing_usage_keeps_reservation(self):
        self.run_relay("response.completed", missing=True)

    def test_crew2_peak_relay(self):
        self.run_relay("response.completed", peak=True)

    def run_relay(self, kind, missing=False, peak=False):
        work = self.root / "scratch"
        work.mkdir()
        args = argparse.Namespace(job="b05-fiction", model="flash", edit=False, files=[self.src],
                                  task="fiction", patch_job=self.job, crew2=peak)
        usage = dict(input_tokens=100, output_tokens=50)
        event = dict(type=kind, response=dict(usage=None if missing else usage))
        ledger = work / "usage.sqlite"
        real_run = subprocess.run

        def fake_cli(cmd, **kwargs):
            if cmd[0] != "codex":
                return real_run(cmd, **kwargs)
            self.assertIn("read-only", cmd)
            env = kwargs["env"]
            self.assertNotIn("DEEPSEEK_API_KEY", env)
            config = (Path(env["CODEX_HOME"]) / "config.toml").read_text()
            port = int(config.split("127.0.0.1:")[1].split('"')[0])
            body = dict(model="deepseek-flash", stream=True, input="unreviewed",
                        tools=[dict(type="shell")], instructions="unreviewed")
            with closing(http.client.HTTPConnection("127.0.0.1", port, timeout=5)) as conn:
                conn.request("POST", "/responses", json.dumps(body),
                             {"Authorization": "Bearer " + env["LOCAL_RELAY_TOKEN"]})
                response = conn.getresponse()
                self.assertEqual(response.status, 200)
                response.read()
            Path(cmd[cmd.index("-o")+1]).write_text(self.answer(), encoding="utf8")
            return subprocess.CompletedProcess(cmd, 0)

        with patch.object(runner, "ROOT", self.root), patch.object(runner, "WORK", work), \
                patch.object(runner, "off_peak", return_value=not peak), \
                patch.dict(os.environ, DEEPSEEK_API_KEY="fiction"), \
                patch.object(runner.shutil, "which", return_value="codex"), \
                patch.object(subprocess, "run", side_effect=fake_cli), \
                patch.object(runner.urllib.request, "build_opener") as opener:
            send = opener.return_value.open
            send.return_value = io.BytesIO(("data: " + json.dumps(event) + "\n\n").encode())
            if kind == "response.incomplete" or missing:
                reason = "No final usage" if missing else "Incomplete provider"
                with self.assertRaisesRegex(SystemExit, reason):
                    runner.run(args, ledger, runner.PILOT)
            else:
                self.assertEqual(runner.run(args, ledger, runner.PILOT), "fictional")
            send.assert_called_once()
            payload = json.loads(send.call_args.args[0].data)
            self.assertEqual(payload, dict(model="deepseek-flash", input=self.prompt, stream=True,
                                           reasoning=dict(effort="none"), store=False, max_output_tokens=8192))
        with closing(sqlite3.connect(ledger)) as db:
            expected = runner.MODELS["flash"][-2] if missing else runner.price("flash", usage, peak=peak)
            self.assertEqual(runner.total(db), expected)
            self.assertEqual(db.execute("SELECT count(*) FROM calls WHERE usage IS NULL").fetchone()[0],
                             int(missing))
        diff = (work / args.job / "changes.patch").read_bytes()
        if kind == "response.incomplete" or missing:
            self.assertEqual(diff, b"")
        else:
            self.assertIn(b"+assert True", diff)
            self.assertIn(b"+x = 3", diff)
        self.assertEqual(self.file.read_bytes(), self.original)
        self.assertFalse((self.root / self.dst).exists())

    def test_second_request_blocked_before_reservation(self):
        server = argparse.Namespace(args=argparse.Namespace(model="flash", edit=False),
                                    phase=None, patch_sent=False, patch_prompt=self.prompt)
        body = dict(model="deepseek-flash", stream=True)
        runner.provider_body(server, body)
        with self.assertRaisesRegex(ValueError, "Only one"):
            runner.provider_body(server, body)

    def test_audit_requires_visible_evidence_and_control(self):
        job = dict(self.job, kind="audit", write=[])
        prompt, sources = proposal.prepare(self.root, job)
        self.assertIn("Read-only", prompt)
        finding = dict(path=self.src, line=1, claim="Unexpected value", check="Input A", control="Input B")
        def review(**updates):
            reply = json.dumps(dict(report="Static inspection", findings=[dict(finding, **updates)]))
            return proposal.materialize(self.root, job, sources, reply)
        self.assertIn("Input B", review())
        for invalid in (dict(line=2), dict(path=self.dst), dict(control="")):
            with self.assertRaises(ValueError):
                review(**invalid)
        with self.assertRaises(ValueError):
            proposal.materialize(self.root, job, sources, self.answer())
        self.assertFalse((self.root / self.dst).exists())

    def test_split_freezes_sources_and_stops_on_first_failure(self):
        work = self.root / "split"
        work.mkdir()
        job = dict(self.job, profile="split")
        args = argparse.Namespace(job="b05-split", model="flash", edit=False, files=[self.src],
                                  task="fiction", patch_job=job)
        prompts = []
        def respond(args, ledger, limit, phase, prompt, cli, reply, *rest):
            prompts.append(prompt)
            edits = self.edits[1:] if len(prompts) == 1 else self.edits[:1]
            reply.write_text(json.dumps(dict(report="fiction", edits=edits)))
        with patch.object(runner, "ROOT", self.root), patch.object(runner, "WORK", work), \
                patch.object(runner, "off_peak", return_value=True), \
                patch.dict(os.environ, DEEPSEEK_API_KEY="fiction"), \
                patch.object(runner.shutil, "which", return_value="codex"), \
                patch.object(runner, "invoke", side_effect=respond) as invoke:
            runner.run(args, work / "fiction.sqlite", runner.PILOT)
            self.assertEqual(invoke.call_count, 2)
            self.assertNotIn("x = 3", prompts[1])
            self.assertIn("x = 1", prompts[1])
            self.assertIn(b"+assert True", (work / args.job / "changes.patch").read_bytes())
            invoke.reset_mock()
            invoke.side_effect = ValueError("transport failed")
            args.job = "b05-stopped"
            with self.assertRaisesRegex(ValueError, "transport"):
                runner.run(args, work / "fiction.sqlite", runner.PILOT)
            invoke.assert_called_once()


if __name__ == "__main__":
    unittest.main()
