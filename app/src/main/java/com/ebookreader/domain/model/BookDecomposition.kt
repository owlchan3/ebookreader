package com.ebookreader.domain.model

/** 分析精细度档位（保持与设置存储键值 compact / standard / deep 兼容）。 */
enum class AnalysisDepth(
    val key: String,
    val label: String,
    val description: String,
) {
    OVERVIEW(
        key = "compact",
        label = "概览",
        description = "逐章阅读全书，简要概括各章内容，整理全书要点与结构图",
    ),
    STANDARD(
        key = "standard",
        label = "通读",
        description = "逐章提取全书内容、人物或术语索引、关系网络与前后脉络",
    ),
    DETAILED(
        key = "deep",
        label = "细读",
        description = "结合全书内容，回查并解读关键段落，分析重要细节及其在原文中的作用",
    ),
    ;

    companion object {
        fun fromKey(raw: String): AnalysisDepth =
            entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) } ?: STANDARD
    }
}

/** 结构图展开方向。 */
enum class TreeDirection(val key: String, val label: String) {
    BILATERAL("radial", "左右展开"),
    RIGHT("tree", "向右展开"),
    ;

    companion object {
        fun fromKey(raw: String): TreeDirection =
            entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) } ?: BILATERAL
    }
}

/** 实体间关系类别。 */
enum class RelationKind(val key: String, val label: String) {
    COOPERATION("ally", "协作·师承"),
    OPPOSITION("conflict", "对立·冲突"),
    CAUSATION("causal", "因果·前置"),
    BELONGING("kinship", "归属·包含"),
    ASSOCIATION("neutral", "关联·对照"),
    ;

    companion object {
        fun fromRaw(raw: String): RelationKind {
            val s = raw.trim().lowercase()
            return when {
                s.contains("conflict") || s.contains("oppos") || s.contains("enemy") || s.contains("对立") || s.contains("冲突") || s.contains("敌") || s.contains("反驳") -> OPPOSITION
                s.contains("ally") || s.contains("coop") || s.contains("mentor") || s.contains("协作") || s.contains("同盟") || s.contains("师") || s.contains("支撑") -> COOPERATION
                s.contains("causal") || s.contains("prereq") || s.contains("depend") || s.contains("因果") || s.contains("前置") || s.contains("推导") -> CAUSATION
                s.contains("kin") || s.contains("belong") || s.contains("part") || s.contains("归属") || s.contains("亲族") || s.contains("包含") -> BELONGING
                else -> ASSOCIATION
            }
        }
    }
}

/** 按书籍实际体裁与内容生成的导读章节。 */
data class AnalysisSection(
    val key: String,
    val title: String,
    val content: String,
)

/** 导读开篇的要点速览。 */
data class ReadingOverview(
    val thesis: String = "",
    val context: String = "",
    val outcome: String = "",
    val takeaways: List<String> = emptyList(),
)

/** 线索或主题在各章的分布权重（0..5）。 */
data class TopicTrack(
    val name: String,
    val chapterWeights: Map<Int, Int> = emptyMap(),
)

/** 原文片段与语境细读。 */
data class PassageNote(
    val quote: String,
    val chapterTitle: String,
    val chapterIndex: Int = -1,
    val context: String = "",
    val note: String = "",
)

/** 跨章节的前后铺垫与呼应（或前置假设与后续推论）。 */
data class ThreadLink(
    val title: String,
    val kind: String = "thread", // "main" 主线因果 | "thread" 伏笔与呼应
    val earlyChapterIndex: Int = 0,
    val earlyChapter: String = "",
    val earlyNote: String = "",
    val laterChapterIndex: Int = 0,
    val laterChapter: String = "",
    val laterNote: String = "",
    val explanation: String = "",
)

/** 隐含前提、适用边界、反例或不同视角。 */
data class LimitationNote(
    val topic: String,
    val claim: String = "",
    val counterpoint: String,
    val boundary: String = "",
    val chapterTitle: String = "",
)

/** 围绕核心议题的双视角讨论轮次（可朗读）。 */
data class DialogueTurn(
    val role: String,       // "a" 梳理 | "b" 追问
    val speaker: String,
    val topic: String = "",
    val text: String,
    val chapterTitle: String = "",
)

/** 检验理解程度的重点问题与参考解答。 */
data class StudyQuestion(
    val question: String,
    val hint: String = "",
    val answer: String,
    val chapterTitle: String = "",
)

/** 回查得到的原书段落，供点击句内 `[§章节]` 时直接对照原文。 */
data class SourcePassage(
    val chapterIndex: Int,
    val chapterTitle: String,
    val text: String,
    val query: String = "",
)

