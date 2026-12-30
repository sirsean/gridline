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
    require((".Ps5Activity" in manifest) == (variant == "firetv"), "wrong HDMI viewer declaration")
    if variant == "firetv":
        viewer = next(block for block in manifest.split("E: activity ") if ".Ps5Activity" in block)
        require(
            re.search(r"android:exported\(\w+\)=false", viewer.split("E: service")[0]),
            "PS5 viewer must not be exported",
        )
    resources = run("aapt2", "dump", "resources", apk)
    require("string/open_count_label" not in resources, "obsolete open count label")
    for item in (
        "drawable/ps5",
        "string/ps5_input",
        "input:com.mediatek.tis/.HdmiInputService/HW2",
        '"PS5"',
    ):
        require(
            (item in resources) == (variant == "firetv"), f"wrong PS5 resource set for {variant}: {item}"
        )
    with zipfile.ZipFile(apk) as archive:
        files = archive.namelist()
        for name in ["share_tech_mono.ttf", "share_tech_mono_ofl.txt", "icon.png", "banner.png"]:
            require(any(path.endswith("/" + name) for path in files), f"missing shared asset {name}")
        wallpapers = [path for path in files if path.endswith("/trace_bus_lines.png")]
        require(len(wallpapers) == 1, "expected the shared C3 wallpaper")
        wallpaper = archive.read(wallpapers[0])
        has_service = "res/xml/fire_home_service.xml" in files
        require(has_service == (variant == "firetv"), "wrong redirect service resource")
        dex = archive.read("classes.dex")
        require(
            (b"Ldev/gridline/firetv/Ps5Activity;" in dex) == (variant == "firetv"),
            "wrong PS5 viewer implementation",
        )
        require(b"open-count" not in dex, "obsolete numeric tile counter")
        for name in ("OpenHistory", "PulseBackdrop", "WallpaperPulse", "TileStyle", "TileSurface"):
            require(f"Ldev/gridline/shared/{name};".encode() in dex, f"missing shared {name}")
        for other, (candidate, _) in TARGETS.items():
            activity = ("L" + candidate.replace(".", "/") + "/HomeActivity;").encode()
            require((activity in dex) == (other == variant), f"wrong activity set for {variant}")
    print(f"{apk.name} passed signature, manifest, class and resource checks.")
    return certificates[0], wallpaper


if __name__ == "__main__":
    google_cert, google_wallpaper = inspect("googletv")
    fire_cert, fire_wallpaper = inspect("firetv")
    if google_cert != fire_cert:
        raise SystemExit("The two APKs were signed with different keys.")
    if google_wallpaper != fire_wallpaper:
        raise SystemExit("The two APKs contain different wallpapers.")
    if (ROOT / "build/gridline.apk").read_bytes() != (ROOT / "build" / ARTIFACTS["googletv"]).read_bytes():
        raise SystemExit("The legacy gridline.apk alias does not match Google TV.")
