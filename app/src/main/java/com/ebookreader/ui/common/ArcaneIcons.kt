package com.ebookreader.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 复古编排与装饰艺术（Art Deco /《重返未来：1999》馆藏文献美学）定制细线几何矢量图标集。
 *
 * 统一采用 24×24 视口、`1.5f` 精细单线勾勒，结合四角星芒、空心菱形、怀表星轨、古典钢笔尖与档案吊牌等意象，
 * 替换原生 Material 粗重剪贴画风格的填充图标。
 */
object ArcaneIcons {

    private val strokeBrush = SolidColor(Color.Black)
    private const val STROKE = 1.5f

    private inline fun arcaneVector(
        name: String,
        autoMirror: Boolean = false,
        block: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror,
    ).apply(block).build()

    private inline fun ImageVector.Builder.finePath(
        strokeWidth: Float = STROKE,
        cap: StrokeCap = StrokeCap.Round,
        join: StrokeJoin = StrokeJoin.Round,
        filled: Boolean = false,
        pathBuilder: PathBuilder.() -> Unit,
    ) {
        path(
            fill = if (filled) strokeBrush else null,
            stroke = if (filled) null else strokeBrush,
            strokeLineWidth = if (filled) 0f else strokeWidth,
            strokeLineCap = cap,
            strokeLineJoin = join,
            pathFillType = PathFillType.NonZero,
            pathBuilder = pathBuilder,
        )
    }

    /** 书库（底栏）：古典馆藏立书架（两册直立典籍 + 一册斜倚古籍 + 顶部微星芒） */
    val LibraryArchive: ImageVector by lazy {
        arcaneVector("LibraryArchive") {
            finePath {
                // 底托书架横线
                moveTo(3.5f, 19.5f); lineTo(20.5f, 19.5f)
                // 左一册书脊
                moveTo(5f, 6.5f); lineTo(8.2f, 6.5f); lineTo(8.2f, 19.5f); lineTo(5f, 19.5f); close()
                moveTo(5f, 9.2f); lineTo(8.2f, 9.2f)
                // 中二册高书脊
                moveTo(8.2f, 4.8f); lineTo(12f, 4.8f); lineTo(12f, 19.5f); lineTo(8.2f, 19.5f); close()
                moveTo(8.2f, 16.5f); lineTo(12f, 16.5f)
                // 右斜倚书册
                moveTo(13.2f, 6.8f); lineTo(16.4f, 6.0f); lineTo(19.2f, 19.5f); lineTo(16.0f, 19.5f); close()
            }
            // 右上方微型菱形星点
            finePath(strokeWidth = 1.2f, join = StrokeJoin.Miter) {
                moveTo(18.5f, 3.2f); lineTo(19.4f, 4.4f); lineTo(18.5f, 5.6f); lineTo(17.6f, 4.4f); close()
            }
        }
    }

    /** 书架（底栏）：修长燕尾藏书签 + 中央空心菱形纹章 */
    val BookmarkCatalogue: ImageVector by lazy {
        arcaneVector("BookmarkCatalogue") {
            finePath(join = StrokeJoin.Miter) {
                moveTo(6.8f, 3.5f)
                lineTo(17.2f, 3.5f)
                lineTo(17.2f, 20.5f)
                lineTo(12f, 16.6f)
                lineTo(6.8f, 20.5f)
                close()
                // 顶部装帧横栏
                moveTo(6.8f, 6.4f); lineTo(17.2f, 6.4f)
                // 中央菱形印记
                moveTo(12f, 8.8f); lineTo(14.1f, 11.4f); lineTo(12f, 14.0f); lineTo(9.9f, 11.4f); close()
            }
        }
    }

