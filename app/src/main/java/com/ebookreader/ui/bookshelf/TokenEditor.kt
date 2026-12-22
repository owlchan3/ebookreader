package com.ebookreader.ui.bookshelf

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.domain.model.TagToken
import com.ebookreader.domain.model.TokenType
import com.ebookreader.ui.common.ArcaneIcons
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.delay

/**
 * 统一单行搜索框：文本模式与标签布尔检索模式共用同一纸面圆角外框（10.dp + 0.8.dp 细边）。
 * 左侧内嵌紧凑模式切换胶囊，右侧放置关闭按钮；文本模式下仅占一行。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TokenEditor(
    tokens: List<TagToken>,
    cursorPos: Int,
    onCursorClick: (Int) -> Unit,
    onDeleteAtCursor: () -> Unit,
    onClearAll: () -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    isTagMode: Boolean,
    onToggleSearchMode: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val fieldShape = RoundedCornerShape(EBookTheme.radius.card)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(fieldShape)
            .background(EBookTheme.colors.surfacePrimary)
            .border(0.8.dp, EBookTheme.colors.divider, fieldShape)
            .padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧内嵌模式切换胶囊
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(EBookTheme.colors.accentContainer.copy(alpha = 0.78f))
                .clickable(onClick = onToggleSearchMode)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isTagMode) "标签 ⇄" else "文本 ⇄",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = EBookTheme.colors.onAccentContainer,
                maxLines = 1,
            )
        }

        // 细竖线分隔
        Box(
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .width(0.8.dp)
                .height(16.dp)
                .background(EBookTheme.colors.divider),
        )

        // 中部：文本输入 / 标签 Token 流
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (isTagMode) {
                if (tokens.isEmpty()) {
                    Text(
                        text = "点选下方标签筛选",
                        color = EBookTheme.colors.textTertiary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        tokens.forEachIndexed { i, token ->
                            CursorSlot(
                                isActive = cursorPos == i,
                                onClick = { onCursorClick(i) },
                            )
                            TagTokenChip(token = token)
                        }
                        CursorSlot(
                            isActive = cursorPos == tokens.size,
                            onClick = { onCursorClick(tokens.size) },
                        )
                    }
                }
            } else {
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = EBookTheme.typography.bodySecondary.copy(
                        color = EBookTheme.colors.textPrimary,
                        fontSize = 13.sp,
                    ),
                    cursorBrush = SolidColor(EBookTheme.colors.accent),
                    maxLines = 3,
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "搜索书名 / 作者 / 格式",
                                    color = EBookTheme.colors.textTertiary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
            }
        }

        // 右侧关闭按钮
        IconButton(
            onClick = onClearAll,
            modifier = Modifier.size(34.dp),
        ) {
            Icon(
                imageVector = ArcaneIcons.CloseCross,
                contentDescription = "关闭",
                modifier = Modifier.size(18.dp),
                tint = EBookTheme.colors.textSecondary,
            )
        }
    }
}

@Composable
private fun CursorSlot(isActive: Boolean, onClick: () -> Unit) {
    val baseColor = if (isActive) MaterialTheme.colorScheme.primary
    else Color.Transparent

    var visible by remember { mutableStateOf(true) }

    if (isActive) {
        LaunchedEffect(Unit) {
            while (true) {
                visible = true; delay(500)
                visible = false; delay(500)
            }
        }
    }

    Box(
        modifier = Modifier
            .width(if (isActive) 3.dp else 6.dp)
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(1.dp))
            .then(
                if (isActive && visible)
                    Modifier.background(MaterialTheme.colorScheme.primary)
                else if (!isActive)
                    Modifier.clickable { onClick() }
                else Modifier
            ),
    ) {
        // Invisible spacer for click target when not active
        if (!isActive) {
            Spacer(Modifier.size(6.dp, 28.dp))
        } else {
            Spacer(Modifier.size(3.dp, 28.dp))
        }
    }
}

@Composable
internal fun TagTokenChip(token: TagToken) {
    val palette = EBookTheme.colors
    val (bgColor, textColor, label) = when (token.type) {
        TokenType.TAG -> Triple(
            palette.accentContainer,
            palette.onAccentContainer,
            token.text,
        )
        TokenType.AND -> Triple(
            palette.tokenAndBg,
            palette.tokenAndText,
            "AND",
        )
        TokenType.OR -> Triple(
            palette.tokenOrBg,
            palette.tokenOrText,
            "OR",
        )
        TokenType.NO -> Triple(
            palette.tokenNoBg,
            palette.tokenNoText,
            "NO",
        )
        TokenType.LPAREN, TokenType.RPAREN -> {
            // 随括号嵌套层级加深底色不透明度
            val alpha = (0.35f + token.depth * 0.22f).coerceIn(0.35f, 1.0f)
            Triple(palette.tokenParenBase.copy(alpha = alpha), palette.tokenParenText, token.text)
        }
    }

    val fontWeight = when (token.type) {
        TokenType.AND, TokenType.OR, TokenType.NO -> FontWeight.Bold
        else -> FontWeight.Normal
    }

    val shape = RoundedCornerShape(
        when (token.type) {
            TokenType.TAG -> EBookTheme.radius.pill
            else -> EBookTheme.radius.small
        }
    )

    Box(
        modifier = Modifier
            .background(bgColor, shape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            fontSize = if (token.type == TokenType.TAG) 13.sp else 11.sp,
            color = textColor,
            fontWeight = fontWeight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
