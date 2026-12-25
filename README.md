# BUSSID Bulk Music Importer (`BUSSID Music`)

A Scoped Storage–compliant Android app built with **Kotlin**, **Jetpack Compose**, and **Material 3** that helps **Bus Simulator Indonesia (BUSSID)** players safely import, organize, validate, deduplicate, and manage large `.mp3` and `.m4a` music libraries.

> **Zero hacks, zero restricted permissions.**  
> This app never requests `MANAGE_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, or broad `READ_MEDIA_*` permissions, and never writes to `Android/obb` or `Android/data`.

---

## Download APK

- **Included APK File (ready after GitHub push):**  
  [Download `bussid-music-debug.apk`](apk/bussid-music-debug.apk) (open the link on GitHub and click **Download raw file** / **View raw**)

- **GitHub Releases Direct Redirect (optional, via Actions):**  
  Replace `<YOUR_USERNAME>/<YOUR_REPO>` with your repository path:
  - `https://github.com/<YOUR_USERNAME>/<YOUR_REPO>/releases/latest/download/bussid-music-debug.apk`
  - `https://github.com/<YOUR_USERNAME>/<YOUR_REPO>/releases`

### How to publish automated Releases on GitHub
1. Push this project to GitHub using the AI Studio **GitHub** button.
2. In your GitHub repository, run **Actions → Build Android APK → Run workflow** (or push a tag like `git tag v1.0.0 && git push origin v1.0.0`) to automatically attach `bussid-music-debug.apk` to a GitHub Release.

---

## Features

- **Dashboard**
  - Displays total imported packs, total imported tracks, library size, and real device storage capacity (`StatFs`) via an animated segmented gauge.
  - Shows a live shortcut banner when a background import is active.
  - Quick **New Bulk Import** action and dark/light theme toggle (dark-first Night-Highway Coach Cockpit palette).

- **Import Setup**
  - **Multiple SAF sources**:
    - **Folder** (`ACTION_OPEN_DOCUMENT_TREE` with fast recursive `DocumentsContract` traversal)
    - **Audio Files** (`ACTION_OPEN_DOCUMENT` multi-select)
    - **ZIP Pack** (`ZipInputStream` streaming extraction with Zip-Slip protection and per-entry size cap)
  - **Sanitized playlist folder naming**: live preview of `Music/BUSSID/<PlaylistName>/` with preset and existing-playlist quick chips.
  - **Pipeline options**:
    - **Deduplicate by SHA-256** (hashes before creating a MediaStore row so duplicates never clutter your library)
    - **Sanitize filenames** (strips emojis, diacritics, traversal tokens, and invalid characters for clean ASCII names)
    - **Batch chunking** (`50`, `100`, or `All at once`) with manifest checkpoints flushed after each chunk

- **Pluggable Audio Processing Pipeline**
  - `AudioProcessor` interface makes it easy to plug in **Media3 Transformer** or **FFmpeg** later (e.g., loudness normalization or bitrate capping).
  - Ships with `PassThroughAudioProcessor`: lossless validated copier for `.mp3` and `.m4a` that checks MIME type, non-zero size, container magic header bytes (ID3/MPEG sync for MP3, `ftyp` for M4A), and computes SHA-256 in a single streaming pass.

- **Foreground Import Service & History**
  - `BulkImportService` (`foregroundServiceType="dataSync"`) with a partial `WakeLock` and persistent notification showing progress bar plus **Pause / Resume / Cancel** actions.
  - Handles Android 13+ `POST_NOTIFICATIONS` permission gracefully: imports still complete and show live controls inside the app even if notifications are declined.
  - Local atomic JSON manifest stored in app-internal storage (`filesDir/import_manifest.json`) tracking every track's SHA-256 hash, exact MediaStore URI, playlist name, file size, and timestamp.
  - **1-Tap Rollback**: deletes only the exact MediaStore URIs recorded in that batch's manifest without touching unrelated files in `Music/BUSSID/`.

- **Auto-Update Checker (GitHub Releases)**
  - Checks your configured GitHub repository (`owner/repo`) automatically on launch and compares semantic version tags against the installed version.
  - Prompts with release notes and opens the verified HTTPS GitHub Release download link in the browser (no `REQUEST_INSTALL_PACKAGES` permission or hidden self-installation).

- **Adaptive UI**
  - Edge-to-edge layout with safe inset handling.
  - Switches automatically between bottom `NavigationBar` (phones) and side `NavigationRail` (tablets/foldables).

---

## Permissions

Only the minimum permissions needed are declared in `AndroidManifest.xml`:

| Permission | Purpose |
| --- | --- |
| `INTERNET` | Checks your configured GitHub repository's Releases API for newer versions |
| `FOREGROUND_SERVICE` | Keeps large batch imports running reliably in the background |
| `FOREGROUND_SERVICE_DATA_SYNC` | Required foreground service type on Android 14+ |
| `POST_NOTIFICATIONS` | Optional progress/control notification on Android 13+ |
| `WAKE_LOCK` | Prevents CPU sleep during long batch imports (30-minute safety cap) |