    /** 推荐（底栏）：复古星盘罗盘（外细环 + 四方刻度 + 修长星芒指针） */
    val AstrolabeCompass: ImageVector by lazy {
        arcaneVector("AstrolabeCompass") {
            finePath {
                // 外圆环
                moveTo(20.5f, 12f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 3.5f, 12f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20.5f, 12f)
                // 四向细刻度
                moveTo(12f, 3.5f); lineTo(12f, 5.2f)
                moveTo(12f, 18.8f); lineTo(12f, 20.5f)
                moveTo(3.5f, 12f); lineTo(5.2f, 12f)
                moveTo(18.8f, 12f); lineTo(20.5f, 12f)
            }
            finePath(join = StrokeJoin.Miter) {
                // 斜向菱形罗盘针
                moveTo(15.8f, 8.2f)
                lineTo(13.4f, 13.4f)
                lineTo(8.2f, 15.8f)
                lineTo(10.6f, 10.6f)
                close()
            }
        }
    }

    /** 设置（底栏）：1999 怀表天体仪（双偏心细环 + 表冠 + 指针） */
    val ChronometerDial: ImageVector by lazy {
        arcaneVector("ChronometerDial") {
            finePath {
                // 怀表顶冠
                moveTo(10.2f, 2.8f); lineTo(13.8f, 2.8f)
                moveTo(12f, 2.8f); lineTo(12f, 4.5f)
                // 外表盘
                moveTo(20f, 12.5f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4f, 12.5f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20f, 12.5f)
                // 内部偏心机械细轨环
                moveTo(15.8f, 12.5f)
                arcTo(3.8f, 3.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8.2f, 12.5f)
                arcTo(3.8f, 3.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.8f, 12.5f)
                // 精密指针
                moveTo(12f, 12.5f); lineTo(12f, 8.2f)
                moveTo(12f, 12.5f); lineTo(15.0f, 14.2f)
            }
        }
    }

    /** 返回：古典纤细左箭羽（尾端嵌微菱形收尾） */
    val ArrowBack: ImageVector by lazy {
        arcaneVector("ArcaneArrowBack", autoMirror = true) {
            finePath {
                moveTo(18.5f, 12f); lineTo(5.2f, 12f)
                moveTo(10.5f, 6.8f); lineTo(5.0f, 12f); lineTo(10.5f, 17.2f)
            }
            finePath(strokeWidth = 1.2f, join = StrokeJoin.Miter) {
                moveTo(19.5f, 10.8f); lineTo(20.7f, 12f); lineTo(19.5f, 13.2f); lineTo(18.3f, 12f); close()
            }
        }
    }

    /** 搜索：复古细圈单柄放大镜 + 镜片微弧反光丝线 */
    val SearchLens: ImageVector by lazy {
        arcaneVector("SearchLens") {
            finePath {
                moveTo(17.2f, 10.8f)
                arcTo(6.4f, 6.4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4.4f, 10.8f)
                arcTo(6.4f, 6.4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 17.2f, 10.8f)
                moveTo(15.5f, 15.5f); lineTo(20.2f, 20.2f)
            }
            finePath(strokeWidth = 1.15f) {
                // 镜片内反光微弧
                moveTo(8.0f, 8.2f)
                arcTo(3.6f, 3.6f, 0f, isMoreThanHalf = false, isPositiveArc = true, 11.4f, 7.0f)
            }
        }
    }

    /** 排序：错落三阶细刻线 + 右侧纤细垂直棱针 */
    val EditorialSort: ImageVector by lazy {
        arcaneVector("EditorialSort") {
            finePath {
                moveTo(4f, 7f); lineTo(13.5f, 7f)
                moveTo(4f, 12f); lineTo(11f, 12f)
                moveTo(4f, 17f); lineTo(8.5f, 17f)
                moveTo(17.5f, 5.5f); lineTo(17.5f, 18.5f)
                moveTo(15.2f, 8.0f); lineTo(17.5f, 5.5f); lineTo(19.8f, 8.0f)
                moveTo(15.2f, 16.0f); lineTo(17.5f, 18.5f); lineTo(19.8f, 16.0f)
            }
        }
    }

