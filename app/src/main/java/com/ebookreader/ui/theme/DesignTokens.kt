package com.ebookreader.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * EBookReader 集中式美术调色盘与设计令牌（Design Tokens）。
 *
 * 手动微调指南：
 * 1. 想调整纸张暖色度、深色对比度或状态色：直接修改下方 [LightColorTokens] 与 [DarkColorTokens]；
 * 2. 想调整封面锐利度或面板温润感：修改 [AppRadius]；
 * 3. 想调整全局留白疏密：修改 [AppSpacing] 六档梯度；
 * 4. 想切换书名衬线体/无衬线体或字号比例：修改 [AppTypography]。
 */
@Immutable
data class AppColorPalette(
    // ── 页面与容器层级 ──
    val background: Color,          // 页面全局底色
    val surfacePrimary: Color,      // 一级卡片与设置面板底色
    val surfaceElevated: Color,     // 二级浮层、底部抽屉、AI 消息气泡底色
    // ── 文本对比度三级梯度（90% / 60% / 38%） ──
    val textPrimary: Color,         // 主文本（约 90% 权重：书名、正文、一级标题）
    val textSecondary: Color,       // 次要文本（约 60% 权重：作者名、副标题、设置说明）
    val textTertiary: Color,        // 弱辅助文本（约 38% 权重：占位提示、时间戳、禁用态）
    // ── 品牌强调与语义状态 ──
    val accent: Color,              // 品牌强调主色
    val onAccent: Color,            // 强调色背景上的文字
    val accentContainer: Color,     // 强调色浅底容器（选中态、高亮胶囊底）
    val onAccentContainer: Color,   // 强调容器上的文字
    val success: Color,             // 成功 / 生效状态色
    val danger: Color,              // 危险 / 删除警示色
    val onDanger: Color,            // 危险色背景上的文字
    val divider: Color,             // 分割线与细微描边微透明色
    // ── 特殊业务胶囊（「已阅 / 置顶」与布尔标签检索运算符） ──
    val specialTagBg: Color,
    val specialTagText: Color,
    val specialTagSelectedBg: Color,
    val specialTagSelectedText: Color,
    val tokenAndBg: Color,
    val tokenAndText: Color,
    val tokenOrBg: Color,
    val tokenOrText: Color,
    val tokenNoBg: Color,
    val tokenNoText: Color,
    val tokenParenBase: Color,
    val tokenParenText: Color,
    // ── 无封面书籍自动生成「素雅纸感书封」莫兰迪/宣纸色板（6 套低饱和配色） ──
    val paperCoverPalettes: List<PaperCoverSwatch>,
)

/** 单套素雅纸感书封配色：纸面主色、纸面渐变次色、书名墨色与装帧细框线色 */
@Immutable
data class PaperCoverSwatch(
    val paperTop: Color,
    val paperBottom: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val frameLine: Color,
)

/** 浅色模式书封色板：素宣米白、竹青豆绿、天青烟蓝、藕荷灰粉、赭石茶褐、松烟银灰 */
val LightPaperCoverPalettes = listOf(
    PaperCoverSwatch(Color(0xFFF4EDE1), Color(0xFFE9DFCE), Color(0xFF3A2B20), Color(0xAD3A2B20), Color(0x385B4636)),
    PaperCoverSwatch(Color(0xFFE6ECE4), Color(0xFFD7E1D5), Color(0xFF26382B), Color(0xAD26382B), Color(0x363A5440)),
    PaperCoverSwatch(Color(0xFFE4EBEF), Color(0xFFD4DFE7), Color(0xFF233442), Color(0xAD233442), Color(0x36364F63)),
    PaperCoverSwatch(Color(0xFFEFE6E5), Color(0xFFE3D6D4), Color(0xFF3F2A2C), Color(0xAD3F2A2C), Color(0x36614043)),
    PaperCoverSwatch(Color(0xFFEFE5D6), Color(0xFFE2D3BE), Color(0xFF3E2B19), Color(0xAD3E2B19), Color(0x3866482B)),
    PaperCoverSwatch(Color(0xFFEBEBE8), Color(0xFFDEDEDA), Color(0xFF2E3032), Color(0xAD2E3032), Color(0x364A4D50)),
)

