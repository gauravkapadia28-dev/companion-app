"""Offline checks for the B04/B05 device runner. No device or network."""

import json
import sqlite3
import unittest
from unittest.mock import Mock
import xml.etree.ElementTree as ET

import b05_verify as v

SCREEN = ET.fromstring(
    '<hierarchy><node class="android.view.View" text="" content-desc="Skip connection and start creating"'
    ' bounds="[10,20][30,60]"><node class="android.widget.EditText" text="Grew_up_by_the_sea" content-desc=""'
    ' bounds="[0,100][200,160]"/></node></hierarchy>')


class Runner(unittest.TestCase):
    def test_reply_later_checks_both_destinations_and_draft_on_each_return(self):
        draft = "see_you_at_nine"
        titles = ("Routine and hours", "How they text")
        for fault in (None, "swapped", "lost draft"):
            with self.subTest(fault=fault):
                ui = Mock(spec=v.Journey)
                visible = {"Help", draft}
                opened = []

                def tap(label):
                    self.assertIn(label, visible)
                    visible.clear()
                    if label == "Help":
                        visible.add("Make them reply later")
                    elif label == "Make them reply later":
                        visible.update("Open " + title for title in titles)
                    else:
                        title = label.removeprefix("Open ")
                        opened.append(title)
                        visible.add(titles[1 - titles.index(title)] if fault == "swapped" else title)

                def back():
                    visible.clear()
                    visible.add("Help")
                    if fault != "lost draft":
                        visible.add(draft)

                ui.tap.side_effect = tap
                ui.back.side_effect = back
                ui.wait.side_effect = lambda label: self.assertIn(label, visible)
                if fault:
                    with self.assertRaises(AssertionError):
                        v.reply_later_routes(ui, draft)
                else:
                    v.reply_later_routes(ui, draft)
                    self.assertEqual(opened, list(titles))
                    self.assertEqual(ui.back.call_count, 2)

    def test_finds_by_text_or_spoken_label(self):
        self.assertEqual(v.centre(v.find(SCREEN, v.SKIP)), (20, 40))
        self.assertIsNotNone(v.find(SCREEN, v.BIO))
        self.assertIsNone(v.find(SCREEN, "Grew_up"))
        self.assertIsNotNone(v.find(SCREEN, "Grew_up", exact=False))

    def test_finds_text_boxes(self):
        self.assertEqual(len(v.fields(SCREEN)), 1)

    def test_steps_are_named_and_distinct(self):
        names = [name for case in v.cases(None) for name, _ in case]
        self.assertEqual(len(names), len(set(names)))
        self.assertEqual(names[0], "skip_then_back_leaves_no_work")

    def test_success_requires_core_and_every_current_step(self):
        steps = [{"step": name, "passed": True} for case in v.cases(None) for name, _ in case]
        report = dict(core_tests_passed=True, apk_sha256="abc", android_api="37", steps=steps, not_run=[])
        self.assertTrue(v.verification_passed(report))
        for override in [dict(core_tests_passed=False), dict(steps=[]), dict(steps=steps[:-1]),
                         dict(build_error="install failed"), dict(not_run=["missed"])]:
            with self.subTest(override=override):
                self.assertFalse(v.verification_passed({**report, **override}))
        steps[-1]["passed"] = False
        self.assertFalse(v.verification_passed(report))

    def snapshot(self, *, greeting=False, draft=False, **changes):
        db = sqlite3.connect(":memory:")
        try:
            db.executescript("CREATE TABLE kv(key TEXT, value TEXT); CREATE TABLE messages(text TEXT);")
            card = dict(name="Mina", relationship="", **changes)
            db.execute("INSERT INTO kv VALUES ('character', ?)", (json.dumps(card),))
            if greeting:
                db.execute("INSERT INTO messages VALUES ('Hi')")
            if draft:
                db.execute("INSERT INTO kv VALUES ('firstrun.state', '{}')")
            db.commit()
            return db.serialize()
        finally:
            db.close()

    def test_name_only_is_separate_from_resumed_bio(self):
        v.check_activation(self.snapshot(), "")
        v.check_activation(self.snapshot(biography=v.BIO), v.BIO)
        with self.assertRaisesRegex(RuntimeError, "Bio"):
            v.check_activation(self.snapshot(biography=v.BIO), "")

    def test_rejects_greeting_draft_and_assumed_bond(self):
        for issue in [dict(greeting=True), dict(draft=True), dict(relationshipKind="close friend")]:
            with self.subTest(issue=issue), self.assertRaises(RuntimeError):
                v.check_activation(self.snapshot(**issue), "")


if __name__ == "__main__":
    unittest.main()