/** 关系图中的人物、组织或核心概念节点。 */
data class EntityNode(
    val id: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val category: String = "character",
    val groupId: Int = 0,
    val importance: Float = 0.5f,
    val chapterCount: Int = 1,
    val firstChapterIndex: Int = 0,
    val lastChapterIndex: Int = 0,
    val summary: String = "",
)

/** 关系图中的有向关系记录。 */
data class EntityRelation(
    val source: String,
    val target: String,
    val label: String,
    val kind: RelationKind = RelationKind.ASSOCIATION,
    val weight: Int = 1,
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val note: String = "",
)

/** 全书实体与概念关系网络。 */
data class EntityNetwork(
    val nodes: List<EntityNode> = emptyList(),
    val relations: List<EntityRelation> = emptyList(),
)

/** 结构图节点。 */
data class OutlineNode(
    val title: String,
    val summary: String = "",
    val children: List<OutlineNode> = emptyList(),
    val tag: String = "",
    val anchorChapter: String = "",
)

/** 结构图的单个维度视图（如主题脉络、因果推理、章节结构）。 */
data class StructureView(
    val key: String,
    val label: String,
    val subtitle: String = "",
    val defaultDirection: TreeDirection = TreeDirection.BILATERAL,
    val root: OutlineNode,
)

/** 单章内容提取记录（字段签名兼容外部 RAG 实体长线追踪器）。 */
data class DecomposedChapter(
    val title: String,
    val summary: String,
    val events: String = "",
    val characters: String = "",
    val charCount: Int = 0,
    val chapterIndex: Int = -1,
    val weight: Int = 3,
    val topics: List<String> = emptyList(),
)

/** 原文摘录条目。 */
data class SalvagedQuote(
    val chapterIndex: Int,
    val chapterTitle: String,
    val text: String,
    val category: String = "quote",
    val verified: Boolean = true,
)

/** 实体-章节索引条目（对应 Room 表 `chapter_entities`）。 */
data class ChapterEntityLedger(
    val id: Long = 0L,
    val decompositionId: Long,
    val bookId: Long,
    val chapterIndex: Int,
    val chapterTitle: String,
    val entityName: String,
    val entityType: String = "character",
    val roleOrAction: String = "",
    val quoteSnippet: String = "",
)

/** 本地原文核对结果摘要。 */
data class VerificationSummary(
    val totalChapters: Int,
    val coveredChapters: Int,
    val entityEntryCount: Int,
    val totalQuotes: Int,
    val verifiedQuotes: Int,
    val invalidChapterRefs: List<String> = emptyList(),
    val unverifiedEntities: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
)

/** 序列化在 `outlineJson` 中的扩展结构化内容。 */
data class AnalysisExtraPayload(
    val overview: ReadingOverview? = null,
    val sections: List<AnalysisSection> = emptyList(),
    val network: EntityNetwork = EntityNetwork(),
    val topicTracks: List<TopicTrack> = emptyList(),
    val threads: List<ThreadLink> = emptyList(),
    val passageNotes: List<PassageNote> = emptyList(),
    val limitations: List<LimitationNote> = emptyList(),
    val dialogue: List<DialogueTurn> = emptyList(),
    val questions: List<StudyQuestion> = emptyList(),
    val sourcePassages: List<SourcePassage> = emptyList(),
    val chapterStructures: Map<Int, OutlineNode> = emptyMap(),
    val cutoffChapterIndex: Int = -1,
    val cutoffLabel: String = "",
    val cutoffChunkIndex: Int = -1,
    val checkpointKey: String = "",
)

/** 单份书籍分析文档（同一本书可保存多份不同精细度或关注重点的分析记录）。 */
data class BookDecomposition(
    val id: Long = 0L,
    val bookId: Long,
    val bookType: String,
    val modality: String = BookModality.NARRATIVE.key,
    val tier: String,
    val reportTitle: String = "",
    val focusPrompt: String = "",
    val focusPresetId: String = "",
    val outline: OutlineNode? = null,
    val structureViews: List<StructureView> = emptyList(),
    val extra: AnalysisExtraPayload = AnalysisExtraPayload(),
    val chapters: List<DecomposedChapter> = emptyList(),
    val bookSummary: String = "",
    val characters: String = "",
    val timeline: String = "",
    val quotes: String = "",
    val characterBios: String = "",
    val worldSetting: String = "",
    val chapterOverview: String = "",
    val extendedReading: String = "",
    val quotePool: List<SalvagedQuote> = emptyList(),
    val verification: VerificationSummary? = null,
    val status: String = "none",
    val updatedAt: Long = 0L,
)

/** 启动一次书籍分析的参数。 */
data class AnalysisRequest(
    val bookType: String = "auto",
    val depth: AnalysisDepth? = null,
    val modalityOverride: BookModality? = null,
    val focusQuery: String = "",
    val title: String = "",
)
