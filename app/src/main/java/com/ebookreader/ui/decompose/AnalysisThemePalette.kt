package com.ebookreader.ui.decompose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.ebookreader.domain.model.RelationKind
import com.ebookreader.ui.theme.AppColorPalette
import com.ebookreader.ui.theme.EBookTheme

/**
 * 书籍分析模块配色映射：
 * 所有分支色、关系色均由当前主题 [AppColorPalette] 派生，自动适配羊皮浅色与黑胡桃深色模式，不使用刺眼高饱和纯色。
 */
object AnalysisThemePalette {

    @Composable
    fun branchColors(): List<Color> {
        val colors = EBookTheme.colors
        return remember(colors) { branchColorsFor(colors) }
    }

    fun branchColorsFor(colors: AppColorPalette): List<Color> = listOf(
        colors.accent,
        colors.success,
        lerp(colors.tokenParenBase, colors.tokenParenText, 0.42f),
        lerp(colors.tokenAndText, colors.accent, 0.24f),
        lerp(colors.tokenOrText, colors.accent, 0.28f),
        lerp(colors.danger, colors.accent, 0.20f),
    )

    fun relationColor(kind: RelationKind, colors: AppColorPalette): Color = when (kind) {
        RelationKind.COOPERATION -> colors.success
        RelationKind.OPPOSITION -> colors.danger
        RelationKind.CAUSATION -> colors.accent
        RelationKind.BELONGING -> lerp(colors.tokenParenBase, colors.tokenParenText, 0.45f)
        RelationKind.ASSOCIATION -> colors.textSecondary
    }

    fun entityCategoryLabel(raw: String): String = when (raw.trim().lowercase()) {
        "character" -> "人物"
        "faction" -> "组织"
        "concept" -> "概念"
        "formula" -> "定理"
        "event" -> "事件"
        "location" -> "地点"
        else -> "词条"
    }

    /** 导出高清结构图 PNG 时使用的馆藏暖纸配色（与 LightColorTokens 一致）。 */
    object ExportParchment {
        const val PAPER_BG = 0xFFF6F0E4.toInt()
        const val CARD_BG = 0xFFFCF9F2.toInt()
        const val ROOT_BG = 0xFF7A5833.toInt()
        const val ROOT_TEXT = 0xFFFCF9F2.toInt()
        const val TEXT_PRIMARY = 0xEB231A14.toInt()
        const val TEXT_SECONDARY = 0xB33B2D22.toInt()
        const val TEXT_TERTIARY = 0x803B2D22.toInt()
        const val DIVIDER = 0x337A5833

        val BRANCH_ARGB = intArrayOf(
            0xFF7A5833.toInt(), // 古铜褐
            0xFF3D6B4C.toInt(), // 松石绿
            0xFF3F6584.toInt(), // 雾烟蓝
            0xFF5D4672.toInt(), // 典籍紫
            0xFF8C5626.toInt(), // 琥珀茶
            0xFF943C32.toInt(), // 火漆红
        )
    }
}
