#!/usr/bin/env python3
"""Bundle the wallpaper comparison so local-preview asset paths are unnecessary."""

import argparse
import base64
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def data_url(path, mime):
    return "data:" + mime + ";base64," + base64.b64encode(path.read_bytes()).decode("ascii")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", type=Path, default=ROOT / "preview/backgrounds")
    preview = parser.parse_args().directory.resolve()
    manifest = json.loads((preview / "prompts.json").read_text())
    html = (preview / "comparison.template.html").read_text()
    font = "../../shared/res/font/share_tech_mono.ttf"
    assert html.count(font) == 1
    html = html.replace(font, data_url(ROOT / "shared/res/font/share_tech_mono.ttf", "font/ttf"))
    for variant in manifest["variants"]:
        filename = variant["file"]
        token = "file:'" + filename + "'"
        assert html.count(token) == 1, filename
        html = html.replace(token, "file:'" + data_url(preview / filename, "image/png") + "'")
    output = preview / "index.html"
    output.write_text(html)
    print(
        f"Bundled {len(manifest['variants'])} wallpapers and the font into {output} ({output.stat().st_size:,} bytes)"
    )


if __name__ == "__main__":
    main()
