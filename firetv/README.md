# Fire TV

The Fire TV build targets Fire OS 8 on the TCL 55S551F (Amazon AFTDEC012E, Android 11). Build from the repository root with `python3 tools/build.py --variant firetv`. See [the TV runbook](../AGENTS.md#connect-to-a-tv) for connection, preview, verification and recovery.

## Differences from Google TV

- The APK is `build/sirsean-firetv.apk`, package `dev.gridline.firetv`. The manifest targets API 30. Only this APK declares `FireHomeService`.
- [HomeActivity](src/dev/gridline/firetv/HomeActivity.java) filters the Google launcher from All Apps and adds Prime Video once without resetting existing favorites. Subsequent unpins persist.
- [Home defaults](res/values/home.xml) seed YouTube, YouTube TV, Netflix, Disney+, MLB, CHSN, Plex, Prime Video and PS5. Fire's YouTube packages are `com.amazon.firetv.youtube` and `com.amazon.firetv.youtube.tv`. Prime Video is `com.amazon.firebat`.

## PS5 shortcut

Select **PS5** to switch to HDMI 1 on the TCL 55S551F. This Fire TV profile uses the physical input `com.mediatek.tis/.HdmiInputService/HW2` so the shortcut stays available even when the console's CEC entry disappears. The port assignment is specific to this setup. If adapting the build, check `dumpsys hdmi_control` and `dumpsys tv_input` before changing `ps5_input` in [home.xml](res/values/home.xml).

Version 0.4.1 adds the shortcut once without reseeding favorites. Hold OK to unpin it or pin it again from **Inputs**. If the console is asleep, wake it with the controller. Back or Home returns to Gridline.

On this TV the standard passthrough intent opens channel setup. [Ps5Activity](src/dev/gridline/firetv/Ps5Activity.java) uses Android's [TvView](https://developer.android.com/reference/android/media/tv/TvView) to tune HDMI 1 full-screen, then releases the input when the activity stops. For verification, look for a live `inputId: com.mediatek.tis/.HdmiInputService/HW2` session under `sessionStateMap` in `dumpsys tv_input`. The static port list alone cannot confirm tuning.

The [PS5 artwork](https://commons.wikimedia.org/wiki/File:PlayStation_5_logo_and_wordmark.svg) is from Sony Interactive Entertainment. PlayStation and PS5 are Sony Interactive Entertainment trademarks.

## Upgrading from 0.2.0

Both variants share the pulsing C3 Bus Lines wallpaper, translucent circuit tiles and [30-day history](../shared/src/dev/gridline/shared/OpenHistory.java). The first launch after upgrading from 0.2.0 reads saved positions from `popularity-v1.bin`. Lifetime totals lack timestamps, so recent counts start at zero. New opens and positions go to `popularity-v2.bin`. The original file, favorites and hidden choices are preserved.

A quick Home redirect can happen before Android fully hides the launcher. A reset then remains pending until Home stops, for example after opening an app.

## Home button and Settings

Amazon remains the system Home app. [FireHomeService](src/dev/gridline/firetv/FireHomeService.java) observes Amazon launcher's window-state events for `HomeActivity_vNext` and `HomeActivity`. It can also reopen Gridline when the screen wakes. The service cannot read window contents or filter remote key presses. It needs no ongoing connection to the computer. Amazon Home may appear briefly during the redirect.

Settings can briefly show Amazon Home before `MainSettingsActivity`. [HomeRedirectPolicy](src/dev/gridline/firetv/HomeRedirectPolicy.java) allows that transition and releases the pause as soon as Settings appears. The pause expires after three seconds and a failed launch cancels it immediately. Keep the activity names and the Settings race covered when adapting to new firmware.

The Fire helper saves accessibility settings before activation, preserves other services and attempts to roll back on failure. The Fire device checker requests `GRIDLINE_HOME_SNAPSHOT` via `dumpsys activity dev.gridline.firetv/.HomeActivity gridline-test` because UI automation can suspend the accessibility service. Its process-restart test temporarily removes and restores the redirect.

The original approach was informed by [Home on Fire](https://github.com/toolicious/home-on-fire). Gridline implements its own service.
