<p align="center">
  <img src="docs/screenshots/app_icon.png" alt="DocSwift Icon" width="96" />
</p>

<h1 align="center">DocSwift</h1>

<p align="center">
  <strong>Fast, minimalist, offline-first Android viewer for PDF, Word, Excel, PowerPoint, and Text documents.</strong><br/>
  Zero ads • Low RAM • Instant Cold Start • Automated GitHub Releases & In-App Self-Updates
</p>

---

## Screenshots

<p align="center">
  <img src="docs/screenshots/home_dashboard.jpg" alt="DocSwift Home Dashboard" width="260" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/pdf_night_reader.jpg" alt="DocSwift PDF Night Reader" width="260" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/office_excel_viewer.jpg" alt="DocSwift Excel Spreadsheet Viewer" width="260" />
</p>

| Home Dashboard | PDF Night Reader | Office & Excel Viewer |
|---|---|---|
| Instant search, category tabs (`All`, `PDF`, `Word`, `Excel`, `PPT`, `Text`), Recent Files carousel, and SAF folder linking. | Native `PdfRenderer` + `LruCache` bitmaps, pinch-to-zoom, jump-to-page slider, offline text search, and `ColorMatrix` Night Mode. | Zero-dependency OOXML parser (`ZipInputStream` + `XmlPullParser`) for `DOCX`, `XLSX` 2D grids, `PPTX` slide decks, and `TXT`. |

---

## Core Features

- **100% Offline & Lightweight:** No heavy 20+ MB third-party rendering SDKs. Uses Android's native `PdfRenderer` and a custom streaming OOXML (`DOCX`, `XLSX`, `PPTX`) parser.
- **PDF Reader:**
  - Smooth vertical scrolling or horizontal swipeable pages.
  - Two-finger pinch-to-zoom and double-tap zoom (`1x` / `2.2x`).
  - Jump-to-page slider + offline PDF text-stream keyword search.
  - Toggleable **Night Reading Filter** (color inversion for dark rooms).
- **Office & Text Viewer:**
  - **DOCX:** Headings, bold/italic/underline runs, bullet lists, and bordered tables.
  - **XLSX:** Multi-sheet tabs with synchronized 2D horizontal/vertical scrolling and sticky column/row headers.
  - **PPTX:** Swipeable slide deck or vertical cards with speaker notes.
  - **TXT / MD / CSV / LOG:** Crisp `JetBrains Mono` monospace reader with line numbers and instant search.
- **External "Open With" Support:** Open files directly from WhatsApp, Telegram, Gmail, or any File Manager via `ACTION_VIEW` intent filters.
- **Quick File Actions:** Share (`FileProvider`), Rename, Delete, and inspect File Details.
- **In-App GitHub Auto-Updater:** Checks `releases/latest` asynchronously without slowing startup, displays release notes, downloads `.apk` with live progress, and triggers the native Android package installer.

---

## Automated CI/CD (GitHub Actions → Releases)

Every `push` to GitHub (on any branch or `v*` tag) automatically triggers `.github/workflows/android-release.yml` to:
1. Set up **JDK 21** and Gradle caching.
2. Decode `debug.keystore.base64` (or use your release keystore secrets if configured).
3. Increment version metadata (`v1.0.<run_number>`) and bind `BuildConfig.GITHUB_REPO` to your repository automatically.
4. Build the `.apk` and attach it directly to **GitHub Releases** with generated release notes.

### Optional Release Signing Secrets
To publish signed release APKs instead of debug builds, add these secrets under **Repository Settings → Secrets and variables → Actions**:
- `KEYSTORE_BASE64`: Base64-encoded `.jks` keystore (`base64 -w 0 my-upload-key.jks`)
- `STORE_PASSWORD`: Keystore password
- `KEY_PASSWORD`: Key password (alias: `upload`)

---

## Quick Start

```bash
git clone https://github.com/<USERNAME>/<REPO>.git
cd <REPO>
./gradlew assembleDebug
```
