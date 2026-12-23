package com.ebookreader.data.mapper

import com.ebookreader.data.local.entity.AnnotationEntity
import com.ebookreader.data.local.entity.LorebookEntryEntity
import com.ebookreader.data.local.entity.PromptPresetEntity
import com.ebookreader.data.local.entity.PromptProfileEntity
import com.ebookreader.domain.model.Annotation
import com.ebookreader.domain.model.AnnotationStyle
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.BookChunk
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.Bookmark
import com.ebookreader.domain.model.Chapter
import com.ebookreader.domain.model.ChatMessage
import com.ebookreader.domain.model.Conversation
import com.ebookreader.domain.model.Keyword
import com.ebookreader.domain.model.LoreScopeType
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.model.PromptProfile
import com.ebookreader.domain.model.Tag
import com.ebookreader.domain.model.TagGroup
import org.junit.Assert.assertEquals
import org.junit.Test

class EntityMappersTest {

    @Test
    fun book_roundTripPreservesAllFields() {
        val book = Book(
            id = 7L,
            title = "三体",
            author = "刘慈欣",
            description = "硬科幻",
            coverPath = "/covers/7.jpg",
            filePath = "/books/7.epub",
            format = "EPUB",
            totalPages = 320,
            currentPage = 42,
            currentLocator = "{\"href\":\"c1.xhtml\"}",
            totalReadingTime = 3600L,
            addedTimestamp = 1000L,
            lastReadTimestamp = 2000L,
            fileSize = 102400L,
            originalFilePath = "/books/7.mobi",
            totalCharacters = 180000L,
        )
        assertEquals(book, book.toEntity().toDomain())
    }

    @Test
    fun annotation_unknownStyleFallsBackToHighlight() {
        val broken = AnnotationEntity(
            id = 1L,
            bookId = 7L,
            locatorJson = "{}",
            selectedText = "摘录",
            pageIndex = 3,
            style = "LEGACY_REMOVED_STYLE",
            color = 0xFFFFFF00.toInt(),
            note = "批注",
            createdTimestamp = 1234L,
        )
        val domain = broken.toDomain()
        assertEquals(AnnotationStyle.HIGHLIGHT, domain.style)

        val valid = Annotation(
            id = 2L,
            bookId = 7L,
            locatorJson = "{}",
            selectedText = "波浪线",
            pageIndex = 5,
            style = AnnotationStyle.WAVY,
            color = 0xFF00FF00.toInt(),
            note = "",
            createdTimestamp = 5678L,
        )
        assertEquals(valid, valid.toEntity().toDomain())
    }

    @Test
    fun tagGroup_bookmark_chapter_chat_keyword_andChunk_roundTrip() {
        val tags = listOf(Tag(1L, "科幻", 10L), Tag(2L, "经典", 20L))
        val group = TagGroup(id = 3L, name = "精选", logicType = "AND", isTab = true, tags = tags, query = "科幻 AND 经典")
        val groupEntity = group.toEntity()
        assertEquals("[1, 2]", groupEntity.tagIdsJson)
        assertEquals(group, groupEntity.toDomain(tags))

        val bookmark = Bookmark(1L, 7L, "第一章", "精彩", "{}", 100L)
        assertEquals(bookmark, bookmark.toEntity().toDomain())

        val chapter = Chapter(2L, 7L, "序章", "{}", 0, isUserCreated = true, regexPattern = "^序章")
        assertEquals(chapter, chapter.toEntity().toDomain())

        val conv = Conversation(4L, 7L, "讨论人物", 100L, 200L)
        assertEquals(conv, conv.toEntity().toDomain())

        val msg = ChatMessage(5L, 4L, "assistant", "回答内容", 300L)
        assertEquals(msg, msg.toEntity().toDomain())

        val kw = Keyword("宇宙", 0.92f, 1)
        assertEquals(kw, kw.toEntity(7L).toDomain())

        val chunk = BookChunk(9L, 7L, 0, "第一章", "正文", 0, "三体", "刘慈欣", "摘要")
        assertEquals(chunk, chunk.toEntity().toDomain(bookTitle = "三体", bookAuthor = "刘慈欣"))
    }

    @Test
    fun promptPreset_roundTripAndUnknownEnumFallback() {
        val preset = PromptPreset(
            id = "preset_1",
            category = PromptCategory.DECOMPOSE_TEMPLATE,
            modality = BookModality.CLASSICAL_HISTORY,
            name = "史料时间轴",
            description = "说明",
            systemPrompt = "sys",
            userPrompt = "user {{book_title}}",
            isBuiltIn = false,
            isEnabled = true,
            sortOrder = 20,
            updatedAt = 999L,
        )
        assertEquals(preset, preset.toEntity().toDomain())

        val unknown = PromptPresetEntity(
            id = "legacy_1",
            category = "UNKNOWN_CAT",
            modality = "UNKNOWN_MOD",
            name = "旧预设",
            description = "",
            systemPrompt = "",
            userPrompt = "",
            isBuiltIn = false,
            isEnabled = true,
            sortOrder = 0,
            updatedAt = 0L,
        ).toDomain()
        assertEquals(PromptCategory.CHAT_ROLE, unknown.category)
        assertEquals(BookModality.ALL, unknown.modality)

        val profile = PromptProfile(
            id = "p1",
            name = "测试方案",
            description = "描述",
            modality = BookModality.NARRATIVE,
            enabledBlockIds = listOf("a", "b"),
            isBuiltIn = false,
            isActive = true,
            sortOrder = 10,
            updatedAt = 123L,
        )
        assertEquals(profile, profile.toEntity().toDomain())

        val lore = LorebookEntry(
            id = 5L,
            scopeType = LoreScopeType.TAG_SERIES,
            scopeId = "修仙",
            title = "韩立",
            keys = listOf("韩立", "韩老魔"),
            content = "主角",
            triggerMode = LoreTriggerMode.KEYWORD,
            priority = 75,
            isEnabled = true,
            source = "manual",
            updatedAt = 456L,
        )
        assertEquals(lore, lore.toEntity().toDomain())

        val legacyLore = LorebookEntryEntity(
            id = 6L,
            scopeType = "BAD_SCOPE",
            scopeId = "",
            title = "旧词条",
            keysText = "甲，乙",
            content = "内容",
            triggerMode = "BAD_MODE",
            priority = 50,
            isEnabled = true,
            source = "manual",
            updatedAt = 0L,
        ).toDomain()
        assertEquals(LoreScopeType.BOOK, legacyLore.scopeType)
        assertEquals(LoreTriggerMode.KEYWORD, legacyLore.triggerMode)
    }
}
