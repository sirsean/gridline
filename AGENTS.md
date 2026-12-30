# Working in Gridline

Use a Linux shell in the repository root. On this machine use Ubuntu-24.04 in WSL and `cd ~/code/gridline`. Use Linux Git, Java and ADB together so the SDK, host keys and recovery files belong to the same user. See [README.md](README.md) for dependency setup.

## Where changes belong

| Directory | Responsibilities |
| --- | --- |
| `shared/src/dev/gridline/shared/` | `BaseHomeActivity` owns the UI, app/input catalog, focus, favorites and lifecycle. `TileSurface` draws the translucent circuitry using `TileStyle` for brightness and detail. `PulseBackdrop` draws the wallpaper using `WallpaperPulse` for timing and colors. `OpenHistory` tracks dated launches and computes 30-day scores. `PopularityLayout` plans cells and navigation. `PopularitySession` freezes the published grid. `PopularityStore` coalesces AtomicFile writes off the UI thread. |
| `shared/res/` | C3 Bus Lines wallpaper, icons, banner, font, license, drawables and theme. |
| `googletv/` | Google manifest, default favorites and labels, and the stable `dev.gridline.launcher.HomeActivity` entry point. |
| `firetv/` | Fire manifest, favorites, Prime Video and PS5 migrations, HDMI 1 shortcut and logo, `dev.gridline.firetv.HomeActivity`, Home service, Settings redirect policy and service XML. |
| `tools/`, `tests/`, `preview/` | Build, verification and ADB scripts, offline tests and independent browser design studies. |

Edit shared behavior once. Each APK compiles `shared/src` plus one platform's `src`. Keep wallpaper rendering, usage tracking and their resources in `shared/`. Reserve platform overrides for differences in the OS, app catalog and Home integration. AAPT2 overlays `<variant>/res` on `shared/res` and generates `dev.gridline.shared.R`. Each platform owns a complete manifest and keeps its installed `.HomeActivity` component.

- Match the existing formatting. Java uses Google Java Format's Android style (`--aosp`). Python uses Ruff with a line length of 108. Neither tool is a build dependency.
- Preserve the package IDs, signing identity, `gridline` preferences, saved favorites and hidden choices. Raising `default_home_revision` reseeds favorites. Use a targeted one-time migration for additions.
- Both apps write dated opens to their own `files/popularity-v2.bin`. When v2 is absent, read positions from `files/popularity-v1.bin` and leave it intact. Lifetime totals have no dates and must not contribute to the 30-day window. Reduce each open’s ranking weight linearly to zero at 30 days.
- Use the unweighted 30-day count from the published snapshot for tile art. Clamp only the visual level to 0–50. Keep numbers out of tile text and accessibility labels. Utility tiles stay at level zero and yellow always indicates focus. Keep the art static between bindings and focus changes.
- Preserve the first-draw gate and hidden-only publication. Never reorder or change tile artwork for pending usage during pause, focus loss, dialogs or repeated Home. Keep catalog and disk work off the UI thread. Keep the launcher offline.
- Keep the six-second, 40% pulse confined to the backdrop. Schedule frames only after the grid is ready, while the activity is resumed, the backdrop is attached and visible, and the display is on. Cancel pending frames when any condition stops holding. Use visible uptime for timing so the TV's animation scale cannot speed up the cycle.
- Do not commit `.local/`, keys, passwords, LAN endpoints, APKs, device screenshots, journals or recovery files. Check `git status --short` and `git diff --cached --check` before committing. Avoid cleaning ignored files here.

## Build and check

Run these from the root for shared changes. For a platform change run its suite and build, then check both outputs when packaging or shared code changes.

```sh
python3 -m unittest discover -s tests
python3 tools/check-native-popularity.py --variant googletv
python3 tools/check-native-popularity.py --variant firetv
node tools/check-popularity.cjs --model-only
python3 tools/build.py --variant googletv
python3 tools/build.py --variant firetv
python3 tools/check-apks.py
```

