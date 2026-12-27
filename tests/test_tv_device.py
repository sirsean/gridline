"""Device recovery must follow the same TV and Android user across LAN changes."""

import hashlib
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from tv_device import identify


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
