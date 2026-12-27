#!/usr/bin/env python3
"""Run the Java layout, tile, history, wallpaper and redirect policies outside Android."""

import subprocess
import tempfile

from build import ROOT, jdk_home, parse_variant


def main():
    variant = parse_variant(__doc__)
    jdk = jdk_home()
    shared = ROOT / "shared/src/dev/gridline/shared"
    sources = [
        shared / "PopularityLayout.java",
        shared / "PopularitySession.java",
        shared / "OpenHistory.java",
        shared / "TileStyle.java",
        shared / "WallpaperPulse.java",
    ]
    tests = [
        "dev.gridline.shared.PopularityPolicyTest",
        "dev.gridline.shared.PopularityDecayTest",
        "dev.gridline.shared.TileStyleTest",
        "dev.gridline.shared.WallpaperPulseTest",
    ]
    if variant == "firetv":
        sources.append(ROOT / "firetv/src/dev/gridline/firetv/HomeRedirectPolicy.java")
        tests.append("dev.gridline.firetv.HomeRedirectPolicyTest")
    sources.extend(ROOT / "tests" / (test.split(".")[-1] + ".java") for test in tests)
    with tempfile.TemporaryDirectory(prefix="gridline-policy-") as output:
        subprocess.run(
            [jdk / "bin/javac", "--release", "8", "-Xlint:-options", "-d", output, *sources], check=True
        )
        for test in tests:
            subprocess.run([jdk / "bin/java", "-cp", output, test], check=True)


if __name__ == "__main__":
    main()