    /** 新增 / 导入：纤细十字星线（中心微嵌细点感） */
    val CrossPlus: ImageVector by lazy {
        arcaneVector("CrossPlus") {
            finePath {
                moveTo(12f, 4.8f); lineTo(12f, 19.2f)
                moveTo(4.8f, 12f); lineTo(19.2f, 12f)
            }
        }
    }

    /** 编辑：古典钢笔尖（带中缝导墨线与圆形呼吸孔，替换粗铅笔） */
    val QuillNib: ImageVector by lazy {
        arcaneVector("QuillNib") {
            finePath(join = StrokeJoin.Miter) {
                moveTo(19.2f, 4.8f)
                lineTo(14.2f, 6.2f)
                lineTo(5.2f, 18.8f)
                lineTo(17.8f, 9.8f)
                close()
                // 导墨中缝
                moveTo(5.4f, 18.6f); lineTo(11.6f, 12.4f)
                // 笔箍底边
                moveTo(14.8f, 5.8f); lineTo(18.2f, 9.2f)
            }
            finePath(strokeWidth = 1.25f) {
                moveTo(13.0f, 11.8f)
                arcTo(1.1f, 1.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 11.4f, 10.2f)
                arcTo(1.1f, 1.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 13.0f, 11.8f)
            }
        }
    }

    /** 更多菜单：三颗垂直排列的空心细菱形 ◇（替换粗三横杠汉堡图标） */
    val DiamondMore: ImageVector by lazy {
        arcaneVector("DiamondMore") {
            finePath(strokeWidth = 1.35f, join = StrokeJoin.Miter) {
                // 上菱形
                moveTo(12f, 3.8f); lineTo(13.6f, 5.4f); lineTo(12f, 7.0f); lineTo(10.4f, 5.4f); close()
                // 中菱形
                moveTo(12f, 10.4f); lineTo(13.6f, 12.0f); lineTo(12f, 13.6f); lineTo(10.4f, 12.0f); close()
                // 下菱形
                moveTo(12f, 17.0f); lineTo(13.6f, 18.6f); lineTo(12f, 20.2f); lineTo(10.4f, 18.6f); close()
            }
        }
    }

    /** 开卷阅读：展开双页古籍（替换视频播放三角 ▶） */
    val OpenTome: ImageVector by lazy {
        arcaneVector("OpenTome") {
            finePath {
                // 左页
                moveTo(12f, 6.8f)
                quadTo(8.2f, 5.2f, 3.5f, 6.2f)
                lineTo(3.5f, 18.2f)
                quadTo(8.2f, 17.2f, 12f, 18.8f)
                // 右页
                moveTo(12f, 6.8f)
                quadTo(15.8f, 5.2f, 20.5f, 6.2f)
                lineTo(20.5f, 18.2f)
                quadTo(15.8f, 17.2f, 12f, 18.8f)
                // 中缝书脊
                moveTo(12f, 6.8f); lineTo(12f, 18.8f)
            }
        }
    }

    /** AI 神秘学星芒 / 拆书（替换卡通机器人头 SmartToy 与齿轮脑壳 Psychology） */
    val ArcaneStar: ImageVector by lazy {
        arcaneVector("ArcaneStar") {
            finePath(join = StrokeJoin.Miter) {
                // 修长四角主星芒
                moveTo(12f, 2.8f)
                quadTo(12.4f, 11.6f, 21.2f, 12f)
                quadTo(12.4f, 12.4f, 12f, 21.2f)
                quadTo(11.6f, 12.4f, 2.8f, 12f)
                quadTo(11.6f, 11.6f, 12f, 2.8f)
                close()
            }
            finePath(strokeWidth = 1.15f) {
                // 环绕星轨细圆
                moveTo(17.2f, 12f)
                arcTo(5.2f, 5.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 6.8f, 12f)
                arcTo(5.2f, 5.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 17.2f, 12f)
            }
        }
    }