/** 深色模式书封色板：暗宣檀棕、暗竹墨绿、暗夜黛蓝、暗绯紫檀、暗茶古铜、暗砚玄灰 */
val DarkPaperCoverPalettes = listOf(
    PaperCoverSwatch(Color(0xFF352E26), Color(0xFF2A241E), Color(0xFFE6DCCE), Color(0xB3E6DCCE), Color(0x38E6DCCE)),
    PaperCoverSwatch(Color(0xFF27322A), Color(0xFF1F2822), Color(0xFFD3E0D6), Color(0xB3D3E0D6), Color(0x36D3E0D6)),
    PaperCoverSwatch(Color(0xFF262F38), Color(0xFF1E262E), Color(0xFFD1DEE9), Color(0xB3D1DEE9), Color(0x36D1DEE9)),
    PaperCoverSwatch(Color(0xFF36292B), Color(0xFF2B2123), Color(0xFFE7D6D8), Color(0xB3E7D6D8), Color(0x36E7D6D8)),
    PaperCoverSwatch(Color(0xFF372E23), Color(0xFF2C251C), Color(0xFFE7DBC9), Color(0xB3E7DBC9), Color(0x38E7DBC9)),
    PaperCoverSwatch(Color(0xFF2F3032), Color(0xFF252628), Color(0xFFDDDDDF), Color(0xB3DDDDDF), Color(0x36DDDDDF)),
)

/** 浅色模式调色盘：宣纸暖米白底 + 书卷深棕墨字 */
val LightColorTokens = AppColorPalette(
    background = Color(0xFFFFF8F0),
    surfacePrimary = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFF3ECE2),
    textPrimary = Color(0xE62C1810),
    textSecondary = Color(0x992C1810),
    textTertiary = Color(0x612C1810),
    accent = Color(0xFF5B4636),
    onAccent = Color(0xFFFFFFFF),
    accentContainer = Color(0xFFE0D5C7),
    onAccentContainer = Color(0xFF2C1810),
    success = Color(0xFF2E7D32),
    danger = Color(0xFFB3261E),
    onDanger = Color(0xFFFFFFFF),
    divider = Color(0x1F5B4636),
    specialTagBg = Color(0xFFEDE3D2),
    specialTagText = Color(0xFF6B4E2E),
    specialTagSelectedBg = Color(0xFFBFA77D),
    specialTagSelectedText = Color(0xFF3E2723),
    tokenAndBg = Color(0xFFE8DEF8),
    tokenAndText = Color(0xFF4A148C),
    tokenOrBg = Color(0xFFFFF3E0),
    tokenOrText = Color(0xFFE65100),
    tokenNoBg = Color(0xFFFFEBEE),
    tokenNoText = Color(0xFFC62828),
    tokenParenBase = Color(0xFF90CAF9),
    tokenParenText = Color(0xFF0D47A1),
    paperCoverPalettes = LightPaperCoverPalettes,
)

/** 深色模式调色盘：静谧墨黑底 + 微暖炭卡片 + 暖砂金强调 */
val DarkColorTokens = AppColorPalette(
    background = Color(0xFF1A1A1A),
    surfacePrimary = Color(0xFF262422),
    surfaceElevated = Color(0xFF332F2B),
    textPrimary = Color(0xE6E5DDD0),
    textSecondary = Color(0x99E5DDD0),
    textTertiary = Color(0x61E5DDD0),
    accent = Color(0xFFB8A88A),
    onAccent = Color(0xFF2C1810),
    accentContainer = Color(0xFF4A3728),
    onAccentContainer = Color(0xFFEDE3D2),
    success = Color(0xFF81C784),
    danger = Color(0xFFF2B8B5),
    onDanger = Color(0xFF601410),
    divider = Color(0x24C8C0B0),
    specialTagBg = Color(0xFF363029),
    specialTagText = Color(0xFFC9BFA8),
    specialTagSelectedBg = Color(0xFFBFA77D),
    specialTagSelectedText = Color(0xFF3E2723),
    tokenAndBg = Color(0xFF3B2E4A),
    tokenAndText = Color(0xFFD8C4F8),
    tokenOrBg = Color(0xFF46321E),
    tokenOrText = Color(0xFFFFCC80),
    tokenNoBg = Color(0xFF4A2528),
    tokenNoText = Color(0xFFFFB4AB),
    tokenParenBase = Color(0xFF4A78A8),
    tokenParenText = Color(0xFFC5E2FA),
    paperCoverPalettes = DarkPaperCoverPalettes,
)

