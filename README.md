# Pro PDF Studio

Offline-first Android PDF Editor and Document Management application built with **Java 17**, **XML Material Design 3 (Premium Light UI default + optional Dark mode)**, **Room Database**, **WorkManager**, **Android `PdfRenderer`**, and **`PDFBox-Android 2.0.27.0`**.

> **Zero Cloud Uploads • Zero Accounts • No `INTERNET` Permission**
> Every PDF operation and document conversion runs locally on your Android device.

## Tech Stack

- **Language:** Java 17
- **UI:** XML Layouts + Material Design 3 (`Theme.Material3.DayNight.NoActionBar`)
- **Min / Target / Compile SDK:** API 26 (Android 8.0) / API 35 / API 35
- **PDF Engine:** `com.tom-roush:pdfbox-android:2.0.27.0` (initialized in `ProPdfApp.onCreate`)
- **PDF Rendering:** `android.graphics.pdf.PdfRenderer` with LRU thumbnail caching (`PdfThumbnailLoader`)
- **Database:** Room (`2.7.2`) with schema export (`app/schemas/`)
- **Background Execution:** `ExecutorService` (`AppExecutors`) and `WorkManager` (`PdfProcessingWorker`)
- **File Access & Sharing:** Storage Access Framework (`ACTION_OPEN_DOCUMENT`, `ACTION_CREATE_DOCUMENT`, `ACTION_OPEN_DOCUMENT_TREE`), `FileProvider`, and `PrintManager`
- **Gradle / AGP:** Gradle `9.6.0` / Android Gradle Plugin `9.5.3`

## Package Structure

```text
com.propdfstudio.app
├── ProPdfApp.java               # Initializes theme, PDFBoxResourceLoader, and temp cleanup
├── activities/                  # MainActivity, PdfViewer, PdfEditor, Merge, Split, Compress,
│                                  ConvertToPdf, PdfToImages, Watermark, PageNumbers, Protect,
│                                  Signature, Annotate, Crop, History
├── fragments/                   # HomeFragment, ToolsFragment, RecentFilesFragment, SettingsFragment
├── adapters/                    # ToolGrid, DocumentList, History, PageThumbnail, MergeFile, ConvertFile
├── models/                      # ToolItem, PageModel, MergeFileItem, ConvertFileItem, PageRange,
│                                  CompressionLevel, AnnotationItem
├── database/                    # ProPdfDatabase, DocumentEntity, EditingHistoryEntity, DAOs
├── repository/                  # DocumentRepository (LiveData + background Room writes)
├── viewmodels/                  # HomeViewModel, RecentFilesViewModel, PdfEditorViewModel
├── pdf/                         # PdfEngine, EditCommand, UndoRedoManager
├── compression/                 # PdfCompressionEngine (LOW / MEDIUM / HIGH presets)
├── conversion/                  # DocumentConverter, ImageToPdfConverter, TextTablePdfWriter,
│                                  CsvParser, RtfParser, HtmlToPdfConverter,
│                                  OoxmlDocxConverter, OoxmlXlsxConverter, OoxmlPptxConverter
├── services/                    # PdfThumbnailLoader, PdfPrintDocumentAdapter, ToolRegistry
├── workers/                     # PdfProcessingWorker (WorkManager)
├── views/                       # ZoomableImageView, SignaturePadView, OverlayPlacementView,
│                                  AnnotationCanvasView, CropOverlayView
└── utils/                       # AppExecutors, ThemeManager, FileUtils, FormatUtils,
                                   PageRangeParser, DialogUtils
```

## Offline Multi-Format Conversion Support

| Format | Offline Engine | Notes |
| --- | --- | --- |
| `JPG`, `JPEG`, `PNG`, `WEBP`, `BMP` | `ImageToPdfConverter` (`BitmapFactory` + `ExifInterface`) | Respects EXIF rotation, page size, orientation, and margins |
| `TXT`, `LOG`, `MD` | `TextTablePdfWriter` | UTF-8/UTF-16 selectable text with pagination |
| `CSV` | `CsvParser` (RFC-4180) + `TextTablePdfWriter` | Styled vector table with repeating headers |
| `RTF` | `RtfParser` + `TextTablePdfWriter` | Preserves paragraphs, bold, italic, and font sizes |
| `HTML`, `HTM` | Sandboxed offline `WebView` + fallback | Network loading, JS, and file access disabled |
| `DOCX` | `OoxmlDocxConverter` (`ZipFile` + `XmlPullParser`) | Headings, styles, lists, tables, page breaks, embedded images |
| `XLSX` | `OoxmlXlsxConverter` (`ZipFile` + `XmlPullParser`) | Multiple sheets, shared/inline strings, wide-sheet chunking |
| `PPTX` | `OoxmlPptxConverter` (`ZipFile` + `XmlPullParser`) | Slide dimensions, backgrounds, shapes, bullets, images |
| `DOC`, `XLS`, `PPT` (legacy binary OLE2) | Detected honestly | Misnamed OOXML files convert directly; true OLE2 97–2003 files explain why saving as `.docx`/`.xlsx`/`.pptx` is required for private offline conversion |

