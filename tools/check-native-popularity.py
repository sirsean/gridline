#!/usr/bin/env python3
"""Run the actual Java layout, history and redirect policies outside Android."""

import subprocess
import tempfile

from build import ROOT, jdk_home, parse_variant


def main():
    variant = parse_variant(__doc__)
    jdk = jdk_home()
    shared = ROOT / "shared/src/dev/gridline/shared"
    platform = ROOT / variant / "src/dev/gridline"
    sources = [
        shared / "PopularityLayout.java",
        shared / "PopularitySession.java",
        platform / "shared/OpenHistory.java",
    ]
    tests = ["dev.gridline.shared.PopularityPolicyTest"]
    if variant == "googletv":
        tests.append("dev.gridline.shared.PopularityDecayTest")
    else:
        sources.append(platform / "firetv/HomeRedirectPolicy.java")
        tests.extend(
            ["dev.gridline.shared.LifetimeHistoryTest", "dev.gridline.firetv.HomeRedirectPolicyTest"]
        )
    sources.extend(ROOT / "tests" / (test.split(".")[-1] + ".java") for test in tests)
    with tempfile.TemporaryDirectory(prefix="gridline-policy-") as output:
        subprocess.run(
            [jdk / "bin/javac", "--release", "8", "-Xlint:-options", "-d", output, *sources], check=True
        )
        for test in tests:
            subprocess.run([jdk / "bin/java", "-cp", output, test], check=True)


if __name__ == "__main__":
    main()
