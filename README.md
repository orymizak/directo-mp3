<p align="center">
  <img src="iconos-mp3/canonicos/logo-transparente-1024.png" alt="Directo MP3" width="400">
</p>

<p align="center">
  <b>Music player for Android and Android TV, with your local library and optional online search.</b><br>
  Android 7.0+ (Phone, Tablet &amp; Android TV)
</p>

<p align="center">
  <b>English</b> · <a href="README.es.md">Español</a> · <a href="README.pt.md">Português</a>
</p>

---

## Overview

Directo MP3 is a lightweight, ad-free music player designed for Android phones, tablets, and
Android TV. Play music stored on your device or USB drives, organize your collection with
playlists and favorites, and optionally search, stream, or download tracks online—all from one
clean interface.

The app always opens directly on your local music and works completely offline unless you choose
to use online search.

## Features

- **Local & USB music:** automatically finds music on your device and lets you pick folders from
  external storage or USB drives.
- **Built for both touch and TV remotes:** navigation drawer and horizontal swipe on phones and
  tablets; full D-pad remote-control navigation on Android TV.
- **List & grid views:** switch between compact lists and album-art grids.
- **Full-featured player:** background playback, queue, shuffle, repeat modes, sleep timer,
  full-screen cover art, and dynamic artist backgrounds.
- **Your collection, organized:** custom playlists (with drag/reorder and multi-select),
  favorites, and playback history.
- **Automatic artwork & info:** fills in missing album covers and track details automatically.
- **Optional online search & downloads:** search, play, and download tracks from YouTube,
  SoundCloud, and Bandcamp with a built-in download manager (can be turned on or off in Settings).
- **Multilingual:** available in English, Spanish, and Portuguese, with adjustable interface size
  on TV.
- **In-app updates:** notifies you when a new release is available and verifies downloads
  automatically.

## Download & Install

1. Download the latest `.apk` from [Releases](https://github.com/orymizak/directo-mp3/releases).
2. Open the file on your Android phone, tablet, or Android TV (the same universal APK works on all
   of them) and allow installs from unknown sources if prompted.
3. Grant audio storage permission when you first open the app so it can scan your music.

Future updates can be checked and installed directly from **Settings › General › Check for updates
now**.

## Requirements

- **Android or Android TV 7.0+** (phone, tablet, or TV)

## Credits & License

Directo MP3 is open-source software licensed under [GPL-3.0](LICENSE). Full third-party credits
and licenses are listed in [`LICENCIAS.md`](LICENCIAS.md), including:

- [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0)
- [AndroidX Media3 / ExoPlayer](https://github.com/androidx/media) & [OkHttp](https://github.com/square/okhttp) (Apache-2.0)
- [Material Design Icons](https://github.com/Templarian/MaterialDesign) (Apache-2.0)
- Dynamic artist photos from Wikimedia Commons / Wikidata (individual credits shown in **Settings › About › Credits**)

<details>
<summary>Building from source (for developers)</summary>

Requires JDK 17 and Android SDK (`compileSdk 34`).

```bash
./gradlew assembleDebug    # Debug APK
./gradlew assembleRelease  # Release APK (sign with your keystore before installing)
```

- UI strings are generated from `scripts/i18n/strings.py` (`python3 scripts/i18n/strings.py`).
- Release signing reads `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and
  `RELEASE_KEY_PASSWORD` from Gradle properties or environment variables.
- Releases should attach both the signed `.apk` and `SHA256SUMS.txt` (`shasum -a 256 *.apk > SHA256SUMS.txt`).

</details>
