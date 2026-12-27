package com.ebookreader.ui.help

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.common.EditorialTopBar
import com.ebookreader.ui.common.archivalPaperBackground
import com.ebookreader.ui.theme.EBookTheme

data class HelpItem(val title: String, val description: String)

data class HelpSection(val category: String, val items: List<HelpItem>)

val helpSections = listOf(
    HelpSection("书架与书籍", listOf(
        HelpItem("导入书籍", "在书架点击右上角「+」，选择本地文件（支持 EPUB、PDF 等格式）导入。"),
        HelpItem("打开书籍", "点击书籍封面进入详情页，再点击「阅读」开始阅读；长按书籍进入多选，可批量操作。"),
        HelpItem("书籍详情", "详情页可更新（替换）文件、删除书籍、设置封面、编辑书名/作者/简介，并可一键生成 AI 简介；还可查看关键词词云、管理标签与相关书籍。"),
    )),
    HelpSection("阅读器", listOf(
        HelpItem("翻页", "左右翻页模式下左右滑动（或点击屏幕左右两侧）翻页；上下滚动模式下上下滑动阅读。"),
        HelpItem("显示工具栏", "点击屏幕中央可显示或隐藏顶部与底部工具栏。"),
        HelpItem("选择文字", "长按文字选中，弹出「复制 / 分享 / 划线 / 批注 / 词典 / 新建标题」菜单；左右翻页与上下滚动模式均可使用。点「新建标题」可手动拆分新章，章首选词可更新当前章标题。"),
        HelpItem("划线与批注", "选中文字后点「划线」可加高光、横线或波浪线并选颜色；点「批注」可写笔记并高亮。底部「批注」按钮查看、编辑或跳转。"),
        HelpItem("词典查询", "选中文字后点「词典」，离线查询释义（中文查萌典、外文查英汉词典）。"),
        HelpItem("阅读设置", "底部「设置」可调整字号、亮度、主题，并在「左右翻页 / 上下滚动」之间切换。"),
        HelpItem("目录、书签与搜索", "顶部「目录」进入目录跳转，长按目录项可原地合并进上一章；底部「书签」管理书签、「批注」查看划线与批注、「搜索」搜索全书。"),
    )),
    HelpSection("语音朗读", listOf(
        HelpItem("开始朗读", "在阅读器底部点击「听书」，朗读当前章节（按设置选择的合成方案）。"),
        HelpItem("播放控制", "朗读中可暂停/继续，并切换上一句/下一句。"),
        HelpItem("配置", "在「设置 → 拓展功能 → 语音朗读」中选择合成方案（系统引擎 / OpenAI 兼容）与语速。"),
    )),
    HelpSection("AI 智能助手", listOf(
        HelpItem("对话问答", "对当前书籍提问，基于正文内容与拆书结果回答。"),
        HelpItem("世界书与跨书设定", "如需在系列多本书之间共享世界观或人物设定，请在「设置 → AI 智能助手 → Prompt 编排栈与世界书」中按标签/系列挂载世界书词条。"),
        HelpItem("章节过滤", "可选择特定章节，只基于这些章节回答。"),
        HelpItem("导出对话", "可将当前对话导出为文本。"),
        HelpItem("智能简介", "自动生成书籍简介。"),
        HelpItem("配置", "在「设置 → 拓展功能 → AI 智能助手」中启用并填写 API Key、API 地址与模型。"),
    )),
    HelpSection("AI 分析", listOf(
        HelpItem("逐章总结", "逐章生成摘要并合并为全书总结，适合快速了解一本书；分析结果会作为 AI 对话的优先参考。"),
    )),
    HelpSection("智能推荐", listOf(
        HelpItem("个性化推荐", "根据你的阅读喜好推荐书籍（本地书库 + 联网书源）。"),
        HelpItem("偏好题材", "在「设置 → 拓展功能 → 智能推荐 → 偏好题材」中添加题材关键词，提高推荐相关度。"),
        HelpItem("开关", "在「设置 → 拓展功能 → 智能推荐」启用后，底部出现「推荐」标签、书籍详情出现「推荐书籍」；关闭后两者都隐藏。"),
    )),
    HelpSection("标签管理", listOf(
        HelpItem("管理标签", "在「设置 → 阅读与书库 → 标签管理」新建、编辑、删除标签；支持「已阅」「置顶」等系统标签。"),
    )),
    HelpSection("章节识别", listOf(
        HelpItem("识别规则", "在「设置 → 阅读与书库 → 章节识别规则」添加和管理章节识别规则，用于识别部分书籍的目录结构。"),
    )),
    HelpSection("数据与统计", listOf(
        HelpItem("书籍统计", "查看阅读时长、进度等统计信息。"),
        HelpItem("存储与检索索引", "在「设置 → 数据与归档 → 存储与检索索引」查看存储占用、清理重复文件或管理检索索引。"),
        HelpItem("备份与恢复", "在「设置 → 数据与归档」导出或导入应用备份。"),
    )),
    HelpSection("开源许可", listOf(
        HelpItem("查看许可", "在「设置 → 开源许可」查看 EBookReader 使用的开源组件与数据资源及其许可协议。"),
    )),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit) {
    Scaffold(
        modifier = Modifier.archivalPaperBackground(EBookTheme.colors.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            EditorialTopBar(
                title = "使用帮助",
                archiveCode = "MANUAL",
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ArcaneIcons.ArrowBack, "返回", Modifier.size(21.dp))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            helpSections.forEachIndexed { idx, section ->
                item(key = "header_${section.category}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (idx == 0) 12.dp else 18.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "%02d".format(idx + 1),
                            style = EBookTheme.typography.numericCaption,
                            color = EBookTheme.colors.accent,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = section.category,
                            style = EBookTheme.typography.bodySecondary.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.5.sp,
                            ),
                            color = EBookTheme.colors.textPrimary,
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(0.5.dp)
                                .background(EBookTheme.colors.divider),
                        )
                    }
                }
                items(section.items, key = { "${section.category}_${it.title}" }) { item ->
                    HelpCard(item)
                }
            }
            item {
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun HelpCard(item: HelpItem) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(EBookTheme.radius.card),
        colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfacePrimary),
        border = BorderStroke(0.6.dp, EBookTheme.colors.divider),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                item.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = EBookTheme.colors.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                item.description,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = EBookTheme.colors.textSecondary,
            )
        }
    }
}
