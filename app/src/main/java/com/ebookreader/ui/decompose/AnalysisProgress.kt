package com.ebookreader.ui.decompose

/** 按阶段显示实际完成数，不把不同耗时的批次折算为虚假的全书百分比。 */
internal class AnalysisProgress(
    private val stage: Int,
    private val stages: Int,
    done: Int,
    total: Int,
) {
    val total = total.coerceAtLeast(0)
    val completed = done.coerceIn(0, this.total)

    fun title(label: String): String =
        if (total == 0) "书籍分析 · $label"
        else "$stage/$stages · $label  $completed/$total"
}
