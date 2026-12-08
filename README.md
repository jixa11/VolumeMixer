# Volume Mixer for Android 🎚️

**Per-app volume control for Android, without root.** Play a game at 80% and keep your music at 20%, the way the Windows volume mixer works.

[فارسی](README.fa.md)

## Why doesn't Android already have this?

Android sets volume per **stream** (media, ring, alarm…), not per **app**. A game and Spotify both play on the *media* stream, so one slider moves both. Real per-app volume needs system privileges that only the phone maker has. Samsung's *SoundAssistant* can do it because it's a system app. Other apps on the store need root.

## How this app works (no root)

Android lets any app attach an **audio effect** to another app's audio session. Equalizer apps already rely on this. Volume Mixer attaches a `DynamicsProcessing` effect to each app's session and uses only its input-gain stage, which turns it into a volume knob for that app.

It finds each app's session in two ways:

| Mode | Setup | Which apps |
|---|---|---|
| **Basic** | none | Music players that announce their session for equalizers: Spotify, YouTube Music, Poweramp, VLC, Samsung Music, and others |
| **Full control** | one ADB command (again after each reboot) | Every app that plays audio, games and browsers included |

Full control is started with one command; the exact path is shown in the app:

```
adb shell sh /storage/emulated/0/Android/data/io.github.volumemixer/files/start.sh
```

The script does two things:

1. It grants the `DUMP` permission, so the app can read `dumpsys audio` and see which app is playing. This permission survives reboots.
2. It starts a tiny helper (`helper/Helper.kt`, run with `app_process` as the shell user) that listens only on `127.0.0.1` and only answers this app. On Samsung phones it uses the system's own per-app volume, the one Sound Assistant uses. That volume covers **every** sound of an app (SoundPool, AAudio and OpenSL games included), applies instantly, and works while the app is silent. The helper stops when the phone restarts, so run the command again after a reboot. Until you do, the app falls back to basic control.

Without a computer, enable **Wireless debugging** and run `sh /storage/emulated/0/Android/data/io.github.volumemixer/files/start.sh` in [LADB](https://github.com/tytydraco/LADB) or in aShell with [Shizuku](https://shizuku.rikka.app/).

### Volume-key popup

Turn on **Volume Mixer popup** in Accessibility settings, and the volume keys show the mixer instead of the system panel. Press **⋯** in the popup to expand it into a full mixer, with one slider for media and one for each app that is playing. During calls the keys still work as usual. The accessibility service only listens to the volume keys and never reads screen content.

> On Android 13+, an APK installed from a file may show "Restricted setting". To fix it, open App info → ⋮ → *Allow restricted settings*.

### Typical use

1. Set the phone's media volume to the level you want for the **game** (the top slider).
2. Play music and lower the **music app's** slider (for example to 20%).
3. Keep the mixer on (it runs as a small foreground notification).

## Known limitations

- Works on Android 9+ (API 28, for `DynamicsProcessing`).
- Some games use low-latency audio paths (AAudio MMAP / "fast" tracks) that skip effects. Those apps can't be controlled and are labeled as such.
- In basic mode, start the mixer **before** you start the music. If an app is missing, pause and play again.
- Sliders only lower volume relative to the media volume (0–100%); they don't boost.
- If another equalizer app (Wavelet, etc.) is active on the same app, the two may conflict.

## Build

Requirements: JDK 17, Android SDK 35. Open the folder in Android Studio, or run:

```
gradle assembleDebug
```

To sign release builds, create a `keystore.properties` file in the project root (it is git-ignored) with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`, then run `gradle assembleRelease` or `gradle bundleRelease` for Google Play.

GitHub Actions builds a debug APK on every push (`.github/workflows/build.yml`).

## Project layout

```
app/src/main/java/io/github/volumemixer/
  audio/SessionGain.kt      DynamicsProcessing volume effect on one session
  audio/MixerEngine.kt      sessions ↔ apps ↔ saved volumes
  audio/DumpsysScanner.kt   finds every playing app via dumpsys audio
  helper/Helper.kt          ADB-started helper: Samsung per-app volume
  helper/HelperClient.kt    app side of the helper (127.0.0.1)
  audio/VolumeStore.kt      per-app saved volume / mute
  service/MixerService.kt   foreground service: session broadcasts + playback watcher
  ui/                       Jetpack Compose UI (English + Persian)
```

## License

MIT © 2026 Ali Asad (Jixa)
