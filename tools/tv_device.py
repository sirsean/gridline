"""Shared device identification for deployment and on-TV tests."""

from dataclasses import dataclass
import hashlib
import os
from pathlib import Path

ADB = os.environ.get(
    "GRIDLINE_ADB",
    str(Path(os.environ.get("GRIDLINE_TOOLS", "/tmp/gridline-tools")) / "platform-tools/adb"),
)


@dataclass(frozen=True)
class DeviceInfo:
    identity: str
    user: str
    manufacturer: str
    model: str


def identify(shell, *, fire):
    """Keep the original recovery directory stable across address changes."""
    user = shell("am", "get-current-user")
    manufacturer = shell("getprop", "ro.product.manufacturer")
    model = shell("getprop", "ro.product.model")
    serial = shell("getprop", "ro.serialno") or shell("getprop", "ro.boot.serialno")
    if not user.isdigit() or not serial or not manufacturer:
        raise RuntimeError("Cannot identify the TV and Android user. No settings changed.")
    if fire and manufacturer != "Amazon":
        raise RuntimeError("This helper requires an Amazon Fire TV. No settings changed.")
    if not fire and manufacturer == "Amazon":
        raise RuntimeError("Use the Fire TV helper for this device. No settings changed.")
    identity = hashlib.sha256((manufacturer + "|" + serial + "|" + user).encode()).hexdigest()[:20]
    return DeviceInfo(identity, user, manufacturer, model)