The Java suites cover tile brightness, detail and saturation, pulse timing and color depth, ranking, D-pad reachability, frozen snapshots, persistence, 30-day expiry and v1 migration on both platforms. The Fire TV suite also covers the Settings race. Python simulates deployment failures and recovery. The APK check verifies signatures, packages, SDK targets, matching wallpaper bytes, the shared pulse and tile classes, removal of the numeric label, platform isolation and the legacy alias. For browser work run `node tools/check-preview.cjs` and `node tools/check-popularity.cjs` with [Playwright configured](README.md#design-previews).

## Connect to a TV

Only use a TV when the user requests device work. Local development, commits and GitHub pushes do not require a TV. Select the requested device and use its matching helper.

| TV | Helper | Expected build and Home behavior |
| --- | --- | --- |
| TCL 85QM7K, Google TV | `tools/tv.py` | `build/sirsean-google-tv.apk`, `dev.gridline.launcher/.HomeActivity` can hold the Home role |
| TCL 55S551F, Fire OS 8, Amazon AFTDEC012E | `tools/fire_tv.py` | `build/sirsean-firetv.apk`, `dev.gridline.firetv/.HomeActivity` via an accessibility redirect over Amazon Home |

1. Wake the TV on the trusted LAN. Check its current private IPv4 address and debugging port. This checkout keeps last-known `GOOGLE_TV` and `FIRE_TV` values in ignored `.local/tvs.env`. Load them with `. .local/tvs.env`. In a fresh checkout set the selected variable to the TV's actual `IP:PORT`. The usual network debugging port is 5555. Addresses and wireless ports can change.
2. **Google TV** — Settings → System → About → select Android TV OS build seven times. Under Developer options enable network or wireless debugging. On this TCL, USB debugging may enable the network listener. If a pairing screen appears, use the pairing command below and enter the code interactively. Use the separate connection port for `GOOGLE_TV`.
3. **Fire TV** — Settings → Device & Software → About → select Your TV seven times → Back → Developer options → ADB debugging. Authorize the computer on the TV. This model uses the authorization prompt. If connections are refused after a restart, recheck the IP and toggle ADB debugging on the TV.
4. The helpers connect automatically using ADB server port **5039** and the current user's `~/.android` host keys. Use the same binary, server and user for any manual diagnostics. Keep pairing codes out of scripts and logs.

```sh
ADB="${GRIDLINE_ADB:-${GRIDLINE_TOOLS:-/tmp/gridline-tools}/platform-tools/adb}"
# Only when Google TV displays a pairing prompt, set PAIR_ENDPOINT to its pairing IP:port.
"$ADB" -P 5039 pair "$PAIR_ENDPOINT"
```

## Load an update

Before building for an existing installation, check for the original `.local/launcher.jks` and `.local/launcher.pass` plus the TV's recovery folder. A fresh clone generates a different development key. Recover missing originals before updating. Never uninstall, clear data or recreate a baseline to work around a failed update.

Run only the chosen block, one step at a time. **Inspect first** and confirm the reported model, firmware and recovery path. Stop on mismatch. **Preview installs and opens the APK** with `--no-incremental -r` and saves a screenshot. It leaves Home selection and redirect settings alone. A normal update ends with verification.

### Google TV

```sh
python3 tools/tv.py --device "$GOOGLE_TV" inspect
python3 tools/build.py --variant googletv
python3 tools/tv.py --device "$GOOGLE_TV" preview
python3 tools/tv.py --device "$GOOGLE_TV" inspect
```

Review `preview.png` in the reported private folder. For a previously activated launcher confirm `current_home` resolves to `dev.gridline.launcher` and test Home from another app.

### Fire TV

```sh
python3 tools/fire_tv.py --device "$FIRE_TV" inspect
python3 tools/build.py --variant firetv
python3 tools/fire_tv.py --device "$FIRE_TV" preview
# For a previously enabled redirect, verify binding and send Wake/Home.
python3 tools/fire_tv.py --device "$FIRE_TV" verify
```

Review `firetv-preview.png`. Amazon remains the OS Home. Confirm Settings opens and an immediate Home press returns. See [Fire TV notes](firetv/README.md) for the service and its recovery behavior.

For either TV check favorites, translucent tile artwork, yellow D-pad focus, OK and long OK/Menu, Back, All Apps, Settings and return from an app. Check relevant inputs if in scope. Report what was actually tested. A signed APK alone cannot confirm on-TV behavior.

## Change or restore Home

Only perform the requested action on the selected TV. Activation requires the **exact previewed APK**. Review the screenshot and controls before switching Home. Keep ADB available for recovery.

- **Google activation** — `python3 tools/tv.py --device "$GOOGLE_TV" activate`. If Home priority blocks the role change, this can disable LauncherX and Setup Wraith for the current user after saving their states in `.local/<identity>/baseline.json`. Never disable packages manually. The optional `snappier` action changes global animation scales and is separate from installation.
- **Google restore** — `python3 tools/tv.py --device "$GOOGLE_TV" restore` restores the saved launcher, package/component states and animation settings.
- **Fire activation** — `python3 tools/fire_tv.py --device "$FIRE_TV" activate` saves accessibility state in `.local/<identity>/firetv-control.json` and enables only Gridline's redirect. Run `verify` afterward. Never disable Amazon packages.
- **Fire restore** — `python3 tools/fire_tv.py --device "$FIRE_TV" restore` removes the redirect while retaining other enabled services.

Both restores keep the app and preferences. After activation, check Home from other apps, standby/wake and, when authorized, a normal restart. If verification fails, retain the original recovery files and action journals. Check the device state before trying further changes.

## Destructive on-device tests

Use only for explicitly requested QA on a device with disposable, zero history. Both suites launch apps, restart the launcher and reset usage data. The checks use `dumpsys activity <component> gridline-test` to compare each tile’s visual level with its published count and to check recorded usage across all apps before starting. Routine dumps omit this data. Fire's basic phase temporarily changes accessibility settings. Run `inspect` with the matching deployment helper first to connect and confirm the device.

```sh
# Google TV, ten default favorites. Includes automatic reset.
python3 tools/check-tv-popularity.py --device "$GOOGLE_TV"

# Fire TV, nine default favorites including PS5. The inspect phase alone reads diagnostics.
python3 tools/check-fire-tv-popularity.py --device "$FIRE_TV" --phase inspect
python3 tools/check-fire-tv-popularity.py --device "$FIRE_TV" --phase basic
# Confirm the visible Reset dialog on the TV before finishing.
python3 tools/check-fire-tv-popularity.py --device "$FIRE_TV" --phase finish
```

Keep all evidence in `.local/<identity>/`. Identity is derived from manufacturer, serial and Android user, so an IP change does not require a new baseline.
