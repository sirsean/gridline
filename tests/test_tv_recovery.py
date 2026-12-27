"""Exercise deployment failure/recovery paths without a real TV or ADB server."""

import contextlib
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import tv


class Device:
    original = tv.GOOGLE_HOME_COMPONENTS[0]

    def __init__(self):
        self.home = self.original
        self.manufacturer = "TCL"
        self.install_result = "Success"
        self.scales = {
            "window_animation_scale": "null",
            "transition_animation_scale": "1.0",
            "animator_duration_scale": "0.75",
        }
        self.commands = []
        self.reject_gridline = False
        self.launch_ok = True
        self.priority_override = False
        self.component_states = {component: 1 for component in tv.GOOGLE_HOME_COMPONENTS}
        self.package_states = {component.split("/")[0]: 0 for component in tv.GOOGLE_HOME_COMPONENTS}
        self.fail_disable = None

    def run(self, command, **kwargs):
        args = command[3:]
        if args[0] == "-s":
            args = args[2:]
        self.commands.append(args)
        answer = ""
        if args[0] == "connect":
            answer = "connected"
        elif args[0] == "get-state":
            answer = "device"
        elif args[0] == "install":
            answer = self.install_result
        elif args[0] == "exec-out":
            answer = b"\x89PNG\r\n\x1a\n"
        elif args[:3] == ["shell", "am", "get-current-user"]:
            answer = "0"
        elif args[:2] == ["shell", "getprop"]:
            answer = {
                "ro.product.model": "85QM7K",
                "ro.product.manufacturer": self.manufacturer,
                "ro.serialno": "TEST-DEVICE",
                "ro.build.display.id": "test-firmware",
                "ro.build.version.release": "14",
            }.get(args[2], "")
        elif args[:4] == ["shell", "cmd", "package", "resolve-activity"]:
            answer = self.home
            if self.priority_override:
                answer = next(
                    (
                        c
                        for c, state in self.component_states.items()
                        if state != 2 and self.package_states[c.split("/")[0]] not in [2, 3]
                    ),
                    self.home,
                )
        elif args[:4] == ["shell", "cmd", "package", "query-activities"]:
            answer = "\n".join(self.component_states) + "\n" + tv.COMPONENT
        elif args[:3] == ["shell", "dumpsys", "package"]:
            package = args[-1]
            enabled = [
                c.split("/")[1]
                for c, state in self.component_states.items()
                if c.startswith(package + "/") and state == 1
            ]
            disabled = [
                c.split("/")[1]
                for c, state in self.component_states.items()
                if c.startswith(package + "/") and state == 2
            ]
            answer = (
                f"    User 0: installed=true enabled={self.package_states[package]}\n      enabledComponents:\n"
                + "".join("        " + c + "\n" for c in enabled)
                + "      disabledComponents:\n"
                + "".join("        " + c + "\n" for c in disabled)
            )
        elif args[:2] == ["shell", "pm"] and args[2] in [
            "disable",
            "disable-user",
            "enable",
            "default-state",
        ]:
            if args[2] == "disable-user" and args[-1] == self.fail_disable:
                raise RuntimeError("Simulated package disable failure")
            target = self.component_states if "/" in args[-1] else self.package_states
            target[args[-1]] = {"disable": 2, "disable-user": 3, "enable": 1, "default-state": 0}[args[2]]
        elif args[:4] == ["shell", "cmd", "package", "set-home-activity"]:
            if self.reject_gridline and args[-1] == tv.COMPONENT:
                answer = "Failure: test firmware rejected Home"
            else:
                self.home = args[-1]
                answer = "Success"
        elif args[:3] == ["shell", "settings", "get"]:
            answer = self.scales[args[-1]]
        elif args[:3] == ["shell", "settings", "put"]:
            self.scales[args[-2]] = args[-1]
        elif args[:3] == ["shell", "settings", "delete"]:
            self.scales[args[-1]] = "null"
        elif args[:3] == ["shell", "am", "start"]:
            answer = "Status: ok\nTotalTime: 37" if self.launch_ok else "Status: timeout"
        elif args[:3] == ["shell", "input", "keyevent"]:
            pass
        else:
            raise AssertionError(f"Unexpected TV command: {args}")
        return subprocess.CompletedProcess(
            command, 0, answer if isinstance(answer, bytes) else answer.encode(), b""
        )


class RecoveryTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.device = Device()
        self.original_scales = self.device.scales.copy()
        self.patchers = [
            patch.object(tv, "ROOT", self.root),
            patch.object(tv, "LOCAL", self.root / ".local"),
            patch.object(tv, "APK", self.root / "gridline.apk"),
            patch.object(tv.subprocess, "run", self.device.run),
        ]
        for patcher in self.patchers:
            patcher.start()
            self.addCleanup(patcher.stop)
        tv.APK.write_bytes(b"example APK")

    def action(self, action):
        with (
            patch.object(sys, "argv", ["tv.py", "--device", "192.0.2.10:5555", action]),
            contextlib.redirect_stdout(io.StringIO()),
        ):
            tv.main()

    def baseline(self):
        return json.loads(next((self.root / ".local").glob("*/baseline.json")).read_text())

    def test_repeated_inspection_preserves_original_home_and_settings(self):
        self.action("inspect")
        self.device.home = "another.launcher/.Home"
        self.device.scales["window_animation_scale"] = "0.5"
        self.action("inspect")
        self.assertEqual(self.baseline()["home"], self.device.original)
        self.assertEqual(self.baseline()["scales"], self.original_scales)

    def test_google_helper_stops_before_install_on_fire_tv(self):
        self.device.manufacturer = "Amazon"
        with self.assertRaisesRegex(RuntimeError, "Fire TV helper"):
            self.action("preview")
        self.assertFalse(any(c[0] == "install" for c in self.device.commands))

    def test_failed_install_cannot_preview_a_previous_version(self):
        self.device.install_result = "Failure"
        with self.assertRaisesRegex(RuntimeError, "Installation was not successful"):
            self.action("preview")
        with self.assertRaisesRegex(RuntimeError, "Preview this exact APK"):
            self.action("activate")

    def test_cannot_activate_without_a_successful_preview(self):
        with self.assertRaisesRegex(RuntimeError, "Preview this exact APK"):
            self.action("activate")
        self.assertEqual(self.device.home, self.device.original)

    def test_preview_activate_optimization_restore_keeps_original_values(self):
        self.action("preview")
        self.assertEqual(self.device.home, self.device.original)
        self.action("activate")
        self.assertEqual(self.device.home, tv.COMPONENT)
        self.action("snappier")
        self.assertEqual(set(self.device.scales.values()), {"0.5"})
        self.action("restore")
        self.assertEqual(self.device.home, self.device.original)
        self.assertEqual(self.device.scales, self.original_scales)
        self.assertFalse(any("disable-user" in c or "uninstall" in c for c in self.device.commands))

    def test_rejected_activation_restores_original_home(self):
        self.action("preview")
        self.device.reject_gridline = True
        with self.assertRaisesRegex(RuntimeError, "not confirmed"):
            self.action("activate")
        self.assertEqual(self.device.home, self.device.original)

    def test_unsuccessful_launch_does_not_authorize_activation(self):
        self.device.launch_ok = False
        with self.assertRaisesRegex(RuntimeError, "launch was not successful"):
            self.action("preview")
        with self.assertRaisesRegex(RuntimeError, "Preview this exact APK"):
            self.action("activate")
        self.assertEqual(self.device.home, self.device.original)

    def test_modified_apk_requires_another_preview(self):
        self.action("preview")
        tv.APK.write_bytes(b"different APK")
        with self.assertRaisesRegex(RuntimeError, "Preview this exact APK"):
            self.action("activate")
        self.assertEqual(self.device.home, self.device.original)

    def test_priority_override_uses_only_launcher_packages_and_restores_exact_states(self):
        self.device.priority_override = True
        self.device.package_states[tv.GOOGLE_HOME_COMPONENTS[1].split("/")[0]] = 1
        before = self.device.package_states.copy()
        self.action("preview")
        self.action("activate")
        self.assertEqual(set(self.device.package_states.values()), {3})
        self.assertEqual(self.device.home, tv.COMPONENT)
        self.action("restore")
        self.assertEqual(self.device.package_states, before)
        self.assertEqual(self.device.home, self.device.original)
        disables = [
            command[-1]
            for command in self.device.commands
            if command[:3] == ["shell", "pm", "disable-user"]
        ]
        self.assertEqual(disables, [c.split("/")[0] for c in tv.GOOGLE_HOME_COMPONENTS])

    def test_partial_priority_workaround_failure_restores_both_packages(self):
        self.device.priority_override = True
        self.device.fail_disable = tv.GOOGLE_HOME_COMPONENTS[1].split("/")[0]
        before = self.device.package_states.copy()
        self.action("preview")
        with self.assertRaisesRegex(RuntimeError, "Simulated package"):
            self.action("activate")
        self.assertEqual(self.device.package_states, before)
        self.assertEqual(self.device.home, self.device.original)


if __name__ == "__main__":
    unittest.main()
