package com.ebookreader.data.local

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class DiskLineDictionaryIndexTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun moedictKeys_supportBothSimplifiedAndTraditional() = runBlocking {
        val sample = listOf(
            "书架\t書架\t[{\"p\":\"shū jià\",\"d\":[{\"d\":\"放置书籍的架子\"}]}]",
            "阅读\t閱讀\t[{\"p\":\"yuè dú\",\"d\":[{\"d\":\"看书并理解其内容\"}]}]",
            "墨\t墨\t[{\"p\":\"mò\",\"d\":[{\"d\":\"写字绘画用的黑色颜料\"}]}]",
        ).joinToString("\n") + "\n"

        val openCount = AtomicInteger(0)
        val dir = tempFolder.newFolder("moedict_test")
        val index = MoedictParser.createDiskIndex(dir) {
            openCount.incrementAndGet()
            ByteArrayInputStream(sample.toByteArray(Charsets.UTF_8))
        }

        val simpLine = index.lookupLine("书架")
        val tradLine = index.lookupLine("書架")
        val singleLine = index.lookupLine("墨")
        val miss = index.lookupLine("不存在的词")

        assertNotNull(simpLine)
        assertEquals(simpLine, tradLine)
        assertTrue(simpLine!!.contains("放置书籍的架子"))
        assertNotNull(singleLine)
        assertTrue(singleLine!!.contains("黑色颜料"))
        assertNull(miss)
        // 仅首次初始化打开一次 asset，后续查词全部走磁盘索引复用
        assertEquals(1, openCount.get())
    }

    @Test
    fun ecdictLookup_supportsCaseInsensitiveAndLemmatizationCandidates() = runBlocking {
        val sample = listOf(
            "author\t{\"w\":\"author\",\"p\":\"ˈɔːθə(r)\",\"t\":\"n. 作者\"}",
            "book\t{\"w\":\"book\",\"p\":\"bʊk\",\"t\":\"n. 书\"}",
            "box\t{\"w\":\"box\",\"p\":\"bɒks\",\"t\":\"n. 盒子\"}",
            "run\t{\"w\":\"run\",\"p\":\"rʌn\",\"t\":\"v. 跑\"}",
            "study\t{\"w\":\"study\",\"p\":\"ˈstʌdi\",\"t\":\"v. 学习\"}",
            "write\t{\"w\":\"write\",\"p\":\"raɪt\",\"t\":\"v. 写\"}",
        ).joinToString("\n") + "\n"

        val dir = tempFolder.newFolder("ecdict_test")
        val index = EcdictParser.createDiskIndex(dir) {
            ByteArrayInputStream(sample.toByteArray(Charsets.UTF_8))
        }

        suspend fun findKey(q: String): String? =
            index.lookupFirstLine(EcdictParser.buildLookupCandidates(q))?.first

        assertEquals("book", findKey("BOOK"))
        assertEquals("book", findKey("books"))
        assertEquals("box", findKey("boxes"))
        assertEquals("study", findKey("studied"))
        assertEquals("study", findKey("studies"))
        assertEquals("run", findKey("running"))
        assertEquals("write", findKey("writing"))
        assertEquals("author", findKey("Author's"))
        assertNull(findKey("nonexistentword"))
    }

    @Test
    fun corruptIndexFile_autoSelfHealsAndRebuilds() = runBlocking {
        val sample = "alpha\t{\"w\":\"alpha\",\"p\":\"\",\"t\":\"n. 阿尔法\"}\n" +
            "omega\t{\"w\":\"omega\",\"p\":\"\",\"t\":\"n. 欧米茄\"}\n"
        val dir = tempFolder.newFolder("heal_test")
        val index = EcdictParser.createDiskIndex(dir) {
            ByteArrayInputStream(sample.toByteArray(Charsets.UTF_8))
        }

        // 首次构建并命中
        assertNotNull(index.lookupLine("alpha"))

        // 模拟磁盘索引文件被破坏（写入非法字节）
        val idxFile = File(dir, "ecdict.idx")
        idxFile.writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x7F, 0x7F))

        // 重新构造实例（模拟冷启）应识别出损坏的魔数并自动重建
        val coldIndex = EcdictParser.createDiskIndex(dir) {
            ByteArrayInputStream(sample.toByteArray(Charsets.UTF_8))
        }
        val line = coldIndex.lookupLine("omega")
        assertNotNull(line)
        assertTrue(line!!.contains("欧米茄"))
    }

    @Test
    fun concurrentFirstLookup_buildsIndexOnlyOnce() = runBlocking {
        val sample = (1..200).joinToString("\n") { i ->
            "word$i\t{\"w\":\"word$i\",\"p\":\"\",\"t\":\"词$i\"}"
        } + "\n"

        val openCount = AtomicInteger(0)
        val dir = tempFolder.newFolder("concurrent_test")
        val index = EcdictParser.createDiskIndex(dir) {
            openCount.incrementAndGet()
            ByteArrayInputStream(sample.toByteArray(Charsets.UTF_8))
        }

        val results = (1..20).map { i ->
            async { index.lookupLine("word${i * 5}") }
        }.awaitAll()

        assertTrue(results.all { it != null })
        assertEquals(1, openCount.get())
    }
}
