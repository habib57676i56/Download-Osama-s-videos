# OSAMA DOWNLOADER

A modern, high-performance Android download manager and smart media browser built with **Kotlin**, **Jetpack Compose**, **Material 3**, **Room**, **WorkManager**, and **OkHttp**, featuring an iOS-inspired **Liquid Glass** interface with full **Dark/Light** themes and **English (LTR) / Arabic (RTL)** support.

## Core Capabilities

- **Multi-Connection Download Engine**: Uses `WorkManager` (`dataSync` foreground service) + `OkHttp` with byte-range segmentation (1–8 threads when supported by the server), queue concurrency (1–5 simultaneous downloads), pause/resume from exact byte offsets, automatic exponential-backoff retries, live throughput (KB/s, MB/s), and ETA calculation.
- **Broad Website & Media Compatibility**: Inspects HTTP `HEAD` / `Range` headers, resolves redirects and `Content-Disposition` filenames, detects OpenGraph/Twitter/JSON-LD media links, and handles website compatibility errors gracefully by offering direct fallback into the Smart Built-in Browser.
- **Smart Built-in Browser**: Multi-tab `WebView` with address/search bar, Desktop/Mobile User-Agent toggle, Full-Screen browsing, Bookmarks, History, download-link interception, and JavaScript + network media detection (`<video>`, `<audio>`, `<source>`, `fetch`/`XHR`) with an animated floating download button and format/resolution selector.
- **Complete File & Storage Management**: Saves to `MediaStore.Downloads` (or user-selected SAF folder) with optional automatic organization (`Videos`, `Audio`, `Images`, `Documents`, `Archives`), in-app search & status filtering, rename, open, Android Share Sheet sharing, delete, and Wi-Fi-only scheduling.

## Security & Compatibility

- Supports downloading publicly accessible, user-owned, and creator-authorized media directly through the URL analyzer or built-in browser.
- Supports multiple video, audio, image, document, and archive formats (`MP4`, `WEBM`, `MP3`, `M4A`, `JPG`, `PNG`, `PDF`, `ZIP`) and displays available resolutions when exposed by the source.
- Minimizes unnecessary restrictions while transparently informing users when DRM-encrypted streams require alternative authorized sources.

## Downloading Ready-to-Install APKs (GitHub Releases)

Every push to `main`/`master` automatically builds and publishes installable APKs under **Releases (`الإصدارات`)** on GitHub:
- `OsamaDownloader-release.apk` (recommended signed release build)
- `OsamaDownloader-debug.apk` (debug build)

## Local Build Instructions

### 1. Debug APK
```bash
./gradlew assembleDebug
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`

### 2. Release APK
The release signing configuration in `app/build.gradle.kts` reads credentials from environment variables:

```bash
export KEYSTORE_PATH=/path/to/my-upload-key.jks
export STORE_PASSWORD=your_keystore_password
export KEY_PASSWORD=your_key_password

./gradlew assembleRelease
```
Output APK: `app/build/outputs/apk/release/app-release.apk`

### 3. Unit Tests
```bash
./gradlew :app:testDebugUnitTest --tests "com.example.UrlAnalyzerAndFormatTest"
```
