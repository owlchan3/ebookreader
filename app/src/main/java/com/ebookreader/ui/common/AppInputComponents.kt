package com.ebookreader.ui.common

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebookreader.ui.theme.EBookTheme

/**
 * 1999 复古馆藏风格统一输入框：
 * 纸感 [EBookTheme.colors.surfacePrimary] 底色 + 细边框 + `10.dp` 卡片圆角 + 古铜焦点态，
 * 替代全应用零散生硬的原生 `OutlinedTextField`。
 */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null,
    suffix: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = RoundedCornerShape(EBookTheme.radius.card),
    containerColor: Color = EBookTheme.colors.surfacePrimary,
) {
    val colors = EBookTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle.copy(
            color = if (enabled) colors.textPrimary else colors.textTertiary,
        ),
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        interactionSource = interactionSource,
        shape = shape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = colors.textPrimary,
            unfocusedTextColor = colors.textPrimary,
            disabledTextColor = colors.textTertiary,
            errorTextColor = colors.danger,
            focusedContainerColor = containerColor,
            unfocusedContainerColor = containerColor,
            disabledContainerColor = colors.surfaceElevated.copy(alpha = 0.55f),
            errorContainerColor = containerColor,
            cursorColor = colors.accent,
            errorCursorColor = colors.danger,
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.divider,
            disabledBorderColor = colors.divider.copy(alpha = 0.5f),
            errorBorderColor = colors.danger,
            focusedLeadingIconColor = colors.accent,
            unfocusedLeadingIconColor = colors.textSecondary,
            disabledLeadingIconColor = colors.textTertiary,
            focusedTrailingIconColor = colors.accent,
            unfocusedTrailingIconColor = colors.textSecondary,
            disabledTrailingIconColor = colors.textTertiary,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.textSecondary,
            disabledLabelColor = colors.textTertiary,
            errorLabelColor = colors.danger,
            focusedPlaceholderColor = colors.textTertiary,
            unfocusedPlaceholderColor = colors.textTertiary,
            disabledPlaceholderColor = colors.textTertiary,
            focusedSupportingTextColor = colors.textSecondary,
            unfocusedSupportingTextColor = colors.textTertiary,
            errorSupportingTextColor = colors.danger,
        ),
    )
}

/**
 * 1999 馆藏风格统一纸感筛选胶囊（替代原生粗框 `FilterChip`）。
 */
@Composable
fun AppFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fontSize: TextUnit = 12.sp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
) {
    val bg = if (selected) EBookTheme.colors.accentContainer else EBookTheme.colors.surfacePrimary
    val fg = when {
        !enabled -> EBookTheme.colors.textTertiary
        selected -> EBookTheme.colors.onAccentContainer
        else -> EBookTheme.colors.textSecondary
    }
    val border = if (selected) {
        BorderStroke(0.8.dp, EBookTheme.colors.accent.copy(alpha = 0.72f))
    } else {
        BorderStroke(0.6.dp, EBookTheme.colors.divider)
    }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(EBookTheme.radius.pill))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(EBookTheme.radius.pill),
        color = bg,
        border = border,
    ) {
        Box(
            modifier = Modifier.padding(contentPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = fontSize,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 暖纸轻脉冲骨架占位块（替代异步加载区块中生硬的裸 `CircularProgressIndicator`）。
 */
@Composable
fun PaperSkeletonBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = EBookTheme.radius.card,
) {
    val transition = rememberInfiniteTransition(label = "paper_skeleton_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.36f,
        targetValue = 0.76f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "paper_skeleton_alpha",
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(EBookTheme.colors.surfaceElevated.copy(alpha = alpha)),
    )
}
