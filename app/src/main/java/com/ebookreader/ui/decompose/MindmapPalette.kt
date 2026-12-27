package com.ebookreader.ui.decompose

import androidx.compose.ui.graphics.Color

/**
 * 思维导图与彩色层级大纲树共用色板（复古馆藏低饱和宝石色系，确保浅/深色背景下清晰可读）。
 */
object MindmapPalette {

    /** 6 组一级分支主题色（用于竖条、节点描边、贝塞尔连线与色标）。 */
    val BRANCH_COLORS: List<Color> = listOf(
        Color(0xFF2B6777), // 青石蓝
        Color(0xFFA64B2A), // 陶土赭
        Color(0xFF3E6B48), // 松针绿
        Color(0xFF8E5B9A), // 紫檀靛
        Color(0xFFB37D2B), // 琥珀金
        Color(0xFF475B8D), // 群青灰
    )

    /** 对应的原生 ARGB 整型色值（供 MindmapPngExporter 直接绘图）。 */
    val BRANCH_ARGB: IntArray = intArrayOf(
        0xFF2B6777.toInt(),
        0xFFA64B2A.toInt(),
        0xFF3E6B48.toInt(),
        0xFF8E5B9A.toInt(),
        0xFFB37D2B.toInt(),
        0xFF475B8D.toInt(),
    )

    val ROOT_ACCENT = Color(0xFF7B3E2E)
    const val ROOT_ACCENT_ARGB: Int = 0xFF7B3E2E.toInt()

    fun branchColor(branchIndex: Int): Color {
        if (branchIndex < 0) return ROOT_ACCENT
        return BRANCH_COLORS[branchIndex % BRANCH_COLORS.size]
    }

    fun branchArgb(branchIndex: Int): Int {
        if (branchIndex < 0) return ROOT_ACCENT_ARGB
        return BRANCH_ARGB[branchIndex % BRANCH_ARGB.size]
    }
}