    /** 标签印记：古典切角档案吊牌（替换超市价签 Sell） */
    val ArchivalTag: ImageVector by lazy {
        arcaneVector("ArchivalTag") {
            finePath(join = StrokeJoin.Miter) {
                moveTo(4.2f, 8.2f)
                lineTo(8.2f, 4.2f)
                lineTo(13.2f, 4.2f)
                lineTo(20.0f, 11.0f)
                lineTo(13.0f, 18.0f)
                lineTo(11.0f, 20.0f)
                lineTo(4.2f, 13.2f)
                close()
            }
            finePath(strokeWidth = 1.3f) {
                moveTo(9.8f, 8.5f)
                arcTo(1.3f, 1.3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 7.2f, 8.5f)
                arcTo(1.3f, 1.3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.8f, 8.5f)
            }
        }
    }

    /** 诊断 / 调校刻度尺（替换粗扳手 Build） */
    val TuningScale: ImageVector by lazy {
        arcaneVector("TuningScale") {
            finePath {
                moveTo(4f, 7f); lineTo(20f, 7f)
                moveTo(4f, 17f); lineTo(20f, 17f)
                // 上轨菱形游标
                moveTo(9.5f, 4.8f); lineTo(11.5f, 7f); lineTo(9.5f, 9.2f); lineTo(7.5f, 7f); close()
                // 下轨菱形游标
                moveTo(15f, 14.8f); lineTo(17f, 17f); lineTo(15f, 19.2f); lineTo(13f, 17f); close()
            }
        }
    }

    /** 清理存储：古典双锥时间沙漏（替换扫帚 CleaningServices） */
    val Hourglass: ImageVector by lazy {
        arcaneVector("Hourglass") {
            finePath(join = StrokeJoin.Miter) {
                moveTo(5.5f, 4f); lineTo(18.5f, 4f)
                moveTo(5.5f, 20f); lineTo(18.5f, 20f)
                moveTo(7f, 4f); lineTo(7f, 7.5f); lineTo(12f, 12f); lineTo(17f, 7.5f); lineTo(17f, 4f)
                moveTo(7f, 20f); lineTo(7f, 16.5f); lineTo(12f, 12f); lineTo(17f, 16.5f); lineTo(17f, 20f)
            }
        }
    }

    /** 档案文献匣（用于存储详情 / 导出备份 / 插件匣） */
    val ArchiveCoffer: ImageVector by lazy {
        arcaneVector("ArchiveCoffer") {
            finePath(join = StrokeJoin.Miter) {
                moveTo(3.8f, 6.5f); lineTo(20.2f, 6.5f); lineTo(20.2f, 10.0f); lineTo(3.8f, 10.0f); close()
                moveTo(5.0f, 10.0f); lineTo(5.0f, 19.2f); lineTo(19.0f, 19.2f); lineTo(19.0f, 10.0f)
                // 中央菱形锁扣
                moveTo(12f, 12.2f); lineTo(13.8f, 14.0f); lineTo(12f, 15.8f); lineTo(10.2f, 14.0f); close()
            }
        }
    }

    /** 历史回溯 / 导入恢复 */
    val TimeRewind: ImageVector by lazy {
        arcaneVector("TimeRewind") {
            finePath {
                moveTo(4.5f, 8.5f); lineTo(4.5f, 4.5f); lineTo(8.5f, 4.5f)
                moveTo(5.2f, 8.2f)
                arcTo(7.8f, 7.8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 5.0f, 15.5f)
                moveTo(12f, 8.2f); lineTo(12f, 12.4f); lineTo(15.0f, 14.2f)
            }
        }
    }

    /** 统计图谱：三阶细框柱与星点折线 */
    val ChronicleStats: ImageVector by lazy {
        arcaneVector("ChronicleStats") {
            finePath {
                moveTo(4f, 19.5f); lineTo(20f, 19.5f)
                moveTo(6.5f, 19.5f); lineTo(6.5f, 13.5f)
                moveTo(12f, 19.5f); lineTo(12f, 9.5f)
                moveTo(17.5f, 19.5f); lineTo(17.5f, 6.0f)
                // 顶部连线轨
                moveTo(6.5f, 10.5f); lineTo(12f, 7.0f); lineTo(17.5f, 4.5f)
            }
        }
    }

