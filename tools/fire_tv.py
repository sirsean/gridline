#!/usr/bin/env python3
"""Install, enable, verify, or restore the separate Fire TV launcher and Home redirect."""

import argparse
import hashlib
import ipaddress
import json
from pathlib import Path
import re
import shlex
import subprocess
import time

from tv_device import ADB, identify

ROOT = Path(__file__).resolve().parents[1]
APK = ROOT / "build/sirsean-firetv.apk"
PACKAGE = "dev.gridline.firetv"
ACTIVITY = PACKAGE + "/.HomeActivity"
SERVICE = PACKAGE + "/" + PACKAGE + ".FireHomeService"
KEYS = ("enabled_accessibility_services", "accessibility_enabled")


def services(value):
    return [part for part in (value or "").split(":") if part]


def is_ours(component):
    package, _, name = component.partition("/")
    if name.startswith("."):
        name = package + name
    return package == PACKAGE and name == PACKAGE + ".FireHomeService"


def redirect_bound(output):
    # Fire OS 8 lists only a label in Bound services, and the component in Enabled.
    bound = re.search(r"Bound services:(.*?)Enabled services:", output, re.S)
    enabled = re.search(r"Enabled services:(.*?)Binding services:", output, re.S)
    return bool(
        bound
        and enabled
        and "sirsean Home button" in bound[1]
        and PACKAGE in enabled[1]
        and "FireHomeService" in enabled[1]
    )


def read_settings(shell):
    return {
        key: (None if (value := shell("settings", "get", "secure", key)) == "null" else value)
        for key in KEYS
    }


def put_setting(shell, key, value):
    if value is None:
        shell("settings", "delete", "secure", key)
    else:
        shell("settings", "put", "secure", key, value)


def restore_exact(shell, snapshot):
    for key in KEYS:
        put_setting(shell, key, snapshot[key])


def enable_redirect(shell, verify, persist):
    """Record state before changing it; an unsuccessful verification rolls back exactly."""
    before = read_settings(shell)
    persist(before)
    entries = services(before[KEYS[0]])
    if not any(is_ours(entry) for entry in entries):
        entries.append(SERVICE)
    try:
        put_setting(shell, KEYS[0], ":".join(entries))
        put_setting(shell, KEYS[1], "1")
        verify()
    except Exception as error:
        try:
            restore_exact(shell, before)
        except Exception as rollback:
            raise RuntimeError(
                f"Activation failed: {error}. Restore also failed: {rollback}. Keep ADB enabled and use the saved recovery file."
            ) from error
        raise


def remove_redirect(shell, original):
    """Remove only our service, keeping other services enabled since setup."""
    current = read_settings(shell)
    remaining = [entry for entry in services(current[KEYS[0]]) if not is_ours(entry)]
    value = ":".join(remaining) if remaining else (None if original[KEYS[0]] is None else "")
    put_setting(shell, KEYS[0], value)
    put_setting(shell, KEYS[1], "1" if remaining else original[KEYS[1]])
    actual = read_settings(shell)
    if any(is_ours(entry) for entry in services(actual[KEYS[0]])):
        raise RuntimeError("The Home redirect is still enabled. Keep ADB enabled.")
    if services(actual[KEYS[0]]) != remaining or actual[KEYS[1]] != (
        "1" if remaining else original[KEYS[1]]
    ):
        raise RuntimeError("The restored accessibility settings did not verify. Keep ADB enabled.")


class Adb:
    def __init__(self, device):
        self.device = device
        self.binary = ADB
        self.journal = None

    def run(self, *args, selected=True, raw=False):
        command = [self.binary, "-P", "5039"]
        if selected:
            command += ["-s", self.device]
        result = subprocess.run(command + list(args), capture_output=True, timeout=45)
        output = result.stdout.decode(errors="replace") if not raw else f"{len(result.stdout)} bytes"
        if self.journal:
            with self.journal.open("a") as stream:
                stream.write(
                    json.dumps(
                        {
                            "time": time.time(),
                            "command": args,
                            "code": result.returncode,
                            "output": output[:5000],
                            "error": result.stderr.decode(errors="replace")[:2000],
                        }
                    )
                    + "\n"
                )
        if result.returncode:
            raise RuntimeError(result.stderr.decode(errors="replace") or output)
        return result.stdout if raw else output.strip()

    def shell(self, *args):
        return self.run("shell", shlex.join(args))

    def resumed(self):
        text = self.shell("dumpsys", "activity", "activities")
        return next((line.strip() for line in text.splitlines() if "mResumedActivity:" in line), "")

    def picture(self, path):
        data = self.run("exec-out", "screencap", "-p", raw=True)
        if not data.startswith(b"\x89PNG\r\n\x1a\n"):
            raise RuntimeError("Screenshot failed.")
        path.write_bytes(data)

    def verify_redirect(self):
        deadline = time.monotonic() + 10
        while True:
            output = self.shell("dumpsys", "accessibility")
            if redirect_bound(output):
                break
            if time.monotonic() >= deadline:
                raise RuntimeError("The Fire TV did not bind the Home redirect service.")
            time.sleep(0.25)
        self.shell("input", "keyevent", "KEYCODE_WAKEUP")
        self.shell("input", "keyevent", "KEYCODE_HOME")
        deadline = time.monotonic() + 10
        while True:
            if PACKAGE + "/.HomeActivity" in self.resumed():
                return
            if time.monotonic() >= deadline:
                raise RuntimeError("Home did not return to the Fire TV launcher.")
            time.sleep(0.25)


