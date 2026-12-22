# F Suite

Clean, zero-ads, high-precision Android **Auto-Scan Document Scanner & Universal Corporate File Viewer** built with native Kotlin, Jetpack Compose Material 3, and CameraX 1.4.

Designed with the official **BrandVolt (`#B7F10B`) + Obsidian/Light + Inter** design system and the fine-tuned **Camera2Interop** camera engine inherited from **My GPS Camera**.

## Features

### Auto-Scan Document Scanner
- **Real-time Document Edge Detection**: Pure-Kotlin live boundary detection with smooth EMA quadrilateral overlay (zero OpenCV bloat).
- **Auto-Capture Stability Ring**: Automatically detects when a physical page is steady and snaps the scan with haptic feedback.
- **Fine-Tuned Camera Engine (from My GPS Camera)**:
  - Optical Image Stabilization (`OIS`)
  - High-Quality Edge, Noise Reduction & Chromatic Aberration tuning
  - 4:3 native framing + `HIGHEST_AVAILABLE_STRATEGY`
  - Vendor `HDR` / `AUTO` Extension support with graceful fallback
  - Flash (`OFF`/`AUTO`/`ON`), Torch, Alignment Grid, Tap-to-Focus & Pinch-to-Zoom
- **Keep Scanning (Multi-Page Batch)**: Scan multiple pages continuously, review, reorder/delete, import images from Gallery.
- **Interactive Perspective Crop & Deskew**: Drag any corner handle to straighten tilted documents via 4-point homography (`Matrix.setPolyToPoly`).
- **5 Document Filters**: `Magic Color` (shadow removal + white paper normalization), `Auto B&W` (Bradley-Roth adaptive threshold), `Grayscale`, `High Contrast`, and `Original`.
- **Multi-Page PDF Export**: Saves clean `A4`, `Letter`, or `Auto Fit` PDFs directly into `Documents/F Suite/` and F Suite's vault.

### Universal Corporate File Viewer (100% Offline)
- **PDF**: Native `PdfRenderer` with pinch-to-zoom, pan & floating page pill.
- **Excel & Spreadsheets** (`.xlsx`, `.xlsm`, `.csv`, `.tsv`): Sticky row/column headers, sheet tabs, cell value inspector, live row search.
- **Word Documents** (`.docx`, `.rtf`, `.doc`): Clean typography with headings, bullets, tables & selectable text.
- **PowerPoint Presentations** (`.pptx`): Sleek slide card viewer with slide navigation.
- **Code & Text** (`.txt`, `.md`, `.json`, `.xml`, `.yaml`, `.log`, `.kt`, `.java`, `.py`, `.js`, `.sql`, etc.): Line numbers, word-wrap toggle & copy all.
- **HTML** (`.html`, `.htm`): Sandboxed `WebView` viewer.
- **Images** (`.jpg`, `.png`, `.webp`, etc.): Pinch-to-zoom + one-tap **Convert to PDF**.
- **Archives** (`.zip`, `.jar`, `.apk`): Entry browser with sizes.
- **Any Other File**: Metadata inspector (MIME, size, modified date, SHA-256 head, raw preview) + system "Open with" chooser.

### Automatic GitHub CI/CD & In-App OTA Updates
Every push to `main`:
1. Triggers `.github/workflows/build-release.yml` on GitHub Actions.
2. Builds the minified signed release APK (`F-Suite.apk`).
3. Publishes a GitHub Release (`vX.Y.Z`).
4. Updates `version.json` automatically.
5. Installed F Suite APKs check `version.json` on launch (or via **Settings → Check for Updates**) and prompt the user to download & install the update in-app.

## Local Build
```powershell
$env:JAVA_HOME = "D:\AndroidTools\jdk17"
$env:ANDROID_HOME = "D:\AndroidTools\sdk"
& "D:\AndroidTools\gradle\bin\gradle.bat" assembleRelease --no-daemon
```