    /** 语音谐振波（用于语音朗读 TTS） */
    val ResonanceWave: ImageVector by lazy {
        arcaneVector("ResonanceWave") {
            finePath {
                moveTo(4.5f, 10.5f); lineTo(4.5f, 13.5f)
                moveTo(8.2f, 7.5f); lineTo(8.2f, 16.5f)
                moveTo(12.0f, 4.5f); lineTo(12.0f, 19.5f)
                moveTo(15.8f, 8.0f); lineTo(15.8f, 16.0f)
                moveTo(19.5f, 10.5f); lineTo(19.5f, 13.5f)
            }
        }
    }

    /** 删除 / 移除：极简细线收纳筒 */
    val TrashCanister: ImageVector by lazy {
        arcaneVector("TrashCanister") {
            finePath {
                moveTo(4.8f, 6.5f); lineTo(19.2f, 6.5f)
                moveTo(9.2f, 6.5f); lineTo(9.8f, 4.2f); lineTo(14.2f, 4.2f); lineTo(14.8f, 6.5f)
                moveTo(6.8f, 6.5f); lineTo(7.6f, 19.5f); lineTo(16.4f, 19.5f); lineTo(17.2f, 6.5f)
                moveTo(10.4f, 10.2f); lineTo(10.4f, 16.0f)
                moveTo(13.6f, 10.2f); lineTo(13.6f, 16.0f)
            }
        }
    }

