# OSAMA DOWNLOADER

A modern, high-performance Android download manager and smart media browser built with **Kotlin**, **Jetpack Compose**, **Material 3**, **Room**, **WorkManager**, and **OkHttp**, featuring an iOS-inspired **Liquid Glass** interface with full **Dark/Light** themes and **English (LTR) / Arabic (RTL)** support.

## Core Capabilities

- **Multi-Connection Download Engine**: Uses `WorkManager` (`dataSync` foreground service) + `OkHttp` with byte-range segmentation (1–8 threads when supported by the server), queue concurrency (1–5 simultaneous downloads), pause/resume from exact byte offsets, automatic exponential-backoff retries, live throughput (KB/s, MB/s), and ETA calculation.
- **Smart URL Analyzer**: Inspects HTTP `HEAD` / `Range` headers, resolves redirects and `Content-Disposition` filenames, detects server resume capability, extracts direct media resources from HTML pages, and clearly blocks/reports DRM or restricted streams without bypassing protections.
- **Smart Built-in Browser**: Multi-tab `WebView` with address/search bar, Desktop/Mobile User-Agent toggle, Full-Screen browsing, Bookmarks, History, download-link interception, and JavaScript HTML5 `<video>` / `<audio>` inspection with an animated floating download button and media quality selector.
- **Complete File & Storage Management**: Saves to `MediaStore.Downloads` (or user-selected SAF folder) with optional automatic organization (`Videos`, `Audio`, `Images`, `Documents`, `Archives`), in-app search & status filtering, rename, open, Android Share Sheet sharing, delete, and Wi-Fi-only scheduling.

## Project Requirements

- **Android Studio** Ladybug / Meerkat or newer
- **JDK 11+** (JDK 17 recommended for CLI/CI builds)
- **Android SDK** (`compileSdk 36`, `minSdk 24`, `targetSdk 36`)

## Build Instructions

### 1. Debug APK
Using Gradle installed on PATH (or Android Studio **Build > Build Bundle(s) / APK(s) > Build APK(s)**):

```bash
gradle assembleDebug
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`

### 2. Release APK
The release signing configuration in `app/build.gradle.kts` reads credentials from environment variables so no secrets are stored in source control:

```bash
export KEYSTORE_PATH=/path/to/my-upload-key.jks
export STORE_PASSWORD=your_keystore_password
export KEY_PASSWORD=your_key_password

gradle assembleRelease
```
Output APK: `app/build/outputs/apk/release/app-release.apk`

### 3. Unit Tests
```bash
gradle testDebugUnitTest
```

## GitHub Actions CI

`.github/workflows/android-build.yml` automatically runs unit tests and builds the Debug APK on every push/PR to `main`/`master`. To also generate signed Release APKs in CI, add the repository secrets `ANDROID_KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD`.