Reads are granted temporarily via the **Storage Access Framework (SAF)** and writes create app-owned entries inside `Music/BUSSID/<PlaylistName>/` via **MediaStore** (`IS_PENDING = 1 -> 0`) followed by a `MediaScannerConnection.scanFile` trigger.

---

## Project Structure

```text
app/src/main/java/com/example/
├── BussidImporterApp.kt                 # Application class, manual DI AppContainer, notification channel
├── MainActivity.kt                      # Edge-to-edge activity & notification deep-link to History
├── data/
│   ├── manifest/
│   │   └── ManifestManager.kt           # Thread-safe atomic JSON manifest store (Moshi)
│   ├── model/
│   │   └── ImportModels.kt              # Data models for requests, manifests, progress, and stats
│   ├── pipeline/
│   │   ├── AudioProcessor.kt            # Pluggable pipeline interface (Media3/FFmpeg ready)
│   │   └── PassThroughAudioProcessor.kt # Validated MP3/M4A streaming copier + SHA-256
│   ├── preferences/
│   │   └── ThemePreferences.kt          # DataStore dark/light theme toggle
│   └── storage/
│       ├── FilenameSanitizer.kt         # ASCII-friendly playlist/filename sanitizer & Zip-Slip guard
│       └── StorageRepository.kt         # SAF reader, ZIP extractor, MediaStore writer, rollback deleter
├── service/
│   ├── BulkImportService.kt             # dataSync foreground service with pause/resume/cancel
│   └── ImportController.kt              # StateFlow bridge & atomic control signals
└── ui/
    ├── components/
    │   └── CommonComponents.kt          # MetricCard, StorageGaugeCard (Canvas), StatusPill
    ├── navigation/
    │   └── AppNavigation.kt             # Navigation Compose with adaptive Bar / Rail
    ├── screens/
    │   ├── DashboardScreen.kt           # Hero banner, stats, storage gauge, recent batches
    │   ├── ImportSetupScreen.kt         # SAF pickers, playlist preview, toggles, notif permission
    │   └── HistoryScreen.kt             # Live progress deck, manifest URI ledger, rollback dialog
    ├── state/
    │   └── MainViewModel.kt             # MVVM StateFlow coordinator
    └── theme/
        ├── Color.kt                     # Night-Highway Amber/Teal & daylight palettes
        ├── Shape.kt                     # Rounded M3 shape scale
        ├── Theme.kt                     # BussidImporterTheme
        └── Type.kt                      # Bundled Space Grotesk, Inter, and JetBrains Mono
```

---

## Tech Stack

- **Language:** Kotlin
- **UI:** Jetpack Compose, Material 3, Navigation Compose, Coil
- **Architecture:** MVVM + `StateFlow`, manual `AppContainer` DI
- **Storage:** SAF (`DocumentsContract`), MediaStore API, `ZipInputStream`, Moshi JSON manifest, DataStore Preferences
- **SDK Configuration:** `applicationId = com.aistudio.bussidmusic.kqzmpw`, `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37` (Scoped Storage MediaStore writes target Android 10 / API 29+)

---

## Building the APK

### Option 1: AI Studio Export
1. Push this project to GitHub or export it as a ZIP.
2. Use the AI Studio **Settings / Export** menu to download or generate an APK/AAB.

### Option 2: Command Line (Gradle)
Make sure Android SDK and JDK 17+ are installed, then run:

```bash
# Build a debug APK
./gradlew :app:assembleDebug
```

The generated APK will be located at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### Option 3: Android Studio
1. Open the project folder in Android Studio.
2. Wait for Gradle Sync to finish.
3. Choose **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

---

## Extending `AudioProcessor`

To add loudness normalization, trimming, or transcoding (for example, with **Media3 Transformer** or **FFmpeg**):

1. Create a class implementing `com.example.data.pipeline.AudioProcessor`.
2. Swap the binding inside `AppContainer` in `BussidImporterApp.kt`:
   ```kotlin
   val audioProcessor: AudioProcessor = YourCustomAudioProcessor()
   ```

`StorageRepository` and `BulkImportService` require no changes.

---

## Notes & Troubleshooting

- **Android 10+ (API 29+):** Required for permission-free `MediaStore` writes into `Music/BUSSID/<PlaylistName>/`.
- **Android 13+ (API 33+):** Declining `POST_NOTIFICATIONS` hides the shade notification, but imports still run with full progress and Pause/Resume/Cancel controls on the **History** tab.
- **Finding tracks inside BUSSID:** After import completes, `MediaScannerConnection` triggers indexing automatically. If tracks do not appear immediately in BUSSID, reopen the in-game music selector or restart the game.
