# Third-party licenses and data sources: Pot of Greed Manager (Mobile)

The project's own code is under the [AGPL-3.0](LICENSE). This file lists what it depends on, what it is based on, and where its data comes from. It is information, not legal advice.

Dependencies come from `app/build.gradle.kts`, `gradle/libs.versions.toml` and `settings.gradle.kts` (direct dependencies). Each license was read from the official source repository, on its default branch unless a tag is named.

Contents: [1. Libraries shipped in the app](#1-libraries-shipped-in-the-app) · [2. Test and debug only](#2-test-and-debug-only) · [3. Build tools](#3-build-tools-not-shipped) · [4. Code and models the scanner is based on](#4-code-and-models-the-scanner-is-based-on) · [5. Data sources](#5-data-sources) · [6. Images](#6-images)

## 1. Libraries shipped in the app

| Library | Version | Link | License (SPDX) | Obligations |
|---|---|---|---|---|
| AndroidX Compose (`compose-bom`; `ui`, `ui-graphics`, `ui-tooling-preview`, `material3`) | BOM 2026.02.01 | https://github.com/androidx/androidx | `Apache-2.0` | Keep the license text; state changes to modified files. |
| AndroidX `activity-compose` | 1.13.0 | same | `Apache-2.0` | same |
| AndroidX `core-ktx` | 1.19.1 | same | `Apache-2.0` | same |
| AndroidX `lifecycle-runtime-ktx` | 2.11.1 | same | `Apache-2.0` | same |
| AndroidX CameraX `camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view` | 1.6.2 | same | `Apache-2.0` | same |
| ONNX Runtime for Android `onnxruntime-android` | 1.27.0 | https://github.com/microsoft/onnxruntime | `MIT` | Keep the copyright and license notice. The project publishes third-party notices for its binaries: [ThirdPartyNotices.txt](https://github.com/microsoft/onnxruntime/blob/main/ThirdPartyNotices.txt). |
| Kotlin standard library | 2.2.10 | https://github.com/JetBrains/kotlin | `Apache-2.0` | Keep the license text. |

## 2. Test and debug only

| Library | Version | Link | License (SPDX) |
|---|---|---|---|
| JUnit 4 | 4.13.2 | https://github.com/junit-team/junit4 | `EPL-1.0` |
| AndroidX Test `ext:junit`, Espresso `espresso-core` | 1.3.0, 3.7.0 | https://github.com/android/android-test | `Apache-2.0` |
| Compose `ui-test-junit4`, `ui-test-manifest`, `ui-tooling` (debug builds) | from the BOM | https://github.com/androidx/androidx | `Apache-2.0` |

## 3. Build tools (not shipped)

| Tool | Version | Link | License (SPDX) |
|---|---|---|---|
| Gradle | 9.6.0 (wrapper) | https://github.com/gradle/gradle | `Apache-2.0` |
| Kotlin Compose compiler plugin | 2.2.10 | https://github.com/JetBrains/kotlin | `Apache-2.0` |
| Foojay toolchain resolver `org.gradle.toolchains.foojay-resolver-convention` | 1.0.0 | https://github.com/gradle/foojay-toolchains | `Apache-2.0` |

## 4. Code and models the scanner is based on

The detection and classification pipeline (`Letterbox`, `ObbDecoder`, `PerspectiveCrop`, `CardPipeline`, `CardLabel`) is ported to Kotlin from the projects below; the source comments of those files name the original functions. Because two of them are under the AGPL-3.0, **this project is released under the AGPL-3.0**: anyone who receives the app is entitled to its complete source, which is this repository. Full text: https://www.gnu.org/licenses/agpl-3.0.html

| Project | Link | License (SPDX) | Used for |
|---|---|---|---|
| Draw2 (HichTala) | https://github.com/HichTala/draw2 | `AGPL-3.0` | Overall detection and classification pipeline. |
| Ultralytics | https://github.com/ultralytics/ultralytics | `AGPL-3.0` | YOLO post-processing: non-maximum suppression, oriented-box decoding and scaling. |
| OpenCV | https://github.com/opencv/opencv | `Apache-2.0` | Image resize and perspective-warp algorithms. |
| Draw2 models | https://huggingface.co/HichTala/draw2 | `AGPL-3.0` (model card) | The detector and classifier, exported to ONNX by the user. They are not stored in this repository. |

The Draw2 models were trained on a dataset of card images (`HichTala/ygoprodeck-dataset`, per the model card).

## 5. Data sources

Nothing from these sources is stored in the repository. They are downloaded at run time to the user's phone, for the user's own use. Users are responsible for following each site's terms of use.

| Source | Used for | Terms / usage rules |
|---|---|---|
| YGOPRODeck API: https://db.ygoprodeck.com | `cardinfo.php`, to build the on-phone card database | [API guide](https://ygoprodeck.com/api-guide/): store data locally; rate limit of 20 requests per second. |
| YGOPRODeck images: https://images.ygoprodeck.com | Full and small card images, each downloaded once and kept on the phone | Same guide: store images locally instead of hotlinking. |
| YGOResources: https://db.ygoresources.com | Card names by language | https://db.ygoresources.com |

Card names, card text and card artwork belong to their respective rights holders.

## 6. Images

The launcher icons (`ic_launcher_wok*`) are the application logo, made with AI using images of Yu-Gi-Oh! cards as a basis. The repository contains no card artwork.
