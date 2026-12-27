#!/usr/bin/env python3
"""Exercise real Fire TV counters without suppressing the Home accessibility service.

The basic phase requires zero initial history and opens the visible Reset dialog.
After confirming Reset with the remote, finish checks deferred reset and zero handoff.
"""

import argparse
from collections import deque
import json
from pathlib import Path
import time

import fire_tv as fire
from tv_device import identify

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", required=True)
    parser.add_argument("--phase", choices=["inspect", "basic", "finish"], default="inspect")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    adb = fire.Adb(args.device)
    info = identify(adb.shell, fire=True)
    folder = ROOT / ".local" / info.identity
    control = folder / "firetv-control.json"
    if args.phase == "basic":
        recovery = json.loads(control.read_text())
        if recovery["identity"] != info.identity or recovery["user"] != info.user:
            raise RuntimeError("Recovery snapshot does not match this Fire TV.")
    args.output = args.output or folder / "popularity-update"
    args.output.mkdir(parents=True, exist_ok=True)
    adb.journal = args.output / "device-actions.jsonl"
    statefile = args.output / "checks.json"
    results = json.loads(statefile.read_text()) if args.phase == "finish" and statefile.exists() else []

    def check(name, condition, detail=None):
        if not condition:
            raise AssertionError((name, detail))
        results.append({"check": name, "passed": True, "detail": detail})
        statefile.write_text(json.dumps(results, indent=2))
        print("PASS " + name, flush=True)

    def snapshot():
        output = adb.shell("dumpsys", "activity", fire.ACTIVITY)
        line = next(
            (
                line.partition("SIRSEAN_FIRE_SNAPSHOT ")[2]
                for line in output.splitlines()
                if "SIRSEAN_FIRE_SNAPSHOT " in line
            ),
            None,
        )
        if line is None:
            raise AssertionError("Missing Fire TV activity diagnostics")
        return json.loads(line)

    def tiles(state):
        return {t["id"]: t for t in state["tiles"] if not t["id"].startswith("@")}

    def counts(state):
        return {key: t["count"] for key, t in tiles(state).items()}

    def geometry(state):
        return {key: t["bounds"] for key, t in tiles(state).items()}

    def focus(state):
        return next((t["id"] for t in state["tiles"] if t["focused"]), None)

    def key(name):
        adb.shell("input", "keyevent", "KEYCODE_" + name)
        time.sleep(0.2)

    def wait_for(package):
        deadline = time.monotonic() + 15
        while package not in (top := adb.resumed()):
            if time.monotonic() >= deadline:
                raise AssertionError("Expected " + package + ", got " + top)
            time.sleep(0.2)
        return top

    def home():
        key("HOME")
        wait_for(fire.ACTIVITY)
        deadline = time.monotonic() + 10
        while True:
            state = snapshot()
            if state["ready"] and state["started"] and state["resumed"] and state["page"] == 0:
                return state
            if time.monotonic() >= deadline:
                raise AssertionError("Home did not become ready")
            time.sleep(0.2)

    def select(target):
        state = snapshot()
        nodes = {t["id"]: t["bounds"] for t in state["tiles"]}
        start = focus(state)
        if start not in nodes:
            state = home()
            start = focus(state)
        queue = deque([(start, [])])
        seen = {start}
        route = None
        while queue:
            current, path = queue.popleft()
            if current == target:
                route = path
                break
            x, y, *_ = nodes[current]
            for name, dx, dy in [("UP", 0, -1), ("DOWN", 0, 1), ("LEFT", -1, 0), ("RIGHT", 1, 0)]:
                candidates = [
                    other
                    for other, b in nodes.items()
                    if (b[0] == x and (b[1] - y) * dy > 0) or (b[1] == y and (b[0] - x) * dx > 0)
                ]
                if not candidates:
                    continue
                next_id = min(
                    candidates, key=lambda other: abs(nodes[other][0] - x) + abs(nodes[other][1] - y)
                )
                if next_id not in seen:
                    seen.add(next_id)
                    queue.append((next_id, path + ["DPAD_" + name]))
        if route is None:
            raise AssertionError("No D-pad path to " + target)
        for direction in route:
            key(direction)
        check("D-pad reaches " + target, focus(snapshot()) == target)

    def picture(name):
        adb.picture(args.output / name)

    if args.phase == "inspect":
        print(json.dumps(snapshot(), indent=2))
        return
    if args.phase == "finish":
        before = json.loads((args.output / "before-reset.json").read_text())
        pending = snapshot()
        check(
            "Reset cleared recorded QA history", sum(pending["recorded"].values()) == 0, pending["recorded"]
        )
        if not any(r["check"] == "Reset dialog did not rebind visible Home" for r in results):
            check(
                "Reset dialog did not rebind visible Home",
                counts(pending) == counts(before)
                and geometry(pending) == geometry(before)
                and pending["bindings"] == before["bindings"],
            )
        zero = home()
        # A fast Fire Home redirect can return before Android stops our window.
        # Cover it with a real app if necessary; this direct launch does not count.
        if any(counts(zero).values()):
            adb.shell("am", "start", "-W", "-n", "com.amazon.firetv.youtube/dev.cobalt.app.MainActivity")
            wait_for("com.amazon.firetv.youtube/")
            time.sleep(1)
            zero = home()
        check(
            "Reset publishes zero after a fully hidden boundary",
            all(value == 0 for value in counts(zero).values()),
            counts(zero),
        )
        initial = json.loads((args.output / "initial.json").read_text())
        check("Zero history restores the original tie-order center", zero["center"] == initial["center"])
        check("Home redirect remains bound", fire.redirect_bound(adb.shell("dumpsys", "accessibility")))
        picture("final-zero.png")
        print("Fire TV counters reset to zero for handoff.", flush=True)
        return

    initial = home()
    if (
        not tiles(initial)
        or any(value != 0 for value in counts(initial).values())
        or any(initial["recorded"].values())
    ):
        raise AssertionError("Refusing QA/reset over existing nonzero history")
    (args.output / "initial.json").write_text(json.dumps(initial, indent=2))
    check("Eight favorites begin with zero counts", len(tiles(initial)) == 8, counts(initial))
    prime = next((t["id"] for t in initial["tiles"] if t["name"] == "Prime Video"), None)
    check("Prime Video is pinned on Home", prime is not None)
    check("Initial focus is the center favorite", focus(initial) == initial["center"])
    picture("initial-zero.png")
    key("DPAD_LEFT")
    selected = focus(snapshot())
    check(
        "One arrow reaches a neighboring favorite",
        selected in tiles(initial) and selected != initial["center"],
    )
    key("DPAD_CENTER")
    wait_for(selected + "/")
    promoted = home()
    check(
        "Exactly one real launch was counted",
        sum(counts(promoted).values()) == 1 and counts(promoted)[selected] == 1,
        counts(promoted),
    )
    check(
        "Most-used favorite is centered before return",
        promoted["center"] == selected and focus(promoted) == selected,
    )
    check(
        "Other same-band positions stay fixed",
        all(
            geometry(initial)[key] == geometry(promoted)[key]
            for key in counts(initial)
            if key not in [selected, initial["center"]]
        ),
    )
    key("DPAD_RIGHT")
    idle = snapshot()
    time.sleep(2)
    steady = snapshot()
    check(
        "Idle Home preserves cards, counts, focus, and bindings",
        geometry(steady) == geometry(idle)
        and counts(steady) == counts(idle)
        and focus(steady) == focus(idle)
        and steady["bindings"] == idle["bindings"],
    )
    repeated = home()
    check(
        "Repeated Home does not count or rearrange",
        counts(repeated) == counts(promoted) and geometry(repeated) == geometry(promoted),
    )
    for opened in [1, 2]:
        select(prime)
        key("DPAD_CENTER")
        top = wait_for(prime + "/")
        picture("prime-video.png")
        state = home()
        check(
            "Prime Video launch " + str(opened) + " counted once",
            counts(state)[prime] == opened,
            {"top": top, "counts": counts(state)},
        )
    check("Prime Video becomes the center favorite with two opens", state["center"] == prime)
    picture("prime-promoted.png")

    # Stop the activity's process while its accessibility service is deliberately
    # paused, then restore the exact enabled-service list even if the test fails.
    before = fire.read_settings(adb.shell)
    (args.output / "process-restart-service-settings.json").write_text(json.dumps(before, indent=2))
    try:
        fire.remove_redirect(adb.shell, recovery["original_accessibility"])
        adb.shell("am", "start", "-S", "-W", "-n", fire.ACTIVITY)
        time.sleep(2)
        restored = snapshot()
        check(
            "Counts and learned positions survive process restart",
            counts(restored) == counts(state) and geometry(restored) == geometry(state),
        )
    finally:
        fire.restore_exact(adb.shell, before)
    adb.verify_redirect()
    state = home()
    key("DPAD_UP")
    key("DPAD_UP")
    for _ in range(3):
        key("DPAD_RIGHT")
    key("DPAD_CENTER")
    wait_for("com.amazon.tv.launcher/.ui.MainSettingsActivity")
    state = home()
    check("Settings and its Home return do not count", sum(counts(state).values()) == 3, counts(state))
    key("DPAD_UP")
    key("DPAD_UP")
    for _ in range(3):
        key("DPAD_RIGHT")
    before_menu = snapshot()
    key("MENU")
    key("DPAD_CENTER")
    dialog = snapshot()
    check(
        "Reset menu/dialog keeps visible cards frozen",
        counts(dialog) == counts(before_menu)
        and geometry(dialog) == geometry(before_menu)
        and dialog["bindings"] == before_menu["bindings"],
    )
    (args.output / "before-reset.json").write_text(json.dumps(dialog, indent=2))
    picture("reset-confirm.png")
    print("Reset confirmation is open. Confirm Reset, then run --phase finish.", flush=True)


if __name__ == "__main__":
    main()
