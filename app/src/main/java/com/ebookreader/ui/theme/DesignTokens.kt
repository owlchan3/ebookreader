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

/** 浅色模式书封色板：旧羊皮素宣、圣洛夫松石绿、雾伦敦烟蓝、褪色火漆藕荷、古铜茶褐、铅字锡灰 */
val LightPaperCoverPalettes = listOf(
    PaperCoverSwatch(Color(0xFFF2EAD9), Color(0xFFE5D9C3), Color(0xFF2B2017), Color(0xAD3D2E22), Color(0x457A5833)),
    PaperCoverSwatch(Color(0xFFE3EAE3), Color(0xFFD2DDD3), Color(0xFF1F3024), Color(0xAD283D2E), Color(0x42385440)),
    PaperCoverSwatch(Color(0xFFE2E8ED), Color(0xFFD1DBE3), Color(0xFF1E2D3A), Color(0xAD263A4A), Color(0x42354D61)),
    PaperCoverSwatch(Color(0xFFEDE3E1), Color(0xFFDFD1CE), Color(0xFF3A2426), Color(0xAD4A2E31), Color(0x42633D40)),
    PaperCoverSwatch(Color(0xFFEDE2D0), Color(0xFFDED0B8), Color(0xFF362413), Color(0xAD4A321B), Color(0x456B4B2A)),
    PaperCoverSwatch(Color(0xFFE8E7E3), Color(0xFFD9D8D2), Color(0xFF282A2C), Color(0xAD383B3E), Color(0x424A4D50)),
)

/** 深色模式书封色板：暗夜古铜檀、英伦墨松绿、午夜雾黛蓝、古典勃艮第、黑胡桃琥珀、玄铁铅灰 */
val DarkPaperCoverPalettes = listOf(
    PaperCoverSwatch(Color(0xFF2E271F), Color(0xFF221D17), Color(0xFFE8DEC9), Color(0xB3D8CCB4), Color(0x45D2B282)),
    PaperCoverSwatch(Color(0xFF212B24), Color(0xFF18201B), Color(0xFFD3E0D6), Color(0xB3BFD0C3), Color(0x40A3C2AC)),
    PaperCoverSwatch(Color(0xFF202830), Color(0xFF171E24), Color(0xFFD0DCE7), Color(0xB3BCCBD9), Color(0x409FB8CE)),
    PaperCoverSwatch(Color(0xFF302325), Color(0xFF23191B), Color(0xFFE7D4D6), Color(0xB3D4BEC1), Color(0x40CCA3A7)),
    PaperCoverSwatch(Color(0xFF32291E), Color(0xFF241E16), Color(0xFFE9DCC6), Color(0xB3D6C7AE), Color(0x45D2B282)),
    PaperCoverSwatch(Color(0xFF28292B), Color(0xFF1E1F21), Color(0xFFDDDDDF), Color(0xB3C8C9CC), Color(0x40B5B7BC)),
)

/** 浅色模式调色盘：圣洛夫典藏羊皮暖纸 + 铅字深褐墨 + 古铜鎏金强调 */
val LightColorTokens = AppColorPalette(
    background = Color(0xFFF6F0E4),
    surfacePrimary = Color(0xFFFCF9F2),
    surfaceElevated = Color(0xFFEDE4D3),
    textPrimary = Color(0xEB231A14),
    textSecondary = Color(0xA63B2D22),
    textTertiary = Color(0x6B3B2D22),
    accent = Color(0xFF7A5833),
    onAccent = Color(0xFFFCF9F2),
    accentContainer = Color(0xFFE5D7C1),
    onAccentContainer = Color(0xFF2B1D10),
    success = Color(0xFF3D6B4C),
    danger = Color(0xFF9E3329),
    onDanger = Color(0xFFFCF9F2),
    divider = Color(0x287A5833),
    specialTagBg = Color(0xFFEBE0CC),
    specialTagText = Color(0xFF664928),
    specialTagSelectedBg = Color(0xFFC4A777),
    specialTagSelectedText = Color(0xFF2B1B0E),
    tokenAndBg = Color(0xFFE6E0EC),
    tokenAndText = Color(0xFF47335E),
    tokenOrBg = Color(0xFFF2E6D0),
    tokenOrText = Color(0xFF8C4A15),
    tokenNoBg = Color(0xFFF0DFDD),
    tokenNoText = Color(0xFF942B23),
    tokenParenBase = Color(0xFF8AA8C2),
    tokenParenText = Color(0xFF1E3F5C),
    paperCoverPalettes = LightPaperCoverPalettes,
)

/** 深色模式调色盘：1999 英伦黑胡桃暗夜 + 香槟古铜鎏金 */
val DarkColorTokens = AppColorPalette(
    background = Color(0xFF151412),
    surfacePrimary = Color(0xFF1F1D1A),
    surfaceElevated = Color(0xFF2B2722),
    textPrimary = Color(0xEBEAE1D3),
    textSecondary = Color(0xA3D8CEBE),
    textTertiary = Color(0x66C8BEA9),
    accent = Color(0xFFD2B282),
    onAccent = Color(0xFF21170C),
    accentContainer = Color(0xFF3F3222),
    onAccentContainer = Color(0xFFF0E2CA),
    success = Color(0xFF7BA888),
    danger = Color(0xFFE28B82),
    onDanger = Color(0xFF4A120E),
    divider = Color(0x2BD2B282),
    specialTagBg = Color(0xFF302A23),
    specialTagText = Color(0xFFD0C2A8),
    specialTagSelectedBg = Color(0xFFC4A777),
    specialTagSelectedText = Color(0xFF26180C),
    tokenAndBg = Color(0xFF342B3F),
    tokenAndText = Color(0xFFD5C5EB),
    tokenOrBg = Color(0xFF3E2E1D),
    tokenOrText = Color(0xFFECC48E),
    tokenNoBg = Color(0xFF402324),
    tokenNoText = Color(0xFFEFA9A3),
    tokenParenBase = Color(0xFF4E6E8A),
    tokenParenText = Color(0xFFC2D9EC),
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
