# Gridline

Gridline is a native Android TV launcher. It appears on the TV as **sirsean**. Use the remote to open a favorite, browse installed apps, switch inputs, or reach system settings. It runs offline with local icons, a bundled font, and no analytics or ad SDKs.

| Build | Package | Version | Target SDK | Signed output |
| --- | --- | --- | --- | --- |
| [Google TV](googletv/) | `dev.gridline.launcher` | 0.4.0 (5) | 35 | `build/sirsean-google-tv.apk` |
| [Fire TV](firetv/) | `dev.gridline.firetv` | 0.4.1 (5) | 30 | `build/sirsean-firetv.apk` |

Both builds support API 26 and up. Each keeps its own preferences and usage history. See [AGENTS.md](AGENTS.md) for the development workflow, tests, TV connections, installation and recovery.

## Using Home

- **Arrows and OK** navigate and open tiles. **Back** returns to Home.
- **Hold OK or press Menu on an app** to pin, unpin, hide, or open app info. All Apps has a control to restore hidden apps.
- **Hold OK on Home or Settings** to choose **Reset usage history** and clear learned positions. Menu also works with a header control focused. Reset preserves favorites.
- **Inputs** prefers CEC entries over duplicate HDMI ports. The [Fire TV configuration](firetv/README.md#ps5-shortcut) pins HDMI 1 as **PS5**. Some TVs reserve input switching for the physical Input button.

The highest-ranked favorite starts in the center. The next four are one arrow away. Apps keep their slots when they stay at the same distance. Only successful launcher-initiated app or input requests count. Settings, dedicated remote app buttons, and Home presses do not. Changes appear after Home is fully hidden so tiles never move under the remote cursor.

The teal and magenta lines in the C3 Bus Lines wallpaper pulse at 40% strength on a six-second cycle. The pulse pauses when the launcher is hidden or the screen turns off, then continues where it left off. Both builds show the static wallpaper when Android animations are disabled.

Apps and inputs you haven't opened in the last 30 days have a plain charcoal tile. The first open lights a cyan corner. As you use the app more, the tile shifts from blue to teal, with one circuit trace at five opens and a second at fifteen. A magenta accent appears at 25 opens. The effect peaks at 50 and recedes as older opens expire. Exact counts stay out of tile text and accessibility labels. Yellow marks the remote selection.

Opens beyond 50 still influence ranking. A new open has full ranking weight, half at 15 days and zero at 30 days. An older favorite can have more opens and still rank below a recently used one.

When upgrading from lifetime tracking, Gridline keeps favorites and learned positions. The 30-day counts start at zero because the earlier totals have no dates. The original history file stays on the device.

Google TV can become the system Home app. Fire TV leaves Amazon Home in place and offers an optional [Home button redirect](firetv/README.md).

## Build on Linux or WSL

Use Python 3.10+, JDK 21, Android SDK platform 35 and build-tools 35.0.0. No Gradle or third-party Android runtime is required. ADB is only needed for work on a TV.

For a standard Android SDK installation, set `ANDROID_HOME` and `JAVA_HOME` first, then run the following in the same shell. If the SDK packages are already installed, skip the `sdkmanager` line.

```sh
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
export GRIDLINE_JAVA="$JAVA_HOME"
export GRIDLINE_ANDROID="$ANDROID_HOME/platforms/android-35"
export GRIDLINE_BUILD_TOOLS="$ANDROID_HOME/build-tools/35.0.0"
export GRIDLINE_ADB="$ANDROID_HOME/platform-tools/adb"
```

The original WSL setup also works with no exports. Under `GRIDLINE_TOOLS` (default `/tmp/gridline-tools`), the scripts look for `jdk-*/`, `android-35/android.jar`, `android-15/` (the extracted build-tools archive), and `platform-tools/adb`. The explicit overrides above take precedence. Temporary tools can disappear after a reboot.

**Existing installations** require the original `.local/launcher.jks` and its one-line `.local/launcher.pass`. Restore these privately along with the per-TV recovery folders before building on another computer. An empty checkout creates its own development key on the first build. That key cannot update either existing installation. Never uninstall a launcher or clear data to fix a signature mismatch.

```sh
python3 tools/build.py --variant googletv
python3 tools/build.py --variant firetv
python3 tools/check-apks.py
```

Builds use AAPT2, javac, D8, zipalign and apksigner. Each compiles `shared/` plus exactly one platform directory into `build/<variant>/`. The platform manifest owns the package and SDK versions. Its resources overlay shared resources. The Google TV build also writes the legacy `build/gridline.apk` alias. Omitting `--variant` or using `--variant google` selects Google TV.

## Test without a TV

```sh
python3 -m unittest discover -s tests
python3 tools/check-native-popularity.py --variant googletv
python3 tools/check-native-popularity.py --variant firetv
node tools/check-popularity.cjs --model-only
```

The Python tests simulate ADB recovery and check diagnostic snapshots. The Java tests compile the actual native policies without an Android SDK. The Node.js simulation checks the browser model separately.

## Design previews

Open [the center-first preview](preview/popularity.html) locally, or append `?zero` to start with zero counts. Edit a sample count, then select **Cover Home** and **Home** to preview the new tile art and positions. [The original grid](preview/index.html) is an earlier design. The mockups never connect to a TV. For browser tests, use Node.js 22 and Playwright with Chromium. For example, from the repository root:

```sh
npm install --prefix .local/browser --no-save --package-lock=false playwright
.local/browser/node_modules/.bin/playwright install chromium
export GRIDLINE_PLAYWRIGHT="$PWD/.local/browser/node_modules/playwright"
node tools/check-preview.cjs
node tools/check-popularity.cjs
```

`GRIDLINE_BROWSER` can point to an existing Chromium executable. Browser screenshots are ignored. The wallpaper directories contain editable templates, prompts, and PNGs. Open a `comparison.template.html` directly or generate portable copies with embedded assets.

```sh
for directory in preview/*/; do
  python3 tools/build-background-preview.py --directory "$directory"
done
```

The checked-in icon and banner can be regenerated intentionally with JDK 21 via `java -Djava.awt.headless=true tools/CreateAssets.java .`.

## License

Gridline is distributed under the [MIT License](LICENSE).

The bundled [Share Tech Mono font](shared/res/font) is licensed separately under the [SIL Open Font License 1.1](shared/res/raw/share_tech_mono_ofl.txt).
