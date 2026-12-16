# Soul Bookshelf 1.16 - Android

[Download the Android APK](https://github.com/sul404/Soul-Bookshelf/releases/download/v1.16/Soul-Bookshelf-1.16.apk) · [Latest release](https://github.com/sul404/Soul-Bookshelf/releases/latest)

Compact native Kotlin/Compose PDF reader for Android 7+ (API 24). Application ID: com.soul.pdf.

## Version 1.16

- Select Backup, choose your books and continue. Fast ZIP is selected by default. It writes books and library.json in one pass. Anyone with the ZIP can read the content and reading history.
- For speed, binary books and images skip recompression. Text and JSON use light compression. The ZIP may be larger. The app checks the output size when available and checks SHA-256 hashes when extracting files.
- Choose Encrypted for a password-protected .soulbooks backup with full readback verification.
- Restore recognizes both formats automatically and requests a password for encrypted archives. Use Soul Bookshelf 1.16 or later to restore Fast ZIP. Leave space for a temporary archive and the restored books.

## Version 1.15

- Choose a folder or use Save as to name the archive. Keep the app open until the result appears. The screen stays awake and you can cancel.
- Books stream directly into an encrypted file. This avoids a full temporary backup and uses faster compression for large files. Repeated references to the same source share an archive entry.
- The app checks the saved bytes before reporting success. A partial backup lists any unavailable books. If all sources fail, the backup fails.
- This version reads earlier archives. Update the receiving device to 1.15 or later before restoring a new archive.

## Version 1.14

- Tap Backup in the library, then Backup to choose individual library cards in a list with covers and reading progress. Continue, enter a password and choose a destination folder. Android creates a new timestamped .soulbooks file there. For an existing archive, use Backup → Restore.
- Choose Add separate books or Add one collection. Both support a folder or selected files. Review the file names and the resulting layout before importing.
- A collection keeps its type even with one file. When a book is already available separately, a restored collection can link to that same file. Older archives without a type flag infer collections from multiple files.

## Version 1.13

- Long press a collection or a file, select items, then tap Backup. Save the .soulbooks file and keep its password separately. Tap Restore backup beside Settings to import it. Keep the app open while working and leave space for a temporary archive.
- Archives use maximum ZIP compression, SHA-256 deduplication and password-based authenticated encryption (AES-256-GCM). The format is app-specific. Anyone with the password and compatible software can decrypt it.
- Backups include reading copies, available original documents, personal books and images, bookmarks and reading state. Previously imported photo albums use the stored reading copy. Restored books are local and independent of the original folder. An empty library adopts the saved sorting mode. A populated library retains its current sorting mode and existing progress. Duplicate documents are detected by content and personal books by ID.
- Use Collection options → Reset collection progress or select files and tap Reset progress. Bookmarks remain intact.

## Version 1.12

- Bulk selection in the library and inside collections: long-press or use Select collections / Select files, select all, deselect all, manually toggle items and remove selected after confirmation. Back exits selection. Removing all files removes the empty collection; removed resume targets are cleared. Original PDFs and private source files remain untouched. Refreshing a source folder may reimport removed files.

## Version 1.11

- Add books folder imports each supported file in the selected folder as its own library card. Repeat imports skip existing single-book cards and retain progress. Choose folder still imports one collection. Both inspect the selected folder's direct children.
- Reads PDF, plus EPUB (spine order), UTF-8/UTF-16 TXT, HTML, FB2 and DOCX through a local text-to-PDF reading copy. Text formats have simplified layout: embedded illustrations, tables, source styling, hyperlinks and original pagination are not retained. The original document is not modified. Encrypted EPUB, Kindle MOBI/AZW3, legacy DOC and CBR/RAR are not supported.
- CBZ comics and selected image groups become page-based reading copies. Image groups sort numerically and support existing zoom, bookmarks, progress and PNG export. JPEG/PNG/WebP/BMP/GIF are supported by device decoding; HEIF/AVIF depend on Android decoder availability. Animated images use a static frame. JPEG EXIF orientation is applied. Imports stream one image at a time into a PDF without retaining the whole album in RAM.
- Personal books have an Insert image toolbar action. Images are copied into private storage and appended to the document, persist across reopening and can be deleted through the editor. The editor serves only the current book's own images, with remote requests blocked.
- No new runtime dependency or permission. Copies consume local storage; imports stop when the app is stopped. A book archive is limited to 512 MiB, each text section/image entry to 32 MiB, image collections to 2000 pages and text output to 10000 pages.

## Version 1.10

- Page-image export now renders, encodes and decodes a complete local PNG before opening the destination picker. Saved bytes are read back and verified before success is reported. A lifecycle interruption retains the prepared PNG and retries the copy when the app returns, rather than discarding an unfinished export. Supports document providers accepting only write mode.

## Version 1.9

- Shortened the bookmark mark vertically and matched the Soul Keyboard white gradient stops and exact launcher background drawable. The general dark-silver application theme is unchanged.

## Version 1.8

- Renamed to Soul Bookshelf, retaining application ID and signing identity so existing libraries upgrade in place.
- Four-piece rounded bookmark logo based on the supplied sketch; neutral dark-silver gradients and light/dark/system themes.
- Add collection > Create personal book creates a local writing book and opens its editor. The compact scrollable formatting bar supports bold, italic, left/center/right/justified alignment, seven font sizes, eight colors, undo and redo. Arabic paragraphs detect their direction automatically.
- Personal books store HTML, plain text and scroll position in private atomic JSON files. Typing checkpoints after 750 ms of inactivity and flushes on editor disposal; the writer then shuts down. The editor uses the installed Android WebView only while open, with network/file access disabled, plain-text paste and a restricted local document. No new library dependency or permission.
- Removing a collection leaves its private book file intact, just as removing a PDF collection preserves source files. App data remains local; uninstalling or clearing app data removes personal books.

## Version 1.7

- Collection covers fit the card height and anchor on the left, showing the front cover on the left of a full spread. Collection titles no longer overlay covers; progress stays visible.
- Bookmark the current source page with the bookmark icon. Page options opens the saved-page list, with jump and remove actions. Bookmarks persist through reopening, progress updates and folder refresh.
- Page options > Save full page as image exports the original source page as PNG through Android's document picker. Reading inversion, rotation, split mode and zoom do not alter the export. Rendering is capped at 2 million pixels to bound memory; no network, service or new dependency is required.

## Version 1.5

- Translation, OCR, text selection and their native libraries removed completely. The app has no Internet permission. Previously downloaded translation packs are removed once, from the SDK's dedicated private directory.
- Continue reading uses only the space needed by its entries, capped at 35% of the screen for the list. Extra entries scroll. A thin divider with the small Collections label follows the list.
- Long-press a resume entry and confirm Remove to hide it. Collections, source PDFs, saved pages and progress remain intact. Opening the book again restores its resume entry.
- Select 2 or 3 cards per row beside Collections or in Settings. The choice persists. Cards use portrait A-series paper proportions (width/height 1:sqrt(2)), with covers fitted without stretching and compact progress overlaid at the bottom.
- Keep screen awake is optional and off by default. The system screen timeout applies unless enabled.
- Cover thumbnails inspect only the requested PDF page instead of scanning every page for metadata.

## Reader

Edge-to-edge pages, mirrored gradient toolbars, previous/next file buttons, typed page navigation and bottom-bar scrubbing. Pinch zoom is shared across pages; vertical scrolling stays available, double-tap fits width. Single tap toggles controls. Original, rotated or split landscape pages, inverse colors, width normalization, brightness dimming and light/dark/system themes remain available.

## Performance and foreground behavior

Scroll position accumulates in memory and saves after scrolling settles or when leaving. Normal pages render at screen resolution, with a bounded resolution refresh after zooming. The raster cache is capped at 12 MiB (not total process RAM). Only one following page is prepared while idle. Thumbnail jobs are limited to two at once.

The UI is disposed when the activity stops, releasing image references, closing PDFs and canceling rendering/import work. A native render already executing may finish before its PDF closes. No persistent service, boot receiver, wake lock, alarm or background job is requested. Android may retain an idle cached process. No claim of zero battery/RAM usage or best-in-market performance is made; no physical-device benchmark has been performed.

## Build

Use Android Studio, SDK 36 and JDK 17+:

```
gradlew.bat :app:assembleRelease :app:testDebugUnitTest :app:lintRelease
```

Official release builds use R8 and resource shrinking. The signed output is `app/build/outputs/apk/release/app-release.apk`. Public clones without the private signing files produce an unsigned release. Use `assembleDebug` for local development.

### Publishing updates

Keep the application ID `com.soul.pdf` and use the same signing certificate. Increase the version code above the highest published value (17 for v1.16). Set a new version name and publish a new tag. Verify the built APK using `apksigner verify --verbose --print-certs` before uploading it to GitHub Releases. The expected certificate SHA-256 is `4965766e63876e92618faa820026b615037b7e37d878b010b6777a24f8cac19a`. Never commit signing keys or passwords.

## Storage

PDFs remain in their original locations. Library, preferences and progress stay local. Only user-selected files/folders are accessible. Thumbnails and temporary seekable copies use private cache. Folder imports include direct PDF children only; use Refresh for changes. Password-protected PDFs, translation and annotations are unsupported.
