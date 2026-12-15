# Third-party licenses and data sources: Pot of Greed Manager (Mobile)

**This document is information, not legal advice.** It was prepared on 2026-12-15 from `app/build.gradle.kts`, `gradle/libs.versions.toml`, `settings.gradle.kts` and the source tree at the `master` snapshot of that day.

**How it was checked.** Dependencies were taken from the build files (direct dependencies only). Each license was read from the **official source repository** (links below), on the default branch unless a tag is named. Anything that could not be verified is marked **not verified**.

Contents: [1. Libraries shipped in the app](#1-libraries-shipped-in-the-app) · [2. Test and debug only](#2-test-and-debug-only) · [3. Build tools](#3-build-tools) · [4. Code and models the scanner is based on](#4-code-and-models-the-scanner-is-based-on) · [5. Data sources and their terms](#5-data-sources-and-their-terms) · [6. Other files](#6-other-files-in-the-repository) · [7. Points for the owner to decide](#7-points-flagged-for-the-owners-decision)

## 1. Libraries shipped in the app

| Library | Version | Link | License (SPDX) | What it asks of you |
|---|---|---|---|---|
| AndroidX Compose (`compose-bom`; `ui`, `ui-graphics`, `ui-tooling-preview`, `material3`) | BOM 2026.02.01 | https://github.com/androidx/androidx | `Apache-2.0` (`LICENSE.txt` on `androidx-main`) | Keep the license text; keep any `NOTICE` text; state changes to modified files. |
| AndroidX `activity-compose` | 1.13.0 | same | `Apache-2.0` | same |
| AndroidX `core-ktx` | 1.19.1 | same | `Apache-2.0` | same |
| AndroidX `lifecycle-runtime-ktx` | 2.11.1 | same | `Apache-2.0` | same |
| AndroidX CameraX `camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view` | 1.6.2 | same | `Apache-2.0` | same |
| ONNX Runtime for Android `onnxruntime-android` | 1.27.0 | https://github.com/microsoft/onnxruntime | `MIT` (`LICENSE` on `main`) | Keep the copyright and license notice. The project also publishes a long `ThirdPartyNotices.txt` (about 330 KB) for components bundled in its binaries; **not reviewed**, see flag M3. |
| Kotlin standard library (Kotlin 2.2.10) | 2.2.10 | https://github.com/JetBrains/kotlin | `Apache-2.0` (`license/LICENSE.txt` on `master`) | Keep the license text. |

The Gradle files are the source of these versions. The repository does not ship a `NOTICE` file for your own app yet.

## 2. Test and debug only

Not part of a release build.

| Library | Version | Link | License (SPDX) | Note |
|---|---|---|---|---|
| JUnit 4 | 4.13.2 | https://github.com/junit-team/junit4 | `EPL-1.0` (`LICENSE-junit.txt` at tag `r4.13.2`) | Unit tests. |
| AndroidX Test `ext:junit`, Espresso `espresso-core` | 1.3.0, 3.7.0 | https://github.com/android/android-test | Expected `Apache-2.0`; **not verified** (a different repository from AndroidX). | Instrumented tests. |
| Compose `ui-test-junit4` (test), `ui-test-manifest`, `ui-tooling` (debug builds only) | from the BOM | https://github.com/androidx/androidx | `Apache-2.0` | `ui-tooling` is in debug builds. |

## 3. Build tools

| Tool | Version | Link | License | Note |
|---|---|---|---|---|
| Android Gradle Plugin | 9.5.3 | Google / AOSP | **Not verified.** | Build tool, not shipped. |
| Kotlin Compose compiler plugin | 2.2.10 | https://github.com/JetBrains/kotlin | `Apache-2.0` | Build tool. |
| Foojay toolchain resolver `org.gradle.toolchains.foojay-resolver-convention` | 1.0.0 | https://github.com/gradle/foojay-toolchains | `Apache-2.0` (`LICENSE` on `main`) | Lets Gradle download the JDK 25 toolchain. |
| Gradle | 9.6.0 (wrapper) | https://github.com/gradle/gradle | **Not verified.** | Build tool. |

## 4. Code and models the scanner is based on

These are not Gradle dependencies, but the scanning code is modeled on them. See flag **M1**, which is the important one.

| Project | Link | License | What was read |
|---|---|---|---|
| **Draw2** (HichTala) | https://github.com/HichTala/draw2 | **`AGPL-3.0`** (repository `LICENSE`; the README also says so) | The detection and classification pipeline. Comments in the Kotlin code name `draw.py`, and a Draw2 behavior it deliberately does not reproduce. |
| **Ultralytics** (YOLO) | https://github.com/ultralytics/ultralytics | **`AGPL-3.0`** (repository `LICENSE`) | Comments cite its `utils/nms.py`, `utils/metrics.py`, `models/yolo/obb/predict.py` and `ops`. |
| **OpenCV** | https://github.com/opencv/opencv | `Apache-2.0` (`LICENSE` on `4.x`) | Comments cite its bilinear resize and perspective-warp algorithms. |
| **Draw2 model weights** | https://huggingface.co/HichTala/draw2 | **`AGPL-3.0`** (license shown on the model card). Trained on the dataset `HichTala/ygoprodeck-dataset` (named on the model card). | The classifier and detector the app is meant to run (see flag M2). |
| Draw2 v1 model | https://huggingface.co/HichTala/draw | `MIT` (license shown on the model card) | An earlier release. |

## 5. Data sources and their terms

**Nothing is judged here**: for each source, the relevant clause or the reason it is missing is given, with a link.

| Source | What the app does | Terms found |
|---|---|---|
| **YGOPRODeck API** (`db.ygoprodeck.com`) | Downloads `cardinfo.php` to build the on-phone card database. | API guide, https://ygoprodeck.com/api-guide/. It asks that all data pulled from the API be downloaded and stored locally, and sets a rate limit of 20 requests per second with a one-hour block when exceeded. |
| **YGOPRODeck images** (`images.ygoprodeck.com`) | Downloads full and small card images, one at a time, **once per image**, then keeps them. | Same guide: do not continually hotlink images; download and re-host them, otherwise the IP may be blacklisted. The code's keep-once behavior matches this request. I found **no explicit request throttling** in `HttpUrlConnectionSource` or the image downloader, so I cannot say whether a fast connection stays under 20 requests per second (not measured). |
| **YGOResources** (`db.ygoresources.com`) | Downloads name indexes for card names by language. | **No terms of use or data license found** by search. Please check https://db.ygoresources.com yourself. |

## 6. Other files in the repository

- The launcher icons `ic_launcher_wok*.webp` and `mipmap-*` have **no stated origin**.
- The repository contains **no card data, no card images, and no model files** (checked: no `.onnx`, `labels.json`, `.tflite` or `.pt` file, and no `assets/` folder).
- `tools/` holds developer scripts and tests; it is not part of the app.

## 7. Points flagged for the owner's decision

None is decided here.

**M1. The scanning code is modeled on AGPL-3.0 projects (Draw2 and Ultralytics).**
*What the AGPL-3.0 asks, in plain words.* It is a strong "copyleft" license. If you **give someone a program that is based on AGPL code** (or let others use it over a network), you must offer them the complete source of that program under the AGPL-3.0 too. You cannot add stricter terms. Full text: https://www.gnu.org/licenses/agpl-3.0.html (see in particular the sections on conveying modified versions and on network use).
*Why it may apply here.* About 15 comments in 5 files (`Letterbox.kt`, `ObbDecoder.kt`, `PerspectiveCrop.kt`, `CardPipeline.kt`, `CardLabel.kt`) begin with `SRC:` and name functions of the AGPL projects (for example `TorchNMS.fast_nms`, `batch_probiou`, `scale_boxes`, `xywhr2xyxyxyxy` from Ultralytics, and `draw.py` from Draw2). That suggests the Kotlin code is a close port. Whether a port counts as a "work based on" the original is a **legal question that depends on how closely the code follows the source**; I did not compare the code line by line. The scripts `6_onnx_pipeline.py` and `7_live_webcam.py`, also cited, could not be matched to files in Draw2 (its file listing was not retrievable); they may be your own earlier scripts.
*What it could constrain.* Choosing a permissive license (MIT, Apache-2.0) for this repository, or publishing the source without a compatible license. Your roadmap notes that the phone distributes nothing and downloads only for the owner's use; obligations mainly arise when you **convey** the app or its source to others, which includes publishing a public repository.

**M2. The models.** The model weights the pipeline is shaped for are published under the AGPL-3.0 (see section 4), trained on a dataset of card images from YGOPRODeck, which are Konami artwork. I do not know **which model files you actually use**, nor their license. Whatever you use, the `.onnx` files should be shared only if their license allows it; the repository correctly does not contain them.

**M3. ONNX Runtime notices.** Shipping the app ships ONNX Runtime's native libraries. Microsoft publishes a long third-party notices file for them (section 1). Check whether a release APK needs an "open source notices" screen or file.

**M4. JUnit 4 is under the EPL-1.0.** Test-only; it does not affect the app's license.

**M5. YGOPRODeck rate limit.** See section 5. Worth measuring the real request rate during a large image download.

**M6. Konami content.** The repository contains no card artwork. The app downloads images to the user's phone for the user's own use; it does not host or redistribute them.