def save(path, state):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(json.dumps(state, indent=2) + "\n")
    temporary.chmod(0o600)
    temporary.replace(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", required=True)
    parser.add_argument("action", choices=["inspect", "preview", "activate", "verify", "restore"])
    args = parser.parse_args()
    host, port = args.device.rsplit(":", 1)
    address = ipaddress.ip_address(host)
    if address.version != 4 or not address.is_private or not 1 <= int(port) <= 65535:
        parser.error("Use the TV’s private IPv4 address and debugging port.")
    adb = Adb(args.device)
    print(adb.run("connect", args.device, selected=False))
    if adb.run("get-state") != "device":
        raise RuntimeError("Authorize this computer on the TV first.")
    info = identify(adb.shell, fire=True)
    user, model, identity = info.user, info.model, info.identity
    folder = ROOT / ".local" / identity
    folder.mkdir(mode=0o700, parents=True, exist_ok=True)
    adb.journal = folder / "firetv-actions.jsonl"
    path = folder / "firetv-control.json"
    if path.exists():
        state = json.loads(path.read_text())
        if state["identity"] != identity or state["user"] != user:
            raise RuntimeError("Recovery snapshot does not match this TV.")
    else:
        original = read_settings(adb.shell)
        if any(is_ours(entry) for entry in services(original[KEYS[0]])):
            raise RuntimeError(
                "Redirect already enabled with no recovery snapshot. Inspect before changing settings."
            )
        state = {
            "identity": identity,
            "user": user,
            "model": model,
            "firmware": adb.shell("getprop", "ro.build.display.id"),
            "original_accessibility": original,
        }
        save(path, state)
    print(
        json.dumps(
            {
                "model": model,
                "firmware": state["firmware"],
                "recovery": str(path),
                "settings": read_settings(adb.shell),
            },
            indent=2,
        )
    )
    if args.action == "inspect":
        return
    if args.action == "preview":
        output = adb.run("install", "--no-incremental", "-r", str(APK))
        if "Success" not in output:
            raise RuntimeError(f"Installation was not successful: {output}")
        print(output)
        adb.shell("input", "keyevent", "KEYCODE_WAKEUP")
        adb.shell("input", "keyevent", "KEYCODE_HOME")
        output = adb.shell("am", "start", "-W", "-n", ACTIVITY)
        if not re.search(r"(?m)^Status: ok$", output):
            raise RuntimeError(f"Launch was not successful: {output}")
        print(output)
        time.sleep(2)
        adb.picture(folder / "firetv-preview.png")
        state["preview_sha256"] = hashlib.sha256(APK.read_bytes()).hexdigest()
        save(path, state)
        print("Fire TV preview installed. Home redirect is unchanged.")
    elif args.action == "activate":
        if state.get("preview_sha256") != hashlib.sha256(APK.read_bytes()).hexdigest():
            raise RuntimeError("Preview this exact Fire TV APK first.")

        def persist(before):
            state["activation_before"] = before
            save(path, state)

        enable_redirect(adb.shell, adb.verify_redirect, persist)
        state["active"] = True
        save(path, state)
        adb.picture(folder / "firetv-activated.png")
        print(
            "Home-button redirect enabled and verified. Amazon remains the OS Home; its packages are unchanged."
        )
    elif args.action == "verify":
        adb.verify_redirect()
        adb.picture(folder / "firetv-verified.png")
        print("Home-button redirect is bound and returns to sirsean Fire TV.")
    elif args.action == "restore":
        remove_redirect(adb.shell, state["original_accessibility"])
        state["active"] = False
        save(path, state)
        adb.shell("input", "keyevent", "KEYCODE_HOME")
        print(
            "Home redirect disabled; other current accessibility services retained. Both launcher apps remain installed."
        )


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, subprocess.TimeoutExpired) as error:
        raise SystemExit(str(error))
