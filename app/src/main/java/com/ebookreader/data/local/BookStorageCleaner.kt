package com.ebookreader.data.local

import com.ebookreader.data.importer.EpubChineseConverter
import com.ebookreader.domain.model.Book
import java.io.File

/**
 * 书籍物理文件与临时缓存清理器（纯 JVM，无 Android 依赖）：
 * 1. 删书 / 替换书籍文件 / 替换封面时，安全删除不再被任何书籍引用的物理文件（含同源 `.txt`、`.genv`、繁简转换副本与旧封面）；
 * 2. 「清理冗余文件」保留所有在架书籍的主文件、TXT/DOCX 书的同目录 `.txt` 源文件（供刷新目录用）及有效 `.genv` 标记，
 *    清理孤儿书籍文件、孤儿封面、历史版本繁简副本、残留 TTS `.wav` / `.tmp` 与图片磁盘缓存；
 * 3. 应用冷启动时轻量清扫 `cacheDir` 下异常中断遗留的 `tts_*.wav` 与 `*.tmp`。
 */
internal object BookStorageCleaner {

    data class CleanupResult(
        val deletedFiles: Int,
        val freedBytes: Long,
    )

    /** 删除指定书籍对应的物理文件与封面（仅删除确实位于内部目录且未被其余在架书籍引用的文件）。 */
    fun deletePhysicalFilesForBooks(
        filesDir: File,
        deletedBooks: List<Book>,
        remainingBooks: List<Book>,
    ): CleanupResult {
        if (deletedBooks.isEmpty()) return CleanupResult(0, 0L)
        val booksDir = File(filesDir, "books")
        val coversDir = File(filesDir, "covers")
        val protectedBookPaths = collectReferencedBookPaths(remainingBooks)
        val protectedCoverPaths = remainingBooks.mapNotNull { it.coverPath?.let { p -> canonicalOrAbs(File(p)) } }.toSet()

        var deleted = 0
        var freed = 0L

        fun safeDelete(f: File, expectedParent: File, protectedSet: Set<String>) {
            if (!f.isFile) return
            val path = canonicalOrAbs(f)
            if (path in protectedSet) return
            if (!isInsideDir(f, expectedParent)) return
            val len = f.length()
            if (f.delete()) {
                deleted++
                freed += len
            }
        }

        for (book in deletedBooks) {
            val mainFile = File(book.filePath)
            safeDelete(mainFile, booksDir, protectedBookPaths)

            // 同目录附属文件：.genv / 繁简副本(.t2s*/.s2t*) / 同源 .txt
            val parent = mainFile.parentFile
            if (parent != null && isInsideDir(mainFile, booksDir)) {
                val base = mainFile.nameWithoutExtension
                safeDelete(File(parent, "${mainFile.name}.genv"), booksDir, protectedBookPaths)
                for (suffix in listOf("t2s2", "s2t2", "t2s3", "s2t3")) {
                    safeDelete(File(parent, "$base.$suffix.epub"), booksDir, protectedBookPaths)
                }
                if (mainFile.extension.equals("epub", ignoreCase = true)) {
                    safeDelete(File(parent, "$base.txt"), booksDir, protectedBookPaths)
                }
            }

            book.coverPath?.let { cover ->
                safeDelete(File(cover), coversDir, protectedCoverPaths)
            }
        }
        return CleanupResult(deleted, freed)
    }

    /** 替换旧书籍文件后清理其本体及附属缓存（`.genv` / `.txt` / 繁简副本）。 */
    fun deleteReplacedBookArtifacts(filesDir: File, oldFilePath: String, newFilePath: String) {
        val booksDir = File(filesDir, "books")
        val oldFile = File(oldFilePath)
        val newCanonical = canonicalOrAbs(File(newFilePath))
        if (canonicalOrAbs(oldFile) == newCanonical) return
        if (!isInsideDir(oldFile, booksDir)) return

        oldFile.delete()
        EpubChineseConverter.deleteCaches(oldFile)
        oldFile.parentFile?.let { parent ->
            File(parent, "${oldFile.name}.genv").delete()
            if (oldFile.extension.equals("epub", ignoreCase = true)) {
                val siblingTxt = File(parent, "${oldFile.nameWithoutExtension}.txt")
                if (canonicalOrAbs(siblingTxt) != newCanonical) siblingTxt.delete()
            }
        }
    }

