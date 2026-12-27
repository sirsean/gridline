#!/usr/bin/env python3
"""Build a signed native APK from shared and one platform source set."""

import argparse
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
TOOLS = Path(os.environ.get("GRIDLINE_TOOLS", "/tmp/gridline-tools"))
ANDROID = Path(os.environ.get("GRIDLINE_ANDROID", TOOLS / "android-35"))
BUILD_TOOLS = Path(os.environ.get("GRIDLINE_BUILD_TOOLS", TOOLS / "android-15"))
STATE = ROOT / ".local"
ARTIFACTS = {"googletv": "sirsean-google-tv.apk", "firetv": "sirsean-firetv.apk"}


def jdk_home():
    if "GRIDLINE_JAVA" in os.environ:
        return Path(os.environ["GRIDLINE_JAVA"])
    for path in sorted(TOOLS.glob("jdk-*")):
        if (path / "bin/javac").is_file():
            return path
    if "JAVA_HOME" in os.environ:
        return Path(os.environ["JAVA_HOME"])
    if shutil.which("javac"):
        return Path(shutil.which("javac")).resolve().parents[1]
    raise SystemExit("Set GRIDLINE_JAVA to a JDK 21 installation.")


def parse_variant(description):
    parser = argparse.ArgumentParser(description=description)
    parser.add_argument(
        "--variant",
        choices=[*ARTIFACTS, "google"],
        default="googletv",
        help="Default: googletv (google is a compatibility alias)",
    )
    name = parser.parse_args().variant
    return "googletv" if name == "google" else name


def signing_files(java, run):
    STATE.mkdir(mode=0o700, exist_ok=True)
    key = STATE / "launcher.jks"
    password = STATE / "launcher.pass"
    if key.is_file() and password.is_file():
        return key, password
    if (
        key.exists()
        or password.exists()
        or any(STATE.glob("*/baseline.json"))
        or any(STATE.glob("*/firetv-control.json"))
    ):
        raise SystemExit(
            "Restore the original .local/launcher.jks and .local/launcher.pass before updating an installation."
        )
    print("Creating a local development key. It cannot update APKs signed on another checkout.")
    with password.open("x") as stream:
        password.chmod(0o600)
        stream.write(secrets.token_hex(24) + "\n")
    run(
        java / "bin/keytool",
        "-genkeypair",
        "-keystore",
        key,
        "-storepass:file",
        password,
        "-keypass:file",
        password,
        "-alias",
        "gridline",
        "-keyalg",
        "RSA",
        "-keysize",
        "3072",
        "-validity",
        "10000",
        "-dname",
        "CN=Gridline Local Build",
    )
    key.chmod(0o600)
    return key, password


def main():
    variant = parse_variant(__doc__)
    java = jdk_home()
    jar = ANDROID / "android.jar"
    shared = ROOT / "shared"
    platform = ROOT / variant
    out = ROOT / "build" / variant
    for path in [
        java / "bin/javac",
        jar,
        *(BUILD_TOOLS / tool for tool in ("aapt2", "d8", "zipalign", "apksigner")),
    ]:
        if not path.is_file():
            raise SystemExit(f"Missing build dependency: {path}. See README.md for SDK settings.")

    def run(*args):
        subprocess.run(
            list(map(str, args)),
            check=True,
            env={**os.environ, "JAVA_HOME": str(java), "PATH": f"{java / 'bin'}:{os.environ['PATH']}"},
        )

    out.mkdir(parents=True, exist_ok=True)
    for name in ["generated", "classes", "dex"]:
        directory = out / name
        if directory.exists():
            shutil.rmtree(directory)
        directory.mkdir()

    for source in [shared, platform]:
        run(BUILD_TOOLS / "aapt2", "compile", "--dir", source / "res", "-o", out / f"{source.name}.zip")
    # Keep Android's package/component names in the manifest. Both Java source
    # sets import the same R class, generated from the merged resources.
    run(
        BUILD_TOOLS / "aapt2",
        "link",
        "-o",
        out / "resources.apk",
        "-I",
        jar,
        "--manifest",
        platform / "AndroidManifest.xml",
        "--java",
        out / "generated",
        "--custom-package",
        "dev.gridline.shared",
        out / "shared.zip",
        "--auto-add-overlay",
        "-R",
        out / f"{variant}.zip",
    )
    sources = [
        file
        for folder in [shared / "src", platform / "src", out / "generated"]
        for file in sorted(folder.rglob("*.java"))
    ]
    run(
        java / "bin/javac",
        "--release",
        "8",
        "-Xlint:-options",
        "-classpath",
        jar,
        "-d",
        out / "classes",
        *sources,
    )
    run(
        BUILD_TOOLS / "d8",
        "--min-api",
        "26",
        "--lib",
        jar,
        "--output",
        out / "dex",
        *sorted((out / "classes").rglob("*.class")),
    )
    unsigned = out / "unsigned.apk"
    shutil.copyfile(out / "resources.apk", unsigned)
    with zipfile.ZipFile(unsigned, "a", zipfile.ZIP_DEFLATED) as archive:
        for dex in sorted((out / "dex").glob("*.dex")):
            archive.write(dex, dex.name)
    run(BUILD_TOOLS / "zipalign", "-f", "4", unsigned, out / "aligned.apk")

    key, password = signing_files(java, run)
    signed = out / "gridline.apk"
    run(
        BUILD_TOOLS / "apksigner",
        "sign",
        "--ks",
        key,
        "--ks-pass",
        f"file:{password}",
        "--out",
        signed,
        out / "aligned.apk",
    )
    run(BUILD_TOOLS / "apksigner", "verify", "--verbose", signed)
    artifact = ROOT / "build" / ARTIFACTS[variant]
    shutil.copy2(signed, artifact)
    if variant == "googletv":
        shutil.copy2(signed, ROOT / "build/gridline.apk")
    print(f"Built: {artifact} ({artifact.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