## Build & Run

1. Open `d:\Pro PDF Studio` in **Android Studio**.
2. Wait for Gradle Sync to finish (uses `gradle-9.6.0` wrapper and `compileSdk 35`).
3. Select an Android 8.0+ (API 26+) device or emulator and click **Run**.

### Command Line

```powershell
# Build debug APK
.\gradlew.bat assembleDebug

# Run local JUnit unit tests
.\gradlew.bat testDebugUnitTest

# Build & run instrumented tests on a connected device/emulator
.\gradlew.bat connectedDebugAndroidTest
```

### APK Output

- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Instrumented Test APK: `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`

## Important Notes

- **Drawn Visual Signatures vs. Cryptographic Signatures:** The Signature tool embeds your drawn handwritten signature image visually onto PDF pages and clearly displays this distinction in the UI; it is not a PKCS#7/X.509 certificate-based cryptographic signature.
- **Non-Destructive Editing:** Original PDF files are never overwritten automatically; edited documents are exported as separate files, and the editor uses command-based `UndoRedoManager` snapshots over read-only source PDFs.
- **Edge-to-Edge Ready:** All activities specify `android:fitsSystemWindows="true"` for clean status/navigation bar handling on Android 15+.

## Document Scanner Module (`scanner/`)

Integrated directly into **Pro PDF Studio** via the Home Dashboard (**Scan to PDF** CTA and tool tile) and PDF Tools tab:

- **CameraX (`1.4.2`) Live Preview:** Real-time document boundary overlay (`DocumentOverlayView`), auto-capture with temporal stability tracker, manual shutter, Flash cycle (`Off` / `On` / `Auto`), camera switch, tap-to-focus ring, exposure slider, and permission rationale flow.
- **OpenCV (`4.12.0`) Multi-Pass Document Detection (`DocumentDetector`):** Auto-Canny on CLAHE grayscale, morphological background closure, adaptive thresholding, HSV saturation/red channel edges, Otsu & inverted-Otsu binary thresholding, convex quadrilateral validation, corner ordering, perimeter edge-gradient scoring, and confidence-based guidance hints with manual fallback warnings.
- **Perspective Correction (`CornerCropView` + `PerspectiveCorrector`):** Draggable 4-corner handles with a live floating magnifier loupe, midpoint edge markers, Auto re-detect, Full Page reset, 90° rotation, and `INTER_CUBIC` 4-point warp preserving natural document proportions.
- **Image Enhancement (`ImageEnhancer`):** 10 real OpenCV filters (*Original Color, Enhanced Color, Document Color, Grayscale, Black and White, Adaptive B&W, High Contrast, Receipt Mode, Text Clarity, Natural Enhancement*), 7 fine-tune sliders (*Brightness, Contrast, Sharpness, Saturation, Noise Reduction, Shadow Reduction, Background Whitening*), press-and-hold Before/After original comparison, and Restore Original.
- **Multi-Page Review & Persistence (`ScanReviewActivity` + Room v2 `scan_sessions`):** Drag-and-drop reorder, multi-select, Add from Camera/Gallery, Filter, Crop, Rotate, Retake, Duplicate, Delete, and **Continue Previous Scan** recovery using non-destructive `MIGRATION_1_2`.
- **Offline OCR & Searchable PDF (`OcrEngine` + `ScannerPdfGenerator`):**
  - **English / Latin OCR:** Built-in and 100% offline via bundled Google ML Kit Text Recognition (`16.0.1`), generating an aligned invisible searchable text layer (`RenderingMode.NEITHER`) plus copy & `.txt` export.
  - **Tamil OCR:** Not currently included because Google ML Kit Text Recognition does not support Tamil script offline. (Adding offline Tamil OCR requires bundling Tesseract4Android, `tam.traineddata`, and a Unicode Tamil font separately.)
- **PDF Output Options:** `A4`, `A3`, `Letter`, `Original Dimensions`, and `Custom (mm)`, Portrait/Landscape/Auto orientation, adjustable margins, `High Quality` / `Balanced` / `Small File Size` presets, and SAF save/share/open completion screen (`ScanCompleteActivity`).
- **Build Size Note:** The universal debug APK bundles native OpenCV + ML Kit libraries for all 4 ABIs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`). Use Android App Bundle (`.aab`) or Gradle `splits { abi { ... } }` for a ~50–65 MB device-specific release build.
- **Google Play 16 KB Alignment Note:** Prebuilt Maven `org.opencv:opencv:4.12.0` works on Android 16 devices supporting compatibility mode, though Google Play release builds targeting 16 KB-only kernels may require rebuilding OpenCV with `-Wl,-z,max-page-size=16384` (NDK r27+).
