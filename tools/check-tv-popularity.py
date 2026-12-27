#!/usr/bin/env python3
"""Check the Google TV update, then leave its learning history at zero.

This opens apps and uses the visible Reset usage history control after testing.
It refuses a nonzero initial history to avoid erasing existing usage by accident.
"""

import argparse
import json
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

from tv_device import ADB, home_snapshot, identify

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", required=True)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    adb = [ADB, "-P", "5039", "-s", args.device]
    results = []

    def sh(*commands):
        return subprocess.check_output(adb + ["shell"] + list(commands), text=True, timeout=35).strip()

    info = identify(sh, fire=False)
    args.output = args.output or ROOT / ".local" / info.identity / "popularity-checks"
    args.output.mkdir(parents=True, exist_ok=True)

    def key(*keys):
        for name in keys:
            sh("input", "keyevent", "KEYCODE_" + name)

    def top():
        return "\n".join(
            line.strip()
            for line in sh("dumpsys", "activity", "activities").splitlines()
            if "topResumedActivity=" in line or "mResumedActivity:" in line
        )

    def dump():
        sh("uiautomator", "dump", "/sdcard/sirsean-popularity-ui.xml")
        return ET.fromstring(sh("cat", "/sdcard/sirsean-popularity-ui.xml"))

    def bounds(node):
        return tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))

    def tiles(root, *, require_empty=False):
        snapshot = home_snapshot(sh, "dev.gridline.launcher/.HomeActivity")
        if not snapshot["ready"] or snapshot["page"] != 0:
            raise AssertionError("Home is not ready")
        if require_empty and any(snapshot["recorded"].values()):
            raise AssertionError("Nonzero history, including apps outside Home")
        descriptions = {node.get("content-desc"): node for node in root.iter("node")}
        found = {}
        for tile in snapshot["tiles"]:
            if tile["id"].startswith("@"):
                continue
            name = tile["name"]
            node = descriptions.get(name + ", pinned, hold OK for options")
            if node is None:
                raise AssertionError("Missing count-free favorite description for " + name)
            found[name] = {
                "count": tile["count"],
                "bounds": bounds(node),
                "focused": node.get("focused") == "true",
            }
        return found

    def geometry(state):
        return {name: tile["bounds"] for name, tile in state.items()}

    def focus(state):
        return next((name for name, tile in state.items() if tile["focused"]), None)

    def center(state):
        xs = sorted({t["bounds"][0] for t in state.values()})
        ys = sorted({t["bounds"][1] for t in state.values()})
        return next(
            name for name, t in state.items() if t["bounds"][:2] == (xs[len(xs) // 2], ys[len(ys) // 2])
        )

    def counts(state):
        return {name: t["count"] for name, t in state.items()}

    def check(name, condition, detail=None):
        if not condition:
            raise AssertionError((name, detail))
        results.append({"check": name, "passed": True})
        print("PASS", name, flush=True)
        (args.output / "checks.json").write_text(json.dumps(results, indent=2))

    def home():
        key("HOME")
        time.sleep(0.4)
        if "dev.gridline.launcher/" not in top():
            raise AssertionError("Home does not open sirsean")

    def click_text(text):
        node = next(
            (n for n in dump().iter("node") if n.get("text", "").casefold() == text.casefold()), None
        )
        if node is None:
            raise AssertionError("Missing UI control: " + text)
        if node.get("focused") == "true" or node.get("selected") == "true":
            key("DPAD_CENTER")
        else:
            x1, y1, x2, y2 = bounds(node)
            sh("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))

    def last_publication():
        lines = [
            line
            for line in sh("logcat", "-d", "-s", "SirseanHome:I", "*:S").splitlines()
            if "publish:" in line
        ]
        return lines[-1] if lines else ""

    home()
    initial = tiles(dump(), require_empty=True)
    check(
        "Ten favorites have zero real counts",
        len(initial) == 10 and all(t["count"] == 0 for t in initial.values()),
        initial,
    )
    check("Initial selection is the center app", focus(initial) == center(initial), initial)
    initial_center = center(initial)
    (args.output / "initial-zero.png").write_bytes(
        subprocess.check_output(adb + ["exec-out", "screencap", "-p"])
    )
    key("DPAD_LEFT")
    selected = focus(tiles(dump()))
    check("One arrow reaches a neighbor", selected is not None and selected != initial_center, selected)
    key("DPAD_CENTER")
    time.sleep(1.5)
    check("Selected app opened", "dev.gridline.launcher/" not in top(), top())
    home()
    promoted = tiles(dump())
    check(
        "Exactly one open recorded",
        sum(counts(promoted).values()) == 1 and promoted[selected]["count"] == 1,
        counts(promoted),
    )
    check(
        "Most-used app moves to center before return",
        center(promoted) == selected and focus(promoted) == selected,
        promoted,
    )
    check(
        "Other distance-band slots remain stable",
        all(
            initial[n]["bounds"] == promoted[n]["bounds"]
            for n in initial
            if n not in [selected, initial_center]
        ),
    )
    key("DPAD_RIGHT")
    focused = focus(tiles(dump()))
    time.sleep(2)
    steady = tiles(dump())
    check(
        "Idle Home retains positions, counts, and focus",
        geometry(steady) == geometry(promoted)
        and counts(steady) == counts(promoted)
        and focus(steady) == focused,
    )
    home()
    same = tiles(dump())
    check(
        "Repeated Home does not count or reorder",
        geometry(same) == geometry(promoted) and counts(same) == counts(promoted),
    )

    sh("am", "start", "-S", "-W", "-n", "dev.gridline.launcher/.HomeActivity")
    restored = tiles(dump())
    check(
        "Count and learned slots survive process restart",
        counts(restored) == counts(promoted) and geometry(restored) == geometry(promoted),
    )
    key("DPAD_UP", "DPAD_UP", "DPAD_RIGHT", "DPAD_RIGHT", "DPAD_RIGHT")
    before_menu = last_publication()
    key("MENU")
    menu = dump()
    check(
        "Settings menu keeps visible Home fixed",
        any(n.get("text") == "Reset usage history" for n in menu.iter("node"))
        and last_publication() == before_menu,
    )
    click_text("Reset usage history")
    click_text("Reset")
    time.sleep(0.4)
    pending = tiles(dump(), require_empty=True)
    check(
        "Reset beneath a dialog does not repaint visible tiles",
        geometry(pending) == geometry(restored) and counts(pending) == counts(restored),
    )
    home()
    pending = tiles(dump())
    check(
        "Visible Home does not publish the pending reset",
        geometry(pending) == geometry(restored) and counts(pending) == counts(restored),
    )
    # Directly cover Home without recording another launcher-initiated open.
    target = sh(
        "cmd",
        "package",
        "resolve-activity",
        "--brief",
        "-a",
        "android.intent.action.MAIN",
        "-c",
        "android.intent.category.LEANBACK_LAUNCHER",
        "-p",
        "com.google.android.youtube.tv",
    )
    component = re.findall(r"(?m)^([\w.$]+/[\w.$]+)$", target)[-1]
    sh("am", "start", "-W", "-n", component)
    time.sleep(1)
    home()
    zero = tiles(dump(), require_empty=True)
    check(
        "Final history is zero and original tie-order center is restored",
        len(zero) == 10 and sum(counts(zero).values()) == 0 and center(zero) == initial_center,
        zero,
    )
    (args.output / "final-zero.png").write_bytes(
        subprocess.check_output(adb + ["exec-out", "screencap", "-p"])
    )
    logs = sh("logcat", "-d", "-s", "SirseanHome:I", "AndroidRuntime:E", "*:S")
    (args.output / "runtime-log.txt").write_text(logs)
    publications = [line for line in logs.splitlines() if "publish:" in line]
    check(
        "Every render publication was hidden or initial",
        all("hidden=true" in line or "initial=true" in line for line in publications),
        publications,
    )
    check(
        "No launcher fatal runtime error",
        "FATAL EXCEPTION" not in logs or "Process: dev.gridline.launcher" not in logs,
    )
    print("TV popularity checks passed. Counts were reset to zero for handoff.", flush=True)


if __name__ == "__main__":
    main()
