# Fire TV

The Fire TV build targets Fire OS 8 on the TCL 55S551F (Amazon AFTDEC012E, Android 11). Build from the repository root with `python3 tools/build.py --variant firetv`. See [the TV runbook](../AGENTS.md#connect-to-a-tv) for connection, preview, verification and recovery.

## Differences from Google TV

- The APK is `build/sirsean-firetv.apk`, package `dev.gridline.firetv`. The manifest targets API 30. Only this APK declares `FireHomeService`.
- [HomeActivity](src/dev/gridline/firetv/HomeActivity.java) draws the grid backdrop. It also filters the Google launcher from All Apps and adds Prime Video once without resetting existing favorites. Subsequent unpins persist.
- [Home defaults](res/values/home.xml) seed YouTube, YouTube TV, Netflix, Disney+, MLB, CHSN, Plex and Prime Video. Fire's YouTube packages are `com.amazon.firetv.youtube` and `com.amazon.firetv.youtube.tv`. Prime Video is `com.amazon.firebat`.
- [OpenHistory](src/dev/gridline/shared/OpenHistory.java) stores lifetime totals. A quick Home redirect can happen before Android fully hides the launcher. A reset then remains pending until Home stops, for example after opening an app.

## Home button and Settings

Amazon remains the system Home app. [FireHomeService](src/dev/gridline/firetv/FireHomeService.java) observes Amazon launcher's window-state events for `HomeActivity_vNext` and `HomeActivity`. It can also reopen Gridline when the screen wakes. The service cannot read window contents or filter remote key presses. It needs no ongoing connection to the computer. Amazon Home may appear briefly during the redirect.

Settings can briefly show Amazon Home before `MainSettingsActivity`. [HomeRedirectPolicy](src/dev/gridline/firetv/HomeRedirectPolicy.java) allows that transition and releases the pause as soon as Settings appears. The pause expires after three seconds and a failed launch cancels it immediately. Keep the activity names and the Settings race covered when adapting to new firmware.

The Fire helper saves accessibility settings before activation, preserves other services and attempts to roll back on failure. The Fire device checker reads `SIRSEAN_FIRE_SNAPSHOT` via `dumpsys activity` because UI automation can suspend the accessibility service. Its process-restart test temporarily removes and restores the redirect.

The original approach was informed by [Home on Fire](https://github.com/toolicious/home-on-fire). Gridline implements its own service.
