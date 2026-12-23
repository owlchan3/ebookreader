package com.ebookreader.ui.decompose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.decompose.MindmapLayoutEngine
import com.ebookreader.domain.model.OutlineNode
import com.ebookreader.ui.theme.EBookTheme

/**
 * 主力竖屏阅读态：可折叠彩色层级大纲树。
 *
 * 针对手机竖屏单手滑动优化：
 * - 一级卷/部分配 6 色馆藏色条与节点计数徽标，视觉层级一目了然；
 * - 支持单节点点击展开/折叠，顶部提供「全部展开 / 仅看卷纲 / 全景导图」一键切换；
 * - 章节叶节点支持点击直接跳回阅读器对应章节（或跳转至本报告对应章节摘要）。
 */
@Composable
fun CollapsibleOutlineTree(
    root: OutlineNode,
    collapsedIds: Set<String>,
    onToggleCollapse: (String) -> Unit,
    onExpandAll: () -> Unit,
    onCollapseToVolumes: () -> Unit,
    onOpenMindmap: () -> Unit,
    onJumpToChapter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 快捷控制条
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = onExpandAll) {
                    Text("全部展开", fontSize = 12.sp)
                }
                TextButton(onClick = onCollapseToVolumes) {
                    Text("仅看卷纲", fontSize = 12.sp)
                }
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.clickable(onClick = onOpenMindmap),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.AccountTree,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "全景导图",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // 根节点主旨卡
        if (root.title.isNotBlank() || root.summary.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MindmapPalette.ROOT_ACCENT.copy(alpha = 0.10f),
                border = BorderStroke(0.8.dp, MindmapPalette.ROOT_ACCENT.copy(alpha = 0.35f)),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(
                        text = root.title.ifBlank { "全书结构大纲" },
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = EBookTheme.colors.textPrimary,
                    )
                    if (root.summary.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = root.summary,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = EBookTheme.colors.textSecondary,
                        )
                    }
                }
            }
        }

        // 一级分支（卷 / 篇 / 核心主题）
        root.children.forEachIndexed { idx, child ->
            OutlineBranchItem(
                node = child,
                nodeId = "0.$idx",
                depth = 1,
                branchColor = MindmapPalette.branchColor(idx),
                collapsedIds = collapsedIds,
                onToggleCollapse = onToggleCollapse,
                onJumpToChapter = onJumpToChapter,
            )
        }
    }
}

@Composable
private fun OutlineBranchItem(
    node: OutlineNode,
    nodeId: String,
    depth: Int,
    branchColor: Color,
    collapsedIds: Set<String>,
    onToggleCollapse: (String) -> Unit,
    onJumpToChapter: (String) -> Unit,
) {
    val hasChildren = node.children.isNotEmpty()
    val isCollapsed = hasChildren && (nodeId in collapsedIds)
    val indentDp = ((depth - 1) * 14).dp

    Column(modifier = Modifier.fillMaxWidth().padding(start = indentDp)) {
        Surface(
            shape = RoundedCornerShape(if (depth == 1) 10.dp else 8.dp),
            color = if (depth == 1) branchColor.copy(alpha = 0.08f) else EBookTheme.colors.surfacePrimary,
            border = BorderStroke(
                width = if (depth == 1) 0.9.dp else 0.6.dp,
                color = if (depth == 1) branchColor.copy(alpha = 0.38f) else EBookTheme.colors.divider,
            ),
            modifier = Modifier.fillMaxWidth().clickable {
                if (hasChildren) {
                    onToggleCollapse(nodeId)
                } else {
                    onJumpToChapter(node.title)
                }
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // 左侧色条 / 折叠箭头
                if (hasChildren) {
                    Icon(
                        imageVector = if (isCollapsed) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Default.KeyboardArrowDown,
                        contentDescription = if (isCollapsed) "展开" else "折叠",
                        tint = branchColor,
                        modifier = Modifier.padding(top = 1.dp).size(18.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp, start = 5.dp, end = 5.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(branchColor),
                    )
                }
                Spacer(Modifier.width(6.dp))

                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = node.title,
                            fontSize = if (depth == 1) 14.sp else 13.5.sp,
                            fontWeight = if (depth == 1) FontWeight.SemiBold else FontWeight.Medium,
                            color = EBookTheme.colors.textPrimary,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (hasChildren) {
                            Spacer(Modifier.width(6.dp))
                            val count = MindmapLayoutEngine.countDescendants(node)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = branchColor.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = "$count 节",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = branchColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                    if (node.summary.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = node.summary,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = EBookTheme.colors.textSecondary,
                        )
                    }
                }

                // 叶节点（真实章节）显式提供一键跳回阅读器按钮
                if (!hasChildren) {
                    IconButton(
                        onClick = { onJumpToChapter(node.title) },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = "跳转到本章阅读",
                            tint = branchColor,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (hasChildren) {
            AnimatedVisibility(
                visible = !isCollapsed,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    node.children.forEachIndexed { childIdx, child ->
                        OutlineBranchItem(
                            node = child,
                            nodeId = "$nodeId.$childIdx",
                            depth = depth + 1,
                            branchColor = branchColor,
                            collapsedIds = collapsedIds,
                            onToggleCollapse = onToggleCollapse,
                            onJumpToChapter = onJumpToChapter,
                        )
                    }
                }
            }
        }
    }
}
