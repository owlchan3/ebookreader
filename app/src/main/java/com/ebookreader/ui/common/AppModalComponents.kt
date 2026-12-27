package com.ebookreader.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ebookreader.ui.theme.EBookTheme

/**
 * 1999 馆藏风格统一底部抽屉（替代高频生硬的原生 AlertDialog 与零散样式的 ModalBottomSheet）。
 *
 * - 温润 `18.dp` 顶部大圆角 + 象牙/黑胡桃特种纸面；
 * - 顶部居中绘制 Art Deco 双细线夹空心菱形把手（`── ◇ ──`）；
 * - 支持 `lockGestures = true` 防误触锁定（保护内部可拖动滚动条 [VerticalScrollbar] 不与下滑手势冲突）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    title: String,
    onDismissRequest: () -> Unit,
    archiveCode: String? = null,
    lockGestures: Boolean = false,
    headerAction: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetShape = RoundedCornerShape(
        topStart = EBookTheme.radius.sheet,
        topEnd = EBookTheme.radius.sheet,
    )

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = sheetShape,
        containerColor = EBookTheme.colors.surfacePrimary,
        contentColor = EBookTheme.colors.textPrimary,
        scrimColor = Color.Black.copy(alpha = 0.45f),
        sheetGesturesEnabled = !lockGestures,
        dragHandle = null,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !lockGestures,
        ),
    ) {
        AppBottomSheetSurfaceContent(
            title = title,
            archiveCode = archiveCode,
            showCloseButton = lockGestures,
            onDismissRequest = onDismissRequest,
            headerAction = headerAction,
            content = content,
        )
    }
}

/**
 * 抽离纯 UI 内容层，既供 [AppBottomSheet] 渲染，也可在 `@Preview` 中无窗口依赖地直接预览。
 */
