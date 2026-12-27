#!/usr/bin/env python3
"""Stage, activate, and restore Gridline without removing any system packages.

Requires a TV-authorized ADB connection. No action enables debugging remotely.
Run inspect, preview, review the TV screenshot, then activate. Device changes are
explicit subcommands; inspect is read-only apart from a local baseline snapshot.
"""

import argparse
import hashlib
import ipaddress
import json
import os
from pathlib import Path
import re
import subprocess
import time

from tv_device import ADB, identify

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / ".local"
APK = ROOT / "build/sirsean-google-tv.apk"
COMPONENT = "dev.gridline.launcher/.HomeActivity"
SCALES = ["window_animation_scale", "transition_animation_scale", "animator_duration_scale"]
GOOGLE_HOME_COMPONENTS = [
    "com.google.android.apps.tv.launcherx/com.google.android.apps.tv.launcherx.home.HomeActivity",
    "com.google.android.tungsten.setupwraith/com.google.android.tungsten.setupwraith.RecoveryActivity",
]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", required=True, help="The TV debugging endpoint, e.g. 192.0.2.10:5555")
    parser.add_argument("action", choices=["inspect", "preview", "activate", "restore", "snappier"])
    args = parser.parse_args()
    host, port = args.device.rsplit(":", 1)
    address = ipaddress.ip_address(host)
    if address.version != 4 or not address.is_private or not 1 <= int(port) <= 65535:
        parser.error("Use the TV’s private IPv4 debugging address and port.")
    LOCAL.mkdir(mode=0o700, exist_ok=True)
    # Official standalone ADB uses its normal ~/.android directory for host keys.
    # Do not redirect HOME: pairing and connection must use the same real key.
    env = dict(os.environ)
    journal = None

    def record(**data):
        if journal is not None:
            with journal.open("a") as stream:
                stream.write(json.dumps({"time": time.time(), **data}) + "\n")

    def adb(*commands, raw=False, selected=True, check=True):
        cmd = [ADB, "-P", "5039"]
        if selected:
            cmd += ["-s", args.device]
        record(phase="start", command=list(commands))
        try:
            result = subprocess.run(cmd + list(commands), capture_output=True, env=env, timeout=90)
        except Exception as error:
            record(phase="error", command=list(commands), error=str(error))
            raise
        record(
            phase="complete",
            command=list(commands),
            code=result.returncode,
            output=f"{len(result.stdout)} bytes" if raw else result.stdout.decode(errors="replace")[:5000],
            error=result.stderr.decode(errors="replace")[:2000],
        )
        if check and result.returncode:
            detail = result.stderr.decode(errors="replace") or result.stdout.decode(errors="replace")
            raise RuntimeError(f"ADB command {list(commands)} failed: {detail}")
        return result.stdout if raw else result.stdout.decode(errors="replace").strip()

    def shell(*commands):
        return adb("shell", *commands)

    def package_state(package):
        output = shell("dumpsys", "package", package)
        match = re.search(r"(?m)^\s*User " + user + r": .*?installed=\w+.*? enabled=(\d+)", output)
        if not match:
            raise RuntimeError(f"Cannot save package state: {package}")
        return int(match.group(1))

    def component_state(component):
        package, name = component.split("/", 1)
        output = shell("dumpsys", "package", package)
        lines = output.splitlines()
        start = next(
            (i for i, line in enumerate(lines) if re.match(r"\s*User " + user + r": .*installed=", line)),
            None,
        )
        if start is None:
            raise RuntimeError(f"Cannot save component state: {component}")
        indent = len(lines[start]) - len(lines[start].lstrip())
        group = None
        for line in lines[start + 1 :]:
            if not line.strip():
                continue
            if len(line) - len(line.lstrip()) <= indent:
                break
            stripped = line.strip()
            if stripped in ["enabledComponents:", "disabledComponents:"]:
                group = stripped
            elif stripped.endswith(":"):
                group = None
            elif stripped == name:
                return 1 if group == "enabledComponents:" else 2 if group == "disabledComponents:" else 0
        return 0

    def resolved_home(user):
        output = shell(
            "cmd",
            "package",
            "resolve-activity",
            "--brief",
            "--user",
            user,
            "-a",
            "android.intent.action.MAIN",
            "-c",
            "android.intent.category.HOME",
        )
        matches = re.findall(r"(?m)^([A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+)$", output)
        if not matches:
            raise RuntimeError("Could not resolve the current home app; no TV settings changed.")
        return matches[-1]

    def set_home(component, user):
        out = shell("cmd", "package", "set-home-activity", "--user", user, component)
        if "success" not in out.lower():
            raise RuntimeError(f"Home switch was not confirmed: {out}")

    def picture(name, folder):
        data = adb("exec-out", "screencap", "-p", raw=True)
        if not data.startswith(b"\x89PNG\r\n\x1a\n"):
            raise RuntimeError("TV screenshot failed.")
        path = folder / name
        path.write_bytes(data)
        print(f"TV screenshot: {path}")

    print(adb("connect", args.device, selected=False))
    if adb("get-state") != "device":
        raise RuntimeError("Accept the debugging connection on the TV, then retry.")
    info = identify(shell, fire=False)
    user, model, manufacturer, identity = info.user, info.model, info.manufacturer, info.identity
    folder = LOCAL / identity
    folder.mkdir(mode=0o700, exist_ok=True)
    journal = folder / "actions.jsonl"
    baseline_file = folder / "baseline.json"
    session_file = folder / "session.json"
    if baseline_file.exists():
        baseline = json.loads(baseline_file.read_text())
    else:
        home = resolved_home(user)
        if home.startswith("dev.gridline.launcher/"):
            raise RuntimeError(
                "Gridline is already Home and no baseline exists; inspect the original launcher manually."
            )
        if "ResolverActivity" in home:
            raise RuntimeError(
                "Home is currently a chooser. Select the original launcher on TV before recording a baseline."
            )
        baseline = {
            "identity": identity,
            "user": user,
            "model": model,
            "manufacturer": manufacturer,
            "firmware": shell("getprop", "ro.build.display.id"),
            "home": home,
            "scales": {k: shell("settings", "get", "global", k) for k in SCALES},
        }
        baseline_file.write_text(json.dumps(baseline, indent=2))
        baseline_file.chmod(0o600)
    if baseline["identity"] != identity or baseline["user"] != user:
        raise RuntimeError("Device baseline mismatch.")
    print(
        json.dumps(
            {
                "model": model,
                "manufacturer": manufacturer,
                "firmware": shell("getprop", "ro.build.display.id"),
                "android": shell("getprop", "ro.build.version.release"),
                "current_home": resolved_home(user),
                "original_home": baseline["home"],
                "baseline": str(baseline_file),
            },
            indent=2,
        )
    )
    session = json.loads(session_file.read_text()) if session_file.exists() else {}

    def save_session():
        session_file.write_text(json.dumps(session, indent=2))

    def restore_scales():
        for key, value in baseline["scales"].items():
            if value == "null":
                shell("settings", "delete", "global", key)
            else:
                shell("settings", "put", "global", key, value)

    def restore_components():
        for component, state in baseline.get("component_states", {}).items():
            if component_state(component) == state:
                continue
            action = {0: "default-state", 1: "enable", 2: "disable"}[state]
            shell("pm", action, "--user", user, component)
            if component_state(component) != state:
                raise RuntimeError(f"Cannot verify restored component: {component}")

    def restore_packages():
        for package, state in baseline.get("package_states", {}).items():
            if package_state(package) == state:
                continue
            action = {
                0: "default-state",
                1: "enable",
                2: "disable",
                3: "disable-user",
                4: "disable-until-used",
            }[state]
            shell("pm", action, "--user", user, package)
            if package_state(package) != state:
                raise RuntimeError(f"Cannot verify restored package: {package}")

    def bypass_home_priorities():
        # Google TV assigns priority 2 to Home and 1 to its recovery Home. An
        # ordinary app is capped at priority 0, so a role change alone loses.
        # TCL disallows shell changes to individual components. Disable only the
        # two known launcher packages for this user, preserving their installation.
        listing = shell(
            "cmd",
            "package",
            "query-activities",
            "--brief",
            "--user",
            user,
            "-a",
            "android.intent.action.MAIN",
            "-c",
            "android.intent.category.HOME",
        )
        found = set()
        for package, name in re.findall(r"(?m)^\s*([A-Za-z0-9_.$]+)/([A-Za-z0-9_.$]+)\s*$", listing):
            found.add(package + "/" + (package + name if name.startswith(".") else name))
        targets = [component for component in GOOGLE_HOME_COMPONENTS if component in found]
        if not targets:
            raise RuntimeError(
                "An unknown Home component is overriding selection; no component changes made."
            )
        packages = list(dict.fromkeys(component.split("/")[0] for component in targets))
        states = baseline.setdefault("package_states", {})
        for package in packages:
            if package not in states:
                states[package] = package_state(package)
        # Persist recovery data before the first TV mutation, including partial failures.
        baseline_file.write_text(json.dumps(baseline, indent=2))
        for package in packages:
            shell("pm", "disable-user", "--user", user, package)
            if package_state(package) != 3:
                raise RuntimeError(f"Launcher package did not disable: {package}")

    if args.action == "inspect":
        return
    if args.action == "preview":
        if not APK.exists():
            raise RuntimeError("Build the APK first.")
        # Use the complete APK: Fire OS can reject incremental installs, and a
        # stale optional .idsig sidecar must not affect a signed APK restore.
        result = adb("install", "--no-incremental", "-r", str(APK))
        if "Success" not in result:
            raise RuntimeError(f"Installation was not successful: {result}")
        print(result)
        output = shell("am", "start", "-W", "--user", user, "-n", COMPONENT)
        print(output)
        if not re.search(r"(?m)^Status: ok\s*$", output):
            raise RuntimeError("Gridline launch was not successful. Default home was not changed.")
        picture("preview.png", folder)
        session["preview_apk_sha256"] = hashlib.sha256(APK.read_bytes()).hexdigest()
        save_session()
        print("Default Home is unchanged. Review the screenshot and remote navigation before activation.")
    elif args.action == "activate":
        if (
            not APK.exists()
            or session.get("preview_apk_sha256") != hashlib.sha256(APK.read_bytes()).hexdigest()
        ):
            raise RuntimeError("Preview this exact APK on the TV first.")
        try:
            set_home(COMPONENT, user)
            if not resolved_home(user).startswith("dev.gridline.launcher/"):
                bypass_home_priorities()
                set_home(COMPONENT, user)
                if not resolved_home(user).startswith("dev.gridline.launcher/"):
                    raise RuntimeError("This firmware did not retain the custom Home.")
            shell("input", "keyevent", "KEYCODE_HOME")
            picture("activated.png", folder)
        except Exception:
            restore_packages()
            restore_components()
            set_home(baseline["home"], user)
            shell("input", "keyevent", "KEYCODE_HOME")
            raise
        session["activated"] = True
        save_session()
        print(
            "Custom launcher is Home. The two competing Google launcher packages are disabled for this user and remain installed for restoration. Standby and reboot still need testing."
        )
    elif args.action == "restore":
        restore_packages()
        restore_components()
        set_home(baseline["home"], user)
        restore_scales()
        if resolved_home(user) != baseline["home"]:
            raise RuntimeError("Original Home has not been verified. Keep debugging enabled.")
        shell("input", "keyevent", "KEYCODE_HOME")
        picture("restored.png", folder)
        session["activated"] = False
        save_session()
        print(
            "Original Home and animation settings restored. Gridline remains installed as an ordinary app."
        )
    elif args.action == "snappier":
        try:
            for key in SCALES:
                shell("settings", "put", "global", key, "0.5")
                if shell("settings", "get", "global", key) not in ["0.5", "0.50"]:
                    raise RuntimeError(f"Could not verify {key}")
        except Exception:
            restore_scales()
            raise
        print(
            "System animation scales set to 0.5×. This shortens transitions; streaming performance is unchanged."
        )


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, subprocess.TimeoutExpired) as error:
        raise SystemExit(str(error))
