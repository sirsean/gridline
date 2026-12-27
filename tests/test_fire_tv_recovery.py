"""Check Fire TV activation rollback and preservation of other accessibility services."""

import sys
from pathlib import Path
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import fire_tv as fire


class Settings:
    def __init__(self, enabled=None, flag="0"):
        self.values = dict(zip(fire.KEYS, (enabled, flag)))
        self.failure = None

    def shell(self, *args):
        action, _, key = args[1:4]
        if action == "get":
            return self.values[key] if self.values[key] is not None else "null"
        if self.failure == key:
            self.failure = None
            raise RuntimeError("simulated settings write failure")
        self.values[key] = None if action == "delete" else args[4]
        return ""


class FireRecoveryTests(unittest.TestCase):
    def test_bound_service_detection_uses_fire_os_labels_and_enabled_components(self):
        output = (
            "Bound services:{Service[label=sirsean Home button, capabilities=0]}\nEnabled services:{{"
            + fire.SERVICE
            + "}}\nBinding services:{}"
        )
        self.assertTrue(fire.redirect_bound(output))
        self.assertFalse(
            fire.redirect_bound(output.replace("Service[label=sirsean Home button, capabilities=0]", ""))
        )
        self.assertFalse(fire.redirect_bound(output.replace(fire.SERVICE, "example.reader/.Reader")))

    def test_enable_appends_without_replacing_an_existing_service(self):
        settings = Settings("example.reader/.Reader", "1")
        recorded = []
        fire.enable_redirect(settings.shell, lambda: None, lambda before: recorded.append(before.copy()))
        self.assertEqual(settings.values[fire.KEYS[0]], "example.reader/.Reader:" + fire.SERVICE)
        self.assertEqual(recorded[0], dict(zip(fire.KEYS, ("example.reader/.Reader", "1"))))

    def test_verification_failure_restores_original_null_and_disabled_state(self):
        settings = Settings()
        before = settings.values.copy()

        def reject():
            raise RuntimeError("Home did not redirect")

        with self.assertRaisesRegex(RuntimeError, "Home did not redirect"):
            fire.enable_redirect(settings.shell, reject, lambda snapshot: None)
        self.assertEqual(settings.values, before)

    def test_partial_write_failure_restores_both_settings(self):
        settings = Settings("example.reader/.Reader", "1")
        before = settings.values.copy()
        settings.failure = fire.KEYS[1]
        with self.assertRaisesRegex(RuntimeError, "simulated settings"):
            fire.enable_redirect(settings.shell, lambda: None, lambda snapshot: None)
        self.assertEqual(settings.values, before)

    def test_repeated_activation_does_not_duplicate_short_component(self):
        component = fire.PACKAGE + "/.FireHomeService"
        settings = Settings(component, "1")
        fire.enable_redirect(settings.shell, lambda: None, lambda snapshot: None)
        self.assertEqual(settings.values[fire.KEYS[0]], component)

    def test_restore_keeps_services_added_after_our_activation(self):
        original = dict(zip(fire.KEYS, (None, "0")))
        settings = Settings(fire.SERVICE + ":example.reader/.Reader", "1")
        fire.remove_redirect(settings.shell, original)
        self.assertEqual(settings.values, dict(zip(fire.KEYS, ("example.reader/.Reader", "1"))))

    def test_restore_returns_original_null_when_no_other_service_remains(self):
        original = dict(zip(fire.KEYS, (None, "0")))
        settings = Settings(fire.PACKAGE + "/.FireHomeService", "1")
        fire.remove_redirect(settings.shell, original)
        self.assertEqual(settings.values, original)

    def test_recovery_is_persisted_before_the_first_write(self):
        settings = Settings()
        recorded = []

        def persist(snapshot):
            self.assertEqual(settings.values, snapshot)
            recorded.append(snapshot)

        fire.enable_redirect(settings.shell, lambda: None, persist)
        self.assertEqual(len(recorded), 1)


if __name__ == "__main__":
    unittest.main()