@Composable
internal fun AppBottomSheetSurfaceContent(
    title: String,
    archiveCode: String? = null,
    showCloseButton: Boolean = false,
    onDismissRequest: () -> Unit = {},
    headerAction: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = EBookTheme.spacing.lg)
            .padding(top = 10.dp, bottom = EBookTheme.spacing.lg),
    ) {
        // 顶部 Art Deco 细线菱形把手指示器
        if (!showCloseButton) {
            val ornamentColor = EBookTheme.colors.accent.copy(alpha = 0.50f)
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.width(48.dp).height(8.dp)) {
                    val cy = size.height / 2f
                    val cx = size.width / 2f
                    val dr = 2.4.dp.toPx()
                    drawLine(ornamentColor, Offset(0f, cy), Offset(cx - dr * 2.2f, cy), 1.dp.toPx())
                    drawLine(ornamentColor, Offset(cx + dr * 2.2f, cy), Offset(size.width, cy), 1.dp.toPx())
                    val p = Path().apply {
                        moveTo(cx, cy - dr); lineTo(cx + dr, cy); lineTo(cx, cy + dr); lineTo(cx - dr, cy); close()
                    }
                    drawPath(p, ornamentColor, style = Stroke(width = 1.dp.toPx()))
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // 抽屉刊头：衬线标题 + 档案副标 + 右侧可选动作 / 关闭按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BilingualHeaderRow(
                modifier = Modifier.weight(1f),
                title = { titleMod ->
                    Text(
                        text = title,
                        modifier = titleMod,
                        style = EBookTheme.typography.sectionTitle,
                        color = EBookTheme.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                english = if (!archiveCode.isNullOrBlank()) {
                    { engMod ->
                        Text(
                            text = "✦ $archiveCode",
                            modifier = engMod,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 1.6.sp,
                            color = EBookTheme.colors.accent.copy(alpha = 0.75f),
                            maxLines = 1,
                        )
                    }
                } else null,
                gapBeforeEnglish = 8.dp,
            )
            if (headerAction != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    content = headerAction,
                )
            }
            if (showCloseButton) {
                IconButton(
                    onClick = onDismissRequest,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        ArcaneIcons.CloseCross,
                        contentDescription = "关闭",
                        modifier = Modifier.size(18.dp),
                        tint = EBookTheme.colors.textSecondary,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        ArcaneDivider()
        Spacer(Modifier.height(EBookTheme.spacing.sm))
        content()
    }
}

/**
 * 1999 馆藏档案卡风格轻量确认框（替代原生系统 AlertDialog 用于二次确认场景）。
 */
@Composable
fun AppConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String? = "取消",
    archiveCode: String? = null,
    isDanger: Boolean = false,
    dismissOnOutside: Boolean = true,
) {
    Dialog(
        onDismissRequest = { if (dismissOnOutside) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = dismissOnOutside,
            dismissOnClickOutside = dismissOnOutside,
        ),
    ) {
        AppConfirmDialogCard(
            title = title,
            message = message,
            confirmText = confirmText,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            dismissText = dismissText,
            archiveCode = archiveCode ?: if (isDanger) "CAUTION" else "NOTICE",
            isDanger = isDanger,
        )
    }
}

@Composable
internal fun AppConfirmDialogCard(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String? = "取消",
    archiveCode: String = "NOTICE",
    isDanger: Boolean = false,
) {
    val shape = RoundedCornerShape(EBookTheme.radius.sheet)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(EBookTheme.colors.surfacePrimary)
            .border(0.75.dp, EBookTheme.colors.divider, shape)
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Text(
            text = "✦ $archiveCode",
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.8.sp,
            color = if (isDanger) EBookTheme.colors.danger else EBookTheme.colors.accent,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = title,
            style = EBookTheme.typography.sectionTitle,
            color = EBookTheme.colors.textPrimary,
        )
        Spacer(Modifier.height(8.dp))
        ArcaneDivider()
        Spacer(Modifier.height(10.dp))
        Text(
            text = message,
            style = EBookTheme.typography.bodySecondary.copy(lineHeight = 20.sp),
            color = EBookTheme.colors.textSecondary,
        )
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dismissText != null) {
                TextButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(EBookTheme.radius.pill),
                ) {
                    Text(dismissText, color = EBookTheme.colors.textSecondary)
                }
                Spacer(Modifier.width(8.dp))
            }
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(EBookTheme.radius.pill),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDanger) EBookTheme.colors.danger else EBookTheme.colors.accent,
                    contentColor = if (isDanger) EBookTheme.colors.onDanger else EBookTheme.colors.onAccent,
                ),
            ) {
                Text(confirmText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}

/**
 * 1999 馆藏风格统一下拉菜单（微磨砂羊皮/胡桃底 + 古铜细描边 + 可选英文小标）。
 */
@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    headerLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = RoundedCornerShape(EBookTheme.radius.floating),
        containerColor = EBookTheme.colors.surfacePrimary.copy(alpha = 0.97f),
        border = BorderStroke(0.75.dp, EBookTheme.colors.divider),
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
    ) {
        if (!headerLabel.isNullOrBlank()) {
            Text(
                text = "✦ $headerLabel",
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.6.sp,
                color = EBookTheme.colors.accent.copy(alpha = 0.78f),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                thickness = 0.5.dp,
                color = EBookTheme.colors.divider,
            )
        }
        content()
    }
}

/** 统一弹出菜单项：支持细线图标、当前选中 `✦` 标记与危险操作警示色。 */
@Composable
fun AppDropdownMenuItem(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    selected: Boolean = false,
    isDanger: Boolean = false,
    enabled: Boolean = true,
) {
    val contentColor = when {
        !enabled -> EBookTheme.colors.textTertiary
        isDanger -> EBookTheme.colors.danger
        selected -> EBookTheme.colors.accent
        else -> EBookTheme.colors.textPrimary
    }
    DropdownMenuItem(
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected) {
                    Text(
                        text = "✦",
                        fontSize = 9.sp,
                        color = contentColor,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
                Text(
                    text = text,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = contentColor,
                )
            }
        },
        leadingIcon = if (icon != null) {
            {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = contentColor,
                )
            }
        } else null,
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
    )
}
