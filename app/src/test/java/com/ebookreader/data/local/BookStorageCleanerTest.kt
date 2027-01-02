package com.ebookreader.data.local

import com.ebookreader.domain.model.Book
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BookStorageCleanerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun deletePhysicalFilesForBooks_removesDeletedArtifactsAndProtectsRemainingBooks() {
        val filesDir = tempFolder.newFolder("files")
        val booksDir = File(filesDir, "books").apply { mkdirs() }
        val coversDir = File(filesDir, "covers").apply { mkdirs() }

        val delEpub = File(booksDir, "100_old.epub").apply { writeBytes(ByteArray(1000)) }
        val delTxt = File(booksDir, "100_old.txt").apply { writeBytes(ByteArray(500)) }
        val delGenv = File(booksDir, "100_old.epub.genv").apply { writeText("3") }
        val delT2s = File(booksDir, "100_old.t2s3.epub").apply { writeBytes(ByteArray(800)) }
        val delCover = File(coversDir, "100_old.jpg").apply { writeBytes(ByteArray(300)) }

        val keepEpub = File(booksDir, "200_keep.epub").apply { writeBytes(ByteArray(1200)) }
        val keepCover = File(coversDir, "200_keep.jpg").apply { writeBytes(ByteArray(400)) }

        val deletedBook = sampleBook(1L, delEpub.absolutePath, delCover.absolutePath)
        val remainingBook = sampleBook(2L, keepEpub.absolutePath, keepCover.absolutePath)

        val result = BookStorageCleaner.deletePhysicalFilesForBooks(
            filesDir = filesDir,
            deletedBooks = listOf(deletedBook),
            remainingBooks = listOf(remainingBook),
        )

        assertEquals(5, result.deletedFiles)
        assertTrue(result.freedBytes >= 2600L)
        assertFalse(delEpub.exists())
        assertFalse(delTxt.exists())
        assertFalse(delGenv.exists())
        assertFalse(delT2s.exists())
        assertFalse(delCover.exists())
        assertTrue("Remaining book file must stay intact", keepEpub.exists())
        assertTrue("Remaining book cover must stay intact", keepCover.exists())
    }

    @Test
    fun cleanupOrphanFiles_preservesActiveTxtSourcesAndGenv_cleansOrphansAndLeakedTtsWav() {
        val filesDir = tempFolder.newFolder("files2")
        val cacheDir = tempFolder.newFolder("cache2")
        val booksDir = File(filesDir, "books").apply { mkdirs() }
        val coversDir = File(filesDir, "covers").apply { mkdirs() }
        val imageCache = File(cacheDir, "image_cache").apply { mkdirs() }

        val activeEpub = File(booksDir, "100_novel.epub").apply { writeBytes(ByteArray(1000)) }
        val activeTxtSource = File(booksDir, "100_novel.txt").apply { writeBytes(ByteArray(600)) }
        val activeGenv = File(booksDir, "100_novel.epub.genv").apply { writeText("3") }
        val activeCover = File(coversDir, "100_novel.jpg").apply { writeBytes(ByteArray(200)) }

        val orphanEpub = File(booksDir, "999_deleted.epub").apply { writeBytes(ByteArray(2000)) }
        val staleT2s2 = File(booksDir, "100_novel.t2s2.epub").apply { writeBytes(ByteArray(1000)) }
        val orphanCover = File(coversDir, "999_deleted.jpg").apply { writeBytes(ByteArray(300)) }
        val leakedTts = File(cacheDir, "tts_cloud_12345.wav").apply { writeBytes(ByteArray(4096)) }
        val leakedTmp = File(cacheDir, "download.tmp").apply { writeBytes(ByteArray(512)) }
        val cachedImg = File(imageCache, "img1.bin").apply { writeBytes(ByteArray(2048)) }
        val onnxModel = File(File(cacheDir, "ml").apply { mkdirs() }, "bge-small-zh.onnx").apply {
            writeBytes(ByteArray(1024))
        }

        val activeBooks = listOf(sampleBook(1L, activeEpub.absolutePath, activeCover.absolutePath))

        val res = BookStorageCleaner.cleanupOrphanFiles(filesDir, cacheDir, activeBooks)

        assertTrue(activeEpub.exists())
        assertTrue("Active TXT source must be preserved for chapter refresh", activeTxtSource.exists())
        assertTrue("Active .genv marker must be preserved", activeGenv.exists())
        assertTrue(activeCover.exists())
        assertTrue("ONNX model cache in cacheDir/ml should stay intact", onnxModel.exists())

        assertFalse(orphanEpub.exists())
        assertFalse(staleT2s2.exists())
        assertFalse(orphanCover.exists())
        assertFalse(leakedTts.exists())
        assertFalse(leakedTmp.exists())
        assertFalse(cachedImg.exists())
        assertEquals(6, res.deletedFiles)
        assertEquals(2000L + 1000L + 300L + 4096L + 512L + 2048L, res.freedBytes)
    }

    private fun sampleBook(id: Long, filePath: String, coverPath: String?): Book = Book(
        id = id,
        title = "Book $id",
        author = "Author",
        description = "",
        coverPath = coverPath,
        filePath = filePath,
        format = "EPUB",
        totalPages = 10,
        currentPage = 0,
        currentLocator = null,
        totalReadingTime = 0,
        addedTimestamp = 0,
        lastReadTimestamp = 0,
        fileSize = 1000,
    )
}
