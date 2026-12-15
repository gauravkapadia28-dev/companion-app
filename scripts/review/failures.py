#!/usr/bin/env python3
"""Prints failing tests (name, message, first frames in our code) from core's JUnit XML, for the fix loop."""
import glob, re, xml.etree.ElementTree as ET
for f in glob.glob("core/build/test-results/test/*.xml"):
    for tc in ET.parse(f).getroot().iter("testcase"):
        for fl in tc.findall("failure"):
            frames = [l.strip() for l in (fl.text or "").splitlines() if "com.companionapp" in l][:4]
            print(f"FAILED {tc.get('classname').split('.')[-1]}.{tc.get('name')}: {fl.get('message','')[:400]}")
            for fr in frames: print("   ", fr)
