"""Offline checks. Run python -X utf8 scripts/test_round5_consult.py."""
import contextlib
import io
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import round5_consult as sol


class ConsultantTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.work = Path(tmp.name)
        for guard in (patch.object(sol.flash, "WORK", self.work),
                      patch.dict(os.environ, {"OPENROUTER_API_KEY": "fake"}),
                      contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO())):
            guard.__enter__()
            self.addCleanup(guard.__exit__, None, None, None)
        call = patch.object(sol, "send_request")
        self.request = call.start()
        self.addCleanup(call.stop)
        self.request.return_value = dict(model=sol.MODEL, usage=dict(cost=.001, prompt_tokens=20,
            completion_tokens=10), choices=[dict(finish_reason="stop", message=dict(content="Advice"))])

    def send(self, name="case", text="fixture", digest=None):
        (self.work / (name + ".txt")).write_text(text, encoding="utf-8")
        sol.consult(name, digest or sol.digest_of(text))

    def test_invalid(self):
        for text in ("password=example", "x" * 6001, " "):
            self.assertRaises(SystemExit, self.send, text=text)
        self.assertRaises(SystemExit, self.send, digest="changed")
        self.assertRaises(SystemExit, sol.load_text, "../unsafe")
        self.request.assert_not_called()

    def test_duplicate(self):
        self.send()
        self.assertRaises(SystemExit, self.send, "other")
        self.assertRaises(SystemExit, self.send, "case", "changed")
        self.request.assert_called_once()

    def test_allowance(self):
        for i in range(10):
            self.send(str(i), str(i))
        self.assertRaises(SystemExit, self.send)
        self.assertEqual(10, self.request.call_count)

    def test_ambiguous(self):
        self.request.side_effect = TimeoutError()
        self.assertRaises(TimeoutError, self.send)
        self.assertRaises(SystemExit, self.send, "different", "question")
        self.request.assert_called_once()

    def test_truncated(self):
        self.request.return_value["choices"][0]["finish_reason"] = "length"
        self.assertRaises(SystemExit, self.send)
        self.assertFalse((self.work / "case.sol.md").exists())

    def test_cost(self):
        self.request.return_value["usage"]["cost"] = .031
        self.assertRaises(SystemExit, self.send)


if __name__ == "__main__":
    unittest.main()
