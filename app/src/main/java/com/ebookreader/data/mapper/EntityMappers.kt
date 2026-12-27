package com.ebookreader.data.mapper

import com.ebookreader.data.local.entity.AnnotationEntity
import com.ebookreader.data.local.entity.BookChunkEntity
import com.ebookreader.data.local.entity.BookEntity
import com.ebookreader.data.local.entity.BookKeywordEntity
import com.ebookreader.data.local.entity.BookmarkEntity
import com.ebookreader.data.local.entity.ChapterEntity
import com.ebookreader.data.local.entity.ChatMessageEntity
import com.ebookreader.data.local.entity.ConversationEntity
import com.ebookreader.data.local.entity.LorebookEntryEntity
import com.ebookreader.data.local.entity.PromptPresetEntity
import com.ebookreader.data.local.entity.PromptProfileEntity
import com.ebookreader.data.local.entity.TagEntity
import com.ebookreader.data.local.entity.TagGroupEntity
import com.ebookreader.domain.model.Annotation
import com.ebookreader.domain.model.Book
import com.ebookreader.domain.model.BookChunk
import com.ebookreader.domain.model.AnnotationStyle
import com.ebookreader.domain.model.Bookmark
import com.ebookreader.domain.model.Chapter
import com.ebookreader.domain.model.ChatMessage
import com.ebookreader.domain.model.BookModality
import com.ebookreader.domain.model.Conversation
import com.ebookreader.domain.model.Keyword
import com.ebookreader.domain.model.LoreScopeType
import com.ebookreader.domain.model.LoreTriggerMode
import com.ebookreader.domain.model.LorebookEntry
import com.ebookreader.domain.model.PromptCategory
import com.ebookreader.domain.model.PromptPreset
import com.ebookreader.domain.model.PromptProfile
import com.ebookreader.domain.model.Tag
import com.ebookreader.domain.prompt.LorebookMatcher
import com.ebookreader.domain.model.TagGroup

fun BookEntity.toDomain(): Book = Book(
    id = id,
    title = title,
    author = author,
    description = description,
    coverPath = coverPath,
    filePath = filePath,
    format = format,
    totalPages = totalPages,
    currentPage = currentPage,
    currentLocator = currentLocator,
    totalReadingTime = totalReadingTime,
    addedTimestamp = addedTimestamp,
    lastReadTimestamp = lastReadTimestamp,
    fileSize = fileSize,
    originalFilePath = originalFilePath,
    totalCharacters = totalCharacters,
)

fun Book.toEntity(): BookEntity = BookEntity(
    id = id,
    title = title,
    author = author,
    description = description,
    coverPath = coverPath,
    filePath = filePath,
    format = format,
    totalPages = totalPages,
    currentPage = currentPage,
    currentLocator = currentLocator,
    totalReadingTime = totalReadingTime,
    addedTimestamp = addedTimestamp,
    lastReadTimestamp = lastReadTimestamp,
    fileSize = fileSize,
    originalFilePath = originalFilePath,
    totalCharacters = totalCharacters,
)

fun TagEntity.toDomain(): Tag = Tag(
    id = id,
    name = name,
    createdTimestamp = createdTimestamp,
)

fun Tag.toEntity(): TagEntity = TagEntity(
    id = id,
    name = name,
    createdTimestamp = createdTimestamp,
)

fun TagGroupEntity.toDomain(tags: List<Tag> = emptyList()): TagGroup = TagGroup(
    id = id,
    name = name,
    logicType = logicType,
    isTab = isTab,
    tags = tags,
    query = query,
)

fun TagGroup.toEntity(): TagGroupEntity = TagGroupEntity(
    id = id,
    name = name,
    logicType = logicType,
    isTab = isTab,
    tagIdsJson = tags.map { it.id }.toString(),
    query = query,
)

fun BookmarkEntity.toDomain(): Bookmark = Bookmark(
    id = id,
    bookId = bookId,
    title = title,
    note = note,
    locatorJson = locatorJson,
    createdTimestamp = createdTimestamp,
)

fun Bookmark.toEntity(): BookmarkEntity = BookmarkEntity(
    id = id,
    bookId = bookId,
    title = title,
    note = note,
    locatorJson = locatorJson,
    createdTimestamp = createdTimestamp,
)

fun AnnotationEntity.toDomain(): Annotation = Annotation(
    id = id,
    bookId = bookId,
    locatorJson = locatorJson,
    selectedText = selectedText,
    pageIndex = pageIndex,
    style = runCatching { AnnotationStyle.valueOf(style) }.getOrDefault(AnnotationStyle.HIGHLIGHT),
    color = color,
    note = note,
    createdTimestamp = createdTimestamp,
)

fun Annotation.toEntity(): AnnotationEntity = AnnotationEntity(
    id = id,
    bookId = bookId,
    locatorJson = locatorJson,
    selectedText = selectedText,
    pageIndex = pageIndex,
    style = style.name,
    color = color,
    note = note,
    createdTimestamp = createdTimestamp,
)

fun ChapterEntity.toDomain(): Chapter = Chapter(
    id = id,
    bookId = bookId,
    title = title,
    startLocatorJson = startLocatorJson,
    orderIndex = orderIndex,
    isUserCreated = isUserCreated,
    regexPattern = regexPattern,
)

