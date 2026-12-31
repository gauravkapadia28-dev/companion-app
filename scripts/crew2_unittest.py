"""Run a reviewed fictional suite in a fresh isolated Python process."""
import sys
import unittest
from pathlib import Path


def offline(event, args):
    # Catch accidental live calls. This is not a sandbox for untrusted code.
    if event.startswith(("socket.", "subprocess.", "os.exec", "os.spawn")) or event in (
            "os.system", "os.startfile", "os.posix_spawn", "ctypes.dlopen"):
        raise RuntimeError("Offline controls must use fictional dependencies")


def main(names):
    sys.addaudithook(offline)
    sys.path.append(str(Path.cwd()))
    suite = unittest.TestSuite()
    for name in names:
        tests = unittest.defaultTestLoader.loadTestsFromName(name)
        if not tests.countTestCases():
            sys.exit(f"No offline controls discovered in {name}")
        suite.addTests(tests)
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    if not result.wasSuccessful() or result.skipped or result.expectedFailures or not result.testsRun:
        sys.exit("Offline controls failed or did not run")


if __name__ == "__main__":
    main(sys.argv[1:])
