package com.ebookreader.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.theme.EBookTheme
import java.util.Locale

/** 分组小标题：左侧衬线体中文组名 + 右侧等宽淡色编号（如 `01`、`02`）。 */
@Composable
internal fun SettingsGroupHeader(
    title: String,
    indexCode: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = title,
            fontFamily = EBookTheme.typography.bookTitleFamily,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
            color = EBookTheme.colors.accent,
            modifier = Modifier.weight(1f),
        )
        if (!indexCode.isNullOrBlank()) {
            Text(
                text = indexCode,
                style = EBookTheme.typography.numericCaption,
                letterSpacing = 1.4.sp,
                color = EBookTheme.colors.textTertiary,
            )
        }
    }
}

/** 统一纸面分组卡片：同组条目收进同一张带极细古铜描边的圆角卡片内。 */
@Composable
internal fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(EBookTheme.radius.card),
        colors = CardDefaults.cardColors(containerColor = EBookTheme.colors.surfacePrimary),
        border = BorderStroke(0.6.dp, EBookTheme.colors.divider),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** 左侧缩进发丝分割线（对齐图标右侧文字起点）。 */
@Composable
internal fun SettingsHairlineDivider(insetStart: Boolean = true) {
    HorizontalDivider(
        modifier = Modifier.padding(start = if (insetStart) 52.dp else 16.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = EBookTheme.colors.divider,
    )
}

/** 导航/动作条目行：细线图标 + 标题/副标题 + 右侧状态值与细线右箭头。 */
@Composable
internal fun SettingsNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    valueText: String? = null,
    isDanger: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val rowModifier = if (onClick != null) {
        Modifier.fillMaxWidth().clickable(onClick = onClick)
    } else {
        Modifier.fillMaxWidth()
    }
    Row(
        modifier = rowModifier.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isDanger) EBookTheme.colors.danger else EBookTheme.colors.accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                ),
                color = if (isDanger) EBookTheme.colors.danger else EBookTheme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                    color = EBookTheme.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        } else {
            if (!valueText.isNullOrBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = valueText,
                    style = EBookTheme.typography.bodySecondary.copy(
                        fontSize = 12.sp,
                        fontFeatureSettings = EBookTheme.typography.TABULAR_NUMS,
                    ),
                    color = EBookTheme.colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onClick != null) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = ArcaneIcons.ChevronRight,
                    contentDescription = null,
                    tint = EBookTheme.colors.textTertiary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

/** 带行内开关的设置条目（若提供 [onClick]，左侧导航区显示「配置 ›」提示并以细竖线与右侧开关分隔）。 */
@Composable
internal fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: (() -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val onToggle: (Boolean) -> Unit = { next ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onCheckedChange(next)
    }
    if (onClick != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onClick)
                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (checked) EBookTheme.colors.accent else EBookTheme.colors.textTertiary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                        ),
                        color = EBookTheme.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                            color = EBookTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "配置",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = EBookTheme.colors.accent.copy(alpha = 0.85f),
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = ArcaneIcons.ChevronRight,
                    contentDescription = null,
                    tint = EBookTheme.colors.accent.copy(alpha = 0.85f),
                    modifier = Modifier.size(14.dp),
                )
            }
            Box(
                modifier = Modifier
                    .width(0.8.dp)
                    .height(24.dp)
                    .background(EBookTheme.colors.divider),
            )
            Switch(
                checked = checked,
                onCheckedChange = onToggle,
                modifier = Modifier.padding(start = 12.dp, end = 16.dp),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = EBookTheme.colors.onAccent,
                    checkedTrackColor = EBookTheme.colors.accent,
                    uncheckedTrackColor = EBookTheme.colors.surfaceElevated,
                    uncheckedBorderColor = EBookTheme.colors.divider,
                ),
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle(!checked) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) EBookTheme.colors.accent else EBookTheme.colors.textTertiary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                    ),
                    color = EBookTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = EBookTheme.typography.bodySecondary.copy(fontSize = 12.sp),
                        color = EBookTheme.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = checked,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = EBookTheme.colors.onAccent,
                    checkedTrackColor = EBookTheme.colors.accent,
                    uncheckedTrackColor = EBookTheme.colors.surfaceElevated,
                    uncheckedBorderColor = EBookTheme.colors.divider,
                ),
            )
        }
    }
}

/** 二级设置子页内紧凑键值配置行（无前置图标）。 */
@Composable
internal fun SettingsValueRow(
    label: String,
    value: String,
    isDanger: Boolean = false,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (isDanger) EBookTheme.colors.danger else EBookTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            trailing()
        } else {
            Text(
                text = value,
                style = EBookTheme.typography.bodySecondary.copy(
                    fontSize = 13.sp,
                    fontFeatureSettings = EBookTheme.typography.TABULAR_NUMS,
                ),
                color = EBookTheme.colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = ArcaneIcons.ChevronRight,
                contentDescription = null,
                tint = EBookTheme.colors.textTertiary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** 格式化字节数为人类可读字符串。 */
internal fun formatSettingsBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

/** 脱敏展示 API Key。 */
internal fun maskSecretKey(key: String): String =
    if (key.isBlank()) "未配置"
    else if (key.length <= 8) "已配置"
    else "${key.take(4)}…${key.takeLast(4)}"

/** 兼容旧预览与调用方的轻量分组标题别名。 */
@Composable
internal fun SettingsSection(title: String) {
    SettingsGroupHeader(title = title)
}
