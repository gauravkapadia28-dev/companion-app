"""Offline checks for the B04/B05 device runner. No device or network."""

import unittest
import xml.etree.ElementTree as ET

import b05_verify as v

SCREEN = ET.fromstring(
    '<hierarchy><node class="android.view.View" text="" content-desc="Skip connection and start creating"'
    ' bounds="[10,20][30,60]"><node class="android.widget.EditText" text="Grew_up_by_the_sea" content-desc=""'
    ' bounds="[0,100][200,160]"/></node></hierarchy>')


class Runner(unittest.TestCase):
    def test_finds_by_text_or_spoken_label(self):
        self.assertEqual(v.centre(v.find(SCREEN, v.SKIP)), (20, 40))
        self.assertIsNotNone(v.find(SCREEN, v.BIO))
        self.assertIsNone(v.find(SCREEN, "Grew_up"))
        self.assertIsNotNone(v.find(SCREEN, "Grew_up", exact=False))

    def test_finds_text_boxes(self):
        self.assertEqual(len(v.fields(SCREEN)), 1)

    def test_steps_are_named_and_distinct(self):
        names = [name for name, _ in v.walk(None)]
        self.assertEqual(len(names), len(set(names)))
        self.assertEqual(names[0], "skip_then_back_leaves_no_work")


if __name__ == "__main__":
    unittest.main()