/** 圆角规范：真书封面克制微圆角 vs 交互浮层温润圆角 */
object AppRadius {
    val bookCover = 5.dp    // 书籍封面：克制锐利的真书微圆角（4–6.dp）
    val small = 6.dp        // 进度条、行内微徽章、小色块
    val card = 10.dp        // 常规一级卡片与输入框
    val floating = 14.dp    // 选词菜单、悬浮提示框等紧凑浮层
    val sheet = 18.dp       // 底部抽屉、弹窗面板与对话气泡（16–20.dp）
    val pill = 999.dp       // 胶囊按钮与圆弧搜索输入栏
}

/** 留白节奏：严格收敛到 4 / 8 / 12 / 16 / 24 / 32.dp 六档梯度 */
object AppSpacing {
    val xs = 4.dp           // 极紧凑：图标与文字微距、行内紧凑留白
    val sm = 8.dp           // 小间距：书架网格间隙、同类胶囊间距
    val md = 12.dp          // 中间距：卡片内边距、常规段落间距
    val lg = 16.dp          // 标准距：页面左右边距、分组卡片内边距
    val xl = 24.dp          // 大间距：跨区块分隔留白
    val xxl = 32.dp         // 呼吸距：空状态与头部视觉留白
}

/** 字体层级：区分书卷衬线展示标题、清爽 UI 功能字与等宽统计数字 */
object AppTypography {
    /** 书卷展示型标题字体族（用于书名大标题、生成书封、章节标题） */
    val bookTitleFamily: FontFamily = FontFamily.Serif
    /** 清爽功能型 UI 字体族（用于按钮、设置列表、辅助标签） */
    val uiFontFamily: FontFamily = FontFamily.SansSerif
    /** 等宽数字特性：统计数字、阅读进度百分比与时长对齐不跳动 */
    const val TABULAR_NUMS = "tnum"

    val bookDisplayTitle = TextStyle(
        fontFamily = bookTitleFamily,
        fontSize = 22.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
    )
    val sectionTitle = TextStyle(
        fontFamily = bookTitleFamily,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val bookCardTitle = TextStyle(
        fontFamily = uiFontFamily,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val bodyPrimary = TextStyle(
        fontFamily = uiFontFamily,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    )
    val bodySecondary = TextStyle(
        fontFamily = uiFontFamily,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Normal,
    )
    val caption = TextStyle(
        fontFamily = uiFontFamily,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Normal,
    )
    val numericStat = TextStyle(
        fontFamily = uiFontFamily,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = TABULAR_NUMS,
    )
    val numericCaption = TextStyle(
        fontFamily = uiFontFamily,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = TABULAR_NUMS,
    )

    val materialTypography = Typography(
        headlineSmall = bookDisplayTitle,
        titleLarge = TextStyle(fontFamily = bookTitleFamily, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
        titleMedium = sectionTitle,
        bodyLarge = TextStyle(fontFamily = uiFontFamily, fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = bodyPrimary,
        bodySmall = bodySecondary,
        labelMedium = bookCardTitle,
        labelSmall = caption,
    )
}

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(AppRadius.bookCover),
    small = RoundedCornerShape(AppRadius.small),
    medium = RoundedCornerShape(AppRadius.card),
    large = RoundedCornerShape(AppRadius.floating),
    extraLarge = RoundedCornerShape(AppRadius.sheet),
)

internal val LocalAppColors = staticCompositionLocalOf { LightColorTokens }
