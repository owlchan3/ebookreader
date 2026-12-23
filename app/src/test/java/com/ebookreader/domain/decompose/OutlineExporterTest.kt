package com.ebookreader.domain.decompose

import com.ebookreader.domain.model.BookDecomposition
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.DecomposedChapter
import com.ebookreader.domain.model.FactVerificationReport
import com.ebookreader.domain.model.OutlineNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutlineExporterTest {

    private fun sampleDecomposition(): BookDecomposition {
        val outline = OutlineNode(
            title = "《三体》全书结构",
            summary = "地球文明与三体文明的宇宙博弈",
            children = listOf(
                OutlineNode(
                    title = "第一部：科学边界",
                    summary = "纳米科学家汪淼卷入神秘倒计时与三体游戏",
                    children = listOf(
                        OutlineNode("第一章 科学边界", "物理规律失效引发科学家自杀潮"),
                        OutlineNode("第二章 台球", "农场主假说与射手假说"),
                    ),
                ),
            ),
        )
        return BookDecomposition(
            id = 10L,
            bookId = 1L,
            bookType = "stem",
            modality = BookModality.CONCEPT_STEM.key,
            tier = "deep",
            reportTitle = "定向：物理公理",
            focusPrompt = "梳理黑暗森林两条公理与推导边界",
            outline = outline,
            chapters = listOf(
                DecomposedChapter("第一章 科学边界", "科学家接连异常身亡", "杨冬自杀", "汪淼、史强", 4500, 0),
            ),
            bookSummary = "全书围绕宇宙社会学公理展开。",
            characters = "黑暗森林公理：生存是文明的第一需要",
            timeline = "红岸基地 -> 智子锁死 -> 威慑纪元",
            quotes = "「给岁月以文明，而不是给文明以岁月。」",
            verification = FactVerificationReport(20, 20, 35, 8, 7),
            status = "done",
        )
    }

    @Test
    fun toMarkdown_exportsFullReportAndTreeOnlyMode() {
        val d = sampleDecomposition()
        val full = OutlineExporter.toMarkdown(d, bookTitle = "三体", author = "刘慈欣", includeFullSections = true)
        assertTrue(full.contains("# 三体"))
        assertTrue(full.contains("作者：刘慈欣"))
        assertTrue(full.contains("定向视角：梳理黑暗森林两条公理与推导边界"))
        assertTrue(full.contains("覆盖 20/20 章"))
        assertTrue(full.contains("### 第一部：科学边界"))
        assertTrue(full.contains("- **第一章 科学边界**：物理规律失效引发科学家自杀潮"))
        assertTrue("理工模态应采用对应模块标题", full.contains("## 概念 / 定理 / 公式索引表"))
        assertTrue(full.contains("## 逐章摘要"))

        val treeOnly = OutlineExporter.toMarkdown(d, bookTitle = "三体", includeFullSections = false)
        assertTrue(treeOnly.contains("## 结构大纲树"))
        assertFalse("仅大纲树模式不应含逐章摘要", treeOnly.contains("## 逐章摘要"))
    }

    @Test
    fun toOpml_generatesValidXmlWithEscapedAttributesAndMubuXmindNotes() {
        val root = OutlineNode(
            title = "A & B <导图> \"测试\"",
            summary = "第一行\n第二行 & '引用'",
            children = listOf(
                OutlineNode("第一卷", "主线概括", listOf(OutlineNode("第一章", "开篇"))),
            ),
        )
        val xml = OutlineExporter.toOpml(root, bookTitle = "测试书 <1>", author = "张三 & 李四")
        assertTrue(xml.startsWith("""<?xml version="1.0" encoding="UTF-8"?>"""))
        assertTrue(xml.contains("""<opml version="2.0">"""))
        assertTrue(xml.contains("""<title>测试书 &lt;1&gt;</title>"""))
        assertTrue(xml.contains("""<ownerName>张三 &amp; 李四</ownerName>"""))
        assertTrue(xml.contains("""text="A &amp; B &lt;导图&gt; &quot;测试&quot;""""))
        assertTrue(xml.contains("""_note="第一行&#10;第二行 &amp; &apos;引用&apos;""""))
        assertTrue(xml.contains("""<outline text="第一章" _note="开篇" />"""))
        assertTrue(xml.trim().endsWith("</opml>"))
    }

    @Test
    fun buildSafeFileName_sanitizesIllegalCharacters() {
        val name = OutlineExporter.buildSafeFileName("三体: 死神/永生?", "定向*公理|分析", ".opml")
        assertFalse(name.contains(':'))
        assertFalse(name.contains('/'))
        assertFalse(name.contains('?'))
        assertFalse(name.contains('*'))
        assertFalse(name.contains('|'))
        assertTrue(name.endsWith("_mindmap.opml"))
    }

    @Test
    fun resolveEffectiveOutline_fallsBackToChaptersWhenOutlineMissing() {
        val legacy = BookDecomposition(
            bookId = 5L,
            bookType = "novel",
            tier = "standard",
            outline = null,
            bookSummary = "旧版无大纲树报告",
            chapters = listOf(
                DecomposedChapter("第一章", "开篇梗概"),
                DecomposedChapter("第二章", "承接梗概"),
            ),
        )
        val resolved = OutlineExporter.resolveEffectiveOutline(legacy, "旧书")
        assertEquals("《旧书》全书大纲", resolved.title)
        assertEquals(2, resolved.children.size)
        assertEquals("第一章", resolved.children[0].title)
    }
}
