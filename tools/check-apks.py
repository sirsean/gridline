#!/usr/bin/env python3
"""Inspect both signed APKs without connecting to a device."""

import os
import re
import subprocess
import zipfile

from build import ARTIFACTS, BUILD_TOOLS, ROOT, jdk_home

TARGETS = {
    "googletv": ("dev.gridline.launcher", 35),
    "firetv": ("dev.gridline.firetv", 30),
}


def inspect(variant):
    package, target = TARGETS[variant]
    apk = ROOT / "build" / ARTIFACTS[variant]
    if not apk.is_file():
        raise SystemExit(f"Build {variant} first: python3 tools/build.py --variant {variant}")

    def require(condition, message):
        if not condition:
            raise SystemExit(f"{apk.name}: {message}")

    def run(tool, *args):
        return subprocess.check_output(
            [BUILD_TOOLS / tool, *args], text=True, env={**os.environ, "JAVA_HOME": str(jdk_home())}
        )

    signature = run("apksigner", "verify", "--print-certs", apk)
    certificates = re.findall(r"certificate SHA-256 digest: (\w+)", signature)
    require(len(certificates) == 1, "expected one signing certificate")
    info = run("aapt2", "dump", "badging", apk)
    require(f"package: name='{package}'" in info, "wrong Android package")
    require(
        "minSdkVersion:'26'" in info and f"targetSdkVersion:'{target}'" in info, "unexpected SDK versions"
    )
    require("uses-permission:" not in info, "unexpected requested permission")
    manifest = run("aapt2", "dump", "xmltree", apk, "--file", "AndroidManifest.xml")
    require(
        ".HomeActivity" in manifest and "android.intent.category.HOME" in manifest, "missing Home activity"
    )
    require(("FireHomeService" in manifest) == (variant == "firetv"), "wrong redirect service declaration")
    with zipfile.ZipFile(apk) as archive:
        files = archive.namelist()
        for name in ["share_tech_mono.ttf", "share_tech_mono_ofl.txt", "icon.png", "banner.png"]:
            require(any(path.endswith("/" + name) for path in files), f"missing shared asset {name}")
        for name, expected in [("trace_bus_lines.png", "googletv"), ("fire_home_service.xml", "firetv")]:
            present = any(path.endswith("/" + name) for path in files)
            require(present == (variant == expected), f"wrong platform resource {name}")
        dex = archive.read("classes.dex")
        for other, (candidate, _) in TARGETS.items():
            activity = ("L" + candidate.replace(".", "/") + "/HomeActivity;").encode()
            require((activity in dex) == (other == variant), f"wrong activity set for {variant}")
    print(f"{apk.name} passed signature, manifest, class and resource checks.")
    return certificates[0]


if __name__ == "__main__":
    if inspect("googletv") != inspect("firetv"):
        raise SystemExit("The two APKs were signed with different keys.")
    if (ROOT / "build/gridline.apk").read_bytes() != (ROOT / "build" / ARTIFACTS["googletv"]).read_bytes():
        raise SystemExit("The legacy gridline.apk alias does not match Google TV.")