fun Chapter.toEntity(): ChapterEntity = ChapterEntity(
    id = id,
    bookId = bookId,
    title = title,
    startLocatorJson = startLocatorJson,
    orderIndex = orderIndex,
    isUserCreated = isUserCreated,
    regexPattern = regexPattern,
)

fun ConversationEntity.toDomain(): Conversation = Conversation(
    id = id,
    bookId = bookId,
    title = title,
    createdTimestamp = createdTimestamp,
    updatedTimestamp = updatedTimestamp,
)

fun Conversation.toEntity(): ConversationEntity = ConversationEntity(
    id = id,
    bookId = bookId,
    title = title,
    createdTimestamp = createdTimestamp,
    updatedTimestamp = updatedTimestamp,
)

fun ChatMessageEntity.toDomain(): ChatMessage = ChatMessage(
    id = id,
    conversationId = conversationId,
    role = role,
    content = content,
    timestamp = timestamp,
)

fun ChatMessage.toEntity(): ChatMessageEntity = ChatMessageEntity(
    id = id,
    conversationId = conversationId,
    role = role,
    content = content,
    timestamp = timestamp,
)

fun BookKeywordEntity.toDomain(): Keyword = Keyword(
    keyword = keyword,
    weight = weight,
    rank = rank,
)

fun Keyword.toEntity(bookId: Long): BookKeywordEntity = BookKeywordEntity(
    bookId = bookId,
    keyword = keyword,
    weight = weight,
    rank = rank,
)

fun BookChunkEntity.toDomain(
    bookTitle: String = "",
    bookAuthor: String = "",
): BookChunk = BookChunk(
    id = id,
    bookId = bookId,
    chunkIndex = chunkIndex,
    chapterTitle = chapterTitle,
    content = content,
    charOffset = charOffset,
    bookTitle = bookTitle,
    bookAuthor = bookAuthor,
    eventSummary = eventSummary,
)

fun BookChunk.toEntity(): BookChunkEntity = BookChunkEntity(
    id = id,
    bookId = bookId,
    chunkIndex = chunkIndex,
    chapterTitle = chapterTitle,
    content = content,
    charOffset = charOffset,
    fileModified = 0L, // caller should set this
    eventSummary = eventSummary,
)

fun PromptPresetEntity.toDomain(): PromptPreset = PromptPreset(
    id = id,
    category = PromptCategory.fromKey(category),
    modality = BookModality.fromKey(modality),
    name = name,
    description = description,
    systemPrompt = systemPrompt,
    userPrompt = userPrompt,
    isBuiltIn = isBuiltIn,
    isEnabled = isEnabled,
    sortOrder = sortOrder,
    updatedAt = updatedAt,
)

fun PromptPreset.toEntity(): PromptPresetEntity = PromptPresetEntity(
    id = id,
    category = category.key,
    modality = modality.key,
    name = name,
    description = description,
    systemPrompt = systemPrompt,
    userPrompt = userPrompt,
    isBuiltIn = isBuiltIn,
    isEnabled = isEnabled,
    sortOrder = sortOrder,
    updatedAt = updatedAt,
)

fun PromptProfileEntity.toDomain(): PromptProfile {
    val blockIds = enabledBlockIdsJson
        .trim()
        .removePrefix("[")
        .removeSuffix("]")
        .split(",")
        .map { it.trim().trim('"').trim('\'').trim() }
        .filter { it.isNotEmpty() }
    return PromptProfile(
        id = id,
        name = name,
        description = description,
        modality = BookModality.fromKey(modality),
        enabledBlockIds = blockIds,
        isBuiltIn = isBuiltIn,
        isActive = isActive,
        sortOrder = sortOrder,
        updatedAt = updatedAt,
    )
}

fun PromptProfile.toEntity(): PromptProfileEntity = PromptProfileEntity(
    id = id,
    name = name,
    description = description,
    modality = modality.key,
    enabledBlockIdsJson = enabledBlockIds
        .map { it.trim().replace("\"", "") }
        .filter { it.isNotEmpty() }
        .joinToString(prefix = "[", postfix = "]", separator = ",") { "\"$it\"" },
    isBuiltIn = isBuiltIn,
    isActive = isActive,
    sortOrder = sortOrder,
    updatedAt = updatedAt,
)

fun LorebookEntryEntity.toDomain(): LorebookEntry = LorebookEntry(
    id = id,
    scopeType = LoreScopeType.fromKey(scopeType),
    scopeId = scopeId,
    title = title,
    keys = LorebookMatcher.parseKeys(keysText),
    content = content,
    triggerMode = LoreTriggerMode.fromKey(triggerMode),
    priority = priority,
    isEnabled = isEnabled,
    source = source,
    updatedAt = updatedAt,
)

fun LorebookEntry.toEntity(): LorebookEntryEntity = LorebookEntryEntity(
    id = id,
    scopeType = scopeType.key,
    scopeId = scopeId,
    title = title,
    keysText = LorebookMatcher.formatKeys(keys),
    content = content,
    triggerMode = triggerMode.key,
    priority = priority,
    isEnabled = isEnabled,
    source = source,
    updatedAt = updatedAt,
)