    /** 关闭 / 取消：纤细交叉线 */
    val CloseCross: ImageVector by lazy {
        arcaneVector("CloseCross") {
            finePath {
                moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f); lineTo(6.5f, 17.5f)
            }
        }
    }

    /** 全选：四角档案取景框 + 纤细对勾 */
    val SelectFrame: ImageVector by lazy {
        arcaneVector("SelectFrame") {
            finePath {
                moveTo(4.5f, 8.5f); lineTo(4.5f, 4.5f); lineTo(8.5f, 4.5f)
                moveTo(15.5f, 4.5f); lineTo(19.5f, 4.5f); lineTo(19.5f, 8.5f)
                moveTo(19.5f, 15.5f); lineTo(19.5f, 19.5f); lineTo(15.5f, 19.5f)
                moveTo(8.5f, 19.5f); lineTo(4.5f, 19.5f); lineTo(4.5f, 15.5f)
                moveTo(8.5f, 12.2f); lineTo(11.0f, 14.8f); lineTo(15.8f, 9.5f)
            }
        }
    }

    /** 关联：双交扣纤细链环 */
    val ChainLink: ImageVector by lazy {
        arcaneVector("ChainLink") {
            finePath {
                moveTo(10.0f, 14.0f); lineTo(14.0f, 10.0f)
                moveTo(8.5f, 11.2f)
                lineTo(6.2f, 13.5f)
                arcTo(3.2f, 3.2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 10.7f, 18.0f)
                lineTo(13.0f, 15.7f)
                moveTo(15.5f, 12.8f)
                lineTo(17.8f, 10.5f)
                arcTo(3.2f, 3.2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 13.3f, 6.0f)
                lineTo(11.0f, 8.3f)
            }
        }
    }

    /** 文献卷页（开源许可 / 说明文档） */
    val ScrollSheet: ImageVector by lazy {
        arcaneVector("ScrollSheet") {
            finePath {
                moveTo(6.2f, 4.2f); lineTo(14.8f, 4.2f); lineTo(18.2f, 7.6f); lineTo(18.2f, 19.8f); lineTo(6.2f, 19.8f); close()
                moveTo(14.5f, 4.2f); lineTo(14.5f, 7.8f); lineTo(18.2f, 7.8f)
                moveTo(9.0f, 11.2f); lineTo(15.2f, 11.2f)
                moveTo(9.0f, 14.5f); lineTo(15.2f, 14.5f)
            }
        }
    }

    /** 问号徽章（使用帮助） */
    val CompassHelp: ImageVector by lazy {
        arcaneVector("CompassHelp") {
            finePath {
                moveTo(20.2f, 12f)
                arcTo(8.2f, 8.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 3.8f, 12f)
                arcTo(8.2f, 8.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20.2f, 12f)
                moveTo(9.6f, 9.5f)
                arcTo(2.4f, 2.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 13.4f, 11.4f)
                quadTo(12.0f, 12.3f, 12.0f, 13.8f)
                moveTo(12.0f, 16.6f); lineTo(12.0f, 16.8f)
            }
        }
    }

    /** 典藏印记（关于应用信息） */
    val EmblemInfo: ImageVector by lazy {
        arcaneVector("EmblemInfo") {
            finePath(join = StrokeJoin.Miter) {
                // 八角古典印框
                moveTo(8.5f, 3.8f); lineTo(15.5f, 3.8f); lineTo(20.2f, 8.5f); lineTo(20.2f, 15.5f)
                lineTo(15.5f, 20.2f); lineTo(8.5f, 20.2f); lineTo(3.8f, 15.5f); lineTo(3.8f, 8.5f); close()
                moveTo(12f, 11.2f); lineTo(12f, 16.2f)
                moveTo(12f, 8.0f); lineTo(12f, 8.2f)
            }
        }
    }

    /** 发送折纸羽箭（AI 对话发送） */
    val SendQuill: ImageVector by lazy {
        arcaneVector("SendQuill", autoMirror = true) {
            finePath(join = StrokeJoin.Miter) {
                moveTo(3.8f, 11.5f)
                lineTo(20.2f, 4.8f)
                lineTo(14.5f, 19.8f)
                lineTo(11.0f, 13.5f)
                close()
                moveTo(11.0f, 13.5f); lineTo(20.2f, 4.8f)
            }
        }
    }

    /** 对话名录匣（对话历史抽屉） */
    val DialogueScroll: ImageVector by lazy {
        arcaneVector("DialogueScroll") {
            finePath {
                moveTo(4.2f, 5.5f)
                lineTo(19.8f, 5.5f)
                lineTo(19.8f, 16.2f)
                lineTo(9.5f, 16.2f)
                lineTo(5.5f, 19.5f)
                lineTo(5.5f, 16.2f)
                lineTo(4.2f, 16.2f)
                close()
                moveTo(8.2f, 9.5f); lineTo(15.8f, 9.5f)
                moveTo(8.2f, 12.6f); lineTo(13.2f, 12.6f)
            }
        }
    }

    /** 目录名录：左侧三颗微型菱形 + 右侧错落细目线 */
    val TableOfContents: ImageVector by lazy {
        arcaneVector("TableOfContents", autoMirror = true) {
            finePath(strokeWidth = 1.25f, join = StrokeJoin.Miter) {
                moveTo(5.2f, 5.8f); lineTo(6.4f, 7.0f); lineTo(5.2f, 8.2f); lineTo(4.0f, 7.0f); close()
                moveTo(5.2f, 10.8f); lineTo(6.4f, 12.0f); lineTo(5.2f, 13.2f); lineTo(4.0f, 12.0f); close()
                moveTo(5.2f, 15.8f); lineTo(6.4f, 17.0f); lineTo(5.2f, 18.2f); lineTo(4.0f, 17.0f); close()
            }
            finePath {
                moveTo(9.2f, 7.0f); lineTo(19.8f, 7.0f)
                moveTo(9.2f, 12.0f); lineTo(17.6f, 12.0f)
                moveTo(9.2f, 17.0f); lineTo(19.2f, 17.0f)
            }
        }
    }

    /** 阅读字阶与排版（Aa）：古典衬线大 A 与小 a 细线组合 */
    val TypographyAa: ImageVector by lazy {
        arcaneVector("TypographyAa") {
            finePath {
                // 大 A + 底部衬线短脚
                moveTo(3.8f, 18.5f); lineTo(8.5f, 5.8f); lineTo(13.2f, 18.5f)
                moveTo(5.4f, 14.2f); lineTo(11.6f, 14.2f)
                moveTo(2.8f, 18.5f); lineTo(5.0f, 18.5f)
                moveTo(12.0f, 18.5f); lineTo(14.2f, 18.5f)
                // 小 a
                moveTo(16.0f, 11.8f)
                quadTo(18.2f, 10.4f, 19.8f, 12.0f)
                lineTo(19.8f, 18.5f)
                moveTo(19.8f, 14.6f)
                quadTo(15.2f, 14.4f, 15.4f, 17.0f)
                quadTo(15.6f, 19.0f, 19.8f, 17.8f)
            }
        }
    }

    /** 上一章：修长左折角线 */
    val ChevronLeft: ImageVector by lazy {
        arcaneVector("ArcaneChevronLeft", autoMirror = true) {
            finePath {
                moveTo(14.8f, 6.2f); lineTo(9.0f, 12.0f); lineTo(14.8f, 17.8f)
            }
        }
    }

    /** 下一章：修长右折角线 */
    val ChevronRight: ImageVector by lazy {
        arcaneVector("ArcaneChevronRight", autoMirror = true) {
            finePath {
                moveTo(9.2f, 6.2f); lineTo(15.0f, 12.0f); lineTo(9.2f, 17.8f)
            }
        }
    }

    /** 向下收起折角线 */
    val ChevronDown: ImageVector by lazy {
        arcaneVector("ArcaneChevronDown") {
            finePath {
                moveTo(6.2f, 9.4f); lineTo(12.0f, 15.0f); lineTo(17.8f, 9.4f)
            }
        }
    }

    /** 复制：错层双页文献框 */
    val CopySheets: ImageVector by lazy {
        arcaneVector("CopySheets") {
            finePath(join = StrokeJoin.Miter) {
                moveTo(8.5f, 7.5f); lineTo(18.8f, 7.5f); lineTo(18.8f, 19.8f); lineTo(8.5f, 19.8f); close()
                moveTo(5.2f, 16.2f); lineTo(5.2f, 4.2f); lineTo(15.5f, 4.2f)
                moveTo(11.2f, 11.5f); lineTo(16.0f, 11.5f)
                moveTo(11.2f, 14.8f); lineTo(16.0f, 14.8f)
            }
        }
    }

    /** 分享：三点星轨连线 */
    val ShareConstellation: ImageVector by lazy {
        arcaneVector("ShareConstellation") {
            finePath {
                moveTo(15.2f, 7.2f); lineTo(8.8f, 11.0f)
                moveTo(8.8f, 13.0f); lineTo(15.2f, 16.8f)
                // 右上星环
                moveTo(19.2f, 6.2f)
                arcTo(2.1f, 2.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.0f, 6.2f)
                arcTo(2.1f, 2.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 19.2f, 6.2f)
                // 左中星环
                moveTo(9.0f, 12.0f)
                arcTo(2.1f, 2.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4.8f, 12.0f)
                arcTo(2.1f, 2.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.0f, 12.0f)
                // 右下星环
                moveTo(19.2f, 17.8f)
                arcTo(2.1f, 2.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.0f, 17.8f)
                arcTo(2.1f, 2.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, 19.2f, 17.8f)
            }
        }
    }

    /** 划线标记：斜切平头荧光笔尖与底部标线 */
    val HighlightMarker: ImageVector by lazy {
        arcaneVector("HighlightMarker") {
            finePath(join = StrokeJoin.Miter) {
                moveTo(15.8f, 4.5f); lineTo(19.5f, 8.2f); lineTo(10.2f, 17.5f); lineTo(6.5f, 17.5f); lineTo(6.5f, 13.8f); close()
                moveTo(13.2f, 7.1f); lineTo(16.9f, 10.8f)
                moveTo(4.2f, 20.0f); lineTo(19.8f, 20.0f)
            }
        }
    }

    /** 新建章节标题：古典双衬线 T 字章首印记 + 微星点 */
    val ChapterHeading: ImageVector by lazy {
        arcaneVector("ChapterHeading") {
            finePath {
                moveTo(5.0f, 5.5f); lineTo(19.0f, 5.5f)
                moveTo(5.0f, 5.5f); lineTo(5.0f, 7.8f)
                moveTo(19.0f, 5.5f); lineTo(19.0f, 7.8f)
                moveTo(12.0f, 5.5f); lineTo(12.0f, 19.2f)
                moveTo(9.2f, 19.2f); lineTo(14.8f, 19.2f)
            }
        }
    }

    /** TTS 播放：细线几何右向三角 */
    val PlayOutline: ImageVector by lazy {
        arcaneVector("PlayOutline") {
            finePath(join = StrokeJoin.Round) {
                moveTo(7.5f, 5.2f); lineTo(18.5f, 12.0f); lineTo(7.5f, 18.8f); close()
            }
        }
    }

    /** TTS 暂停：双细框竖柱 */
    val PauseBars: ImageVector by lazy {
        arcaneVector("PauseBars") {
            finePath {
                moveTo(8.5f, 5.5f); lineTo(8.5f, 18.5f)
                moveTo(15.5f, 5.5f); lineTo(15.5f, 18.5f)
            }
        }
    }

    /** TTS 停止：细线空心方印 */
    val StopSquare: ImageVector by lazy {
        arcaneVector("StopSquare") {
            finePath(join = StrokeJoin.Miter) {
                moveTo(6.8f, 6.8f); lineTo(17.2f, 6.8f); lineTo(17.2f, 17.2f); lineTo(6.8f, 17.2f); close()
            }
        }
    }

    /** TTS 上一句 */
    val SkipPrev: ImageVector by lazy {
        arcaneVector("SkipPrev") {
            finePath(join = StrokeJoin.Round) {
                moveTo(6.2f, 6.2f); lineTo(6.2f, 17.8f)
                moveTo(17.8f, 6.2f); lineTo(9.5f, 12.0f); lineTo(17.8f, 17.8f); close()
            }
        }
    }

    /** 刷新：复古细线对称双弧循环箭头（语义直观区分于 TimeRewind 时钟回溯） */
    val RefreshCycle: ImageVector by lazy {
        arcaneVector("RefreshCycle") {
            finePath {
                // 上半弧（左→右顺时针）与右上箭头
                moveTo(5.6f, 10.6f)
                arcTo(6.6f, 6.6f, 0f, isMoreThanHalf = false, isPositiveArc = true, 17.6f, 8.2f)
                moveTo(14.7f, 8.5f); lineTo(18.0f, 8.6f); lineTo(17.7f, 5.2f)
                // 下半弧（右→左顺时针）与左下箭头
                moveTo(18.4f, 13.4f)
                arcTo(6.6f, 6.6f, 0f, isMoreThanHalf = false, isPositiveArc = true, 6.4f, 15.8f)
                moveTo(9.3f, 15.5f); lineTo(6.0f, 15.4f); lineTo(6.3f, 18.8f)
            }
        }
    }

    /** TTS 下一句 */
    val SkipNext: ImageVector by lazy {
        arcaneVector("SkipNext") {
            finePath(join = StrokeJoin.Round) {
                moveTo(17.8f, 6.2f); lineTo(17.8f, 17.8f)
                moveTo(6.2f, 6.2f); lineTo(14.5f, 12.0f); lineTo(6.2f, 17.8f); close()
            }
        }
    }
}
