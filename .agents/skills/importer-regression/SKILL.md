---
name: importer-regression
description: >-
  Guides safe changes and regression testing for BookImporter and the custom MOBI/AZW3/KF8 parser in EBookReader.
  Use this skill whenever editing BookImporter.kt, data/importer/mobi/*, or ACTION_VIEW file intent filters in AndroidManifest.xml.
---

# Importer & Format Parser Regression SOP

## 1. Crash & Resource-Leak Guardrails
Every change in `data/importer/BookImporter.kt` or `data/importer/mobi/*` must preserve:
- **Coroutine cancellation safety**: always rethrow `kotlinx.coroutines.CancellationException` before catching `Throwable`.
- **Error isolation**: catch `Throwable` at the import entry point so malformed files causing `OutOfMemoryError` or `StackOverflowError` become a clean `Result.failure` instead of killing the app.
- **No orphan temp files**: delete temporary copied/source files in `finally` blocks and clean up partial copies on I/O failure.
- **Bounds & resource ceilings**:
  - Use `Long` arithmetic for untrusted `offset + length` checks (`Exth`, `MobiHeader`, `Kf8Processor`).
  - Keep `HuffCdic.MAX_PHRASE_DEPTH`, `MobiHtml.MAX_DOM_DEPTH`, `PalmDocLz77.MAX_OUTPUT_BYTES`, `Kf8Processor.MAX_VWI_BYTES` / `MAX_PARTS_BYTES`, and `MobiDocument.MAX_DECOMPRESSED_BYTES`.

## 2. Manifest Consistency Check
When adding or changing supported extensions/formats:
- Check `app/src/main/AndroidManifest.xml` `ACTION_VIEW` intent-filters (both standard MIME types and `content://` + `file://` `pathPattern` fallbacks where no standard MIME exists).
- Confirm `README.md` supported format table stays accurate.

## 3. Mandatory Regression Tests (Including Cross-Feature Sequences)
1. Review `docs/lessons-learned.md` before changing any EPUB/chapter mutation logic (`EpubChapterSplitter`, `BookImporter`, `ReaderViewModel`).
2. Add or update JVM unit tests under `app/src/test/java/com/ebookreader/data/importer/` covering:
   - Happy paths and malformed-input edge cases;
   - **Cross-feature sequence tests** whenever touching shared `.epub` mutations (e.g. split chapter → merge another chapter → rename chapter at start → verify OPF/nav/ncx and surviving chapters).
3. Run:
   ```powershell
   .\gradlew.bat :app:testDebugUnitTest :app:compileDebugKotlin --console=plain
   ```
4. Confirm all parser, chapter-detection, chapter-split/merge, and malformed-payload tests pass with zero regressions.
