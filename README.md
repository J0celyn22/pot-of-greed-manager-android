# Pot of Greed Manager (Mobile)

An Android app that uses the phone camera to recognize a Yu-Gi-Oh! card and tell you whether it is still on your **OuicheList** (the list of cards you want to get). It is the phone companion of [Pot of Greed Manager (Desktop)](https://github.com/J0celyn22/pot-of-greed-manager).

> Unofficial fan project. Not affiliated with, endorsed by, or sponsored by Konami or any Yu-Gi-Oh! rights holder. See [Disclaimer](#disclaimer).

<!-- TODO: add screenshots under docs/screenshots/ and keep or rename the paths below. -->
![Scanner screen](docs/screenshots/scanner.jpg)
![Result sheet](docs/screenshots/result-sheet.png)

## What it does

- Reads the OuicheList that the Desktop app writes (see [Supported files](#supported-files)).
- Looks at a card through the camera, detects it, identifies it, and shows whether it is wanted and with which requirements.
- Works in **Live** mode (continuous) or **Scan** mode (on demand), and shows one card (**Single**) or several at once (**Binder**).
- Builds its own card database on the phone from public sources, with card names in the languages you choose and card images to compare with the card in your hand.
- Recognition runs **on the device**, with no server.

The screen layout and the rules for the result sheet are written down in `docs/spec/mobile-display.md`.

## How it relates to the Desktop app

The phone **only reads** what the Desktop writes. Nothing goes back from the phone to the Desktop.

1. On the Desktop, save the OuicheList. It writes `OuicheListCompact.txt` (format 2: a `#missing` section for cards to get, then an `#upgrade` section for owned cards that are below the wanted condition or rarity).
2. Copy that file to the phone yourself (manual transfer).
3. In the phone app, use **Import** and pick the file.

The Desktop exports **no card pack**: the phone downloads the same source files as the Desktop and builds its own database.

## Requirements

**To run:**

- An Android phone running **Android 16 (API level 36) or later**, with a camera.
- An **arm64** device (the build only includes `arm64-v8a`).
- Two ONNX model files and a label file that are **not part of this repository** (see [Model files](#model-files)).

**To build:**

- Android Studio recent enough for Android Gradle Plugin 9.5.3, with the Android SDK **platform 37** installed.
- The Gradle wrapper (Gradle 9.6.0) is included. The build asks for a **JDK 25** toolchain, which Gradle can download automatically (it needs internet the first time).

## Build and install

These commands were read from the build files. They were **not executed** while writing this README.

Debug build from the repository root (PowerShell on Windows):

```powershell
.\gradlew.bat assembleDebug
```

On macOS/Linux use `./gradlew assembleDebug`. To install on a connected device with USB debugging enabled:

```powershell
.\gradlew.bat installDebug
```

You can also open the project in Android Studio and run the `app` configuration. No prebuilt APK is referenced in this repository, so build from source.

## Model files

The scanner needs three files that you provide. Put them in the app's files folder on the phone, `Android/data/io.github.j0celyn22.potofgreedmanager/files/` (the app also looks in its internal files folder):

| File | Role |
|---|---|
| `ygo_yolo.onnx` | Card detector (input 640 x 640). |
| `classifier_int8.onnx` | Card classifier (input 224 x 224). |
| `labels.json` | JSON array of label strings, one per class; each label ends with `-` followed by the card's passcode. |

The code reproduces the detection and classification pipeline of the [Draw2](https://github.com/HichTala/draw2) project (oriented-box detector, then image classifier). Draw2's code and published model are under the AGPL-3.0, which can affect what you may do with models and code derived from it; see [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) before you obtain or share model files.

## Supported files

| File | Status |
|---|---|
| `OuicheListCompact.txt` (first line `#OuicheList compact format N`) | **Main format.** |
| JSON list with `"format": "pot-of-greed-ouichelist-mobile"` and `format_version` 1 (written by the Desktop's temporary "OuicheList mobile" button, `.txt` extension) | Still accepted. It will stop being needed when that Desktop button is removed. |

A file that cannot be read is refused as a whole, with the reason shown, and the current list stays in place. A new import replaces the previous list.

## Offline behavior

- **Scanning and list checking work offline** once the models, the card database, and the images are on the phone.
- **Needs a network:** building and updating the card database, and downloading card images. Bulk downloads are gated by a Wi-Fi rule (the app asks for Wi-Fi); the details are in `docs/spec/mobile-card-database.md`.
- Images are downloaded once and kept on the phone.

## Permissions

| Permission | Why |
|---|---|
| `CAMERA` (and the app requires a camera) | Scanning cards. |
| `INTERNET` | Downloading card data and images. |
| `ACCESS_NETWORK_STATE` | Checking the connection type for the Wi-Fi rule. |

Importing a list uses the system file picker, so the app does not ask for storage permission.

## Data sources

| Source | Used for | Link |
|---|---|---|
| YGOPRODeck API | Card database (`cardinfo.php`) | https://db.ygoprodeck.com/api/v7 |
| YGOPRODeck images | Card images, by image id | https://images.ygoprodeck.com |
| YGOResources | Card names by language | https://db.ygoresources.com |

See [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) for the terms of each source.

## Project status

Early development, version `1.0` (version code 1), by one person. According to the specification dated 2026-12-12, version 4 of the app was built and run by the author on one phone (Redmi Note 13 Pro+) before the on-phone card database existed; everything involving card names and images had **not yet been tested on a phone** at that date. The repository records no testing on other devices. This README describes the current state only.

## Reporting an issue

Open an issue at https://github.com/J0celyn22/pot-of-greed-manager-android/issues. Please include your phone model, Android version, the app version, what you did, and what you expected. Do not attach personal list files unless you are happy to share them.

## License

**Not chosen yet.** Until a license file is added, the code is not licensed for reuse. **Please read the flag in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) first**: the scanning code is modeled on AGPL-3.0 projects, which may limit which license can be chosen.

## Credits

Built with [Jetpack Compose](https://developer.android.com/jetpack/compose) and AndroidX, [CameraX](https://developer.android.com/media/camera/camerax), [ONNX Runtime](https://github.com/microsoft/onnxruntime) and [Kotlin](https://kotlinlang.org/).

The scanning pipeline follows [Draw2](https://github.com/HichTala/draw2) by HichTala and uses ideas and algorithms from [Ultralytics](https://github.com/ultralytics/ultralytics) (YOLO) and [OpenCV](https://opencv.org/).

Card data and images come from [YGOPRODeck](https://ygoprodeck.com/) and [YGOResources](https://db.ygoresources.com).

Full list, versions and licenses: [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).

## Disclaimer

Pot of Greed Manager is an unofficial, non-commercial fan project. It is not affiliated with, endorsed by, or sponsored by Konami. Yu-Gi-Oh! and the related names, card names, card text and card artwork are trademarks and/or copyrighted works of their respective owners.

This repository does not contain card data, card images, or the recognition models; card data and images are downloaded at run time from the third-party sources listed above, for the user's own use.