    /** 替换旧封面后清理内部 `covers/` 目录下的旧封面文件。 */
    fun deleteReplacedCover(filesDir: File, oldCoverPath: String?, newCoverPath: String?) {
        if (oldCoverPath.isNullOrBlank() || oldCoverPath == newCoverPath) return
        val coversDir = File(filesDir, "covers")
        val oldCover = File(oldCoverPath)
        if (oldCover.isFile && isInsideDir(oldCover, coversDir)) {
            oldCover.delete()
        }
    }

    /**
     * 一键清理全应用冗余文件：
     * - `filesDir/books` 下未被书库引用的孤儿文件、旧版繁简副本、残留 `.tmp` / `.bak`（保留有效书的同源 `.txt` 与 `.genv`）；
     * - `filesDir/covers` 下未被任何书引用的孤儿封面；
     * - `cacheDir` 下残留 `tts_*.wav`、`*.tmp` 及 Coil `image_cache`。
     */
    fun cleanupOrphanFiles(
        filesDir: File,
        cacheDir: File,
        activeBooks: List<Book>,
    ): CleanupResult {
        var deleted = 0
        var freed = 0L

        val booksDir = File(filesDir, "books")
        val protectedBookPaths = collectReferencedBookPaths(activeBooks)
        booksDir.listFiles()?.forEach { file ->
            if (file.isFile && canonicalOrAbs(file) !in protectedBookPaths) {
                val len = file.length()
                if (file.delete()) {
                    deleted++
                    freed += len
                }
            }
        }

        val coversDir = File(filesDir, "covers")
        val protectedCovers = activeBooks.mapNotNull { it.coverPath?.let { p -> canonicalOrAbs(File(p)) } }.toSet()
        coversDir.listFiles()?.forEach { file ->
            if (file.isFile && canonicalOrAbs(file) !in protectedCovers) {
                val len = file.length()
                if (file.delete()) {
                    deleted++
                    freed += len
                }
            }
        }

        val ttsResult = sweepStaleTempCache(cacheDir)
        deleted += ttsResult.deletedFiles
        freed += ttsResult.freedBytes

        val imageCache = File(cacheDir, "image_cache")
        val imgResult = deleteDirectoryContents(imageCache)
        deleted += imgResult.deletedFiles
        freed += imgResult.freedBytes

        return CleanupResult(deleted, freed)
    }

    /** 启动期轻量清扫：移除 `cacheDir` 根目录异常中断残留的 `tts_*.wav` 与 `*.tmp`。 */
    fun sweepStaleTempCache(cacheDir: File): CleanupResult {
        if (!cacheDir.isDirectory) return CleanupResult(0, 0L)
        var deleted = 0
        var freed = 0L
        cacheDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name.lowercase()
            val isStaleTts = name.startsWith("tts_") && name.endsWith(".wav")
            val isTmp = name.endsWith(".tmp")
            if (isStaleTts || isTmp) {
                val len = file.length()
                if (file.delete()) {
                    deleted++
                    freed += len
                }
            }
        }
        return CleanupResult(deleted, freed)
    }

    /** 收集所有在架书籍需要保留的 `books/` 路径（主文件 + 同源 `.txt` + `.genv`）。 */
    private fun collectReferencedBookPaths(books: List<Book>): Set<String> {
        val set = HashSet<String>(books.size * 3)
        for (book in books) {
            val mainFile = File(book.filePath)
            set.add(canonicalOrAbs(mainFile))
            val parent = mainFile.parentFile ?: continue
            set.add(canonicalOrAbs(File(parent, "${mainFile.name}.genv")))
            // TXT / DOCX / DOC 转 EPUB 后，同目录 .txt 用于「刷新章节」，必须保留
            if (mainFile.extension.equals("epub", ignoreCase = true)) {
                val siblingTxt = File(parent, "${mainFile.nameWithoutExtension}.txt")
                if (siblingTxt.exists()) {
                    set.add(canonicalOrAbs(siblingTxt))
                }
            }
        }
        return set
    }

    private fun deleteDirectoryContents(dir: File): CleanupResult {
        if (!dir.exists()) return CleanupResult(0, 0L)
        var deleted = 0
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                val sub = deleteDirectoryContents(child)
                deleted += sub.deletedFiles
                freed += sub.freedBytes
                child.delete()
            } else {
                val len = child.length()
                if (child.delete()) {
                    deleted++
                    freed += len
                }
            }
        }
        return CleanupResult(deleted, freed)
    }

    private fun isInsideDir(file: File, dir: File): Boolean {
        val filePath = canonicalOrAbs(file)
        val dirPath = canonicalOrAbs(dir)
        val prefix = if (dirPath.endsWith(File.separator)) dirPath else dirPath + File.separator
        return filePath.startsWith(prefix)
    }

    private fun canonicalOrAbs(file: File): String =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
}
