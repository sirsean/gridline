"""Device recovery must follow the same TV and Android user across LAN changes."""

import hashlib
import json
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from tv_device import home_snapshot, identify


class IdentityTests(unittest.TestCase):
    def setUp(self):
        self.props = {
            "get-current-user": "0",
            "ro.product.manufacturer": "Amazon",
            "ro.product.model": "TestTV",
            "ro.serialno": "",
            "ro.boot.serialno": "SERIAL",
        }

    def shell(self, command, name):
        return self.props[name]

    def test_preserves_preexisting_recovery_path_and_user_scope(self):
        first = identify(self.shell, fire=True)
        self.assertEqual(first.identity, hashlib.sha256(b"Amazon|SERIAL|0").hexdigest()[:20])
        self.props["get-current-user"] = "10"
        self.assertNotEqual(first.identity, identify(self.shell, fire=True).identity)

    def test_no_identity_without_stable_serial(self):
        self.props["ro.boot.serialno"] = ""
        with self.assertRaisesRegex(RuntimeError, "Cannot identify"):
            identify(self.shell, fire=True)

    def test_fire_tv_helper_rejects_other_manufacturers(self):
        self.props["ro.product.manufacturer"] = "TCL"
        with self.assertRaisesRegex(RuntimeError, "requires an Amazon"):
            identify(self.shell, fire=True)


class SnapshotTests(unittest.TestCase):
    def test_explicit_probe_distinguishes_recorded_and_published_usage(self):
        state = {"recorded": {"other": 1}, "tiles": [{"count": 80, "level": 50}]}

        def shell(*args):
            self.assertEqual(args, ("dumpsys", "activity", "launcher", "gridline-test"))
            return "ACTIVITY launcher\n    GRIDLINE_HOME_SNAPSHOT " + json.dumps(state)

        self.assertEqual(home_snapshot(shell, "launcher"), state)
        state["tiles"][0]["level"] = 0
        with self.assertRaisesRegex(AssertionError, "appearance"):
            home_snapshot(shell, "launcher")

    def test_missing_or_duplicate_snapshot_cannot_be_used_for_reset(self):
        for output in ["ACTIVITY launcher", "GRIDLINE_HOME_SNAPSHOT {}\n" * 2]:
            with self.assertRaisesRegex(AssertionError, "exactly one"):
                home_snapshot(lambda *args: output, "launcher")
